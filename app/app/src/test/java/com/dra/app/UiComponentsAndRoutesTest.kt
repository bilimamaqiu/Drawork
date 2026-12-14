package com.dra.app

import com.dra.app.harness.*
import com.dra.app.ui.L
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.nio.file.Files


class UiComponentsAndRoutesTest {

    @Test
    fun devicePermissionsAndLocationToolSpec() {
        val status = DevicePermissionStatus(
            accessibilityReady = true,
            overlayReady = false,
            cameraReady = true,
            notificationsReady = true,
            allFilesReady = true,
            locationReady = true,
            batteryUnrestrictedReady = false,
            accessibilityStalled = false
        )
        assertEquals(7, status.totalCount)
        assertEquals(5, status.grantedCount)
        val spec = ToolsCatalog.find("computer_control")
        assertNotNull(spec)
        assertTrue(spec!!.descZh.contains("定位"))
        assertTrue(spec.descEn.contains("location"))
    }

    @Test
    fun turnFileChangesAndMarketModelWorkCleanly() {
        val fc = com.dra.app.data.local.TurnFileChange(
            path = "workshop/index.html",
            op = "create",
            adds = 12,
            dels = 0,
            diffText = "+<h1>Hello</h1>"
        )
        val msg = com.dra.app.data.local.ChatMessage(
            id = "a_1",
            role = "assistant",
            content = "Created index.html",
            fileChanges = listOf(fc)
        )
        assertEquals(1, msg.fileChanges.size)
        assertEquals("create", msg.fileChanges.first().op)

        val (meta, body) = SkillStore.parseFrontmatter(
            """
            ---
            name: skill-reviewer
            description: Strict code review workflow
            ---
            Check all diffs carefully.
            """.trimIndent()
        )
        assertEquals("skill-reviewer", meta["name"])
        assertEquals("Strict code review workflow", meta["description"])
        assertEquals("Check all diffs carefully.", body)

        val entry = MarketEntry(
            id = "skill-reviewer",
            title = "Code Reviewer",
            kind = "skill",
            category = "开发",
            description = "Strict review",
            version = "1.0.0",
            author = "Drawork",
            provides = listOf("Diff Review"),
            featured = true
        )
        assertTrue(entry.featured)
        assertEquals("Drawork", entry.author)
    }

    @Test
    fun userPromptPartsFormattingAndMcpPresetsWork() {
        val prompt = """
            请帮我分析这张截图和日志

            [Attached files: capture_1.jpg, crash.log]
            [Working reserves in workspace: notes.md]
        """.trimIndent()
        val parts = com.dra.app.ui.kit.parseUserPromptParts(prompt)
        assertEquals("请帮我分析这张截图和日志", parts.body)
        assertEquals(listOf("capture_1.jpg", "crash.log"), parts.attachedFiles)
        assertEquals(listOf("notes.md"), parts.reserves)
        assertEquals("512B", com.dra.app.ui.kit.formatFileSizeLabel(512))
        assertEquals("2KB", com.dra.app.ui.kit.formatFileSizeLabel(2048))

        assertTrue(McpManager.OFFLINE_PRESETS.size >= 8)
        assertTrue(McpManager.REMOTE_QUICK_PRESETS.size >= 7)
    }

    @Test
    fun composerTriggerDetectsAndReplacesSlashAndAt() {
        val slash = com.dra.app.ui.kit.detectComposerTrigger("/go", 3)
        assertTrue(slash.open)
        assertEquals("/", slash.mode)
        assertEquals("go", slash.query)
        val (replacedSlash, slashCursor) = com.dra.app.ui.kit.replaceComposerTrigger("/go", slash, "")
        assertEquals("", replacedSlash)
        assertEquals(0, slashCursor)

        val midAt = com.dra.app.ui.kit.detectComposerTrigger("请参考 @dev 然后修改", 8)
        assertTrue(midAt.open)
        assertEquals("@", midAt.mode)
        assertEquals("dev", midAt.query)
        val (replacedAt, atCursor) = com.dra.app.ui.kit.replaceComposerTrigger("请参考 @dev 然后修改", midAt, "")
        assertEquals("请参考 然后修改", replacedAt)
        assertEquals(4, atCursor)

        // URL path must NOT trigger slash menu
        val urlTrig = com.dra.app.ui.kit.detectComposerTrigger("https://example.com/path", 24)
        assertFalse(urlTrig.open)

        // Quick toggle inserts and removes cleanly
        val (opened, c1) = com.dra.app.ui.kit.toggleQuickTriggerSymbol("总结一下", 4, "@")
        assertEquals("总结一下 @", opened)
        assertEquals(6, c1)
        val (closed, c2) = com.dra.app.ui.kit.toggleQuickTriggerSymbol(opened, c1, "@")
        assertEquals("总结一下 ", closed)
        assertEquals(5, c2)
    }

    @Test
    fun htmlPatcherUpdatesTagTextAndInlineStyle() {
        val src = "<html><body><h1 class=\"title\">旧标题</h1><p>内容</p></body></html>"
        val updated = EngineFs.patchHtmlElementSource(
            html = src,
            tag = "h1",
            oldText = "旧标题",
            newText = "新标题 <Beta>",
            stylePatch = mapOf("color" to "#E05A47", "font-size" to "24px")
        )
        assertNotNull(updated)
        assertTrue(updated!!.contains("<h1 class=\"title\" style=\"color: #E05A47; font-size: 24px\">新标题 &lt;Beta&gt;</h1>"))
        assertTrue(updated.contains("<p>内容</p>"))
    }

    @Test
    fun perMessageProcessStepsWorkCleanly() {
        val step1 = com.dra.app.harness.ProcessStep(
            id = "st_1",
            title = "读取 package.json",
            detail = "D:/Dra/package.json",
            toolName = "read_file",
            done = true,
            ok = true,
            ts = 1_760_000_000_000L
        )
        val msg = com.dra.app.data.local.ChatMessage(
            id = "a_v2",
            role = "assistant",
            content = "已完成检查。",
            reasoning = "先读取配置文件确认脚本命令。",
            steps = listOf(step1)
        )
        assertEquals(1, msg.steps.size)
        assertEquals("read_file", msg.steps.first().toolName)
        assertEquals(1_760_000_000_000L, msg.steps.first().ts)
        assertTrue(msg.reasoning.contains("配置文件"))
    }

    @Test
    fun miniBrowserBoxSelectionNormalizesAndMergesRegions() {
        val box = com.dra.app.ui.kit.computeNormalizedBox(
            start = androidx.compose.ui.geometry.Offset(300f, 400f),
            end = androidx.compose.ui.geometry.Offset(100f, 100f),
            widthPx = 400f,
            heightPx = 800f
        )
        assertEquals(0.25f, box.leftRatio, 0.001f)
        assertEquals(0.125f, box.topRatio, 0.001f)
        assertEquals(0.75f, box.rightRatio, 0.001f)
        assertEquals(0.5f, box.bottomRatio, 0.001f)

        val fallback = com.dra.app.ui.kit.mergeBoxPayloadWithRegion("null", box)
        assertEquals("box", fallback.kind)
        assertTrue(fallback.selector.contains("25%,13%"))
        assertTrue(fallback.summary.contains("50%×38%"))

        val domJson = JsonCodec.write(
            JsonCodec.write(
                mapOf(
                    "kind" to "box",
                    "selector" to "button.cta",
                    "tag" to "region",
                    "originalText" to "立即购买",
                    "htmlSnippet" to "<button class=\"cta\">立即购买</button>",
                    "summary" to "框选 1 个元素"
                )
            )
        )
        val mergedZh = com.dra.app.ui.kit.mergeBoxPayloadWithRegion(domJson, box, zh = true)
        assertEquals("box", mergedZh.kind)
        assertTrue(mergedZh.selector.contains("button.cta"))
        assertTrue(mergedZh.selector.contains("视口区域"))
        assertEquals("立即购买", mergedZh.originalText)
        assertTrue(mergedZh.summary.contains("框选 1 个元素"))

        val mergedEn = com.dra.app.ui.kit.mergeBoxPayloadWithRegion(domJson, box, zh = false)
        assertTrue(mergedEn.selector.contains("Region"))
    }

    @Test
    fun triNodeSplashBezierConvergesAtCenter() {
        val start = androidx.compose.ui.geometry.Offset(-120f, -80f)
        val ctrl = androidx.compose.ui.geometry.Offset(-20f, -110f)
        val p0 = com.dra.app.ui.kit.triNodeQuadBezier(0f, start, ctrl)
        val pMid = com.dra.app.ui.kit.triNodeQuadBezier(0.5f, start, ctrl)
        val p1 = com.dra.app.ui.kit.triNodeQuadBezier(1f, start, ctrl)
        assertEquals(start.x, p0.x, 0.01f)
        assertEquals(start.y, p0.y, 0.01f)
        assertEquals(-40f, pMid.x, 0.01f)
        assertEquals(-75f, pMid.y, 0.01f)
        assertEquals(0f, p1.x, 0.01f)
        assertEquals(0f, p1.y, 0.01f)
    }

    @Test
    fun markdownDiffDetectorRecognizesUnifiedAndFencedDiffs() {
        val sample = """
            --- a/app.js
            +++ b/app.js
            @@ -1,2 +1,2 @@
            -const old = 1;
            +const next = 2;
        """.trimIndent()
        assertTrue(com.dra.app.ui.kit.looksLikeUnifiedDiff(sample))
        assertTrue(com.dra.app.ui.kit.looksLikeUnifiedDiff("-removed\n+added"))
        assertFalse(com.dra.app.ui.kit.looksLikeUnifiedDiff("console.log('hello');"))
    }

    @Test
    fun museSpacesPersistenceAndGateAuditWork() {
        val dir = Files.createTempDirectory("dra-spaces-test").toFile()
        try {
            val store = com.dra.app.data.local.AgentSpaceStore(dir)
            val initial = store.list()
            assertTrue(initial.isEmpty())

            val created = store.create(
                title = "出差清单",
                subtitle = "核对证件与设备",
                kind = "tracker",
                badge = "看板",
                itemTitles = listOf("护照", "充电器")
            )
            assertEquals(2, created.items.size)
            val itemId = created.items.first().id

            store.toggleItem(created.id, itemId)
            val reloaded = com.dra.app.data.local.AgentSpaceStore(dir)
            val found = reloaded.list().firstOrNull { it.id == created.id }
            assertNotNull(found)
            assertTrue(found!!.items.first().done)

            reloaded.addItem(created.id, "笔记本电脑")
            assertEquals(3, reloaded.list().first { it.id == created.id }.items.size)

            reloaded.delete(created.id)
            assertFalse(reloaded.list().any { it.id == created.id })

            TurnsLedger.open(dir)
            TurnsLedger.recordGate("write_file", AccessTier.ACT_FS_WRITE, AccessTier.GUARDED, asked = true, ok = true)
            val audits = TurnsLedger.recentGates(5)
            assertTrue(audits.any { it.tool == "write_file" && it.ok && it.asked })
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun museSessionsStayIsolatedFromMainChatTab() {
        val list = listOf(
            com.dra.app.data.local.SessionEntry(id = "s_local", title = "Normal Chat", mode = "local", archived = false),
            com.dra.app.data.local.SessionEntry(id = "s_desk", title = "Desktop Chat", mode = "desktop", archived = false),
            com.dra.app.data.local.SessionEntry(id = "s_muse", title = "Muse Space Chat", mode = "muse", archived = false),
            com.dra.app.data.local.SessionEntry(id = "s_arch", title = "Archived Chat", mode = "local", archived = true)
        )
        val filtered = com.dra.app.vm.AppState.filterChatTabSessions(list)
        assertEquals(listOf("s_local", "s_desk"), filtered.map { it.id })
        assertFalse(filtered.any { it.mode == "muse" })
    }

    @Test
    fun smallWindowLaunchFlagsNeverEnableSplitScreen() {
        val appFlags = PhoneControlEngine.buildWindowLaunchFlags(useFreeform = true, multipleTask = false)
        assertTrue((appFlags and android.content.Intent.FLAG_ACTIVITY_NEW_TASK) != 0)
        assertEquals(0, appFlags and android.content.Intent.FLAG_ACTIVITY_LAUNCH_ADJACENT)

        val multiTaskFlags = PhoneControlEngine.buildWindowLaunchFlags(useFreeform = true, multipleTask = true)
        assertTrue((multiTaskFlags and android.content.Intent.FLAG_ACTIVITY_NEW_TASK) != 0)
        assertTrue((multiTaskFlags and android.content.Intent.FLAG_ACTIVITY_MULTIPLE_TASK) != 0)
        assertEquals(0, multiTaskFlags and android.content.Intent.FLAG_ACTIVITY_LAUNCH_ADJACENT)
    }

    @Test
    fun systemIslandStepModelsAndProfileRoutesExist() {
        val steps = listOf(
            IslandStepSummary("读取控件树", done = true, ok = true),
            IslandStepSummary("点击按钮", done = false, ok = true)
        )
        assertEquals(2, steps.size)
        assertTrue(steps[0].done)
        assertFalse(steps[1].done)
        assertEquals("target_tab", DynamicIslandBridge.EXTRA_TARGET_TAB)
        assertEquals("expand_panel_steps", DynamicIslandBridge.EXTRA_EXPAND_PANEL)
        assertTrue(com.dra.app.vm.Route.Settings is com.dra.app.vm.Route)
        assertTrue(com.dra.app.vm.Route.About is com.dra.app.vm.Route)
    }

    @Test
    fun markdownTableColumnWidthCalculationAlignsCjkAndAscii() {
        val headers = listOf("ID", "方案名称", "详细说明与对比结论")
        val rows = listOf(
            listOf("1", "极简杂志风", "留白充足、自动对齐多列数据"),
            listOf("2", "紧凑工程风", "高密度展示代码路径与接口字段")
        )
        val widths = com.dra.app.ui.kit.computeTableColumnWidthsDp(headers, rows, 3, compact = false)
        assertEquals(3, widths.size)
        assertTrue("ID col should be narrowest", widths[0] < widths[1])
        assertTrue("Desc col should be widest", widths[2] > widths[1])
        assertTrue("All widths clamped safely", widths.all { it in 78..244 })

        val spec = ToolsCatalog.find("subagent_start")
        assertNotNull(spec)
        val props = spec!!.parameters["properties"] as? Map<*, *>
        assertNotNull(props)
        assertTrue(props!!.containsKey("name"))
        assertTrue(spec.descZh.contains("命名"))
    }

    @Test
    fun uiAndVmFiles_haveNoUngatedChineseToastOrTitleLeaks() {
        val cwd = java.io.File(System.getProperty("user.dir") ?: ".")
        val srcRoot = listOf(
            java.io.File(cwd, "src/main/java/com/dra/app"),
            java.io.File(cwd, "app/src/main/java/com/dra/app")
        ).firstOrNull { it.isDirectory }
        assertNotNull("Could not locate Kotlin source root from $cwd", srcRoot)

        val cjk = Regex("[\\u4e00-\\u9fff]")
        val uiCall = Regex("""(?:showToast\s*\(\s*"|IslandStepSummary\s*\(\s*"|\btitle\s*=\s*"Drawork · )""")
        val gatedCtx = Regex("""(\bzh\b|\ben\b|isZh|isEn|lang|S\.isZh)""")
        val leaks = ArrayList<String>()
        for (dirName in listOf("ui", "vm")) {
            java.io.File(srcRoot, dirName).walkTopDown().filter { it.extension == "kt" && it.name != "Strings.kt" }.forEach { f ->
                val lines = f.readLines()
                lines.forEachIndexed { idx, raw ->
                    val line = raw.trim()
                    if (line.startsWith("//") || !cjk.containsMatchIn(line) || !uiCall.containsMatchIn(line)) return@forEachIndexed
                    val window = lines.subList(maxOf(0, idx - 6), minOf(lines.size, idx + 2)).joinToString("\n")
                    if (!gatedCtx.containsMatchIn(window)) {
                        leaks.add("${f.name}:${idx + 1}: $line")
                    }
                }
            }
        }
        assertTrue("Found ungated Chinese toast/notification strings in EN-capable files: $leaks", leaks.isEmpty())
    }
}
