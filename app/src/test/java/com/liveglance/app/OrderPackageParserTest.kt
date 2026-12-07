package com.liveglance.app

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
    fun parsesEnglishFoodOrderStagesAndEta() {
        val now = 1_700_000_000_000L
        val prep = OrderPackageParser.parseFoodOrder("Talabat", "Restaurant is preparing your order (20 mins)", now)
        assertNotNull(prep)
        assertEquals(FoodStage.PREPARING, prep!!.stage)
        assertEquals(20, prep.etaMinutes)
        assertEquals(now + 20 * 60_000L, prep.etaEpochMs)

        val onWay = OrderPackageParser.parseFoodOrder("Instashop", "Your courier is on the way, arriving in 8 min", now)
        assertNotNull(onWay)
        assertEquals(FoodStage.ARRIVING, onWay!!.stage) // "arriving" takes higher precedence
        assertEquals(8, onWay.etaMinutes)

        val delivered = OrderPackageParser.parseFoodOrder("Noon Food", "Order delivered! Enjoy your meal.", now)
        assertNotNull(delivered)
        assertEquals(FoodStage.DELIVERED, delivered!!.stage)
    }

    @Test
    fun parsesArabicFoodOrdersWithArabicIndicNumerals() {
        val now = 1_700_000_000_000L
        val onWay = OrderPackageParser.parseFoodOrder("طلبات", "المندوب في الطريق إليك خلال ١٥ دقيقة", now)
        assertNotNull(onWay)
        assertEquals(FoodStage.ON_THE_WAY, onWay!!.stage)
        assertEquals(15, onWay.etaMinutes)

        val done = OrderPackageParser.parseFoodOrder("إنستاشوب", "تم التسليم بنجاح", now)
        assertNotNull(done)
        assertEquals(FoodStage.DELIVERED, done!!.stage)
    }

    @Test
    fun rejectsUnrelatedPromotionalNotifications() {
        assertNull(OrderPackageParser.parseFoodOrder("Talabat", "Get 50% off burgers this weekend!"))
        assertNull(OrderPackageParser.parsePackageUpdate("Amazon", "Lightning deals starting now"))
    }

    @Test
    fun parsesPackageDeliveryEnglishAndArabic() {
        val out = OrderPackageParser.parsePackageUpdate("Amazon", "Your package is out for delivery today")
        assertEquals(PackageStage.OUT_FOR_DELIVERY, out?.stage)

        val arOut = OrderPackageParser.parsePackageUpdate("بوسطة", "شحنتك خارج للتوصيل مع المندوب")
        assertEquals(PackageStage.OUT_FOR_DELIVERY, arOut?.stage)

        val pickup = OrderPackageParser.parsePackageUpdate("DHL", "Your parcel is ready for pickup at locker")
        assertEquals(PackageStage.READY_FOR_PICKUP, pickup?.stage)

        val delivered = OrderPackageParser.parsePackageUpdate("Aramex", "Package delivered and handed to resident")
        assertEquals(PackageStage.DELIVERED, delivered?.stage)
    }

    @Test
    fun parsesAirlineGateAndStatus() {
        val alert = OrderPackageParser.parseAirlineAlert("EgyptAir MS 777", "Now boarding at Gate B12 Terminal 3")
        assertNotNull(alert)
        assertEquals("MS777", alert!!.flightNumber)
        assertEquals("B12", alert.gate)
        assertEquals("3", alert.terminal)
        assertEquals("Boarding", alert.status)

        assertNull(OrderPackageParser.parseAirlineAlert("EgyptAir", "Earn double miles this summer"))
    }

    @Test
    fun detectsClockBedtimeAndWeatherAlerts() {
        assertTrue(OrderPackageParser.isClockBedtimeNotification("com.google.android.deskclock", "Upcoming bedtime", "In 25 min"))
        assertFalse(OrderPackageParser.isClockBedtimeNotification("com.other.app", "Upcoming bedtime", "In 25 min"))

        assertTrue(OrderPackageParser.isPixelWeatherSevereAlert("com.google.android.apps.weather", "Heat Advisory", "Extreme heat today"))
        assertFalse(OrderPackageParser.isPixelWeatherSevereAlert("com.google.android.apps.weather", "Today's forecast", "Sunny 22°C"))
    }
}
