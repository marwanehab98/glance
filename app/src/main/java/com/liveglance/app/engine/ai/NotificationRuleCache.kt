package com.liveglance.app.engine.ai

import com.liveglance.app.core.data.NotificationRuleDao
import com.liveglance.app.core.data.NotificationRuleEntity
import com.liveglance.app.engine.listener.OrderPackageParser
import kotlinx.coroutines.flow.Flow
import java.time.Clock
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

/** Result of trying to learn a reusable rule from an LLM verdict. */
data class LearnedRuleOutcome(
    val saved: Boolean,
    val ruleId: Long? = null,
    val source: String? = null,
    val titleTemplate: String? = null,
    val bodyTemplate: String? = null
)

private class CompiledStoredRule(val entity: NotificationRuleEntity, val compiled: CompiledRuleTemplate) {
    fun guardsAccept(channelId: String?, hasBigPicture: Boolean): Boolean {
        val channelOk = entity.channelId.isEmpty() || entity.channelId == channelId?.trim()
        val pictureOk = entity.hasBigPicture == ANY_PICTURE || entity.hasBigPicture == pictureFlag(hasBigPicture)
        return channelOk && pictureOk
    }
}

private data class RuleCandidate(val source: String, val titleTemplate: String, val bodyTemplate: String)

private const val ANY_PICTURE = -1
private fun pictureFlag(hasBigPicture: Boolean): Int = if (hasBigPicture) 1 else 0

/**
 * Learned placeholder-template cache that sits in front of the on-device LLM. Rules are scoped to
 * `(packageName, category)`, matched with pre-compiled linear-time patterns held in memory, and only
 * answer when every matching rule agrees; any disagreement falls back to the LLM.
 */
class NotificationRuleCache(
    private val dao: NotificationRuleDao,
    private val clock: Clock
) {
    private val compiledByApp = ConcurrentHashMap<String, List<CompiledStoredRule>>()
    private val generation = AtomicLong(0)

    fun observeRules(): Flow<List<NotificationRuleEntity>> = dao.observeAll()

    /**
     * Returns a [ClassificationSource.RULE_CACHE] verdict when enabled rules for the input's app match
     * unambiguously; null on a miss or when matching rules disagree on `(isLiveUpdate, stage)`.
     */
    suspend fun match(input: NotificationClassificationInput, nowMs: Long = clock.millis()): LlmClassificationResult? {
        if (input.packageName.isBlank()) return null
        val startNs = System.nanoTime()
        val category = input.category.uppercase(Locale.ROOT)
        val title = NotificationRuleTemplate.normalizeText(input.title, NotificationRuleTemplate.MAX_TITLE_CHARS)
        val body = NotificationRuleTemplate.normalizeText(input.body, NotificationRuleTemplate.MAX_BODY_CHARS)
        val hits = rulesFor(input.packageName, category).mapNotNull { rule ->
            if (!rule.guardsAccept(input.channelId, input.hasBigPicture)) return@mapNotNull null
            rule.compiled.match(title, body)?.let { rule to it }
        }
        val verdicts = hits.map { (rule, _) -> rule.entity.isLiveUpdate to rule.entity.stage }.toSet()
        if (verdicts.size != 1) return null

        val (best, captured) = hits.maxWith(
            compareBy<Pair<CompiledStoredRule, RuleMatch>>(
                { it.first.compiled.stats.literalLetters },
                { -it.first.compiled.stats.totalWildcards },
                { it.first.entity.hitCount }
            )
        )
        dao.recordHit(best.entity.id, nowMs)
        return buildResult(best, captured, input, title to body, nowMs, startNs)
    }

    /**
     * Learns a rule from a valid LLM verdict: tries the LLM-proposed templates first, then the deterministic
     * synthesizer, and saves the first candidate that validates and does not match any stored sample with an
     * opposing verdict.
     */
    suspend fun learnRule(
        input: NotificationClassificationInput,
        llmResult: LlmClassificationResult,
        modelId: String,
        nowMs: Long = clock.millis()
    ): LearnedRuleOutcome {
        val notSaved = LearnedRuleOutcome(saved = false, titleTemplate = llmResult.titleTemplate, bodyTemplate = llmResult.bodyTemplate)
        if (input.packageName.isBlank()) return notSaved
        val category = input.category.uppercase(Locale.ROOT)
        val sample = RuleSample(
            category = category,
            appName = input.appName,
            title = NotificationRuleTemplate.normalizeText(input.title, NotificationRuleTemplate.MAX_TITLE_CHARS),
            body = NotificationRuleTemplate.normalizeText(input.body, NotificationRuleTemplate.MAX_BODY_CHARS)
        )
        val channelGuard = input.channelId?.trim()?.takeIf(::isStaticChannelId).orEmpty()
        val pictureGuard = pictureFlag(input.hasBigPicture)
        val storedForApp = dao.getAllForApp(input.packageName, category)
        val opposing = storedForApp.filter { it.isLiveUpdate != llmResult.isLiveUpdate || it.stage != llmResult.stage }

        val accepted = candidatesFor(sample, llmResult, nowMs).firstNotNullOfOrNull { candidate ->
            val validation = NotificationRuleTemplate.validateCandidate(
                candidate.titleTemplate, candidate.bodyTemplate, sample, llmResult, nowMs
            )
            (validation as? TemplateValidation.Valid)?.compiled
                ?.takeIf { compiled -> opposing.none { conflicts(compiled, channelGuard, pictureGuard, it) } }
                ?.let { candidate.source to it }
        } ?: return notSaved

        val (source, compiled) = accepted
        // Re-learning an identical template keeps its id, hit count, age and the user's enabled choice
        val existing = storedForApp.firstOrNull {
            it.titleTemplate == compiled.titleTemplate && it.bodyTemplate == compiled.bodyTemplate &&
                it.channelId == channelGuard && it.hasBigPicture == pictureGuard
        }
        val ruleId = dao.upsert(
            NotificationRuleEntity(
                id = existing?.id ?: 0,
                packageName = input.packageName,
                appName = input.appName,
                category = category,
                isLiveUpdate = llmResult.isLiveUpdate,
                stage = llmResult.stage,
                titleTemplate = compiled.titleTemplate,
                bodyTemplate = compiled.bodyTemplate,
                channelId = channelGuard,
                hasBigPicture = pictureGuard,
                source = source,
                modelId = modelId,
                sampleTitle = sample.title,
                sampleBody = sample.body,
                enabled = existing?.enabled ?: true,
                hitCount = existing?.hitCount ?: 0,
                createdAtMs = existing?.createdAtMs ?: nowMs,
                lastMatchedAtMs = existing?.lastMatchedAtMs ?: 0
            )
        )
        dao.pruneForApp(input.packageName, category, MAX_RULES_PER_APP)
        dao.pruneGlobal(MAX_RULES_TOTAL)
        invalidateAll()
        return LearnedRuleOutcome(
            saved = true,
            ruleId = ruleId,
            source = source,
            titleTemplate = compiled.titleTemplate,
            bodyTemplate = compiled.bodyTemplate
        )
    }

    suspend fun setEnabled(id: Long, enabled: Boolean) {
        dao.setEnabled(id, enabled)
        invalidateAll()
    }

    suspend fun deleteRule(id: Long) {
        dao.deleteById(id)
        invalidateAll()
    }

    suspend fun deleteForApp(packageName: String, category: String) {
        dao.deleteForApp(packageName, category.uppercase(Locale.ROOT))
        invalidateAll()
    }

    suspend fun clearAll() {
        dao.clearAll()
        invalidateAll()
    }

    private fun invalidateAll() {
        generation.incrementAndGet()
        compiledByApp.clear()
    }

    private suspend fun rulesFor(packageName: String, category: String): List<CompiledStoredRule> {
        val key = "$packageName|$category"
        compiledByApp[key]?.let { return it }
        val generationAtLoad = generation.get()
        val loaded = dao.getEnabledForApp(packageName, category).mapNotNull { entity ->
            NotificationRuleTemplate.compile(entity.titleTemplate, entity.bodyTemplate, entity.category, entity.appName)
                ?.let { CompiledStoredRule(entity, it) }
        }
        // Never publish a list loaded before a concurrent write/toggle/delete invalidated the cache
        if (generation.get() == generationAtLoad) compiledByApp[key] = loaded
        return loaded
    }

    private fun candidatesFor(sample: RuleSample, llmResult: LlmClassificationResult, nowMs: Long): List<RuleCandidate> =
        buildList {
            if (llmResult.titleTemplate != null || llmResult.bodyTemplate != null) {
                add(
                    RuleCandidate(
                        source = SOURCE_LLM_TEMPLATE,
                        titleTemplate = llmResult.titleTemplate ?: sample.title,
                        bodyTemplate = llmResult.bodyTemplate ?: sample.body
                    )
                )
            }
            val (title, body) = DeterministicTemplateSynthesizer.synthesize(sample, llmResult, nowMs)
            add(RuleCandidate(SOURCE_DETERMINISTIC, title, body))
        }

    private fun conflicts(
        compiled: CompiledRuleTemplate,
        channelGuard: String,
        pictureGuard: Int,
        opposing: NotificationRuleEntity
    ): Boolean {
        val channelsOverlap = channelGuard.isEmpty() || opposing.channelId.isEmpty() || channelGuard == opposing.channelId
        val picturesOverlap = opposing.hasBigPicture == ANY_PICTURE || opposing.hasBigPicture == pictureGuard
        return channelsOverlap && picturesOverlap && compiled.match(opposing.sampleTitle, opposing.sampleBody) != null
    }

    private fun buildResult(
        rule: CompiledStoredRule,
        captured: RuleMatch,
        input: NotificationClassificationInput,
        normalizedText: Pair<String, String>,
        nowMs: Long,
        startNs: Long
    ): LlmClassificationResult {
        val (title, body) = normalizedText
        val category = input.category.uppercase(Locale.ROOT)
        val entity = rule.entity
        val positive = entity.isLiveUpdate
        val eta = if (positive && category == "FOOD") {
            NotificationRuleTemplate.resolveEtaMinutes(captured.eta, nowMs)
                ?: OrderPackageParser.extractEtaMinutes("$title\n$body", nowMs)
        } else {
            null
        }
        val airline = positive && category == "AIRLINE"
        val elapsedMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startNs)
        return LlmClassificationResult(
            isLiveUpdate = positive,
            stage = entity.stage,
            etaMinutes = eta,
            flightNumber = captured.flight.takeIf { airline },
            gate = captured.gate.takeIf { airline },
            terminal = captured.terminal.takeIf { airline },
            summary = input.body.ifBlank { input.title }.trim().take(SUMMARY_MAX_CHARS),
            reason = "Matched learned rule #${entity.id}",
            latencyMs = elapsedMs,
            backendUsed = BACKEND_LABEL,
            source = ClassificationSource.RULE_CACHE,
            titleTemplate = entity.titleTemplate,
            bodyTemplate = entity.bodyTemplate,
            matchedRuleId = entity.id
        )
    }

    companion object {
        const val MAX_RULES_PER_APP = 30
        const val MAX_RULES_TOTAL = 200
        const val SOURCE_LLM_TEMPLATE = "LLM_TEMPLATE"
        const val SOURCE_DETERMINISTIC = "DETERMINISTIC"
        const val SANDBOX_PREFIX = "sandbox:"
        const val BACKEND_LABEL = "Rule cache"
        private const val SUMMARY_MAX_CHARS = 140
        private const val MAX_CHANNEL_ID_CHARS = 80
        private val UUID_LIKE = Regex("""[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}""", RegexOption.IGNORE_CASE)
        private val LONG_DIGIT_RUN = Regex("""\d{5,}""")

        /** Virtual package namespace for rules learned inside the On-device AI sandbox. */
        fun sandboxPackageName(appName: String): String =
            SANDBOX_PREFIX + appName.trim().lowercase(Locale.ROOT).ifBlank { "testapp" }

        fun isSandboxPackage(packageName: String): Boolean = packageName.startsWith(SANDBOX_PREFIX)

        /** True for channel IDs stable enough to pin a rule to (no UUIDs or long per-order digit runs). */
        fun isStaticChannelId(channelId: String?): Boolean =
            !channelId.isNullOrBlank() &&
                channelId.length <= MAX_CHANNEL_ID_CHARS &&
                !UUID_LIKE.containsMatchIn(channelId) &&
                !LONG_DIGIT_RUN.containsMatchIn(channelId)
    }
}
