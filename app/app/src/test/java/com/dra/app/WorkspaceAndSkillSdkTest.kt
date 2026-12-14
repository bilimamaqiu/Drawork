package com.dra.app

import com.dra.app.harness.FileNode
import com.dra.app.harness.LocalAppScripts
import com.dra.app.harness.MemoryStore
import com.dra.app.harness.SafFileIndexEntry
import com.dra.app.harness.WorkspaceArtifactEngine
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.nio.file.Files

class WorkspaceAndSkillSdkTest {

    @Test
    fun workspaceArtifactEngine_tracksArtifactsLinksKbAndSafIndex() {
        val wsDir = Files.createTempDirectory("dra_art_ws").toFile()
        val artDir = Files.createTempDirectory("dra_art_store").toFile()
        val memDir = Files.createTempDirectory("dra_mem_store").toFile()
        try {
            val engine = WorkspaceArtifactEngine(artDir)
            val mem = MemoryStore(memDir)

            File(wsDir, "reports").mkdirs()
            val csv = File(wsDir, "reports/q4_sales.csv").apply { writeText("month,rev\n10,500\n11,720\n") }
            val html = File(wsDir, "dashboard.html").apply { writeText("<html><body>ok</body></html>") }

            val a1 = engine.recordArtifactAndLinkKb(
                workspaceId = "ws_default",
                relPath = "reports/q4_sales.csv",
                node = FileNode(wsDir, "reports/q4_sales.csv", ""),
                taskId = "kt_99",
                turnId = "turn_1",
                memory = mem
            )
            val a2 = engine.recordArtifactAndLinkKb(
                workspaceId = "ws_default",
                relPath = "dashboard.html",
                node = FileNode(wsDir, "dashboard.html", ""),
                taskId = "kt_99",
                turnId = "turn_1",
                memory = mem
            )
            assertNotNull(a1)
            assertNotNull(a2)
            assertEquals("spreadsheet", a1!!.kind)
            assertEquals("web", a2!!.kind)
            assertTrue(a1.sha256Short.isNotBlank())
            assertEquals(csv.length(), a1.sizeBytes)
            assertEquals(html.length(), a2.sizeBytes)

            // Reload from disk & query
            val engineReloaded = WorkspaceArtifactEngine(artDir)
            assertEquals(2, engineReloaded.listArtifacts("ws_default").size)
            assertEquals(1, engineReloaded.searchArtifacts("ws_default", query = "q4_sales", kind = "spreadsheet").size)

            // Verify MemoryStore KB cross-link contains [[wikilink]]
            val kbHit = mem.searchBm25("q4_sales", 3)
            assertTrue(kbHit.isNotEmpty())
            assertTrue(kbHit.first().first.content.contains("[[Task:kt_99]]"))

            // Verify SAF incremental index upsert + reload
            engine.updateSafIndex("ws_saf", listOf(SafFileIndexEntry("docs/spec.pdf", 2048L, 1000L)))
            engine.upsertSafEntry("ws_saf", "notes/todo.md", 128L)
            val reloadedSaf = engineReloaded.cachedSafPaths("ws_saf")
            assertEquals(2, reloadedSaf.size)
            assertTrue(reloadedSaf.any { it.relPath == "notes/todo.md" })
        } finally {
            wsDir.deleteRecursively()
            artDir.deleteRecursively()
            memDir.deleteRecursively()
        }
    }

    @Test
    fun localAppScripts_resolvesCrossPlatformDeeplinksAndSettings() {
        val bili = LocalAppScripts.buildAppSearchDeepLink("bilibili", "kotlin")
        assertNotNull(bili)
        assertTrue(bili!!.second.startsWith("bilibili://search"))

        val wifi = LocalAppScripts.resolveSettingsAction("wifi")
        assertEquals(android.provider.Settings.ACTION_WIFI_SETTINGS, wifi.second)
    }
}
