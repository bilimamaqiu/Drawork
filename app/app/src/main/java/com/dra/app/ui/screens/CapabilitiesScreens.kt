package com.dra.app.ui.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.dra.app.harness.MarketEntry
import com.dra.app.harness.ToolsCatalog
import com.dra.app.ui.LocalLang
import com.dra.app.ui.LocalSkin
import com.dra.app.ui.T
import com.dra.app.ui.kit.*
import com.dra.app.ui.tr
import com.dra.app.vm.*
import com.dra.app.vm.Route

/**
 * 13 Caps Tab + 14 ToolList + 15 Market + 16 Skills + 17 MCP + 18 Memory & KB.
 */
@Composable
fun CapsScreen(st: AppState) {
    val skin = LocalSkin.current
    val enabledSkills = st.skills.count { it.enabled }
    val readyMcp = st.mcpServers.count { it.status == "ready" }
    val mcpToolsCount = st.mcpServers.sumOf { it.tools.size }

    Column(Modifier.fillMaxSize().background(skin.paper)) {
        TopBar(
            title = tr("capabilities"),
            leftIcon = Lu.Menu,
            onLeft = { st.drawerOpen = true },
            rightBadge = "${ToolsCatalog.ALL.size + mcpToolsCount}"
        )

        LazyColumn(
            modifier = Modifier.weight(1f).padding(horizontal = 20.dp),
            contentPadding = PaddingValues(top = 8.dp, bottom = 104.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                HeroBand {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Txt(
                            value = if (com.dra.app.ui.LocalLang.current != "en") "Drawork 本地执行引擎" else "Drawork On-Device Engine",
                            style = T.capBold,
                            color = skin.bandInk.copy(alpha = 0.72f),
                            modifier = Modifier.weight(1f)
                        )
                        Pill(
                            text = tr("local_tag"),
                            bg = skin.bandInk.copy(alpha = 0.16f),
                            fg = skin.bandInk
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    Txt(
                        value = "${ToolsCatalog.ALL.size} ${tr("tools_unit")}" + if (st.devicePerms.accessibilityReady) " · ${tr("acc_enabled")}" else "",
                        style = T.title,
                        color = skin.bandInk
                    )
                    Spacer(Modifier.height(6.dp))
                    val pyOk = st.app.runtimes.pythonAvailableShallow()
                    val nodeOk = st.app.runtimes.nodeAvailableShallow()
                    val pyTxt = if (pyOk) tr("ready") else "--"
                    val nodeTxt = if (nodeOk) tr("ready") else "--"
                    val accTxt = if (st.devicePerms.accessibilityReady) tr("ready") else tr("perm_needed")
                    Txt(
                        value = "Python: $pyTxt · Node.js: $nodeTxt · ${tr("acc_title").substringBefore('（')}: $accTxt",
                        style = T.cap,
                        color = skin.bandInk.copy(alpha = 0.8f)
                    )
                }
            }

            item {
                val zh = LocalLang.current != "en"
                val readyMcpCount = st.mcpServers.count { it.status == "ready" && it.config.enabled }
                val totalMcpTools = st.mcpServers.filter { it.status == "ready" && it.config.enabled }.sumOf { it.tools.size }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    WarmCard(modifier = Modifier.weight(1f), onClick = { st.navigate(Route.Workspaces) }) {
                        SoftIconBadge(Lu.FolderOpen, tint = skin.accent, bg = skin.accentSoft)
                        Spacer(Modifier.height(10.dp))
                        Txt(value = tr("workspaces"), style = T.bodyBold, color = skin.ink, maxLines = 1)
                        Txt(value = st.activeWorkspace.name, style = T.micro, color = skin.faint, maxLines = 1)
                    }
                    WarmCard(modifier = Modifier.weight(1f), onClick = { st.navigate(Route.Mcp) }) {
                        SoftIconBadge(
                            Lu.Blocks,
                            tint = if (readyMcpCount > 0) skin.ok else skin.sub,
                            bg = if (readyMcpCount > 0) skin.ok.copy(alpha = 0.14f) else skin.card2
                        )
                        Spacer(Modifier.height(10.dp))
                        Txt(value = tr("mcp_servers"), style = T.bodyBold, color = skin.ink, maxLines = 1)
                        Txt(
                            value = if (readyMcpCount > 0) {
                                if (zh) "$readyMcpCount 已就绪 · $totalMcpTools 工具" else "$readyMcpCount ready · $totalMcpTools tools"
                            } else {
                                if (zh) "未启用" else "Inactive"
                            },
                            style = T.micro,
                            color = if (readyMcpCount > 0) skin.ok else skin.faint,
                            maxLines = 1
                        )
                    }
                }
            }

            item {
                GroupedCard {
                    GroupedRow(
                        icon = Lu.MousePointerClick,
                        title = tr("device_perms_section"),
                        subtitle = if (st.devicePerms.accessibilityReady) tr("acc_enabled") else "${tr("acc_title")} (${tr("acc_disabled")})",
                        iconTint = if (st.devicePerms.accessibilityReady) skin.ok else skin.accent,
                        iconBg = if (st.devicePerms.accessibilityReady) skin.ok.copy(alpha = 0.14f) else skin.accentSoft
                    ) { st.navigate(Route.Tier) }
                    GroupDivider()
                    GroupedRow(
                        icon = Lu.Gauge,
                        title = tr("all_tools"),
                        subtitle = "${ToolsCatalog.ALL.size} (${tr("tools_summary")})"
                    ) { st.navigate(Route.ToolList) }
                    GroupDivider()
                    GroupedRow(
                        icon = Lu.Package,
                        title = tr("market"),
                        subtitle = if (LocalLang.current != "en") "${st.app.market.list().size} 个精选 Skills · MCP · 运行时扩展" else "${st.app.market.list().size} ${tr("market_summary")}"
                    ) { st.navigate(Route.Market) }
                    GroupDivider()
                    GroupedRow(
                        icon = Lu.Lightbulb,
                        title = tr("skills"),
                        subtitle = "$enabledSkills / ${st.skills.size} ${tr("skills_active")}"
                    ) { st.navigate(Route.Skills) }
                }
            }

            item {
                val sess = st.currentSession()
                val doneTodos = sess.todos.count { it.status == "done" }
                val runningJobsCount = st.jobs.count { it.status == "running" }
                GroupedCard {
                    GroupedRow(
                        icon = Lu.SquareCheck,
                        title = tr("tasks"),
                        subtitle = "$doneTodos / ${sess.todos.size} ${tr("todos")} · $runningJobsCount ${tr("bg_jobs")}"
                    ) { st.navigate(Route.Tasks) }
                    GroupDivider()
                    GroupedRow(
                        icon = Lu.Blocks,
                        title = tr("mcp_servers"),
                        subtitle = "$readyMcp / ${st.mcpServers.size} ${tr("mcp_ready")} · $mcpToolsCount ${tr("mcp_tools_unit")}"
                    ) { st.navigate(Route.Mcp) }
                    GroupDivider()
                    GroupedRow(
                        icon = Lu.Brain,
                        title = tr("memory_kb"),
                        subtitle = "${st.memories.size} ${tr("mem_unit")} · ${st.kbDocs.size} ${tr("kb_unit")}"
                    ) { st.navigate(Route.Memory) }
                    GroupDivider()
                    GroupedRow(
                        icon = Lu.Activity,
                        title = tr("bg_jobs"),
                        subtitle = "${st.jobs.size} ${tr("jobs_total")}"
                    ) { st.navigate(Route.Jobs) }
                    GroupDivider()
                    GroupedRow(
                        icon = Lu.Workflow,
                        title = tr("agents_wf"),
                        subtitle = "${st.subagents.size} ${tr("workers_unit")}"
                    ) { st.navigate(Route.Agents) }
                }
            }
        }
    }
}

/**
 * 14 ToolList — Complete 42-tool roster across 8 groups with live search, group filter,
 * and dimmed `computer only` badge on desktop-only tools when unpaired.
 */
@Composable
fun ToolListScreen(st: AppState) {
    val skin = LocalSkin.current
    val lang = LocalLang.current
    var query by remember { mutableStateOf("") }
    var group by remember { mutableStateOf("all") }

    val filtered = remember(query, group) {
        ToolsCatalog.ALL.filter { t ->
            (group == "all" || t.groupId == group) &&
                (query.isBlank() || t.name.contains(query, true) || t.titleZh.contains(query, true) || t.titleEn.contains(query, true))
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(skin.paper)
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        TopBar(
            title = tr("all_tools"),
            leftIcon = Lu.ArrowLeft,
            onLeft = { st.popBack() },
            rightBadge = "${filtered.size}"
        )

        Column(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
            WarmInput(value = query, onValueChange = { query = it }, placeholder = "Search ${ToolsCatalog.ALL.size} tools…")
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Pill("All (${ToolsCatalog.ALL.size})", if (group == "all") skin.btn else skin.card2, if (group == "all") skin.on else skin.sub) {
                    group = "all"
                }
                ToolsCatalog.GROUPS.forEach { g ->
                    val label = if (lang == "en") g.nameEn else g.nameZh
                    Pill(label, if (group == g.id) skin.btn else skin.card2, if (group == g.id) skin.on else skin.sub) {
                        group = g.id
                    }
                }
            }
        }

        LazyColumn(
            modifier = Modifier.weight(1f).padding(horizontal = 16.dp),
            contentPadding = PaddingValues(top = 6.dp, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(filtered, key = { it.name }) { t ->
                WarmCard {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier
                                .size(8.dp)
                                .clip(CircleShape)
                                .background(skin.ok)
                        )
                        Spacer(Modifier.width(8.dp))
                        Txt(
                            value = if (lang == "en") "${t.titleEn} (${t.name})" else "${t.titleZh} (${t.name})",
                            style = T.bodyBold,
                            color = skin.ink,
                            modifier = Modifier.weight(1f)
                        )
                        Pill(text = t.act, bg = skin.card2, fg = skin.faint)
                    }
                    Spacer(Modifier.height(4.dp))
                    Txt(value = if (lang == "en") t.descEn else t.descZh, style = T.cap, color = skin.sub)
                }
            }
        }
    }
}

/**
 * 15 Market — Plugin Marketplace with categories, search, animated live install progress,
 * detail drawer, one-click Skill/MCP/JS-package install, and GitHub / URL manifest importer.
 */
@Composable
fun MarketScreen(st: AppState) {
    val skin = LocalSkin.current
    val zh = LocalLang.current != "en"
    var filter by remember { mutableStateOf("all") }
    var query by remember { mutableStateOf("") }
    var inspecting by remember { mutableStateOf<MarketEntry?>(null) }
    var showImport by remember { mutableStateOf(false) }
    var importSource by remember { mutableStateOf("") }
    var importBusy by remember { mutableStateOf(false) }
    var importStatus by remember { mutableStateOf("") }

    val marketVersion = st.marketNonce
    val allItems = remember(filter, marketVersion, st.skills, st.mcpServers) {
        st.app.market.list(filter)
    }
    val items = remember(allItems, query) {
        val q = query.trim().lowercase()
        if (q.isEmpty()) allItems
        else allItems.filter { e ->
            e.displayTitle(zh).lowercase().contains(q) ||
                e.displayDescription(zh).lowercase().contains(q) ||
                e.author.lowercase().contains(q) ||
                e.displayCategory(zh).lowercase().contains(q) ||
                e.displayProvides(zh).any { it.lowercase().contains(q) }
        }
    }
    val installedCount = remember(marketVersion, st.skills, st.mcpServers) {
        st.app.market.list("installed").size
    }
    val activeInstall = st.marketInstalling.values.firstOrNull()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(skin.paper)
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        TopBar(
            title = if (zh) "插件市场" else "Plugin Market",
            leftIcon = Lu.ArrowLeft,
            onLeft = { st.popBack() },
            rightIcon = Lu.Plus,
            rightSolid = true,
            onRight = {
                importStatus = ""
                showImport = true
            }
        )

        // Compact Search + summary strip
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            WarmInput(
                value = query,
                onValueChange = { query = it },
                placeholder = if (zh) "搜索 Skills、MCP、GitHub 插件或工具能力…" else "Search plugins, authors, MCP or skills…",
                trailing = if (query.isNotEmpty()) {
                    {
                        Icon(
                            Lu.X,
                            contentDescription = "Clear",
                            tint = skin.faint,
                            modifier = Modifier.size(16.dp).clickable { query = "" }
                        )
                    }
                } else {
                    {
                        Icon(
                            Lu.Search,
                            contentDescription = null,
                            tint = skin.faint,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
            )

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(7.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                val tabs = if (zh) {
                    listOf(
                        "all" to "全部",
                        "featured" to "精选",
                        "skill" to "Skills 技能",
                        "mcp" to "MCP 插件",
                        "tool" to "JS 工具",
                        "runtime" to "运行环境",
                        "installed" to "已安装 ($installedCount)"
                    )
                } else {
                    listOf(
                        "all" to "All",
                        "featured" to "Featured",
                        "skill" to "Skills",
                        "mcp" to "MCP",
                        "tool" to "JS Tools",
                        "runtime" to "Runtimes",
                        "installed" to "Installed ($installedCount)"
                    )
                }
                tabs.forEach { (k, label) ->
                    Pill(
                        text = label,
                        bg = if (filter == k) skin.btn else skin.card2,
                        fg = if (filter == k) skin.on else skin.sub,
                        border = if (filter == k) null else skin.hair
                    ) { filter = k }
                }
            }

            // Live global install progress strip (aligned with Desktop progress banner)
            AnimatedVisibility(
                visible = activeInstall != null,
                enter = expandVertically() + fadeIn(),
                exit = shrinkVertically() + fadeOut()
            ) {
                activeInstall?.let { prog ->
                    val phaseLabel = when (prog.phase) {
                        "resolve" -> if (zh) "正在查源…" else "Resolving…"
                        "download" -> if (zh) "正在下载并校验…" else "Downloading…"
                        "extract" -> if (zh) "正在落盘…" else "Installing…"
                        "uninstall" -> if (zh) "正在卸载…" else "Removing…"
                        "done" -> if (zh) "装好了" else "Installed"
                        "error" -> if (zh) "没装成" else "Failed"
                        else -> prog.note
                    }
                    val barColor = when (prog.phase) {
                        "done" -> skin.ok
                        "error" -> skin.bad
                        else -> skin.accent
                    }
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(skin.card)
                            .border(0.75.dp, barColor.copy(alpha = 0.28f), RoundedCornerShape(12.dp))
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                            when (prog.phase) {
                                "done" -> Icon(Lu.CircleCheckBig, contentDescription = null, tint = skin.ok, modifier = Modifier.size(14.dp))
                                "error" -> Icon(Lu.CircleAlert, contentDescription = null, tint = skin.bad, modifier = Modifier.size(14.dp))
                                else -> DraSpinRing(size = 13.dp, color = skin.accent, strokeWidth = 1.8.dp)
                            }
                            Txt(
                                value = "${prog.title} · $phaseLabel",
                                style = T.microBold,
                                color = skin.ink,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            prog.progress?.let { pct ->
                                Txt(
                                    value = "${(pct * 100).toInt()}%",
                                    style = T.mono,
                                    color = barColor
                                )
                            }
                        }
                        DraProgressBar(
                            progress = prog.progress,
                            height = 3.5.dp,
                            accentColor = barColor,
                            trackColor = skin.card2
                        )
                    }
                }
            }
        }

        Spacer(Modifier.height(6.dp))

        LazyColumn(
            modifier = Modifier.weight(1f).padding(horizontal = 16.dp),
            contentPadding = PaddingValues(top = 4.dp, bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (items.isEmpty()) {
                item {
                    WarmCard {
                        Txt(
                            value = if (zh) "没有匹配的插件，可点击右上角「+」通过 GitHub 仓库或 URL 导入插件。" else "No matching plugins. Tap + to import from GitHub or URL.",
                            style = T.cap,
                            color = skin.sub
                        )
                        Spacer(Modifier.height(10.dp))
                        SolidBtn(if (zh) "导入 GitHub / URL 插件" else "Import Plugin") { showImport = true }
                    }
                }
            }

            items(items, key = { it.id }) { e ->
                // Explicitly observe marketVersion & per-item progress so cards recompose live!
                val installed = remember(e.id, marketVersion, st.skills, st.mcpServers) {
                    st.app.market.isInstalled(e)
                }
                val itemProg = st.marketInstalling[e.id]
                val isWorking = itemProg != null && itemProg.phase != "done" && itemProg.phase != "error"
                val badgeIcon = when (e.kind) {
                    "skill" -> Lu.Lightbulb
                    "mcp" -> Lu.Blocks
                    "runtime" -> Lu.Zap
                    else -> Lu.Package
                }
                val badgeTint by animateColorAsState(
                    targetValue = when {
                        isWorking -> skin.accent
                        installed -> skin.ok
                        else -> skin.ink
                    },
                    animationSpec = tween(220),
                    label = "mkt_tint_${e.id}"
                )
                val badgeBg by animateColorAsState(
                    targetValue = when {
                        isWorking -> skin.accentSoft
                        installed -> skin.ok.copy(alpha = 0.14f)
                        else -> skin.card2
                    },
                    animationSpec = tween(220),
                    label = "mkt_bg_${e.id}"
                )
                WarmCard(
                    modifier = Modifier.animateContentSize(animationSpec = tween(220)),
                    accentBorder = isWorking || itemProg?.phase == "done",
                    onClick = { inspecting = e }
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        SoftIconBadge(
                            icon = badgeIcon,
                            tint = badgeTint,
                            bg = badgeBg,
                            size = 36.dp
                        )
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Txt(
                                    value = e.displayTitle(zh),
                                    style = T.bodyBold,
                                    color = skin.ink,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f, fill = false)
                                )
                                if (e.featured) {
                                    Pill(
                                        text = if (zh) "精选" else "Featured",
                                        bg = skin.card2,
                                        fg = skin.ink,
                                        border = skin.hair
                                    )
                                }
                            }
                            Txt(
                                value = "${e.author} · v${e.version} · ${e.displayCategory(zh)}",
                                style = T.micro,
                                color = skin.faint
                            )
                        }
                        Spacer(Modifier.width(6.dp))
                        val btnState = when {
                            e.bundled -> "bundled"
                            !e.mobileCompatible -> "wx"
                            itemProg?.phase == "done" -> "just_done"
                            isWorking -> "working"
                            installed -> "installed"
                            else -> "ready"
                        }
                        AnimatedContent(
                            targetState = btnState,
                            transitionSpec = { fadeIn(tween(180)) togetherWith fadeOut(tween(140)) },
                            label = "mkt_btn_${e.id}"
                        ) { state ->
                            when (state) {
                                "bundled" -> Pill(text = tr("bundled"), bg = skin.ok.copy(0.15f), fg = skin.ok)
                                "wx" -> Pill(text = "Desktop W^X", bg = skin.card2, fg = skin.faint)
                                "working" -> Row(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(99.dp))
                                        .background(skin.accentSoft)
                                        .border(0.75.dp, skin.accent.copy(alpha = 0.3f), RoundedCornerShape(99.dp))
                                        .padding(horizontal = 10.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                                ) {
                                    DraSpinRing(size = 12.dp, color = skin.accent, strokeWidth = 1.8.dp)
                                    val pctTxt = itemProg?.progress?.let { "${(it * 100).toInt()}%" }
                                        ?: (if (zh) "处理中" else "Working")
                                    Txt(value = pctTxt, style = T.microBold, color = skin.accent)
                                }
                                "just_done" -> Row(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(99.dp))
                                        .background(skin.ok.copy(alpha = 0.16f))
                                        .padding(horizontal = 10.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Icon(Lu.Check, contentDescription = null, tint = skin.ok, modifier = Modifier.size(13.dp))
                                    Txt(value = if (zh) "已就绪" else "Ready", style = T.microBold, color = skin.ok)
                                }
                                "installed" -> OutlineBtn(tr("uninstall"), fg = skin.bad, height = 32.dp) {
                                    st.uninstallMarketEntry(e)
                                }
                                else -> SolidBtn(tr("install"), height = 32.dp) {
                                    st.installMarketEntry(e)
                                }
                            }
                        }
                    }

                    AnimatedVisibility(
                        visible = itemProg != null,
                        enter = expandVertically() + fadeIn(),
                        exit = shrinkVertically() + fadeOut()
                    ) {
                        itemProg?.let { prog ->
                            val barColor = when (prog.phase) {
                                "done" -> skin.ok
                                "error" -> skin.bad
                                else -> skin.accent
                            }
                            Column(Modifier.padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                DraProgressBar(
                                    progress = prog.progress,
                                    height = 3.dp,
                                    accentColor = barColor,
                                    trackColor = skin.card2
                                )
                                Txt(
                                    value = if (prog.phase == "error") prog.error.ifBlank { prog.note } else prog.note,
                                    style = T.micro,
                                    color = if (prog.phase == "error") skin.bad else skin.sub,
                                    maxLines = if (prog.phase == "error") 3 else 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }

                    Spacer(Modifier.height(8.dp))
                    Txt(
                        value = e.displayDescription(zh),
                        style = T.cap,
                        color = skin.sub,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )

                    val capsList = e.displayProvides(zh)
                    if (capsList.isNotEmpty()) {
                        Spacer(Modifier.height(8.dp))
                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            capsList.take(4).forEach { cap ->
                                Surface(
                                    shape = RoundedCornerShape(7.dp),
                                    color = skin.card2,
                                    border = BorderStroke(0.6.dp, skin.hair)
                                ) {
                                    Txt(
                                        value = cap,
                                        style = T.micro,
                                        color = skin.ink2,
                                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                                    )
                                }
                            }
                        }
                    }

                    if (!e.mobileCompatible && e.compatNote.isNotBlank()) {
                        Spacer(Modifier.height(6.dp))
                        Txt(value = e.compatNote, style = T.micro, color = skin.warn)
                    }
                }
            }
        }
    }

    // Plugin Detail Sheet
    inspecting?.let { e ->
        val installed = remember(e.id, marketVersion, st.skills, st.mcpServers) {
            st.app.market.isInstalled(e)
        }
        val itemProg = st.marketInstalling[e.id]
        val isWorking = itemProg != null && itemProg.phase != "done" && itemProg.phase != "error"
        AlertDialog(
            onDismissRequest = { inspecting = null },
            containerColor = skin.card,
            title = {
                Column {
                    Txt(value = e.displayTitle(zh), style = T.h2, color = skin.ink)
                    Spacer(Modifier.height(2.dp))
                    Txt(value = "${e.author} · v${e.version} · ${e.kind.uppercase()} · ${e.displayCategory(zh)}", style = T.micro, color = skin.faint)
                }
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Txt(value = e.displayDescription(zh), style = T.body, color = skin.ink2)
                    if (itemProg != null) {
                        val barColor = when (itemProg.phase) {
                            "done" -> skin.ok
                            "error" -> skin.bad
                            else -> skin.accent
                        }
                        QuoteCard {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                if (isWorking) DraSpinRing(size = 13.dp, color = skin.accent, strokeWidth = 1.8.dp)
                                Txt(value = itemProg.note, style = T.capBold, color = barColor)
                            }
                            Spacer(Modifier.height(6.dp))
                            DraProgressBar(progress = itemProg.progress, height = 3.5.dp, accentColor = barColor)
                        }
                    }
                    val detailCaps = e.displayProvides(zh)
                    if (detailCaps.isNotEmpty()) {
                        Txt(value = if (zh) "包含工具 / 能力" else "Included Capabilities", style = T.microBold, color = skin.sub)
                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            detailCaps.forEach { p ->
                                Pill(text = p, bg = skin.card2, fg = skin.ink, border = skin.hair)
                            }
                        }
                    }
                    if (e.defaultUrl.isNotBlank()) {
                        QuoteCard { Txt(value = "MCP URL: ${e.defaultUrl}", style = T.mono, color = skin.sub) }
                    }
                    if (e.skillBody.isNotBlank()) {
                        QuoteCard { Txt(value = e.skillBody.take(260), style = T.cap, color = skin.sub) }
                    }
                    if (e.sourceUrl.isNotBlank()) {
                        OutlineBtn(if (zh) "内置小窗查看仓库/主页" else "Open Source in Mini Browser", Modifier.fillMaxWidth()) {
                            inspecting = null
                            st.openMiniBrowser(e.sourceUrl, e.title)
                        }
                    }
                    if (e.custom) {
                        OutlineBtn(if (zh) "从市场移除自定义条目" else "Remove custom entry", Modifier.fillMaxWidth(), fg = skin.bad) {
                            st.removeCustomMarketEntry(e.id)
                            inspecting = null
                        }
                    }
                }
            },
            confirmButton = {
                when {
                    e.bundled -> SolidBtn("OK") { inspecting = null }
                    !e.mobileCompatible -> OutlineBtn("Desktop W^X") { inspecting = null }
                    isWorking -> SolidBtn(if (zh) "安装中…" else "Installing…", enabled = false) {}
                    installed -> Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlineBtn(tr("uninstall"), fg = skin.bad) {
                            st.uninstallMarketEntry(e)
                        }
                        val openLabel = when {
                            !zh && e.kind == "mcp" -> "View MCP"
                            !zh && e.kind == "skill" -> "View Skills"
                            !zh -> "Open Tools"
                            e.kind == "mcp" -> "去 MCP 查看"
                            e.kind == "skill" -> "去 Skills 查看"
                            else -> "去工具列表"
                        }
                        SolidBtn(openLabel) {
                            inspecting = null
                            when (e.kind) {
                                "mcp" -> st.navigate(Route.Mcp)
                                "skill" -> st.navigate(Route.Skills)
                                else -> st.navigate(Route.ToolList)
                            }
                        }
                    }
                    else -> SolidBtn(tr("install")) {
                        st.installMarketEntry(e)
                    }
                }
            },
            dismissButton = { OutlineBtn(tr("cancel")) { inspecting = null } }
        )
    }

    // Online Plugin / GitHub / URL Importer
    if (showImport) {
        AlertDialog(
            onDismissRequest = { if (!importBusy) showImport = false },
            containerColor = skin.card,
            title = { Txt(value = if (zh) "导入 GitHub / URL / MCP 插件" else "Import Plugin from GitHub / URL", style = T.h2, color = skin.ink) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
                    Txt(
                        value = if (zh) "支持 GitHub 仓库 (owner/repo 或完整链接)、marketplace.json、plugin.json、SKILL.md 或远程 HTTP MCP 地址。" else "Supports GitHub repo, marketplace.json, plugin.json, SKILL.md, or HTTP MCP endpoint.",
                        style = T.cap,
                        color = skin.sub
                    )
                    WarmInput(
                        value = importSource,
                        onValueChange = { importSource = it },
                        placeholder = if (zh) "owner/repo 或 https://.../SKILL.md" else "owner/repo or https://.../SKILL.md"
                    )
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Pill(if (zh) "GitHub 仓库示例" else "GitHub Repo Example", skin.card2, skin.ink, skin.hair) {
                            importSource = "anthropics/skills"
                        }
                        Pill(if (zh) "MCP URL 示例" else "MCP URL Example", skin.card2, skin.ink, skin.hair) {
                            importSource = "https://mcp.deepwiki.com/mcp"
                        }
                    }
                    if (importStatus.isNotBlank()) {
                        QuoteCard { Txt(value = importStatus, style = T.cap, color = skin.ink2) }
                    }
                }
            },
            confirmButton = {
                SolidBtn(
                    text = if (importBusy) (if (zh) "拉取中…" else "Importing…") else (if (zh) "解析并导入" else "Import"),
                    enabled = !importBusy && importSource.isNotBlank()
                ) {
                    importBusy = true
                    importStatus = ""
                    st.importMarketPlugin(importSource) { out ->
                        importBusy = false
                        importStatus = out.body.ifBlank { out.step }
                        if (out.ok) showImport = false
                    }
                }
            },
            dismissButton = {
                OutlineBtn(tr("cancel")) { if (!importBusy) showImport = false }
            }
        )
    }
}

/**
 * 16 Skills — Manage `SKILL.md` skills with live enable switches and creation dialog.
 */
@Composable
fun SkillsScreen(st: AppState) {
    val skin = LocalSkin.current
    val zh = LocalLang.current != "en"
    var showCreate by remember { mutableStateOf(false) }
    var name by remember { mutableStateOf("") }
    var desc by remember { mutableStateOf("") }
    var body by remember { mutableStateOf("") }
    var showSdkImport by remember { mutableStateOf(false) }
    var sdkSource by remember { mutableStateOf("") }
    var reviewingSdk by remember { mutableStateOf<com.dra.app.harness.InstalledSdkSkill?>(null) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(skin.paper)
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        TopBar(
            title = tr("skills"),
            leftIcon = Lu.ArrowLeft,
            onLeft = { st.popBack() },
            rightIcon = Lu.Plus,
            rightSolid = true,
            onRight = { showCreate = true }
        )

        LazyColumn(
            modifier = Modifier.weight(1f).padding(horizontal = 16.dp),
            contentPadding = PaddingValues(top = 8.dp, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            item("sdk_ecosystem_header") {
                WarmCard(accentBorder = true) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Lu.Package, contentDescription = null, tint = skin.accent, modifier = Modifier.size(16.dp))
                        Txt(
                            value = if (zh) "Skill SDK 扩展包 (${st.sdkSkills.size})" else "Skill SDK Packages (${st.sdkSkills.size})",
                            style = T.capBold,
                            color = skin.ink,
                            modifier = Modifier.weight(1f)
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    Txt(
                        value = if (zh) "通过 drawork-skill.json 注册自定义 Python / Node 工具与权限声明，支持 .zip 导入与本地模板导出。"
                        else "Bundle custom Python/Node tools, permissions & ResultVerifier rules via drawork-skill.json or .zip.",
                        style = T.micro,
                        color = skin.sub
                    )
                    Spacer(Modifier.height(8.dp))
                    Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Pill(if (zh) "+ 导入 SDK (.zip/JSON)" else "+ Import SDK", skin.accent, skin.on) { showSdkImport = true }
                        Pill(if (zh) "体验示例包" else "Sample SDK", skin.accentSoft, skin.accent) { st.installSampleSdkSkill() }
                        Pill(if (zh) "导出模板 .zip" else "Export Template", skin.card2, skin.ink) { st.exportSampleSdkToWorkspace() }
                    }
                }
            }

            items(st.sdkSkills, key = { "sdk_${it.manifest.id}" }) { pkg ->
                WarmCard {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Column(Modifier.weight(1f)) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Txt(value = pkg.displayName(zh), style = T.bodyBold, color = skin.ink, modifier = Modifier.weight(1f, fill = false))
                                Pill("SDK v${pkg.manifest.version}", skin.accentSoft, skin.accent)
                            }
                            Txt(
                                value = "${pkg.manifest.author} · ${pkg.manifest.tools.size} " + (if (zh) "个自定义工具" else "custom tool(s)"),
                                style = T.micro,
                                color = skin.faint
                            )
                        }
                        if (!pkg.permissionsReviewed) {
                            Pill(if (zh) "审查权限" else "Review", skin.warn.copy(0.16f), skin.warn) { reviewingSdk = pkg }
                        } else {
                            Switch(checked = pkg.enabled, onCheckedChange = { st.toggleSdkSkill(pkg.manifest.id, it) })
                        }
                    }
                    Spacer(Modifier.height(4.dp))
                    Txt(value = pkg.displayDescription(zh), style = T.cap, color = skin.sub)
                    Spacer(Modifier.height(6.dp))
                    Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        pkg.manifest.permissions.forEach { p -> Pill(p, skin.card2, skin.sub) }
                        pkg.manifest.tools.forEach { t -> Pill(t.name, skin.ok.copy(0.12f), skin.ok) }
                    }
                    Spacer(Modifier.height(6.dp))
                    OutlineBtn(tr("delete"), fg = skin.bad, height = 30.dp) { st.deleteSdkSkill(pkg.manifest.id) }
                }
            }

            items(st.skills, key = { it.id }) { sk ->
                WarmCard {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Txt(value = sk.displayName(zh), style = T.bodyBold, color = skin.ink)
                            Txt(value = sk.source, style = T.micro, color = skin.faint)
                        }
                        Switch(checked = sk.enabled, onCheckedChange = { st.toggleSkill(sk.id, it) })
                    }
                    Spacer(Modifier.height(4.dp))
                    Txt(value = sk.displayDescription(zh), style = T.cap, color = skin.sub)
                    if (sk.source == "local") {
                        Spacer(Modifier.height(8.dp))
                        OutlineBtn(tr("delete"), fg = skin.bad, height = 32.dp) { st.deleteSkill(sk.id) }
                    }
                }
            }
        }
    }

    if (showCreate) {
        AlertDialog(
            onDismissRequest = { showCreate = false },
            containerColor = skin.card,
            title = { Txt(value = tr("add_skill"), style = T.h2, color = skin.ink) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    WarmInput(value = name, onValueChange = { name = it }, placeholder = "Skill name")
                    WarmInput(value = desc, onValueChange = { desc = it }, placeholder = "When to use")
                    WarmInput(value = body, onValueChange = { body = it }, placeholder = "SKILL.md instructions", singleLine = false)
                }
            },
            confirmButton = {
                SolidBtn("Save") {
                    if (name.isNotBlank()) {
                        st.saveCustomSkill(name, desc, body)
                        name = ""; desc = ""; body = ""
                        showCreate = false
                    }
                }
            },
            dismissButton = { OutlineBtn(tr("cancel")) { showCreate = false } }
        )
    }

    if (showSdkImport) {
        AlertDialog(
            onDismissRequest = { showSdkImport = false },
            containerColor = skin.card,
            title = { Txt(value = if (zh) "导入 Skill SDK 扩展包" else "Import Skill SDK Package", style = T.h2, color = skin.ink) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Txt(
                        value = if (zh) "输入工作区内的 `.zip` / `drawork-skill.json` 相对路径、直链 URL，或直接粘贴 Manifest JSON。" else "Enter workspace `.zip` / `drawork-skill.json` path, URL, or paste manifest JSON.",
                        style = T.micro,
                        color = skin.sub
                    )
                    WarmInput(
                        value = sdkSource,
                        onValueChange = { sdkSource = it },
                        placeholder = "drawork-skill-template.zip / https://...",
                        singleLine = false
                    )
                }
            },
            confirmButton = {
                SolidBtn(if (zh) "导入" else "Import", enabled = sdkSource.isNotBlank()) {
                    st.importSdkPackageFromManifestOrUri(sdkSource)
                    sdkSource = ""
                    showSdkImport = false
                }
            },
            dismissButton = { OutlineBtn(tr("cancel")) { showSdkImport = false } }
        )
    }

    reviewingSdk?.let { pkg ->
        AlertDialog(
            onDismissRequest = { reviewingSdk = null },
            containerColor = skin.card,
            title = { Txt(value = if (zh) "审核 Skill SDK 权限声明" else "Review Skill SDK Permissions", style = T.h2, color = skin.ink) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Txt(value = "${pkg.displayName(zh)} (v${pkg.manifest.version})", style = T.bodyBold, color = skin.ink)
                    Txt(value = pkg.displayDescription(zh), style = T.cap, color = skin.sub)
                    Txt(
                        value = (if (zh) "声明权限：" else "Declared scopes: ") + pkg.manifest.permissions.joinToString(", "),
                        style = T.microBold,
                        color = skin.warn
                    )
                    Txt(
                        value = (if (zh) "注册工具：" else "Tools: ") + pkg.manifest.tools.joinToString(", ") { "${it.name} (${it.runtime})" },
                        style = T.mono,
                        color = skin.ink2
                    )
                }
            },
            confirmButton = {
                SolidBtn(if (zh) "同意并启用" else "Approve & Enable") {
                    st.toggleSdkSkill(pkg.manifest.id, enabled = true, markReviewed = true)
                    reviewingSdk = null
                }
            },
            dismissButton = { OutlineBtn(tr("cancel")) { reviewingSdk = null } }
        )
    }
}

/**
 * 17 MCP — Live JSON-RPC 2.0 MCP server configuration, discovery (`tools/list`), and toggles.
 */
@Composable
fun McpScreen(st: AppState) {
    val skin = LocalSkin.current
    val zh = LocalLang.current != "en"
    var showAdd by remember { mutableStateOf(false) }
    var name by remember { mutableStateOf("") }
    var url by remember { mutableStateOf("") }
    val existingIds = remember(st.mcpServers) { st.mcpServers.map { it.config.id }.toSet() }
    val missingPresets = remember(existingIds) {
        com.dra.app.harness.McpManager.OFFLINE_PRESETS.filter { it.id !in existingIds }
    }
    val missingRemotePresets = remember(existingIds) {
        com.dra.app.harness.McpManager.REMOTE_QUICK_PRESETS.filter { it.id !in existingIds }
    }
    val readyCount = st.mcpServers.count { it.status == "ready" && it.config.enabled }
    val readyTools = st.mcpServers.filter { it.status == "ready" && it.config.enabled }.sumOf { it.tools.size }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(skin.paper)
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        TopBar(
            title = tr("mcp_servers"),
            leftIcon = Lu.ArrowLeft,
            onLeft = { st.popBack() },
            rightIcon = Lu.Plus,
            rightSolid = true,
            onRight = { showAdd = true }
        )

        LazyColumn(
            modifier = Modifier.weight(1f).padding(horizontal = 16.dp),
            contentPadding = PaddingValues(top = 8.dp, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            item("mcp_summary") {
                WarmCard(accentBorder = readyCount > 0) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        SoftIconBadge(
                            icon = Lu.Blocks,
                            tint = if (readyCount > 0) skin.ok else skin.accent,
                            bg = if (readyCount > 0) skin.ok.copy(alpha = 0.14f) else skin.accentSoft
                        )
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Txt(
                                value = if (zh) "$readyCount 个服务就绪 · $readyTools 个可用工具" else "$readyCount ready · $readyTools tools active",
                                style = T.bodyBold,
                                color = skin.ink
                            )
                        }
                    }
                    if (missingPresets.isNotEmpty()) {
                        Spacer(Modifier.height(10.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
                            missingPresets.forEach { preset ->
                                Pill(
                                    text = "+ ${preset.id}",
                                    bg = skin.accentSoft,
                                    fg = skin.accent
                                ) { st.addLocalMcpPreset(preset.id) }
                            }
                        }
                    }
                    if (missingRemotePresets.isNotEmpty()) {
                        Spacer(Modifier.height(10.dp))
                        Txt(value = if (zh) "一键接入热门远程 MCP" else "Quick-Connect Remote MCP", style = T.microBold, color = skin.sub)
                        Spacer(Modifier.height(6.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
                            missingRemotePresets.forEach { preset ->
                                Pill(
                                    text = "+ ${preset.name}",
                                    bg = skin.card2,
                                    fg = skin.ink,
                                    border = skin.hair
                                ) { st.addLocalMcpPreset(preset.id) }
                            }
                        }
                    }
                }
            }
            if (st.mcpServers.isEmpty()) {
                item {
                    WarmCard {
                        Txt(value = tr("mcp_empty"), style = T.cap, color = skin.sub)
                    }
                }
            }
            items(st.mcpServers, key = { it.config.id }) { ms ->
                WarmCard {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Pill(
                                    text = if (ms.config.transport == "local") "LOCAL" else "HTTP",
                                    bg = if (ms.config.transport == "local") skin.accentSoft else skin.card2,
                                    fg = if (ms.config.transport == "local") skin.accent else skin.sub
                                )
                                Txt(value = ms.config.name, style = T.bodyBold, color = skin.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            Spacer(Modifier.height(2.dp))
                            Txt(value = ms.config.url, style = T.micro, color = skin.faint)
                        }
                        Switch(checked = ms.config.enabled, onCheckedChange = { st.toggleMcpServer(ms.config.id, it) })
                    }
                    Spacer(Modifier.height(6.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Pill(
                            text = "${ms.status} (${ms.tools.size} tools)",
                            bg = if (ms.status == "ready") skin.ok.copy(0.15f) else if (ms.status == "error") skin.bad.copy(0.15f) else skin.card2,
                            fg = if (ms.status == "ready") skin.ok else if (ms.status == "error") skin.bad else skin.sub
                        )
                        Spacer(Modifier.weight(1f))
                        SolidBtn(if (ms.status == "ready") (if (zh) "刷新" else "Refresh") else tr("connect"), height = 34.dp) {
                            st.connectMcpServer(ms.config.id)
                        }
                        OutlineBtn(tr("delete"), fg = skin.bad, height = 34.dp) { st.removeMcpServer(ms.config.id) }
                    }
                    if (ms.error.isNotBlank()) {
                        Spacer(Modifier.height(6.dp))
                        Txt(value = ms.error, style = T.micro, color = skin.bad)
                    }
                    if (ms.tools.isNotEmpty()) {
                        Spacer(Modifier.height(6.dp))
                        QuoteCard {
                            Txt(value = ms.tools.joinToString(", ") { it.name }, style = T.mono, color = skin.sub)
                        }
                    }
                }
            }
        }
    }

    if (showAdd) {
        AlertDialog(
            onDismissRequest = { showAdd = false },
            containerColor = skin.card,
            title = { Txt(value = tr("add_mcp"), style = T.h2, color = skin.ink) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    WarmInput(value = name, onValueChange = { name = it }, placeholder = "Server name")
                    WarmInput(value = url, onValueChange = { url = it }, placeholder = "https://.../mcp")
                }
            },
            confirmButton = {
                SolidBtn("Add") {
                    if (url.isNotBlank()) {
                        st.addMcpServer(name, url)
                        name = ""; url = ""
                        showAdd = false
                    }
                }
            },
            dismissButton = { OutlineBtn("Cancel") { showAdd = false } }
        )
    }
}

/**
 * 18 Memory & KB — BM25 live search, `[[wikilink]]` graph edges, document ingestion, and Pin/Delete.
 */
@Composable
fun MemoryScreen(st: AppState, onImportDoc: () -> Unit) {
    val skin = LocalSkin.current
    var query by remember { mutableStateOf("") }
    var viewMode by remember { mutableStateOf("cards") } // "cards" | "graph"
    var showAdd by remember { mutableStateOf(false) }
    var title by remember { mutableStateOf("") }
    var content by remember { mutableStateOf("") }

    val displayed = remember(st.memories, query) {
        if (query.isBlank()) st.memories.map { it to 0.0 }
        else st.app.memory.searchBm25(query, limit = 30)
    }
    val edges = remember(st.memories) { st.app.memory.graphEdges() }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(skin.paper)
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        TopBar(
            title = tr("memory_kb"),
            leftIcon = Lu.ArrowLeft,
            onLeft = { st.popBack() },
            rightIcon = Lu.Plus,
            rightSolid = true,
            onRight = { showAdd = true }
        )

        Column(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
            WarmInput(value = query, onValueChange = { query = it }, placeholder = "BM25 search memories & KB…")
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Pill(tr("cards_view"), if (viewMode == "cards") skin.btn else skin.card2, if (viewMode == "cards") skin.on else skin.sub) {
                    viewMode = "cards"
                }
                Pill("${tr("graph_view")} (${edges.size})", if (viewMode == "graph") skin.btn else skin.card2, if (viewMode == "graph") skin.on else skin.sub) {
                    viewMode = "graph"
                }
                Spacer(Modifier.weight(1f))
                Pill(tr("import_kb"), skin.accentSoft, skin.accent, onClick = onImportDoc)
            }
        }

        if (viewMode == "graph") {
            LazyColumn(
                modifier = Modifier.weight(1f).padding(horizontal = 16.dp),
                contentPadding = PaddingValues(top = 8.dp, bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (edges.isEmpty()) {
                    item {
                        WarmCard {
                            Txt(value = "No [[wikilink]] connections yet. Reference another note with [[Title]] inside any memory.", style = T.cap, color = skin.sub)
                        }
                    }
                }
                items(edges) { (from, to, kind) ->
                    WarmCard {
                        Txt(value = "$from  →  [[$to]]", style = T.bodyBold, color = if (kind == "linked") skin.ink else skin.sub)
                        Txt(value = kind, style = T.micro, color = if (kind == "linked") skin.ok else skin.faint)
                    }
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier.weight(1f).padding(horizontal = 16.dp),
                contentPadding = PaddingValues(top = 8.dp, bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (displayed.isEmpty()) {
                    item { WarmCard { Txt(value = "No memories stored yet.", style = T.cap, color = skin.sub) } }
                }
                items(displayed, key = { it.first.id }) { (mem, score) ->
                    WarmCard(accentBorder = mem.pinned) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Txt(value = mem.title, style = T.bodyBold, color = skin.ink, modifier = Modifier.weight(1f))
                            if (score > 0.0) {
                                Pill(text = "%.2f".format(score), bg = skin.accentSoft, fg = skin.accent)
                                Spacer(Modifier.width(6.dp))
                            }
                            OutlineBtn(if (mem.pinned) "Unpin" else "Pin", height = 30.dp) { st.toggleMemoryPin(mem.id) }
                        }
                        Spacer(Modifier.height(6.dp))
                        Txt(value = mem.content, style = T.cap, color = skin.sub)
                        Spacer(Modifier.height(8.dp))
                        Row {
                            Pill(text = mem.source, bg = skin.card2, fg = skin.faint)
                            Spacer(Modifier.weight(1f))
                            OutlineBtn(tr("delete"), fg = skin.bad, height = 30.dp) { st.deleteMemory(mem.id) }
                        }
                    }
                }
            }
        }
    }

    if (showAdd) {
        AlertDialog(
            onDismissRequest = { showAdd = false },
            containerColor = skin.card,
            title = { Txt(value = tr("add_memory"), style = T.h2, color = skin.ink) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    WarmInput(value = title, onValueChange = { title = it }, placeholder = "Title")
                    WarmInput(value = content, onValueChange = { content = it }, placeholder = "Content (supports [[wikilinks]])", singleLine = false)
                }
            },
            confirmButton = {
                SolidBtn("Save") {
                    if (content.isNotBlank()) {
                        st.saveMemory(title, content, pinned = false)
                        title = ""; content = ""
                        showAdd = false
                    }
                }
            },
            dismissButton = { OutlineBtn("Cancel") { showAdd = false } }
        )
    }
}
