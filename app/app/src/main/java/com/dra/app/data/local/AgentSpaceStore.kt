package com.dra.app.data.local

import android.content.Context
import com.dra.app.harness.HarnessCore
import com.dra.app.harness.JsonCodec
import java.io.File

data class SpaceItem(
    val id: String,
    val title: String,
    val meta: String = "",
    val done: Boolean = false
)

data class AgentSpace(
    val id: String,
    val title: String,
    val subtitle: String,
    val kind: String = "tracker", // "tracker" | "research" | "workflow"
    val badge: String = "追踪",
    val linkedSessionId: String = "",
    val previewPath: String = "",
    val pinned: Boolean = false,
    val updatedAt: Long = System.currentTimeMillis(),
    val items: List<SpaceItem> = emptyList()
)

/**
 * Persistent Spaces store under `<filesDir>/spaces/spaces.json`:
 * backs Muse-style dynamic Spaces, interactive trackers, and AI-linked boards.
 */
class AgentSpaceStore(baseDir: File) {
    constructor(ctx: Context) : this(ctx.filesDir)

    private val file = File(baseDir, "spaces/spaces.json").apply { parentFile?.mkdirs() }
    private val lock = Any()
    private val list = ArrayList<AgentSpace>()

    init {
        load()
    }

    private fun seedDefaults() {
        val now = System.currentTimeMillis()
        list.addAll(
            listOf(
                AgentSpace(
                    id = "space_daily_focus",
                    title = "今日推进空间",
                    subtitle = "追踪关键待办、AI 拆解结论与工作区交付进度",
                    kind = "tracker",
                    badge = "Beta · 看板",
                    pinned = true,
                    updatedAt = now,
                    items = listOf(
                        SpaceItem("si_1", "拍照或上传截图让智体自动识别重点", "支持多模态读图", false),
                        SpaceItem("si_2", "拆解高耗时调研任务并开启实时进度追踪", "支持后台与锁屏状态栏", false),
                        SpaceItem("si_3", "复核文件写入与命令执行审批记录", "守护模式可控", false)
                    )
                ),
                AgentSpace(
                    id = "space_research_desk",
                    title = "全网研报与视频拆解台",
                    subtitle = "汇总视频链接分析、多子代理检索与导出文档成果",
                    kind = "research",
                    badge = "多代理",
                    updatedAt = now - 60_000L,
                    items = listOf(
                        SpaceItem("si_4", "粘贴 B站 / YouTube / 抖音链接生成结构化报告", "video_analyze", false),
                        SpaceItem("si_5", "导出 Markdown / Word / PDF 到工作区", "export_file", false)
                    )
                )
            )
        )
    }

    private fun load() = synchronized(lock) {
        list.clear()
        if (!file.isFile) {
            // Do not auto-seed a Kanban board onto clean DraAgent launches;
            // task/space cards are created cleanly on explicit user or agent request.
            save()
            return
        }
        val arr = JsonCodec.parseList(runCatching { file.readText() }.getOrDefault("[]"))
        for (raw in arr) {
            val m = raw as? Map<*, *> ?: continue
            val id = HarnessCore.mapStr(m, "id")
            if (id.isBlank()) continue
            val items = (m["items"] as? List<*>)?.mapNotNull { ir ->
                val im = ir as? Map<*, *> ?: return@mapNotNull null
                val iid = HarnessCore.mapStr(im, "id")
                val title = HarnessCore.mapStr(im, "title")
                if (iid.isBlank() || title.isBlank()) return@mapNotNull null
                SpaceItem(
                    id = iid,
                    title = title,
                    meta = HarnessCore.mapStr(im, "meta"),
                    done = HarnessCore.mapBool(im, "done", false)
                )
            }.orEmpty()
                list.add(
                    AgentSpace(
                        id = id,
                        title = HarnessCore.mapStr(m, "title", "未命名空间"),
                        subtitle = HarnessCore.mapStr(m, "subtitle"),
                        kind = HarnessCore.mapStr(m, "kind", "tracker"),
                        badge = HarnessCore.mapStr(m, "badge", "空间"),
                        linkedSessionId = HarnessCore.mapStr(m, "linkedSessionId"),
                        previewPath = HarnessCore.mapStr(m, "previewPath"),
                        pinned = HarnessCore.mapBool(m, "pinned", false),
                        updatedAt = (m["updatedAt"] as? Number)?.toLong() ?: System.currentTimeMillis(),
                        items = items
                    )
                )
            }
            if (list.isNotEmpty() && list.all { it.id == "space_daily_focus" || it.id == "space_research_desk" }) {
                list.clear()
                save()
            }
        }

    private fun save() {
        val raw = list.map { sp ->
            linkedMapOf(
                "id" to sp.id,
                "title" to sp.title,
                "subtitle" to sp.subtitle,
                "kind" to sp.kind,
                "badge" to sp.badge,
                "linkedSessionId" to sp.linkedSessionId,
                "previewPath" to sp.previewPath,
                "pinned" to sp.pinned,
                "updatedAt" to sp.updatedAt,
                "items" to sp.items.map { it ->
                    linkedMapOf(
                        "id" to it.id,
                        "title" to it.title,
                        "meta" to it.meta,
                        "done" to it.done
                    )
                }
            )
        }
        runCatching { file.writeText(JsonCodec.write(raw)) }
    }

    fun list(): List<AgentSpace> = synchronized(lock) {
        list.sortedWith(compareByDescending<AgentSpace> { it.pinned }.thenByDescending { it.updatedAt })
    }

    fun create(
        title: String,
        subtitle: String,
        kind: String = "tracker",
        badge: String = "看板",
        itemTitles: List<String> = emptyList(),
        linkedSessionId: String = ""
    ): AgentSpace = synchronized(lock) {
        val now = System.currentTimeMillis()
        val sp = AgentSpace(
            id = "space_${now.toString(36)}",
            title = title.trim().ifBlank { "新空间" },
            subtitle = subtitle.trim().ifBlank { "由智体协同维护的交互空间" },
            kind = kind,
            badge = badge,
            linkedSessionId = linkedSessionId,
            updatedAt = now,
            items = itemTitles.mapIndexedNotNull { idx, text ->
                val clean = text.trim()
                if (clean.isBlank()) null
                else SpaceItem(id = "si_${now}_${idx}", title = clean, done = false)
            }
        )
        list.add(0, sp)
        save()
        sp
    }

    fun toggleItem(spaceId: String, itemId: String): List<AgentSpace> = synchronized(lock) {
        val idx = list.indexOfFirst { it.id == spaceId }
        if (idx >= 0) {
            val sp = list[idx]
            val nextItems = sp.items.map { if (it.id == itemId) it.copy(done = !it.done) else it }
            list[idx] = sp.copy(items = nextItems, updatedAt = System.currentTimeMillis())
            save()
        }
        list()
    }

    fun addItem(spaceId: String, title: String, meta: String = ""): List<AgentSpace> = synchronized(lock) {
        val clean = title.trim()
        if (clean.isBlank()) return@synchronized list()
        val idx = list.indexOfFirst { it.id == spaceId }
        if (idx >= 0) {
            val sp = list[idx]
            val item = SpaceItem(id = "si_${System.currentTimeMillis().toString(36)}", title = clean, meta = meta, done = false)
            list[idx] = sp.copy(items = sp.items + item, updatedAt = System.currentTimeMillis())
            save()
        }
        list()
    }

    fun bindSession(spaceId: String, sessionId: String, previewPath: String = ""): List<AgentSpace> = synchronized(lock) {
        val idx = list.indexOfFirst { it.id == spaceId }
        if (idx >= 0) {
            val sp = list[idx]
            list[idx] = sp.copy(
                linkedSessionId = sessionId.ifBlank { sp.linkedSessionId },
                previewPath = previewPath.ifBlank { sp.previewPath },
                updatedAt = System.currentTimeMillis()
            )
            save()
        }
        list()
    }

    fun delete(spaceId: String): List<AgentSpace> = synchronized(lock) {
        list.removeAll { it.id == spaceId }
        save()
        list()
    }
}
