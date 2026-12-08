package com.liveglance.app

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.liveglance.app.core.data.AppDatabase
import com.liveglance.app.core.data.NotificationRuleEntity
import com.liveglance.app.engine.ai.ClassificationSource
import com.liveglance.app.engine.ai.DeterministicTemplateSynthesizer
import com.liveglance.app.engine.ai.LlmClassificationResult
import com.liveglance.app.engine.ai.NotificationClassificationInput
import com.liveglance.app.engine.ai.NotificationRuleCache
import com.liveglance.app.engine.ai.NotificationRuleTemplate
import com.liveglance.app.engine.ai.RuleSample
import com.liveglance.app.engine.ai.TemplateRejection
import com.liveglance.app.engine.ai.TemplateValidation
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.ZonedDateTime

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37])
class NotificationRuleEngineTest {

    private val nowMs = 1_800_000_000_000L
    private lateinit var db: AppDatabase
    private lateinit var cache: NotificationRuleCache

    private val talabatPromoBody = "Get EGP 300 off on talabat Mart, delivered to your door in just 15 minutes."

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        cache = NotificationRuleCache(db.notificationRuleDao(), Clock.fixed(Instant.ofEpochMilli(nowMs), ZoneOffset.UTC))
    }

    @After
    fun tearDown() {
        db.close()
    }

    private fun verdict(
        live: Boolean,
        stage: String = if (live) "ON_THE_WAY" else "NONE",
        eta: Int? = null,
        flight: String? = null,
        gate: String? = null,
        terminal: String? = null,
        titleTemplate: String? = null,
        bodyTemplate: String? = null
    ) = LlmClassificationResult(
        isLiveUpdate = live,
        stage = stage,
        etaMinutes = eta,
        flightNumber = flight,
        gate = gate,
        terminal = terminal,
        summary = "summary",
        reason = "reason",
        titleTemplate = titleTemplate,
        bodyTemplate = bodyTemplate
    )

    private fun input(
        category: String,
        appName: String,
        title: String,
        body: String,
        packageName: String = "com.example.$appName",
        channelId: String? = null,
        hasBigPicture: Boolean = false
    ) = NotificationClassificationInput(
        category = category,
        appName = appName,
        title = title,
        body = body,
        channelId = channelId,
        hasBigPicture = hasBigPicture,
        packageName = packageName
    )

    private fun sample(category: String, appName: String, title: String, body: String) = RuleSample(
        category = category,
        appName = appName,
        title = NotificationRuleTemplate.normalizeText(title, NotificationRuleTemplate.MAX_TITLE_CHARS),
        body = NotificationRuleTemplate.normalizeText(body, NotificationRuleTemplate.MAX_BODY_CHARS)
    )

    private fun rejection(title: String, body: String, sample: RuleSample, verdict: LlmClassificationResult): TemplateRejection? =
        (NotificationRuleTemplate.validateCandidate(title, body, sample, verdict, nowMs) as? TemplateValidation.Rejected)?.reason

    private fun rule(
        body: String,
        live: Boolean,
        stage: String = if (live) "ON_THE_WAY" else "NONE",
        packageName: String = "com.talabat",
        title: String = "talabat",
        channelId: String = "",
        hasBigPicture: Int = -1,
        createdAtMs: Long = nowMs
    ) = NotificationRuleEntity(
        packageName = packageName,
        appName = "talabat",
        category = "FOOD",
        isLiveUpdate = live,
        stage = stage,
        titleTemplate = title,
        bodyTemplate = body,
        channelId = channelId,
        hasBigPicture = hasBigPicture,
        createdAtMs = createdAtMs
    )

    @Test
    fun canonicalizesSmallModelAliasesAndRejectsUnknownOrMalformedTokens() {
        assertEquals(
            "Your order from {*} arrives in {eta} min",
            NotificationRuleTemplate.canonicalize("Your order from {restaurant} arrives in {minutes} min", "FOOD")
        )
        assertEquals("{eta}", NotificationRuleTemplate.canonicalize("{ETA_MINUTES}", "food"))
        assertEquals("Flight {flight} at gate {gate}", NotificationRuleTemplate.canonicalize("Flight {flight_number} at gate {gate}", "AIRLINE"))
        assertEquals("Order {number} for {*}", NotificationRuleTemplate.canonicalize("Order {order_id} for {driver}", "PACKAGE"))

        assertNull(NotificationRuleTemplate.canonicalize("Your {mystery} is here", "FOOD"))
        assertNull(NotificationRuleTemplate.canonicalize("Arriving in {eta min", "FOOD"))
        assertNull(NotificationRuleTemplate.canonicalize("Arriving } soon", "FOOD"))
        // Typed extraction placeholders are restricted to their own category
        assertNull(NotificationRuleTemplate.canonicalize("Arriving in {eta} min", "PACKAGE"))
        assertNull(NotificationRuleTemplate.canonicalize("Go to gate {gate}", "FOOD"))
        assertNull(NotificationRuleTemplate.compile("talabat", "Your {mystery}", "FOOD"))
    }

    @Test
    fun normalizesArabicDigitsDiacriticsAndMatchesEnglishArabicAndFranco() {
        assertEquals(
            "المندوب في الطريق إليك خلال 15 دقيقة",
            NotificationRuleTemplate.normalizeText("المندوبُ  في الطريـق إليك‏ خلال ١٥ دقيقة", 400)
        )
        assertEquals("12", NotificationRuleTemplate.normalizeText("۱۲", 400))

        val arabic = NotificationRuleTemplate.compile("Instashop", "المندوب في الطريق إليك خلال {eta} دقيقة", "FOOD")!!
        val arabicHit = arabic.match("Instashop", NotificationRuleTemplate.normalizeText("المندوب في الطريق إليك خلال ٨ دقيقة", 400))
        assertEquals("8", arabicHit?.eta)

        val franco = NotificationRuleTemplate.compile("Breadfast", "El mandoob 3al tareek, hayewsal fe {eta} min", "FOOD")!!
        assertEquals("12", franco.match("breadfast", "el mandoob 3al tareek,   hayewsal fe 12 min")?.eta)
        assertNull(franco.match("Breadfast", "El mandoob 3al tareek, hayewsal fe soon min"))

        val english = NotificationRuleTemplate.compile("{*}", "Your order from {*} is on the way", "FOOD")!!
        assertNotNull(english.match("Order update", "Your order from Pizza Hut is on the way"))
        assertNull(english.match("Order update", "Your order from Pizza Hut is on the way. Rate us!"))
    }

    @Test
    fun rejectsOverbroadTemplatesAndEnforcesStricterNegativeBounds() {
        val positive = verdict(live = true)
        val orderSample = sample("FOOD", "talabat", "talabat", "Your order from Pizza Hut Maadi branch with extra cheese is on the way")
        assertEquals(TemplateRejection.WILDCARD_ONLY_BODY, rejection("talabat", "{*}", orderSample, positive))
        assertEquals(TemplateRejection.CONSECUTIVE_WILDCARDS, rejection("talabat", "Your order {*} {*} on the way", orderSample, positive))
        assertEquals(TemplateRejection.LOW_LITERAL_RATIO, rejection("talabat", "Your order {*}", orderSample, positive))
        assertEquals(
            TemplateRejection.TOO_MANY_WILDCARDS,
            rejection("{*}", "Your order from {*} Maadi branch with {*} is on the {*}", orderSample, positive)
        )

        // A template that is fine for a positive rule is too loose for a strict negative (ignore) rule
        val promoSample = sample("FOOD", "talabat", "talabat", "Get EGP 300 off on talabat Mart with code SAVE now")
        val looseNegative = "Get EGP {number} off on {*} with code {*} now"
        assertEquals(TemplateRejection.TOO_MANY_WILDCARDS, rejection("talabat", looseNegative, promoSample, verdict(live = false)))
        assertEquals(
            TemplateRejection.LOW_LITERAL_RATIO,
            rejection("talabat", "Get EGP {number} off on {*}", promoSample, verdict(live = false))
        )
        val numbers = sample("FOOD", "talabat", "talabat", "Save 10 20 30 40 percent on every talabat order")
        assertEquals(
            TemplateRejection.TOO_MANY_NUMBERS,
            rejection("talabat", "Save {number} {number} {number} {number} percent on every talabat order", numbers, verdict(live = false))
        )
        assertTrue(
            NotificationRuleTemplate.validateCandidate(
                "talabat", "Get EGP {number} off on talabat Mart with code {*} now", promoSample, verdict(live = false), nowMs
            ) is TemplateValidation.Valid
        )
    }

    @Test
    fun selfMatchAndExtractionFailuresFallBackToDeterministicTemplates() = runBlocking {
        val boarding = sample("AIRLINE", "EgyptAir", "EgyptAir MS777", "Now boarding at Gate B12 Terminal 3.")
        val airVerdict = verdict(live = true, stage = "BOARDING", flight = "MS777", gate = "B12", terminal = "3")
        assertEquals(
            TemplateRejection.NO_SELF_MATCH,
            rejection("EgyptAir {flight}", "Boarding now at Gate {gate} Terminal {terminal}.", boarding, airVerdict)
        )
        assertEquals(
            TemplateRejection.EXTRACTION_MISMATCH,
            rejection("EgyptAir {flight}", "Now boarding at Gate {*} Terminal {terminal}.", boarding, airVerdict)
        )
        assertEquals(
            "EgyptAir {flight}" to "Now boarding at Gate {gate} Terminal {terminal}.",
            DeterministicTemplateSynthesizer.synthesize(boarding, airVerdict, nowMs)
        )

        val learned = cache.learnRule(
            input("AIRLINE", "EgyptAir", "EgyptAir MS777", "Now boarding at Gate B12 Terminal 3."),
            airVerdict.copy(titleTemplate = "EgyptAir {flight}", bodyTemplate = "Now boarding at Gate {*} Terminal {terminal}."),
            modelId = "qwen3-0.6b"
        )
        assertTrue(learned.saved)
        assertEquals(NotificationRuleCache.SOURCE_DETERMINISTIC, learned.source)
        assertEquals("Now boarding at Gate {gate} Terminal {terminal}.", learned.bodyTemplate)

        val hit = cache.match(input("AIRLINE", "EgyptAir", "EgyptAir MS985", "Now boarding at Gate C4 Terminal 2."))
        assertNotNull(hit)
        assertEquals(ClassificationSource.RULE_CACHE, hit!!.source)
        assertEquals("BOARDING", hit.stage)
        assertEquals("MS985", hit.flightNumber)
        assertEquals("C4", hit.gate)
        assertEquals("2", hit.terminal)
        assertEquals(NotificationRuleCache.BACKEND_LABEL, hit.backendUsed)
        assertEquals(learned.ruleId, hit.matchedRuleId)
    }

    @Test
    fun learnsArabicFoodRuleFromLlmTemplateAndExtractsEtaOnCacheHit() = runBlocking {
        val first = input("FOOD", "Instashop", "Instashop", "المندوب في الطريق إليك خلال 15 دقيقة", channelId = "order_updates")
        val learned = cache.learnRule(
            first,
            verdict(live = true, eta = 15, titleTemplate = "Instashop", bodyTemplate = "المندوب في الطريق إليك خلال {minutes} دقيقة"),
            modelId = "gemma-4-e2b"
        )
        assertTrue(learned.saved)
        assertEquals(NotificationRuleCache.SOURCE_LLM_TEMPLATE, learned.source)
        assertEquals("المندوب في الطريق إليك خلال {eta} دقيقة", learned.bodyTemplate)

        val hit = cache.match(first.copy(body = "المندوبُ في الطريق إليك خلال ٨ دقيقة"))
        assertNotNull(hit)
        assertTrue(hit!!.isLiveUpdate)
        assertEquals("ON_THE_WAY", hit.stage)
        assertEquals(8, hit.etaMinutes)
        assertEquals("المندوبُ في الطريق إليك خلال ٨ دقيقة", hit.summary)

        // Pinned static channel guard: same text on a different channel misses
        assertNull(cache.match(first.copy(channelId = "marketing")))
        // Rules never leak across packages or categories
        assertNull(cache.match(first.copy(packageName = "com.other")))
        assertNull(cache.match(first.copy(category = "PACKAGE")))

        val stored = db.notificationRuleDao().getAllForApp(first.packageName, "FOOD").single()
        assertEquals(1L, stored.hitCount)
        assertEquals(nowMs, stored.lastMatchedAtMs)
        assertEquals("order_updates", stored.channelId)
        assertEquals(0, stored.hasBigPicture)
        assertEquals("gemma-4-e2b", stored.modelId)
    }

    @Test
    fun extractsClockTimeEtaAndPackageStagesFromCachedRules() = runBlocking {
        val zone = ZoneId.systemDefault()
        val eightPm = ZonedDateTime.of(LocalDate.of(2027, 3, 1), LocalTime.of(20, 0), zone).toInstant().toEpochMilli()
        val clockInput = input("FOOD", "Breadfast", "Breadfast", "Your order will arrive at 8:30 PM")
        val learned = cache.learnRule(clockInput, verdict(live = true, eta = 30), "qwen3-0.6b", nowMs = eightPm)
        assertTrue(learned.saved)
        assertEquals("Your order will arrive at {eta}", learned.bodyTemplate)
        val clockHit = cache.match(clockInput.copy(body = "Your order will arrive at 9:15 PM"), nowMs = eightPm)
        assertEquals(75, clockHit?.etaMinutes)

        val pkgInput = input("PACKAGE", "Aramex", "Shipment update", "Your shipment 4823991 is out for delivery today")
        val pkgLearned = cache.learnRule(pkgInput, verdict(live = true, stage = "OUT_FOR_DELIVERY"), "qwen3-0.6b")
        assertEquals("Your shipment {number} is out for delivery today", pkgLearned.bodyTemplate)
        val pkgHit = cache.match(pkgInput.copy(body = "Your shipment 99120 is out for delivery today"))
        assertEquals("OUT_FOR_DELIVERY", pkgHit?.stage)
        assertNull(pkgHit?.etaMinutes)
    }

    @Test
    fun crossValidationRejectsSloppyTemplateThatWouldMatchStoredPromo() = runBlocking {
        val promo = input("FOOD", "talabat", "talabat", talabatPromoBody, packageName = "com.talabat")
        val promoRule = cache.learnRule(promo, verdict(live = false), "gemma-4-e2b")
        assertTrue(promoRule.saved)
        assertEquals("Get EGP {number} off on talabat Mart, delivered to your door in just {number} minutes.", promoRule.bodyTemplate)

        val order = input("FOOD", "talabat", "talabat", "Your order will be delivered to your door in just 15 minutes.", packageName = "com.talabat")
        val sloppy = verdict(live = true, eta = 15, titleTemplate = "talabat", bodyTemplate = "{*} delivered to your door in just {eta} minutes.")
        // The sloppy template is valid on its own...
        assertTrue(
            NotificationRuleTemplate.validateCandidate(
                "talabat", sloppy.bodyTemplate!!, sample("FOOD", "talabat", "talabat", order.body), sloppy, nowMs
            ) is TemplateValidation.Valid
        )
        // ...but it would swallow the stored promo, so the deterministic template is saved instead
        val learned = cache.learnRule(order, sloppy, "gemma-4-e2b")
        assertTrue(learned.saved)
        assertEquals(NotificationRuleCache.SOURCE_DETERMINISTIC, learned.source)
        assertEquals("Your order will be delivered to your door in just {eta} minutes.", learned.bodyTemplate)

        val promoHit = cache.match(promo.copy(body = talabatPromoBody.replace("300", "150")))
        assertFalse(promoHit!!.isLiveUpdate)
        assertEquals("NONE", promoHit.stage)
        assertEquals(9, cache.match(order.copy(body = "Your order will be delivered to your door in just 9 minutes."))?.etaMinutes)
    }

    @Test
    fun conflictingRulesFallBackToLlmUntilDisagreementIsResolved() = runBlocking {
        val dao = db.notificationRuleDao()
        val positiveId = dao.upsert(rule(body = "Your order {*} on the way", live = true))
        val negativeId = dao.upsert(rule(body = "Your {*} is on the way", live = false))
        val update = input("FOOD", "talabat", "talabat", "Your order is on the way", packageName = "com.talabat")

        assertNull(cache.match(update))

        cache.setEnabled(negativeId, false)
        assertEquals(positiveId, cache.match(update)?.matchedRuleId)

        // Two positive rules with different stages also conflict
        dao.upsert(rule(body = "Your order is {*} way", live = true, stage = "ARRIVING"))
        cache.deleteRule(negativeId)
        assertNull(cache.match(update))

        cache.clearAll()
        assertNull(cache.match(update))
        assertTrue(dao.getAllForApp("com.talabat", "FOOD").isEmpty())
    }

    @Test
    fun agreeingRulesPickTheMostSpecificAndInvalidateOnWrites() = runBlocking {
        val dao = db.notificationRuleDao()
        dao.upsert(rule(body = "Your order {*} on the way", live = true))
        val specificId = dao.upsert(rule(body = "Your order is on the way", live = true))
        val update = input("FOOD", "talabat", "talabat", "Your order is on the way", packageName = "com.talabat")
        assertEquals(specificId, cache.match(update)?.matchedRuleId)

        // Cached compiled list must be invalidated by deletes
        cache.deleteRule(specificId)
        assertTrue(cache.match(update)?.matchedRuleId != specificId)
        cache.deleteForApp("com.talabat", "food")
        assertNull(cache.match(update))
    }

    @Test
    fun structuralGuardsSeparatePromosFromOrderUpdates() = runBlocking {
        assertTrue(NotificationRuleCache.isStaticChannelId("order_updates"))
        assertFalse(NotificationRuleCache.isStaticChannelId(""))
        assertFalse(NotificationRuleCache.isStaticChannelId(null))
        assertFalse(NotificationRuleCache.isStaticChannelId("order_1234567"))
        assertFalse(NotificationRuleCache.isStaticChannelId("push_8c1f2a3b-1234-4abc-9def-0123456789ab"))
        assertFalse(NotificationRuleCache.isStaticChannelId("x".repeat(81)))

        val dao = db.notificationRuleDao()
        dao.upsert(rule(body = "Your order is on the way", live = true, channelId = "orders", hasBigPicture = 0))
        val plain = input("FOOD", "talabat", "talabat", "Your order is on the way", packageName = "com.talabat", channelId = "orders")
        assertNotNull(cache.match(plain))
        assertNull(cache.match(plain.copy(hasBigPicture = true)))
        assertNull(cache.match(plain.copy(channelId = "promotions")))
        assertNull(cache.match(plain.copy(channelId = null)))

        // Dynamic channel IDs are never pinned
        val learned = cache.learnRule(
            input("FOOD", "talabat", "talabat", "Your food is being prepared now", "com.talabat", channelId = "order_99887766"),
            verdict(live = true, stage = "PREPARING"),
            "gemma-4-e2b"
        )
        assertTrue(learned.saved)
        assertEquals("", dao.getAllForApp("com.talabat", "FOOD").first { it.id == learned.ruleId }.channelId)
    }

    @Test
    fun recordsHitsAndPrunesLeastRecentlyUsedRulesPerAppAndGlobally() = runBlocking {
        val dao = db.notificationRuleDao()
        repeat(35) { i ->
            dao.upsert(rule(body = "Order update number $i is here", live = true, createdAtMs = 1_000L + i))
        }
        // The oldest rule is matched recently, so LRU keeps it
        val oldest = dao.getAllForApp("com.talabat", "FOOD").minBy { it.createdAtMs }
        dao.recordHit(oldest.id, nowMs)
        dao.recordHit(oldest.id, nowMs)
        assertEquals(2L, dao.getAllForApp("com.talabat", "FOOD").first { it.id == oldest.id }.hitCount)

        dao.pruneForApp("com.talabat", "FOOD", NotificationRuleCache.MAX_RULES_PER_APP)
        val remaining = dao.getAllForApp("com.talabat", "FOOD")
        assertEquals(30, remaining.size)
        assertTrue(remaining.any { it.id == oldest.id })
        assertFalse(remaining.any { it.createdAtMs == 1_001L })

        dao.upsert(rule(body = "Other app rule body text", live = false, packageName = "com.other", createdAtMs = 5_000L))
        dao.pruneGlobal(10)
        val all = dao.getAllForApp("com.talabat", "FOOD") + dao.getAllForApp("com.other", "FOOD")
        assertEquals(10, all.size)
        assertTrue(all.any { it.packageName == "com.other" })
        assertTrue(all.any { it.id == oldest.id })
    }

    @Test
    fun sandboxNamespaceAndBlankPackagesNeverTouchRealRules() = runBlocking {
        assertEquals("sandbox:instashop", NotificationRuleCache.sandboxPackageName(" Instashop "))
        assertTrue(NotificationRuleCache.isSandboxPackage("sandbox:instashop"))
        assertFalse(NotificationRuleCache.isSandboxPackage("com.instashop"))

        val blank = input("FOOD", "Instashop", "Instashop", "Your order is on the way now", packageName = "")
        assertFalse(cache.learnRule(blank, verdict(live = true), "gemma-4-e2b").saved)
        assertNull(cache.match(blank))
    }
}
