// SPDX-License-Identifier: EPL-2.0
package io.huly.android.performance

import androidx.benchmark.macro.CompilationMode
import androidx.benchmark.macro.MacrobenchmarkScope
import androidx.benchmark.macro.StartupMode
import androidx.benchmark.macro.StartupTimingMetric
import androidx.benchmark.macro.junit4.BaselineProfileRule
import androidx.benchmark.macro.junit4.MacrobenchmarkRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiObject2
import androidx.test.uiautomator.Until
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.util.regex.Pattern

private const val TARGET = "io.huly.android.benchmark"
private const val UI_TIMEOUT_MS = 10_000L
private const val COLD_LAUNCHES = 10

private fun MacrobenchmarkScope.control(
    english: String,
    arabic: String,
): UiObject2 {
    val labels = Pattern.compile("${Pattern.quote(english)}|${Pattern.quote(arabic)}")
    val selector = By.pkg(TARGET).text(labels)
    return checkNotNull(device.wait(Until.findObject(selector), UI_TIMEOUT_MS)) {
        "Expected the clean benchmark app to show $english"
    }
}

private fun MacrobenchmarkScope.launchServerEntry() {
    startActivityAndWait()
    control("Connect to your server", "الاتصال بالخادم")
}

@RunWith(AndroidJUnit4::class)
class LaunchProfiles {
    @get:Rule val profiles = BaselineProfileRule()

    @Test fun serverEntry() {
        profiles.collect(packageName = TARGET, includeInStartupProfile = true, strictStability = true) {
            pressHome()
            launchServerEntry()
        }
    }

    @Test fun serverSettings() {
        profiles.collect(packageName = TARGET, strictStability = true) {
            pressHome()
            launchServerEntry()
            control("Certificate and service settings", "إعدادات الشهادات والخدمات").click()
            control("Service overrides in JSON", "إعدادات الخدمات المخصصة بصيغة JSON")
        }
    }
}

@RunWith(AndroidJUnit4::class)
class LaunchTest {
    @get:Rule val benchmark = MacrobenchmarkRule()

    @Test fun coldServerEntry() {
        benchmark.measureRepeated(
            packageName = TARGET,
            metrics = listOf(StartupTimingMetric()),
            compilationMode = CompilationMode.Partial(),
            startupMode = StartupMode.COLD,
            iterations = COLD_LAUNCHES,
            setupBlock = { pressHome() },
        ) { launchServerEntry() }
    }
}
