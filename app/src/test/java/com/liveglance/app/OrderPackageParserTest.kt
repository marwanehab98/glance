package com.liveglance.app

import com.liveglance.app.engine.ai.LlmClassificationParser
import com.liveglance.app.engine.ai.NotificationClassificationInput
import com.liveglance.app.engine.listener.FoodStage
import com.liveglance.app.engine.listener.OrderPackageParser
import com.liveglance.app.engine.listener.PackageStage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OrderPackageParserTest {

    @Test
    fun buildsPromptWithChannelAndStructuralSignals() {
        val prompt = LlmClassificationParser.buildPrompt(
            NotificationClassificationInput(
                category = "FOOD",
                appName = "talabat",
                title = "talabat",
                body = "Get EGP 300 off when you pay with your Banque Misr credit card on talabat Mart, delivered to your door in just 15 minutes.",
                channelName = "Promotions & Offers",
                channelId = "braze_promo",
                hasBigPicture = true
            )
        )
        assertTrue(prompt.contains("category FOOD"))
        assertTrue(prompt.contains("channel_name=Promotions & Offers"))
        assertTrue(prompt.contains("has_banner_image=true"))
        assertTrue(prompt.contains("Banque Misr"))
    }

    @Test
    fun parsesStrictFoodOrderJsonResponseAndComputesEta() {
        val now = 1_700_000_000_000L
        val raw = """{"is_live_update": true, "stage": "ON_THE_WAY", "eta_minutes": 14, "flight_number": null, "gate": null, "terminal": null, "summary": "Courier is on the way", "reason": "Active food delivery update"}"""
        val res = LlmClassificationParser.parseJsonReply(raw, fallbackSummary = "Fallback", latencyMs = 310L, backendUsed = "GPU")
        assertNotNull(res)
        assertTrue(res!!.isLiveUpdate)
        assertEquals(310L, res.latencyMs)
        assertEquals("GPU", res.backendUsed)

        val food = LlmClassificationParser.toFoodOrder(res, now)
        assertNotNull(food)
        assertEquals(FoodStage.ON_THE_WAY, food!!.stage)
        assertEquals(14, food.etaMinutes)
        assertEquals(now + 14 * 60_000L, food.etaEpochMs)
    }

    @Test
    fun rejectsPromotionalJsonResponseEvenIfStageNonEmpty() {
        val promoJson = """
            ```json
            {"is_live_update": false, "stage": "DELIVERED", "eta_minutes": 15, "summary": "EGP 300 off promo", "reason": "Credit card marketing offer"}
            ```
        """.trimIndent()
        val res = LlmClassificationParser.parseJsonReply(promoJson, fallbackSummary = "Promo")
        assertNotNull(res)
        assertFalse(res!!.isLiveUpdate)
        assertEquals("NONE", res.stage)
        assertNull(LlmClassificationParser.toFoodOrder(res))
    }

    @Test
    fun parsesPackageAndAirlineJsonResponses() {
        val pkgRaw = """{"is_live_update": true, "stage": "OUT_FOR_DELIVERY", "eta_minutes": null, "summary": "Arriving today with courier", "reason": "Active shipment status"}"""
        val pkg = LlmClassificationParser.parseJsonReply(pkgRaw, "Fallback")?.let {
            LlmClassificationParser.toPackageUpdate(it)
        }
        assertNotNull(pkg)
        assertEquals(PackageStage.OUT_FOR_DELIVERY, pkg!!.stage)

        val airRaw = """{"is_live_update": true, "stage": "BOARDING", "eta_minutes": null, "flight_number": "MS777", "gate": "B12", "terminal": "3", "summary": "Now boarding at Gate B12", "reason": "Active flight boarding alert"}"""
        val air = LlmClassificationParser.parseJsonReply(airRaw, "Fallback")?.let {
            LlmClassificationParser.toAirlineAlert(it)
        }
        assertNotNull(air)
        assertEquals("MS777", air!!.flightNumber)
        assertEquals("B12", air.gate)
        assertEquals("3", air.terminal)
        assertEquals("Boarding", air.status)
    }

    @Test
    fun handlesMalformedOrNonJsonLlmOutputSafely() {
        assertNull(LlmClassificationParser.parseJsonReply("Sorry, I cannot classify this.", "Fallback"))
        assertNull(LlmClassificationParser.parseJsonReply("{broken json", "Fallback"))

        val clampedEta = LlmClassificationParser.parseJsonReply(
            """{"is_live_update": true, "stage": "DELIVERED", "eta_minutes": 9999, "summary": "Order delivered", "reason": "Completed"}""",
            "Fallback"
        )
        assertNotNull(clampedEta)
        assertNull(clampedEta!!.etaMinutes)
        val food = LlmClassificationParser.toFoodOrder(clampedEta)
        assertNotNull(food)
        assertEquals(FoodStage.DELIVERED, food!!.stage)
        assertNull(food.etaMinutes)
    }

    @Test
    fun detectsClockBedtimeAndWeatherMirrorNotifications() {
        assertTrue(OrderPackageParser.isClockBedtimeNotification("com.google.android.deskclock", "Upcoming bedtime", "In 25 min"))
        assertFalse(OrderPackageParser.isClockBedtimeNotification("com.other.app", "Upcoming bedtime", "In 25 min"))

        assertTrue(OrderPackageParser.isPixelWeatherSevereAlert("com.google.android.apps.weather", "Heat Advisory", "Extreme heat today"))
        assertFalse(OrderPackageParser.isPixelWeatherSevereAlert("com.google.android.apps.weather", "Today's forecast", "Sunny 22°C"))
    }
}
