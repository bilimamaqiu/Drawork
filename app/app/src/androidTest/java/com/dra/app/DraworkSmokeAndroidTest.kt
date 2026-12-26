package com.dra.app

import android.os.ParcelFileDescriptor
import android.content.Context
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.dra.app.harness.AccessTier
import com.dra.app.harness.ByokProvider
import com.dra.app.harness.ByokStore
import com.dra.app.ui.S
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * On-device instrumentation & Compose UI smoke suite.
 * Uses UiAutomation shell launch + createEmptyComposeRule so UI launch works on
 * both AOSP emulators and OEM ROMs (MIUI/HyperOS/ColorOS) that restrict self-BAL.
 */
@RunWith(AndroidJUnit4::class)
class DraworkSmokeAndroidTest {

    @get:Rule
    val composeRule = createEmptyComposeRule()

    private fun launchMainActivityForeground(ctx: Context) {
        val inst = InstrumentationRegistry.getInstrumentation()
        inst.uiAutomation.executeShellCommand(
            "am start -W -n ${ctx.packageName}/com.dra.app.MainActivity"
        ).use { pfd ->
            ParcelFileDescriptor.AutoCloseInputStream(pfd).bufferedReader().use { it.readText() }
        }
    }

    private fun waitForTextAny(vararg candidates: String, timeoutMs: Long = 12_000L): String {
        var matched: String? = null
        composeRule.waitUntil(timeoutMillis = timeoutMs) {
            matched = candidates.firstOrNull { text ->
                runCatching {
                    composeRule.onAllNodesWithText(text, substring = false).fetchSemanticsNodes().isNotEmpty()
                }.getOrDefault(false)
            }
            matched != null
        }
        return matched!!
    }

    private fun scrollAndWaitForText(vararg candidates: String, maxSwipes: Int = 10): String {
        val dm = ApplicationProvider.getApplicationContext<Context>().resources.displayMetrics
        val minY = dm.heightPixels * 0.10f
        val maxY = dm.heightPixels * 0.88f
        val swipeDelta = (dm.heightPixels * 0.14f).coerceIn(120f, 320f)
        repeat(maxSwipes) {
            val hit = candidates.firstOrNull { text ->
                runCatching {
                    val nodes = composeRule.onAllNodesWithText(text, substring = false).fetchSemanticsNodes()
                    if (nodes.isEmpty()) false
                    else {
                        val b = nodes.first().boundsInRoot
                        b.top >= minY && b.bottom <= maxY
                    }
                }.getOrDefault(false)
            }
            if (hit != null) return hit
            runCatching {
                composeRule.onAllNodes(hasScrollAction()).onFirst().performTouchInput {
                    swipeUp(startY = centerY + swipeDelta, endY = centerY - swipeDelta, durationMillis = 300L)
                }
            }
            composeRule.waitForIdle()
        }
        return waitForTextAny(*candidates)
    }

    @Test
    fun home_rendersWithoutBlockingSensitivePrompts_andSwitchesBilingualSettings() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val originalMode = S.langMode(ctx)
        try {
            launchMainActivityForeground(ctx)

            // Wait for splash overlay to dismiss cleanly and bottom navigation bar to render
            val meTabLabel = waitForTextAny("个人", "Me", timeoutMs = 15_000L)
            composeRule.onNodeWithText(meTabLabel).assertIsDisplayed()

            // Navigate to Me / 个人 tab
            composeRule.onNodeWithText(meTabLabel).performClick()
            composeRule.waitForIdle()

            // Navigate to Settings / 设置 screen (scroll if needed on smaller screens)
            val settingsLabel = scrollAndWaitForText("设置", "Settings")
            composeRule.onAllNodesWithText(settingsLabel).onLast().performClick()
            composeRule.waitForIdle()

            // Scroll down inside Settings LazyColumn to Appearance & Language section
            val engPill = scrollAndWaitForText("English")
            composeRule.onAllNodes(hasText(engPill) and hasClickAction()).onFirst()
                .performSemanticsAction(SemanticsActions.OnClick)
            composeRule.waitForIdle()
            waitForTextAny("Settings", timeoutMs = 6_000L)
            composeRule.onAllNodesWithText("Auto").onFirst().assertIsDisplayed()

            // Switch explicitly to Chinese mode and verify Chinese strings take effect live
            composeRule.onAllNodes(hasText("中文") and hasClickAction()).onFirst()
                .performSemanticsAction(SemanticsActions.OnClick)
            composeRule.waitForIdle()
            waitForTextAny("跟随系统", timeoutMs = 6_000L)
            composeRule.onAllNodesWithText("设置").onFirst().assertIsDisplayed()
        } finally {
            S.setLangMode(ctx, originalMode)
        }
    }

    @Test
    fun byokStore_usesRealAndroidKeyStore_roundtripAndCleanup() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val store = ByokStore(ctx)
        val testId = "smoke_test_provider"
        val secret = "sk-smoke-roundtrip-check-0001"
        try {
            assertTrue("Expected AndroidKeyStore AES key on Android 8+", store.usingHardwareKeystore)
            store.upsertProvider(
                ByokProvider(
                    id = testId,
                    displayName = "Smoke Test",
                    baseUrl = "https://example.invalid/v1",
                    apiProtocol = "openai-completions",
                    apiKey = secret,
                    models = listOf("smoke-model")
                ),
                keepExistingKeyIfBlank = false
            )
            val saved = store.listProviders().firstOrNull { it.id == testId }
            assertNotNull(saved)
            assertEquals(secret, saved?.apiKey)
        } finally {
            store.deleteProvider(testId)
            assertFalse(store.listProviders().any { it.id == testId })
        }
    }

    @Test
    fun accessTier_enforcesIrreversibleAndTaintGatesOnAndroid() {
        val taint = AccessTier.untrustedSourceTag("web_fetch", mapOf("url" to "https://example.com"))
        assertNotNull("web_fetch should mark untrusted content source", taint)
        assertTrue(
            "Irreversible delete_file must require user confirmation in GUARDED tier",
            AccessTier.mustAsk(
                toolName = "delete_file",
                act = AccessTier.ACT_FS_WRITE,
                tier = AccessTier.GUARDED,
                toolKnown = true,
                args = mapOf("path" to "report.xlsx")
            )
        )
    }
}
