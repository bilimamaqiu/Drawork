package com.dra.app

import com.dra.app.data.local.*
import com.dra.app.harness.*
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.nio.file.Files

class V034DataLocalCoverageTest {

    @Test
    fun avatarProfileStoreCoversAllModesTogglesAndPersonaFields() {
        val dir = Files.createTempDirectory("dra_avatar_test_").toFile()
        try {
            val ctx = FakeTestContext(dir)
            val store = AvatarProfileStore(ctx)

            assertFalse(store.hasCustomAvatar())
            assertEquals("auto", store.avatarMode())
            assertEquals("logo", store.effectiveMode())
            assertNull(store.loadCustomBitmap())

            for (m in listOf("kawaii", "logo", "muse_cream", "orb", "orb_obsidian", "orb_aurora", "custom", "unknown_x")) {
                store.setAvatarMode(m)
                assertNotNull(store.avatarMode())
                assertNotNull(store.effectiveMode())
            }
            store.setAvatarMode("muse_cream")
            assertEquals("muse_cream", store.effectiveMode())
            store.setAvatarMode("orb_obsidian")
            assertEquals("orb_obsidian", store.effectiveMode())
            store.setAvatarMode("orb_aurora")
            assertEquals("orb_aurora", store.effectiveMode())

            // Sound, badge, island toggles
            assertTrue(store.soundEnabled())
            store.setSoundEnabled(false)
            assertFalse(store.soundEnabled())
            store.setSoundStyle("soft")
            assertEquals("soft", store.soundStyle())
            store.setSoundStyle("system")
            assertEquals("system", store.soundStyle())
            store.setSoundStyle("weird")
            assertEquals("chime", store.soundStyle())

            assertTrue(store.badgeEnabled())
            store.setBadgeEnabled(false)
            assertFalse(store.badgeEnabled())

            assertTrue(store.floatingIslandEnabled())
            store.setFloatingIslandEnabled(false)
            assertFalse(store.floatingIslandEnabled())

            // Persona settings
            assertEquals("DD", store.agentName())
            store.setAgentName("Nova")
            assertEquals("Nova", store.agentName())
            store.setAgentName("   ")
            assertEquals("DD", store.agentName())

            for (r in listOf("executor", "creative", "custom", "other")) {
                store.setAgentRole(r)
                assertNotNull(store.agentRole())
            }
            for (t in listOf("concise", "playful", "pro", "other")) {
                store.setAgentTone(t)
                assertNotNull(store.agentTone())
            }
            store.setAgentCustomPersona("Be direct and verify outputs.")
            assertEquals("Be direct and verify outputs.", store.agentCustomPersona())

            store.setSyncedRemoteAvatarPath("/remote/avatar.jpg")
            assertEquals("/remote/avatar.jpg", store.syncedRemoteAvatarPath())

            // Write dummy avatar file > 128 bytes to exercise hasCustomAvatar & clearCustomAvatar
            val avatarFile = File(ctx.filesDir, "avatar/user_avatar.jpg").apply {
                parentFile?.mkdirs()
                writeBytes(ByteArray(256) { 1 })
            }
            assertTrue(store.hasCustomAvatar())
            store.setAvatarMode("custom")
            assertEquals("custom", store.effectiveMode())
            store.setAvatarMode("auto")
            assertEquals("custom", store.effectiveMode())

            store.setAvatarMode("custom")
            store.clearCustomAvatar()
            assertFalse(avatarFile.exists())
            assertEquals("auto", store.avatarMode())
            assertEquals("", store.syncedRemoteAvatarPath())

            // Exercises canvas drawing path cleanly under unitTests.isReturnDefaultValues = true
            runCatching { AvatarProfileStore.renderKawaiiBitmap(64, ctx = null) }
            assertFalse(store.saveCustomAvatarBytes(byteArrayOf(1, 2, 3), "/x.jpg"))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun agentSpaceStoreFullLifecycleAndLegacySeedCleanup() {
        val dir = Files.createTempDirectory("dra_space_test_").toFile()
        try {
            val ctx = FakeTestContext(dir)
            val spacesFile = File(ctx.filesDir, "spaces/spaces.json").apply { parentFile?.mkdirs() }
            // Legacy seed-only spaces should be auto-cleared on load
            spacesFile.writeText(
                JsonCodec.write(
                    listOf(
                        mapOf("id" to "space_daily_focus", "title" to "Old Seed", "subtitle" to "sub", "items" to emptyList<Any>()),
                        mapOf("id" to "space_research_desk", "title" to "Old Research", "subtitle" to "sub", "items" to emptyList<Any>())
                    )
                ),
                Charsets.UTF_8
            )
            val store = AgentSpaceStore(ctx)
            assertTrue("Legacy seed-only spaces should be cleaned up", store.list().isEmpty())

            val created = store.create(
                title = "Release v0.3.4 Board",
                subtitle = "Track gates and benchmarks",
                kind = "workflow",
                badge = "Release",
                itemTitles = listOf("Run tests", " ", "Build APK"),
                linkedSessionId = "s_rel"
            )
            assertEquals(2, created.items.size)
            val toggled = store.toggleItem(created.id, created.items.first().id)
            assertTrue(toggled.first().items.first().done)

            val added = store.addItem(created.id, "Publish tag", "git")
            assertEquals(3, added.first().items.size)
            assertEquals(3, store.addItem(created.id, "   ").first().items.size)

            val bound = store.bindSession(created.id, "s_rel_2", "docs/PROGRESS.md")
            assertEquals("s_rel_2", bound.first().linkedSessionId)
            assertEquals("docs/PROGRESS.md", bound.first().previewPath)

            // Reload from disk to verify persistence
            val reloaded = AgentSpaceStore(ctx)
            assertEquals(1, reloaded.list().size)
            assertEquals(3, reloaded.list().first().items.size)

            assertTrue(reloaded.delete(created.id).isEmpty())
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun sessionStoreSupportsCrudRenameArchivePinAndStatsUpdate() {
        val dir = Files.createTempDirectory("dra_ss_crud_").toFile()
        try {
            val store = SessionStore(dir, debounceMs = 10L)
            val initialCount = store.all().size
            val s1 = store.create(title = "First Chat", mode = "local", workspaceId = "ws_a")
            val s2 = store.create(title = "Second Chat", mode = "local", workspaceId = "ws_b")
            assertEquals(initialCount + 2, store.all().size)

            store.update(s1.id) { cur ->
                cur.copy(
                    title = "Renamed Chat",
                    pinned = true,
                    archived = true,
                    messages = cur.messages + ChatMessage(id = "m1", role = "user", content = "Hello Drawork")
                )
            }
            val got1 = store.get(s1.id)!!
            assertEquals("Renamed Chat", got1.title)
            assertTrue(got1.pinned)
            assertTrue(got1.archived)
            assertTrue(got1.lastLine.contains("Hello Drawork"))

            store.deleteIds(setOf(s2.id))
            assertNull(store.get(s2.id))
            store.flushNow()

            val reloaded = SessionStore(dir, debounceMs = 10L)
            assertEquals("Renamed Chat", reloaded.get(s1.id)?.title)
            assertTrue(reloaded.get(s1.id)?.archived == true)
            assertNull(reloaded.get(s2.id))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun localRunServiceIsolatesConcurrentSessionNoticesAndCleansUp() {
        val dir = Files.createTempDirectory("dra_lrs_test_").toFile()
        try {
            val ctx = FakeTestContext(dir)
            LocalRunService.stop(ctx)
            assertTrue(LocalRunService.activeSessionIds().isEmpty())

            LocalRunService.start(
                ctx = ctx,
                title = "Drawork Running",
                body = "Working on task A",
                done = 1,
                total = 3,
                controllingApp = "Chrome",
                badgeCount = 1,
                sessionId = "sess_a"
            )
            LocalRunService.start(
                ctx = ctx,
                title = "Drawork Running B",
                body = "Working on task B",
                done = 0,
                total = 2,
                sessionId = "sess_b"
            )
            assertEquals(setOf("sess_a", "sess_b"), LocalRunService.activeSessionIds())
            assertEquals("Working on task A", LocalRunService.snapshotSessionNotice("sess_a")?.body)

            LocalRunService.updateProgress(
                ctx = ctx,
                title = "Drawork Running",
                body = "Step 2 done",
                done = 2,
                total = 3,
                sessionId = "sess_a"
            )
            assertEquals("Step 2 done", LocalRunService.snapshotSessionNotice("sess_a")?.body)
            assertEquals("Chrome", LocalRunService.snapshotSessionNotice("sess_a")?.controllingApp)

            // Stopping one session preserves the other running session
            LocalRunService.stopSession(ctx, "sess_a")
            assertNull(LocalRunService.snapshotSessionNotice("sess_a"))
            assertNotNull(LocalRunService.snapshotSessionNotice("sess_b"))

            // Stopping the last session clears everything cleanly
            LocalRunService.stopSession(ctx, "sess_b")
            assertTrue(LocalRunService.activeSessionIds().isEmpty())
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun crashGuardPersistsLoadsFormatsAndSanitizesDiagnostics() {
        val dir = Files.createTempDirectory("dra_crash_test_").toFile()
        try {
            val ctx = FakeTestContext(dir)
            assertNull(CrashGuard.loadPendingCrash(ctx))
            assertTrue(CrashGuard.recentCrashes(ctx).isEmpty())

            val boom = IllegalStateException("Token leaked sk-1234567890abcdefghij at /data/user/0/com.dra.app.open/files/x.json")
            val snap = CrashGuard.formatSnapshot(
                versionName = "0.3.4",
                versionCode = 304,
                device = "Xiaomi 17",
                androidRelease = "16",
                threadName = "main",
                throwable = boom,
                ts = 1700000000000L
            )
            assertTrue(snap.id.startsWith("crash_"))
            assertTrue(snap.exceptionSummary.contains("IllegalStateException"))

            // Write last_crash.json and crash_history.json matching CrashGuard schema
            val crashDir = File(ctx.filesDir, "crash").apply { mkdirs() }
            val jsonObj = JsonCodec.write(
                mapOf(
                    "id" to snap.id,
                    "ts" to snap.ts,
                    "versionName" to snap.versionName,
                    "versionCode" to snap.versionCode,
                    "device" to snap.device,
                    "androidRelease" to snap.androidRelease,
                    "threadName" to snap.threadName,
                    "exceptionSummary" to snap.exceptionSummary,
                    "stackTrace" to snap.stackTrace
                )
            )
            File(crashDir, "last_crash.json").writeText(jsonObj, Charsets.UTF_8)
            File(crashDir, "crash_history.json").writeText("[$jsonObj]", Charsets.UTF_8)

            val loaded = CrashGuard.loadPendingCrash(ctx)
            assertNotNull(loaded)
            assertEquals(snap.id, loaded!!.id)
            assertEquals(1, CrashGuard.recentCrashes(ctx).size)

            TurnsLedger.recordGate("write_file", "fs.write", "guarded", true, true, "risk", "test note")
            val bundle = CrashGuard.buildDiagnosticBundle(ctx)
            assertTrue(bundle.contains("0.3.4"))
            assertFalse("Bundle must redact API key", bundle.contains("sk-1234567890"))
            assertFalse("Bundle must redact private data path", bundle.contains("/data/user/0/com.dra.app.open"))
            assertTrue(bundle.contains("[REDACTED_KEY]"))

            val issueUrl = CrashGuard.buildGitHubIssueUrl(ctx, "0.3.4")
            assertTrue(issueUrl.startsWith("https://github.com/bilimamaqiu/Drawork/issues/new?"))
            assertFalse(issueUrl.contains("sk-1234567890"))

            CrashGuard.dismissPendingCrash(ctx)
            assertNull(CrashGuard.loadPendingCrash(ctx))
            val cleanBundle = CrashGuard.buildDiagnosticBundle(ctx, snap = null)
            assertTrue(cleanBundle.contains("Drawork"))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun sessionStoreMigratesLegacyJsonAndPreservesVoiceAndRichMetadata() {
        val dir = Files.createTempDirectory("dra_ss_legacy_").toFile()
        try {
            // Seed legacy monolithic sessions.json before constructing SessionStore
            val legacyJson = JsonCodec.write(
                listOf(
                    mapOf(
                        "id" to "legacy_1",
                        "title" to "Migrated Session",
                        "mode" to "local",
                        "workspaceId" to "ws_legacy",
                        "pinned" to true,
                        "archived" to false,
                        "backendId" to "codex",
                        "backendModelId" to "gpt-5.4",
                        "reserves" to listOf("spec.md"),
                        "messages" to listOf(
                            mapOf(
                                "id" to "v1",
                                "role" to "user",
                                "content" to "",
                                "audioPath" to "voice/v1.wav",
                                "audioDurationSec" to 6,
                                "audioTranscript" to "Build release checklist",
                                "audioWaveform" to listOf(0.2, 0.7, 0.4),
                                "audioStatus" to "ready"
                            )
                        ),
                        "subagents" to listOf(
                            mapOf("id" to "sub_1", "role" to "Auditor", "prompt" to "Check tests", "status" to "done", "output" to "All green")
                        ),
                        "stats" to mapOf(
                            "promptTokens" to 500,
                            "completionTokens" to 120,
                            "cachedTokens" to 100,
                            "totalTokens" to 620,
                            "turnsCount" to 2,
                            "lastUsageReported" to true,
                            "subagentTokens" to 80
                        )
                    )
                )
            )
            File(dir, "sessions.json").writeText(legacyJson, Charsets.UTF_8)

            val store = SessionStore(dir, debounceMs = 10L)
            val s = store.get("legacy_1")
            assertNotNull("Legacy monolithic sessions.json must migrate cleanly", s)
            assertEquals("Migrated Session", s!!.title)
            assertEquals("codex", s.backendId)
            assertEquals(listOf("spec.md"), s.reserves)
            assertTrue(s.messages.first().isVoiceMessage)
            assertTrue(s.lastLine.contains("Build release checklist"))
            assertEquals(1, s.subagents.size)
            assertEquals(80, s.stats.subagentTokens)
            store.flushNow()

            // Verify Context constructor works cleanly too
            val ctxStore = SessionStore(FakeTestContext(dir))
            assertTrue(ctxStore.all().isNotEmpty())
        } finally {
            dir.deleteRecursively()
        }
    }
}
