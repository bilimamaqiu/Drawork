package com.dra.app

import com.dra.app.data.local.ModelUsageBucket
import com.dra.app.data.local.SessionStats
import com.dra.app.harness.LocalWorkspaceHttpServer
import com.dra.app.harness.OfficialBackendModels
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Unit tests for v1.0.6 fixes:
 * - #1/#2: loopback static preview server path jail & MIME types
 * - #3: accurate official-backend TTFT / genMs telemetry & per-model usage buckets
 */
class V106PreviewBrowserAndUsageTest {

    @Test
    fun localPreviewSanitizerBlocksTraversalAndNormalizesSlashes() {
        assertEquals("pelican-bike-svg.html", LocalWorkspaceHttpServer.sanitizeRelPath("/pelican-bike-svg.html"))
        assertEquals("sub/app.js", LocalWorkspaceHttpServer.sanitizeRelPath("\\sub\\./app.js"))
        assertNull(LocalWorkspaceHttpServer.sanitizeRelPath("../secret.txt"))
        assertNull(LocalWorkspaceHttpServer.sanitizeRelPath("a/../../b.html"))
        assertNull(LocalWorkspaceHttpServer.sanitizeRelPath("bad\u0000.html"))
        assertNull(LocalWorkspaceHttpServer.sanitizeRelPath(""))
    }

    @Test
    fun localPreviewMimeTypesCoverWebModulesAndAssets() {
        assertEquals("text/html; charset=utf-8", LocalWorkspaceHttpServer.mimeTypeFor("pelican-bike-svg.html"))
        assertEquals("text/javascript; charset=utf-8", LocalWorkspaceHttpServer.mimeTypeFor("app.mjs"))
        assertEquals("text/javascript; charset=utf-8", LocalWorkspaceHttpServer.mimeTypeFor("main.js"))
        assertEquals("text/css; charset=utf-8", LocalWorkspaceHttpServer.mimeTypeFor("style.css"))
        assertEquals("image/svg+xml", LocalWorkspaceHttpServer.mimeTypeFor("icon.svg"))
        assertEquals("font/woff2", LocalWorkspaceHttpServer.mimeTypeFor("font.woff2"))
        assertEquals("application/pdf", LocalWorkspaceHttpServer.mimeTypeFor("report.pdf"))
    }

    @Test
    fun usageAccumulatorComputesRealTtftAndGenMs() {
        val acc = OfficialBackendModels.UsageAccumulator()
        acc.markTurnStart(1_000L)
        acc.markFirstVisible(isReasoning = true, nowMs = 1_420L)
        acc.markFirstVisible(isReasoning = false, nowMs = 2_000L)
        acc.markVisibleActivity(nowMs = 3_920L)
        acc.addFromMap(mapOf("inputTokens" to 500, "outputTokens" to 120, "cacheReadTokens" to 100))

        val usage = acc.toLlmUsage(elapsedMs = 3_000L)
        assertTrue(usage.usageReported)
        assertTrue(acc.firstVisibleWasReasoning)
        assertEquals(420L, usage.ttftMs)
        assertEquals(2_500L, usage.genMs)
        assertEquals(500, usage.promptTokens)
        assertEquals(120, usage.completionTokens)
        assertEquals(100, usage.cachedTokens)
    }

    @Test
    fun usageAccumulatorReturnsZeroTtftWhenNoVisibleDeltaEmitted() {
        val acc = OfficialBackendModels.UsageAccumulator()
        acc.markTurnStart(1_000L)
        val usage = acc.toLlmUsage(elapsedMs = 800L)
        assertFalse(usage.usageReported)
        assertEquals(0L, usage.ttftMs)
        assertEquals(0L, usage.genMs)
    }

    @Test
    fun sessionStatsHoldsPerModelBucketsCleanly() {
        val stats = SessionStats(
            lastBackendId = "codex",
            lastModelLabel = "OpenAI Codex · gpt-6-luna",
            modelBuckets = listOf(
                ModelUsageBucket(
                    modelLabel = "OpenAI Codex · gpt-6-luna",
                    backendId = "codex",
                    turnsCount = 2,
                    promptTokens = 1200,
                    completionTokens = 300,
                    totalTokens = 1500,
                    lastTtftMs = 640L,
                    lastGenMs = 1800L,
                    lastCompletionTokens = 180,
                    usageReported = true
                )
            )
        )
        assertEquals("codex", stats.lastBackendId)
        assertEquals(1, stats.modelBuckets.size)
        assertEquals(640L, stats.modelBuckets.first().lastTtftMs)
    }
}
