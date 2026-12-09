package com.liveglance.app.engine.ai

import com.liveglance.app.engine.listener.OrderPackageParser
import java.util.Locale
import java.util.regex.Matcher
import java.util.regex.Pattern

private const val CATEGORY_FOOD = "FOOD"
private const val CATEGORY_AIRLINE = "AIRLINE"

/** Typed placeholders understood by the learned-rule template DSL. */
enum class RulePlaceholder(
    val token: String,
    val groupName: String?,
    private val regexBody: String,
    val requiredCategory: String?
) {
    ETA("{eta}", "eta", """\d{1,2}:\d{2}(?:\s*[ap]m)?|\d{1,3}""", CATEGORY_FOOD),
    FLIGHT("{flight}", "flight", """[a-z0-9]{2,3}\s?\d{1,4}[a-z]?""", CATEGORY_AIRLINE),
    GATE("{gate}", "gate", """[a-z0-9]{1,5}""", CATEGORY_AIRLINE),
    TERMINAL("{terminal}", "terminal", """[a-z0-9]{1,8}""", CATEGORY_AIRLINE),
    NUMBER("{number}", null, """#?\d[\d.,:/-]{0,19}%?""", null),
    WILDCARD("{*}", null, """[^\r\n]{1,60}?""", null);

    /** Bounded, backtracking-safe regex for this slot; only the first occurrence of a field is a named group. */
    fun regex(named: Boolean): String =
        if (named && groupName != null) "(?<$groupName>$regexBody)" else "(?:$regexBody)"
}

/** One parsed piece of a template: literal text or a typed placeholder slot. */
sealed interface TemplateSegment {
    data class Literal(val text: String) : TemplateSegment
    data class Slot(val placeholder: RulePlaceholder) : TemplateSegment
}

/** Normalized notification text (plus its app & category) a template is validated against. */
data class RuleSample(
    val category: String,
    val appName: String,
    val title: String,
    val body: String
)

/** Dynamic values captured by a compiled template from one notification. */
data class RuleMatch(
    val eta: String?,
    val flight: String?,
    val gate: String?,
    val terminal: String?
)

/** Literal-vs-placeholder statistics used by the anti-overbroad specificity guards. */
data class TemplateStats(
    val titleLetters: Int,
    val titleLettersExcludingApp: Int,
    val bodyLetters: Int,
    val bodyHasLiteralText: Boolean,
    val titleWildcards: Int,
    val bodyWildcards: Int,
    val numberSlots: Int,
    val hasConsecutiveWildcards: Boolean
) {
    val literalLetters: Int get() = titleLetters + bodyLetters
    val totalWildcards: Int get() = titleWildcards + bodyWildcards
}

/** A canonical `(title, body)` template pair compiled to anchored, linear-time patterns. */
class CompiledRuleTemplate internal constructor(
    val titleTemplate: String,
    val bodyTemplate: String,
    private val titlePattern: Pattern,
    private val bodyPattern: Pattern,
    private val titleGroups: Set<String>,
    private val bodyGroups: Set<String>,
    val stats: TemplateStats
) {
    /** Returns captured values when both normalized title and body match in full, else null. */
    fun match(normalizedTitle: String, normalizedBody: String): RuleMatch? {
        val titleMatcher = titlePattern.matcher(normalizedTitle)
        val bodyMatcher = bodyPattern.matcher(normalizedBody)
        if (!titleMatcher.matches() || !bodyMatcher.matches()) return null
        fun capture(name: String): String? =
            groupOrNull(bodyMatcher, bodyGroups, name) ?: groupOrNull(titleMatcher, titleGroups, name)
        return RuleMatch(
            eta = capture("eta"),
            flight = capture("flight"),
            gate = capture("gate"),
            terminal = capture("terminal")
        )
    }

    private fun groupOrNull(matcher: Matcher, groups: Set<String>, name: String): String? =
        if (name in groups) matcher.group(name)?.trim()?.takeIf { it.isNotEmpty() } else null
}

/** Why a candidate template was refused (exposed for tests and diagnostics). */
enum class TemplateRejection {
    MALFORMED_PLACEHOLDER,
    CONSECUTIVE_WILDCARDS,
    WILDCARD_ONLY_BODY,
    TOO_FEW_LITERALS,
    LOW_LITERAL_RATIO,
    TOO_MANY_WILDCARDS,
    TOO_MANY_NUMBERS,
    NO_SELF_MATCH,
    EXTRACTION_MISMATCH
}

sealed interface TemplateValidation {
    data class Valid(val compiled: CompiledRuleTemplate) : TemplateValidation
    data class Rejected(val reason: TemplateRejection) : TemplateValidation
}

private class SpecificityLimits(
    val minBodyLetters: Int,
    val minLiteralRatio: Double,
    val maxTitleWildcards: Int,
    val maxBodyWildcards: Int,
    val maxTotalWildcards: Int,
    val maxNumberSlots: Int
)

private const val MIN_COMBINED_LETTERS = 8
private const val POSITIVE_MIN_BODY_LETTERS = 6
private const val POSITIVE_MIN_RATIO = 0.4
private const val POSITIVE_MAX_TITLE_WILDCARDS = 2
private const val POSITIVE_MAX_BODY_WILDCARDS = 3
private const val POSITIVE_MAX_TOTAL_WILDCARDS = 3
private const val NEGATIVE_MIN_BODY_LETTERS = 10
private const val NEGATIVE_MIN_RATIO = 0.6
private const val NEGATIVE_MAX_WILDCARDS = 1
private const val NEGATIVE_MAX_NUMBER_SLOTS = 3
private const val MAX_TEMPLATE_CHARS = 640
private const val MAX_FIELD_CHARS = 40
private const val ETA_MAX_MINUTES = 240

private val POSITIVE_LIMITS = SpecificityLimits(
    minBodyLetters = POSITIVE_MIN_BODY_LETTERS,
    minLiteralRatio = POSITIVE_MIN_RATIO,
    maxTitleWildcards = POSITIVE_MAX_TITLE_WILDCARDS,
    maxBodyWildcards = POSITIVE_MAX_BODY_WILDCARDS,
    maxTotalWildcards = POSITIVE_MAX_TOTAL_WILDCARDS,
    maxNumberSlots = Int.MAX_VALUE
)

private val NEGATIVE_LIMITS = SpecificityLimits(
    minBodyLetters = NEGATIVE_MIN_BODY_LETTERS,
    minLiteralRatio = NEGATIVE_MIN_RATIO,
    maxTitleWildcards = NEGATIVE_MAX_WILDCARDS,
    maxBodyWildcards = NEGATIVE_MAX_WILDCARDS,
    maxTotalWildcards = NEGATIVE_MAX_WILDCARDS,
    maxNumberSlots = NEGATIVE_MAX_NUMBER_SLOTS
)

/**
 * Pure Kotlin (JVM-testable) normalization, placeholder canonicalization, safe regex compilation
 * and strict validation for learned notification rule templates.
 */
object NotificationRuleTemplate {

    const val MAX_TITLE_CHARS = 160
    const val MAX_BODY_CHARS = 400

    private val FORMAT_CHARS = Regex("""[\p{Cf}\p{Co}]""")
    private val CONTROL_CHARS = Regex("""[\p{Cc}&&[^\n]]""")
    private val ARABIC_MARKS = Regex("""[ً-ٰٟـ]""")
    private val HORIZONTAL_SPACE = Regex("""\h+""")
    private val LINE_BREAKS = Regex(""" ?\n[\s]*""")
    // The closing brace must stay escaped: Android's ICU regex engine rejects a bare '}' (desktop JVM accepts it)
    private val PLACEHOLDER = Regex("""\{([^{}]{0,40})\}""")
    private val WHITESPACE = Regex("""\s+""")
    private val ALIAS_SEPARATORS = Regex("""[\s-]+""")

    private val ALIASES: Map<String, RulePlaceholder> = buildMap {
        listOf("eta", "minutes", "eta_minutes", "mins", "min", "eta_time", "arrival_time").forEach { put(it, RulePlaceholder.ETA) }
        listOf("flight", "flight_number", "flight_no", "flightnumber").forEach { put(it, RulePlaceholder.FLIGHT) }
        listOf("gate", "gate_number").forEach { put(it, RulePlaceholder.GATE) }
        listOf("terminal", "terminal_number").forEach { put(it, RulePlaceholder.TERMINAL) }
        listOf(
            "number", "num", "order_id", "order_number", "id", "amount", "price", "tracking_number", "count", "quantity", "code"
        ).forEach { put(it, RulePlaceholder.NUMBER) }
        listOf(
            "*", "restaurant", "merchant", "driver", "courier", "name", "store", "item", "items", "city", "text", "any"
        ).forEach { put(it, RulePlaceholder.WILDCARD) }
    }

    /**
     * Strips control/format chars, Arabic diacritics & tatweel, maps Arabic-Indic / Persian digits to ASCII,
     * collapses horizontal whitespace and caps the length so templates and incoming text compare identically.
     */
    fun normalizeText(raw: String, maxLen: Int): String {
        val digits = StringBuilder(raw.length)
        for (ch in raw) {
            digits.append(
                when (ch) {
                    in '٠'..'٩' -> '0' + (ch - '٠')
                    in '۰'..'۹' -> '0' + (ch - '۰')
                    else -> ch
                }
            )
        }
        return digits.toString()
            .replace(FORMAT_CHARS, "")
            .replace(CONTROL_CHARS, " ")
            .replace(ARABIC_MARKS, "")
            .replace(HORIZONTAL_SPACE, " ")
            .replace(LINE_BREAKS, "\n")
            .trim()
            .take(maxLen)
            .trim()
    }

    /** Parses a (possibly alias-laden) template into segments, or null for unknown / malformed / off-category tokens. */
    fun parse(template: String, category: String): List<TemplateSegment>? {
        val normalizedCategory = category.uppercase(Locale.ROOT)
        val source = normalizeText(template, MAX_TEMPLATE_CHARS)
        val segments = mutableListOf<TemplateSegment>()
        var cursor = 0
        var malformed = false
        for (match in PLACEHOLDER.findAll(source)) {
            if (match.range.first > cursor) segments += TemplateSegment.Literal(source.substring(cursor, match.range.first))
            val key = match.groupValues[1].trim().lowercase(Locale.ROOT).replace(ALIAS_SEPARATORS, "_")
            val placeholder = ALIASES[key]
            if (placeholder == null ||
                (placeholder.requiredCategory != null && placeholder.requiredCategory != normalizedCategory)
            ) {
                malformed = true
                break
            }
            segments += TemplateSegment.Slot(placeholder)
            cursor = match.range.last + 1
        }
        if (cursor < source.length) segments += TemplateSegment.Literal(source.substring(cursor))
        val strayBrace = segments.any { it is TemplateSegment.Literal && (it.text.contains('{') || it.text.contains('}')) }
        return if (malformed || strayBrace) null else segments
    }

    /** Canonical template string (aliases rewritten to `{eta}`, `{flight}`, `{gate}`, `{terminal}`, `{number}`, `{*}`). */
    fun canonicalize(template: String, category: String): String? = parse(template, category)?.let(::render)

    /** Compiles a `(title, body)` template pair; null when either side has an invalid placeholder. */
    fun compile(titleTemplate: String, bodyTemplate: String, category: String, appName: String = ""): CompiledRuleTemplate? {
        val titleSegments = parse(titleTemplate, category) ?: return null
        val bodySegments = parse(bodyTemplate, category) ?: return null
        val titleGroups = mutableSetOf<String>()
        val bodyGroups = mutableSetOf<String>()
        val titlePattern = toPattern(titleSegments, titleGroups)
        val bodyPattern = toPattern(bodySegments, bodyGroups)
        return CompiledRuleTemplate(
            titleTemplate = render(titleSegments),
            bodyTemplate = render(bodySegments),
            titlePattern = titlePattern,
            bodyPattern = bodyPattern,
            titleGroups = titleGroups,
            bodyGroups = bodyGroups,
            stats = statsOf(titleSegments, bodySegments, appName)
        )
    }

    /**
     * Full validation of a candidate template against the notification it was learned from:
     * placeholder canonicalization, specificity guards, self-match and extraction fidelity.
     */
    fun validateCandidate(
        titleTemplate: String,
        bodyTemplate: String,
        sample: RuleSample,
        verdict: LlmClassificationResult,
        nowMs: Long
    ): TemplateValidation {
        val compiled = compile(titleTemplate, bodyTemplate, sample.category, sample.appName)
            ?: return TemplateValidation.Rejected(TemplateRejection.MALFORMED_PLACEHOLDER)
        val rejection = specificityRejection(compiled.stats, sample, verdict.isLiveUpdate)
            ?: fidelityRejection(compiled, sample, verdict, nowMs)
        return if (rejection == null) TemplateValidation.Valid(compiled) else TemplateValidation.Rejected(rejection)
    }

    /** Resolves a captured `{eta}` value (integer minutes or a clock time) into minutes from [nowMs]. */
    fun resolveEtaMinutes(raw: String?, nowMs: Long): Int? {
        if (raw.isNullOrBlank()) return null
        val minutes = raw.trim().toIntOrNull()
        return if (minutes != null) {
            minutes.takeIf { it in 1..ETA_MAX_MINUTES }
        } else {
            OrderPackageParser.extractEtaMinutes(raw, nowMs)
        }
    }

    /** True when [value] occurs in [text] as a standalone token (not inside a longer word or number). */
    fun containsToken(text: String, value: String): Boolean =
        value.isNotBlank() && tokenRegex(value).containsMatchIn(text)

    internal fun tokenRegex(value: String): Regex =
        Regex("""(?<![\p{L}\p{N}])${Regex.escape(value)}(?![\p{L}\p{N}])""", RegexOption.IGNORE_CASE)

    private fun render(segments: List<TemplateSegment>): String = segments.joinToString("") { segment ->
        when (segment) {
            is TemplateSegment.Literal -> segment.text
            is TemplateSegment.Slot -> segment.placeholder.token
        }
    }.trim()

    private fun toPattern(segments: List<TemplateSegment>, groups: MutableSet<String>): Pattern {
        val regex = StringBuilder("\\A")
        segments.forEachIndexed { index, segment ->
            when (segment) {
                is TemplateSegment.Literal -> {
                    val text = when (index) {
                        0 -> segment.text.trimStart()
                        segments.lastIndex -> segment.text.trimEnd()
                        else -> segment.text
                    }
                    appendLiteral(regex, text)
                }
                is TemplateSegment.Slot -> {
                    val name = segment.placeholder.groupName
                    regex.append(segment.placeholder.regex(named = name != null && groups.add(name)))
                }
            }
        }
        regex.append("\\z")
        return Pattern.compile(regex.toString(), Pattern.CASE_INSENSITIVE or Pattern.UNICODE_CASE)
    }

    private fun appendLiteral(regex: StringBuilder, text: String) {
        var last = 0
        WHITESPACE.findAll(text).forEach { space ->
            if (space.range.first > last) regex.append(Pattern.quote(text.substring(last, space.range.first)))
            regex.append("\\s+")
            last = space.range.last + 1
        }
        if (last < text.length) regex.append(Pattern.quote(text.substring(last)))
    }

    private fun statsOf(title: List<TemplateSegment>, body: List<TemplateSegment>, appName: String): TemplateStats {
        val titleLiteral = title.filterIsInstance<TemplateSegment.Literal>().joinToString(" ") { it.text }
        val bodyLiteral = body.filterIsInstance<TemplateSegment.Literal>().joinToString(" ") { it.text }
        val app = normalizeText(appName, MAX_TITLE_CHARS)
        val titleWithoutApp = if (app.isBlank()) titleLiteral else titleLiteral.replace(app, " ", ignoreCase = true)
        return TemplateStats(
            titleLetters = countLetters(titleLiteral),
            titleLettersExcludingApp = countLetters(titleWithoutApp),
            bodyLetters = countLetters(bodyLiteral),
            bodyHasLiteralText = bodyLiteral.isNotBlank(),
            titleWildcards = title.count { it is TemplateSegment.Slot && it.placeholder == RulePlaceholder.WILDCARD },
            bodyWildcards = body.count { it is TemplateSegment.Slot && it.placeholder == RulePlaceholder.WILDCARD },
            numberSlots = (title + body).count { it is TemplateSegment.Slot && it.placeholder == RulePlaceholder.NUMBER },
            hasConsecutiveWildcards = hasConsecutiveWildcards(title) || hasConsecutiveWildcards(body)
        )
    }

    private fun hasConsecutiveWildcards(segments: List<TemplateSegment>): Boolean {
        var previousWasWildcard = false
        for (segment in segments) {
            val isWildcard = segment is TemplateSegment.Slot && segment.placeholder == RulePlaceholder.WILDCARD
            if (isWildcard && previousWasWildcard) return true
            val isBlankLiteral = segment is TemplateSegment.Literal && segment.text.isBlank()
            if (!isBlankLiteral) previousWasWildcard = isWildcard
        }
        return false
    }

    private fun countLetters(text: String): Int = text.count { it.isLetter() }

    private fun specificityRejection(stats: TemplateStats, sample: RuleSample, positive: Boolean): TemplateRejection? {
        val limits = if (positive) POSITIVE_LIMITS else NEGATIVE_LIMITS
        return literalRejection(stats, sample, limits) ?: slotRejection(stats, limits)
    }

    private fun literalRejection(stats: TemplateStats, sample: RuleSample, limits: SpecificityLimits): TemplateRejection? {
        val bodyPresent = sample.body.isNotBlank()
        val sampleLetters = countLetters(sample.title) + countLetters(sample.body)
        val ratio = if (sampleLetters == 0) 1.0 else stats.literalLetters.toDouble() / sampleLetters
        return when {
            stats.hasConsecutiveWildcards -> TemplateRejection.CONSECUTIVE_WILDCARDS
            bodyPresent && !stats.bodyHasLiteralText -> TemplateRejection.WILDCARD_ONLY_BODY
            bodyPresent && stats.bodyLetters < limits.minBodyLetters -> TemplateRejection.TOO_FEW_LITERALS
            stats.titleLettersExcludingApp + stats.bodyLetters < MIN_COMBINED_LETTERS -> TemplateRejection.TOO_FEW_LITERALS
            ratio < limits.minLiteralRatio -> TemplateRejection.LOW_LITERAL_RATIO
            else -> null
        }
    }

    private fun slotRejection(stats: TemplateStats, limits: SpecificityLimits): TemplateRejection? = when {
        stats.titleWildcards > limits.maxTitleWildcards ||
            stats.bodyWildcards > limits.maxBodyWildcards ||
            stats.totalWildcards > limits.maxTotalWildcards -> TemplateRejection.TOO_MANY_WILDCARDS
        stats.numberSlots > limits.maxNumberSlots -> TemplateRejection.TOO_MANY_NUMBERS
        else -> null
    }

    private fun fidelityRejection(
        compiled: CompiledRuleTemplate,
        sample: RuleSample,
        verdict: LlmClassificationResult,
        nowMs: Long
    ): TemplateRejection? {
        val match = compiled.match(sample.title, sample.body) ?: return TemplateRejection.NO_SELF_MATCH
        val faithful = !verdict.isLiveUpdate || when (sample.category.uppercase(Locale.ROOT)) {
            CATEGORY_FOOD -> etaRecovered(match, sample, verdict.etaMinutes, nowMs)
            CATEGORY_AIRLINE -> airlineFieldsRecovered(match, sample, verdict)
            else -> true
        }
        return if (faithful) null else TemplateRejection.EXTRACTION_MISMATCH
    }

    private fun etaRecovered(match: RuleMatch, sample: RuleSample, expected: Int?, nowMs: Long): Boolean {
        val raw = match.eta
        return when {
            expected == null -> true
            raw == null -> OrderPackageParser.extractEtaMinutes("${sample.title}\n${sample.body}", nowMs) == expected
            raw.contains(':') -> resolveEtaMinutes(raw, nowMs) != null
            else -> raw.toIntOrNull() == expected
        }
    }

    private fun airlineFieldsRecovered(match: RuleMatch, sample: RuleSample, verdict: LlmClassificationResult): Boolean {
        val text = "${sample.title}\n${sample.body}"
        fun recovered(expected: String?, captured: String?): Boolean {
            val value = expected?.let { normalizeText(it, MAX_FIELD_CHARS) }
            if (value.isNullOrBlank() || !containsToken(text, value)) return true
            return captured != null && squash(captured).equals(squash(value), ignoreCase = true)
        }
        return recovered(verdict.flightNumber, match.flight) &&
            recovered(verdict.gate, match.gate) &&
            recovered(verdict.terminal, match.terminal)
    }

    private fun squash(value: String): String = value.replace(WHITESPACE, "")
}

/**
 * Safety-net template synthesis used when the LLM omits templates or proposes one that fails validation:
 * replaces the exact extracted values and numeric/ID/price tokens with typed placeholders. The result is
 * run through the same [NotificationRuleTemplate.validateCandidate] checks before it may be cached.
 */
object DeterministicTemplateSynthesizer {

    private const val SENTINEL_ETA = ''
    private const val SENTINEL_FLIGHT = ''
    private const val SENTINEL_GATE = ''
    private const val SENTINEL_TERMINAL = ''
    private const val SENTINEL_NUMBER = ''

    private val MINUTE_TOKEN = Regex(
        """(?<![\d:.,])(\d{1,3})(?=\s*(?:minutes|minute|mins|min|m(?![\p{L}])|دقيقة|دقائق|د(?![\p{L}])))""",
        RegexOption.IGNORE_CASE
    )
    private val CLOCK_TOKEN = Regex("""(?<![\d:])\d{1,2}:\d{2}(?:\s*[ap]m)?(?![\p{L}\d])""", RegexOption.IGNORE_CASE)
    private val NUMBER_TOKEN = Regex("""#?\d[\d.,:/-]{0,19}%?""")

    /** Returns a deterministic `(titleTemplate, bodyTemplate)` pair for the normalized [sample]. */
    fun synthesize(sample: RuleSample, verdict: LlmClassificationResult, nowMs: Long): Pair<String, String> =
        templatize(sample.title, sample.category, verdict, nowMs) to templatize(sample.body, sample.category, verdict, nowMs)

    private fun templatize(text: String, category: String, verdict: LlmClassificationResult, nowMs: Long): String {
        var out = text
        if (verdict.isLiveUpdate) {
            when (category.uppercase(Locale.ROOT)) {
                "AIRLINE" -> {
                    out = replaceValue(out, verdict.flightNumber, SENTINEL_FLIGHT)
                    out = replaceValue(out, verdict.gate, SENTINEL_GATE)
                    out = replaceValue(out, verdict.terminal, SENTINEL_TERMINAL)
                }
                "FOOD" -> out = replaceEta(out, verdict.etaMinutes, nowMs)
            }
        }
        return NUMBER_TOKEN.replace(out, SENTINEL_NUMBER.toString())
            .replace(SENTINEL_ETA.toString(), RulePlaceholder.ETA.token)
            .replace(SENTINEL_FLIGHT.toString(), RulePlaceholder.FLIGHT.token)
            .replace(SENTINEL_GATE.toString(), RulePlaceholder.GATE.token)
            .replace(SENTINEL_TERMINAL.toString(), RulePlaceholder.TERMINAL.token)
            .replace(SENTINEL_NUMBER.toString(), RulePlaceholder.NUMBER.token)
    }

    private fun replaceValue(text: String, value: String?, sentinel: Char): String {
        val normalized = value?.let { NotificationRuleTemplate.normalizeText(it, NotificationRuleTemplate.MAX_TITLE_CHARS) }
        if (normalized.isNullOrBlank()) return text
        return NotificationRuleTemplate.tokenRegex(normalized).replace(text, sentinel.toString())
    }

    private fun replaceEta(text: String, etaMinutes: Int?, nowMs: Long): String {
        if (etaMinutes == null) return text
        val minuteHit = MINUTE_TOKEN.findAll(text).firstOrNull { it.groupValues[1].toIntOrNull() == etaMinutes }
        val clockHit = if (minuteHit == null) {
            CLOCK_TOKEN.findAll(text).firstOrNull { NotificationRuleTemplate.resolveEtaMinutes(it.value, nowMs) != null }
        } else {
            null
        }
        val range = minuteHit?.groups?.get(1)?.range ?: clockHit?.range ?: return text
        return text.replaceRange(range, SENTINEL_ETA.toString())
    }
}
