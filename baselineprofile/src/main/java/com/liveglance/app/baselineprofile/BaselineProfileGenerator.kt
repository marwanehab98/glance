package com.liveglance.app.baselineprofile

import androidx.benchmark.macro.junit4.BaselineProfileRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.uiautomator.By
import androidx.test.uiautomator.Direction
import androidx.test.uiautomator.Until
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Records the cold-start → Home → Activity → Settings → Sports config → back critical user
 * journey into an ART baseline + startup profile for the release build.
 *
 * Run on a connected API 36/37 device or emulator:
 *   ./gradlew :app:generateReleaseBaselineProfile
 */
@RunWith(AndroidJUnit4::class)
class BaselineProfileGenerator {

    @get:Rule
    val rule = BaselineProfileRule()

    @Test
    fun generateStartupAndNavigationProfile() = rule.collect(
        packageName = TARGET_PACKAGE,
        includeInStartupProfile = true
    ) {
        pressHome()
        startActivityAndWait()

        device.wait(Until.hasObject(By.text("Activity")), UI_TIMEOUT_MS)
        device.findObject(By.text("Activity"))?.click()
        device.waitForIdle()

        device.findObject(By.text("Settings"))?.click()
        device.waitForIdle()

        device.findObject(By.text("Home"))?.click()
        device.wait(Until.hasObject(By.scrollable(true)), UI_TIMEOUT_MS)
        // On standard phone heights the Sports row sits below the fold: scroll the Home list to it
        val homeList = device.findObject(By.scrollable(true))
        var attempts = 0
        while (!device.hasObject(By.text("Sports")) && homeList != null && attempts < MAX_SCROLL_ATTEMPTS) {
            homeList.scroll(Direction.DOWN, SCROLL_PERCENT)
            device.waitForIdle()
            attempts++
        }
        device.findObject(By.text("Sports"))?.click()
        device.wait(Until.hasObject(By.text("Sports teams")), UI_TIMEOUT_MS)
        device.waitForIdle()

        device.pressBack()
        device.waitForIdle()
    }

    private companion object {
        const val TARGET_PACKAGE = "com.liveglance.app"
        const val UI_TIMEOUT_MS = 5_000L
        const val MAX_SCROLL_ATTEMPTS = 6
        const val SCROLL_PERCENT = 0.8f
    }
}
