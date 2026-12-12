package com.dra.app

import com.dra.app.harness.EngineRuntimes
import org.junit.Assert.assertTrue
import org.junit.Test

class JsAndByokRegressionTest {

    @Test
    fun buildWrappedJsScript_returnsPendingTokenAndResultBridge() {
        val wrapped = EngineRuntimes.buildWrappedJsScript(
            code = "String(1234567890123456789n * 987654321n)",
            modsDir = "/data/local/tmp/node_modules",
            wsPath = "/data/local/tmp/ws",
            textArg = "",
            rowsArg = emptyList<Any>()
        )
        assertTrue(
            "Wrapper must return __draLastJsOut or __DRA_PENDING__ sentinel for NodeRuntime.await()",
            wrapped.contains("return globalThis.__draLastJsDone ? globalThis.__draLastJsOut : '__DRA_PENDING__';")
        )
        assertTrue(wrapped.contains("globalThis.result"))
    }
}
