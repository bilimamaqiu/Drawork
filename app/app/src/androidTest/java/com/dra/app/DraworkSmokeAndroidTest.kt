package com.dra.app

import android.os.ParcelFileDescriptor
import android.content.Context
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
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

            // Instant cold start: dismiss the Connect AI wizard if shown on a fresh install.
            val firstTarget = waitForTextAny(
                "稍后再说", "Later",
                "新会话", "New Session",
                "工作区内可修改", "Workspace Edit",
                "完全访问", "Full Access",
                "只读", "Read-only",
                timeoutMs = 15_000L
            )
            if (firstTarget == "稍后再说" || firstTarget == "Later") {
                composeRule.onAllNodesWithText(firstTarget, substring = false).onFirst().performClick()
                composeRule.waitForIdle()
            }

            // Open Settings via the TopBar Settings icon (no bottom navigation bar).
            composeRule.waitUntil(timeoutMillis = 10_000L) {
                runCatching {
                    composeRule.onAllNodesWithContentDescription("设置").fetchSemanticsNodes().isNotEmpty() ||
                        composeRule.onAllNodesWithContentDescription("Settings").fetchSemanticsNodes().isNotEmpty()
                }.getOrDefault(false)
            }
            val descNode = if (runCatching { composeRule.onAllNodesWithContentDescription("设置").fetchSemanticsNodes().isNotEmpty() }.getOrDefault(false)) {
                composeRule.onAllNodesWithContentDescription("设置").onFirst()
            } else {
                composeRule.onAllNodesWithContentDescription("Settings").onFirst()
            }
            descNode.performClick()
            composeRule.waitForIdle()
            waitForTextAny("AI 与模型", "AI & Models", timeoutMs = 8_000L)

            // Switch live to English and verify immediately (verify visible section text after scroll)
            val enBtn = scrollAndWaitForText("EN")
            composeRule.onAllNodes(hasText(enBtn) and hasClickAction()).onFirst()
                .performSemanticsAction(SemanticsActions.OnClick)
            composeRule.waitForIdle()
            waitForTextAny("Language", "Access & Appearance", "Theme", timeoutMs = 6_000L)

            // Switch live back to Chinese and verify
            composeRule.onAllNodes(hasText("中文") and hasClickAction()).onFirst()
                .performSemanticsAction(SemanticsActions.OnClick)
            composeRule.waitForIdle()
            waitForTextAny("语言", "权限与外观", "主题外观", timeoutMs = 6_000L)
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
