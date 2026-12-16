package com.dra.app

import com.dra.app.harness.*
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.nio.file.Files

class PhoneUseV2Test {

    @Test
    fun configStore_startsDisabledAndPersistsPoliciesAndWizardSteps() {
        val dir = Files.createTempDirectory("dra_pu_cfg").toFile()
        try {
            val file = File(dir, "phoneuse_config.json")
            val store = PhoneUseConfigStore(file)
            assertFalse(store.isEnabled())
            assertEquals(PhoneUseTier.TIER_0_DISABLED, store.currentTier())
            assertEquals(PhoneUseAppPolicy.BLOCKED, store.policyForApp("com.android.settings"))
            assertEquals(PhoneUseAppPolicy.BLOCKED, store.policyForApp("com.eg.android.alipaygphone"))

            store.setEnabledAndTier(true, PhoneUseTier.TIER_2_VIRTUAL_DISPLAY)
            store.markWizardStep(1, true)
            store.markWizardStep(3, true)
            store.setModelRouting(PhoneUseModelRouting.MODE_PRIMARY_PLUS_LOCATOR, "ui-tars-7b")
            store.setAppPolicy("com.android.chrome", PhoneUseAppPolicy.LOW_RISK_AUTO)

            val reloaded = PhoneUseConfigStore(file)
            assertTrue(reloaded.isEnabled())
            assertEquals(PhoneUseTier.TIER_2_VIRTUAL_DISPLAY, reloaded.currentTier())
            assertEquals(setOf(1, 3), reloaded.completedWizardSteps())
            assertEquals("ui-tars-7b", reloaded.locatorModelId())
            assertEquals(PhoneUseAppPolicy.LOW_RISK_AUTO, reloaded.policyForApp("com.android.chrome"))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun protocol_enforcesMax5ActionsStaleObsSecureWindowAndHighRiskStops() {
        val dir = Files.createTempDirectory("dra_pu_proto").toFile()
        try {
            val cfg = PhoneUseConfigStore(File(dir, "cfg.json"))
            val obs = ObservationPacket(
                observationId = "obs_live_1",
                taskId = "t1",
                display = "virtual",
                app = ObservationApp("com.demo.notes"),
                screenshot = "",
                uiTree = listOf(
                    UiTreeEntry(1, "New Note", "Button", listOf(10, 10, 200, 80), clickable = true),
                    UiTreeEntry(2, "确认付款 Pay $12", "Button", listOf(10, 200, 200, 270), clickable = true)
                )
            )

            // Valid node tap batch passes under LOW_RISK_AUTO
            val parsedValid = PhoneUseProtocol.parseBatch(
                """{"observation_id":"obs_live_1","actions":[{"type":"tap","target":{"node_id":1},"reason":"Open editor"}],"expected":{"page_contains":["editor"],"no_dialog":true}}"""
            ).getOrThrow()
            val vValid = PhoneUseProtocol.validateBatch(parsedValid, obs, PhoneUseAppPolicy.LOW_RISK_AUTO)
            assertTrue(vValid.allowed)
            assertEquals("OK", vValid.code)

            // Batch > 5 rejected
            val tooLarge = PhoneActionBatch("obs_live_1", List(6) { PhoneActionItem(type = "wait", ms = 100) })
            assertEquals("BATCH_TOO_LARGE", PhoneUseProtocol.validateBatch(tooLarge, obs, PhoneUseAppPolicy.LOW_RISK_AUTO).code)

            // Stale observation rejected
            val stale = PhoneActionBatch("obs_stale", listOf(PhoneActionItem(type = "tap", nodeId = 1)))
            assertEquals("STALE_OBSERVATION", PhoneUseProtocol.validateBatch(stale, obs, PhoneUseAppPolicy.LOW_RISK_AUTO).code)

            // Irreversible payment tap hard-stopped
            val payTap = PhoneActionBatch("obs_live_1", listOf(PhoneActionItem(type = "tap", nodeId = 2)))
            val payRes = PhoneUseProtocol.validateBatch(payTap, obs, PhoneUseAppPolicy.LOW_RISK_AUTO)
            assertFalse(payRes.allowed)
            assertTrue(payRes.requiresHandoff)

            // Non-virtual Foreground Assist tier explicitly labeled
            assertTrue(PhoneUseTier.TIER_1_FOREGROUND_ASSIST.labelEn.contains("Non-Virtual"))
            assertTrue(PhoneUseTier.TIER_1_FOREGROUND_ASSIST.labelZh.contains("非虚拟屏"))

            // 10 Phone-use P0 Benchmarks + 30 P0/P1 Benchmarks pass 100%
            val bench = PhoneUseEngine.run10Benchmarks(cfg)
            assertEquals(10, bench.total)
            assertEquals(10, bench.passed)
            assertTrue(bench.allPassed)

            val bench30 = PhoneUseEngine.run30Benchmarks(cfg)
            assertEquals(30, bench30.total)
            assertEquals(30, bench30.passed)
            assertTrue(bench30.allPassed)
            assertTrue(AppCapabilityRegistry.all().size >= 14)
            assertNotNull(AppCapabilityRegistry.findByPackage("com.eg.android.AlipayGphone"))
            val lines = bench30.cases.joinToString("\n") { "${it.id}|${it.category}|${it.titleEn}|${it.elapsedMs}ms|${it.detail}" }
            println("PHONEUSE_BENCH30_JVM total=${bench30.totalMs}ms passed=${bench30.passed}/${bench30.total}\n$lines")
        } finally {
            dir.deleteRecursively()
        }
    }
}
