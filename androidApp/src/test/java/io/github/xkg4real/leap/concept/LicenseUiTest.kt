package io.github.xkg4real.leap.concept

import android.app.Application
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import io.github.xkg4real.leap.BuildConfig
import io.github.xkg4real.leap.MainActivity
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "ko-rKR-w390dp-h844dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class LicenseUiTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()

    private fun tap(text: String) {
        rule.waitUntil(6_000) { rule.onAllNodes(hasText(text) and hasClickAction()).fetchSemanticsNodes().isNotEmpty() }
        rule.onNode(hasText(text) and hasClickAction()).performScrollTo().performClick()
        rule.waitForIdle()
    }

    @Test fun theVersionAndEveryLicenseCanBeReadInTheApp() {
        rule.waitForIdle()
        rule.tapTab("내 정보")
        rule.onNodeWithText(BuildConfig.VERSION_NAME).performScrollTo().assertIsDisplayed()
        tap("오픈소스 라이선스")
        for ((_, name) in licenses) {
            tap(name)
            rule.onAllNodesWithText("license", substring = true, ignoreCase = true).onFirst().assertExists()
            rule.onNodeWithContentDescription("뒤로").performClick()
            rule.waitForIdle()
            rule.onNodeWithText(licenses.first().third).assertExists()
        }
    }
}
