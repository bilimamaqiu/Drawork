package com.dra.app

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.dra.app.harness.AccessTier
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Opt-in on-device benchmark suite (20 Standard Kernel + 30 Phone-use benchmarks).
 * Kept separate from [DraworkSmokeAndroidTest] so routine bugfix verification runs fast
 * core smoke tests without executing benchmark suites every time.
 */
@RunWith(AndroidJUnit4::class)
class DraworkBenchmarkAndroidTest {

    @Test
    fun standardBenchmarks_runAllPassOnRealDevice() {
        val report = com.dra.app.harness.StandardBenchmarks.runAll()
        assertEquals(20, report.total)
        assertEquals(0, report.failed)
        assertEquals(20, report.passed)
        InstrumentationRegistry.getInstrumentation().sendStatus(
            0,
            android.os.Bundle().apply {
                putString("BENCHMARK_SUMMARY", "${report.passed}/${report.total} (${report.totalMs}ms)")
            }
        )
    }

    @Test
    fun phoneUseBenchmarks_runAll30PassOnRealDevice() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val cfg = com.dra.app.harness.PhoneUseConfigStore(ctx)
        val rep = com.dra.app.harness.PhoneUseEngine.run30Benchmarks(cfg)
        assertEquals(30, rep.total)
        assertEquals(30, rep.passed)
        assertTrue(rep.allPassed)

        // Verify public Downloads mirror & FULL_ACCESS sandbox behavior on real Android ART + Scoped Storage
        val ws = com.dra.app.harness.WorkspaceManager(ctx)
        val okMirror = ws.mirrorBytesToPublicDownloads("smoke_v030.txt", "Drawork Public Mirror OK".toByteArray())
        try {
            assertNotNull("Expected MediaStore/Download mirror path", okMirror)
            assertTrue(okMirror!!.contains("Download/Drawork/"))
            assertTrue(
                com.dra.app.harness.SandboxPolicy.evaluateToolCall(
                    com.dra.app.harness.SandboxMode.FULL_ACCESS,
                    "shell",
                    AccessTier.ACT_SHELL,
                    mapOf("command" to "ls /sdcard/Download"),
                    ws.activeDir()
                ).allowed
            )
        } finally {
            runCatching {
                val pubFile = java.io.File(
                    android.os.Environment.getExternalStoragePublicDirectory(android.os.Environment.DIRECTORY_DOWNLOADS),
                    "Drawork/${ws.activeInfo().name}/smoke_v030.txt"
                )
                if (pubFile.exists()) pubFile.delete()
            }
        }
    }
}
