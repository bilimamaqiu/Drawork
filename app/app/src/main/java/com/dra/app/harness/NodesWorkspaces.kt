package com.dra.app.harness

import android.content.ContentResolver
import android.content.ContentValues
import android.content.Context
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.DocumentsContract
import android.provider.MediaStore
import java.io.File

/**
 * Unified path node abstraction across both app-private workspaces (`FileNode`)
 * and user-granted external SAF folder trees (`DocNode`).
 */
interface FsNode {
    val label: String
    fun exists(): Boolean
    fun isDir(): Boolean
    fun size(): Long
    fun text(): String?
    fun bytes(): ByteArray?
    fun put(text: String, append: Boolean): Boolean
    fun putBytes(b: ByteArray, append: Boolean): Boolean
    fun delete(): Boolean
    fun nameOf(): String
    fun parent(): FsNode?
    fun ensureDir(): Boolean
    fun create(name: String, dir: Boolean): FsNode?
    fun kids(): List<FsNode>
    fun child(name: String): FsNode?
    fun moveTo(target: FsNode, overwrite: Boolean): Boolean
    fun walkFiles(): List<FsNode>
}

class FileNode(private val root: File, val rel: String, private val prefix: String) : FsNode {
    private fun f(): File? = HarnessCore.inside(root, rel)

    override val label: String get() = HarnessCore.label(prefix, rel)
    override fun exists(): Boolean = f()?.exists() == true
    override fun isDir(): Boolean = f()?.isDirectory == true
    override fun size(): Long = try { f()?.length() ?: -1L } catch (_: Exception) { -1L }

    override fun text(): String? = try {
        val x = f() ?: return null
        if (!x.isFile) null else String(x.readBytes(), Charsets.UTF_8)
    } catch (_: Exception) { null }

    override fun bytes(): ByteArray? = try {
        val x = f() ?: return null
        if (!x.isFile) null else x.readBytes()
    } catch (_: Exception) { null }

    override fun put(text: String, append: Boolean): Boolean = putBytes(text.toByteArray(Charsets.UTF_8), append)

    override fun putBytes(b: ByteArray, append: Boolean): Boolean {
        val x = f() ?: return false
        if (x.isDirectory) return false
        return try {
            val p = x.parentFile
            if (p != null && !p.isDirectory && !p.mkdirs()) return false
            if (append && x.isFile) x.appendBytes(b) else x.writeBytes(b)
            x.isFile
        } catch (_: Exception) { false }
    }

    override fun delete(): Boolean = try {
        val x = f() ?: return false
        x.exists() && x.deleteRecursively() && !x.exists()
    } catch (_: Exception) { false }

    override fun nameOf(): String = HarnessCore.nameOf(rel)

    override fun parent(): FsNode? {
        val n = HarnessCore.norm(rel)
        if (n.isEmpty()) return null
        val p = n.substringBeforeLast('/', "")
        return FileNode(root, p, prefix)
    }

    override fun ensureDir(): Boolean {
        val x = f() ?: return false
        if (x.isDirectory) return true
        if (x.isFile) return false
        return try { x.mkdirs(); x.isDirectory } catch (_: Exception) { false }
    }

    override fun create(name: String, dir: Boolean): FsNode? {
        if (HarnessCore.badName(name)) return null
        if (!ensureDir()) return null
        val sub = child(name) ?: return null
        val sf = (sub as FileNode).f() ?: return null
        return try {
            val ok = if (dir) (sf.isDirectory || sf.mkdirs()) else (sf.isFile || sf.createNewFile())
            if (ok) sub else null
        } catch (_: Exception) { null }
    }

    override fun kids(): List<FsNode> {
        val x = f() ?: return emptyList()
        if (!x.isDirectory) return emptyList()
        val base = HarnessCore.norm(rel)
        return (x.listFiles() ?: emptyArray())
            .filter { it.name != ".drawork" && !it.name.startsWith("._") }
            .sortedWith(compareBy<File> { !it.isDirectory }.thenBy { it.name.lowercase() })
            .mapNotNull {
                val r = if (base.isEmpty()) it.name else "$base/${it.name}"
                if (HarnessCore.inside(root, r) != null) FileNode(root, r, prefix) else null
            }
    }

    override fun child(name: String): FsNode? {
        if (HarnessCore.badName(name)) return null
        val base = HarnessCore.norm(rel)
        val r = if (base.isEmpty()) name else "$base/$name"
        return if (HarnessCore.inside(root, r) != null) FileNode(root, r, prefix) else null
    }

    override fun moveTo(target: FsNode, overwrite: Boolean): Boolean {
        val src = f() ?: return false
        if (!src.exists()) return false
        if (target is FileNode) {
            val dst = target.f() ?: return false
            val srcCanon = runCatching { src.canonicalFile }.getOrDefault(src.absoluteFile)
            val dstCanon = runCatching { dst.canonicalFile }.getOrDefault(dst.absoluteFile)
            // Identical path (`./a.txt -> a.txt`): no-op success instead of deleting source!
            // Note: on case-insensitive FS (Android FUSE / Windows), canonicalFile resolves `report.txt`
            // to existing `Report.txt`, so require exact `src.name == dst.name` before treating as no-op.
            if (srcCanon.path == dstCanon.path && src.name == dst.name) return true
            // Case-only rename on case-insensitive /sdcard FUSE (`Foo.txt -> foo.txt`): 2-step rename via temp sibling.
            val sameCaseInsensitive = srcCanon.parentFile?.path.equals(dstCanon.parentFile?.path, ignoreCase = false) &&
                srcCanon.name.equals(dstCanon.name, ignoreCase = true)
            if (sameCaseInsensitive) {
                val tmp = File(src.parentFile, ".dra_rename_${System.nanoTime()}_${src.name}")
                return if (src.renameTo(tmp)) {
                    if (dst.exists()) {
                        if (!overwrite || !dst.deleteRecursively()) {
                            runCatching { tmp.renameTo(src) }
                            return false
                        }
                    }
                    if (tmp.renameTo(dst)) true
                    else {
                        runCatching { tmp.renameTo(src) }
                        false
                    }
                } else false
            }
            if (dst.exists()) {
                if (!overwrite) return false
                if (!dst.deleteRecursively()) return false
            }
            dst.parentFile?.mkdirs()
            if (src.renameTo(dst)) return true
            return try {
                src.copyRecursively(dst, overwrite = true) && src.deleteRecursively()
            } catch (_: Exception) { false }
        }
        if (target.exists() && !overwrite) return false
        if (isDir()) return false
        val raw = bytes() ?: return false
        return target.putBytes(raw, append = false) && delete()
    }

    override fun walkFiles(): List<FsNode> {
        val out = ArrayList<FsNode>()
        fun dfs(n: FsNode) {
            for (k in n.kids()) {
                // Never index dotfiles including `.env*` secrets during `search_text` / workspace walks
                if (k.nameOf().startsWith(".")) continue
                if (k.isDir()) {
                    if (k.nameOf() !in setOf("node_modules", ".git", "build", "__pycache__")) dfs(k)
                } else {
                    out.add(k)
                }
            }
        }
        dfs(this)
        return out
    }

    fun rawFile(): File? = f()
}

class DocKit(private val ctx: Context, private val treeUri: String, private val prefix: String) {
    internal val resolver: ContentResolver get() = ctx.contentResolver

    fun root(): Uri? = try {
        if (treeUri.isBlank()) null else Uri.parse(treeUri).takeIf { u ->
            resolver.persistedUriPermissions.any { it.uri.toString() == u.toString() }
        }
    } catch (_: Exception) { null }

    fun at(rel: String): FsNode? {
        val s = HarnessCore.norm(rel)
        if (s.split('/').any { it == ".." }) return null
        return if (root() == null) null else DocNode(this, s)
    }

    fun label(rel: String): String = HarnessCore.label(prefix, rel)

    internal fun join(a: String, b: String): String {
        val base = HarnessCore.norm(a); val n = HarnessCore.norm(b)
        return if (base.isEmpty()) n else if (n.isEmpty()) base else "$base/$n"
    }

    internal fun kidsOf(root: Uri, dir: Uri): Uri = DocumentsContract.buildChildDocumentsUriUsingTree(
        root, if (dir == root) DocumentsContract.getTreeDocumentId(root) else DocumentsContract.getDocumentId(dir)
    )

    internal fun asDocument(root: Uri, u: Uri): Uri =
        if (u.pathSegments.size == 2 && u.pathSegments[0] == "tree")
            DocumentsContract.buildDocumentUriUsingTree(root, DocumentsContract.getTreeDocumentId(root)) else u

    internal fun resolve(rel: String): Pair<Uri, Boolean>? {
        val r = root() ?: return null
        val seg = HarnessCore.norm(rel).split('/').filter { it.isNotEmpty() && it != "." }
        if (seg.isEmpty()) return r to true
        if (seg.any { it == ".." }) return null
        var dir = r
        for (i in seg.indices) {
            val hit = findChild(r, dir, seg[i]) ?: return null
            if (i == seg.size - 1) return hit
            if (!hit.second) return null
            dir = hit.first
        }
        return null
    }

    internal fun findChild(root: Uri, dir: Uri, name: String): Pair<Uri, Boolean>? = try {
        resolver.query(
            kidsOf(root, dir),
            arrayOf(
                DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                DocumentsContract.Document.COLUMN_MIME_TYPE
            ), null, null, null
        )?.use { c ->
            val iId = c.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
            val iName = c.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
            val iMime = c.getColumnIndex(DocumentsContract.Document.COLUMN_MIME_TYPE)
            var hit: Pair<Uri, Boolean>? = null
            while (hit == null && c.moveToNext()) {
                if (iId >= 0 && iName >= 0 && name == c.getString(iName)) {
                    hit = DocumentsContract.buildDocumentUriUsingTree(root, c.getString(iId)) to
                        (iMime >= 0 && DocumentsContract.Document.MIME_TYPE_DIR == c.getString(iMime))
                }
            }
            hit
        }
    } catch (_: Exception) { null }

    internal fun listChildren(dir: Uri, rel: String): List<FsNode> {
        val r = root() ?: return emptyList()
        val out = ArrayList<Pair<String, Boolean>>()
        try {
            resolver.query(
                kidsOf(r, dir),
                arrayOf(
                    DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                    DocumentsContract.Document.COLUMN_MIME_TYPE
                ), null, null, null
            )?.use { c ->
                val iName = c.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                val iMime = c.getColumnIndex(DocumentsContract.Document.COLUMN_MIME_TYPE)
                while (c.moveToNext()) {
                    val nm = if (iName >= 0) c.getString(iName) else null
                    val mime = if (iMime >= 0) c.getString(iMime) else null
                    if (!nm.isNullOrBlank()) out.add(nm to (DocumentsContract.Document.MIME_TYPE_DIR == mime))
                }
            }
        } catch (e: Exception) {
            DraLog.w("NodesWorkspaces", "Failed listing SAF children for '$rel'", e)
        }
        return out
            .sortedWith(compareBy<Pair<String, Boolean>> { !it.second }.thenBy { it.first.lowercase() })
            .map { DocNode(this, join(rel, it.first)) }
    }

    internal fun ensureDirAt(rel: String): Uri? {
        val r = root() ?: return null
        val seg = HarnessCore.norm(rel).split('/').filter { it.isNotEmpty() && it != "." }
        var cur = asDocument(r, r)
        for (s in seg) {
            val hit = findChild(r, cur, s)
            cur = if (hit != null) {
                if (!hit.second) return null
                hit.first
            } else {
                DocumentsContract.createDocument(resolver, cur, DocumentsContract.Document.MIME_TYPE_DIR, s)
                    ?: return null
            }
        }
        return cur
    }
}

class DocNode(private val kit: DocKit, private val rel: String) : FsNode {
    override val label: String get() = kit.label(rel)
    override fun exists(): Boolean = kit.resolve(rel) != null
    override fun isDir(): Boolean = kit.resolve(rel)?.second == true

    override fun size(): Long {
        val (u, isD) = kit.resolve(rel) ?: return -1L
        if (isD) return -1L
        return try {
            kit.resolver.query(u, arrayOf(DocumentsContract.Document.COLUMN_SIZE), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getLong(0) else -1L
            } ?: -1L
        } catch (_: Exception) { -1L }
    }

    override fun text(): String? = bytes()?.let { String(it, Charsets.UTF_8) }

    override fun bytes(): ByteArray? {
        val (u, isD) = kit.resolve(rel) ?: return null
        if (isD) return null
        return try {
            kit.resolver.openInputStream(u)?.use { it.readBytes() }
        } catch (_: Exception) { null }
    }

    override fun put(text: String, append: Boolean): Boolean = putBytes(text.toByteArray(Charsets.UTF_8), append)

    override fun putBytes(b: ByteArray, append: Boolean): Boolean {
        val name = nameOf()
        if (HarnessCore.badName(name)) return false
        val parentRel = HarnessCore.norm(rel).substringBeforeLast('/', "")
        val parentUri = kit.ensureDirAt(if (parentRel == HarnessCore.norm(rel)) "" else parentRel) ?: return false
        val existing = kit.findChild(kit.root() ?: return false, parentUri, name)
        val targetUri = if (existing != null) {
            if (existing.second) return false
            existing.first
        } else {
            val mime = if (name.endsWith(".json", true)) "application/json"
            else if (name.endsWith(".md", true)) "text/markdown"
            else if (name.endsWith(".csv", true)) "text/csv"
            else "application/octet-stream"
            DocumentsContract.createDocument(kit.resolver, parentUri, mime, name) ?: return false
        }
        return try {
            val mode = if (append && existing != null) "wa" else "wt"
            kit.resolver.openOutputStream(targetUri, mode)?.use { it.write(b); it.flush() } ?: return false
            true
        } catch (_: Exception) { false }
    }

    override fun delete(): Boolean {
        val (u, _) = kit.resolve(rel) ?: return false
        return try { DocumentsContract.deleteDocument(kit.resolver, u) } catch (_: Exception) { false }
    }

    override fun nameOf(): String = HarnessCore.nameOf(rel)

    override fun parent(): FsNode? {
        val n = HarnessCore.norm(rel)
        if (n.isEmpty()) return null
        val p = n.substringBeforeLast('/', "")
        return DocNode(kit, if (p == n) "" else p)
    }

    override fun ensureDir(): Boolean = kit.ensureDirAt(rel) != null

    override fun create(name: String, dir: Boolean): FsNode? {
        if (HarnessCore.badName(name)) return null
        val parentUri = kit.ensureDirAt(rel) ?: return null
        val r = kit.root() ?: return null
        val hit = kit.findChild(r, parentUri, name)
        if (hit != null) return if (hit.second == dir) DocNode(kit, kit.join(rel, name)) else null
        val mime = if (dir) DocumentsContract.Document.MIME_TYPE_DIR else "application/octet-stream"
        val created = try { DocumentsContract.createDocument(kit.resolver, parentUri, mime, name) } catch (_: Exception) { null }
        return if (created != null) DocNode(kit, kit.join(rel, name)) else null
    }

    override fun kids(): List<FsNode> {
        val (u, isD) = kit.resolve(rel) ?: return emptyList()
        if (!isD) return emptyList()
        return kit.listChildren(u, rel)
    }

    override fun child(name: String): FsNode? =
        if (HarnessCore.badName(name)) null else DocNode(kit, kit.join(rel, name))

    override fun moveTo(target: FsNode, overwrite: Boolean): Boolean {
        if (target.exists() && !overwrite) return false
        if (isDir()) return false
        val data = bytes() ?: return false
        return target.putBytes(data, append = false) && delete()
    }

    override fun walkFiles(): List<FsNode> {
        val out = ArrayList<FsNode>()
        fun dfs(n: FsNode) {
            for (k in n.kids()) {
                if (k.isDir()) dfs(k) else out.add(k)
            }
        }
        dfs(this)
        return out
    }
}

/**
 * Tracks workspace roots (app-private named workspaces + optional external SAF folder)
 * and records before/after file snapshots for unified diffs & Accept/Revert in the Files screen.
 */
data class WorkspaceInfo(
    val id: String,
    val name: String,
    val pathPrefix: String,
    val isSaf: Boolean = false,
    val safUri: String = ""
)

data class TrackedFileChange(
    val path: String,
    val status: String, // "M" modified, "A" added, "D" deleted
    val additions: Int,
    val deletions: Int,
    val diffText: String,
    val beforeContent: String?,
    val afterContent: String?,
    val accepted: Boolean = false,
    val updatedAt: Long = System.currentTimeMillis(),
    val workspaceId: String = "default"
)

class WorkspaceManager internal constructor(
    private val ctx: Context?,
    rootFilesDir: File
) {
    constructor(ctx: Context) : this(ctx, ctx.filesDir)
    internal constructor(rootFilesDir: File) : this(null, rootFilesDir)

    private val prefs = ctx?.getSharedPreferences("dra_workspaces", Context.MODE_PRIVATE)
    private val memPrefs = java.util.concurrent.ConcurrentHashMap<String, String>()
    val baseDir: File = File(rootFilesDir, "workshop").apply { if (!isDirectory) mkdirs() }
    private val wsContainer: File = File(rootFilesDir, "workspaces").apply { if (!isDirectory) mkdirs() }

    private fun prefGet(key: String, def: String): String =
        prefs?.getString(key, def) ?: memPrefs[key] ?: def

    private fun prefPut(vararg pairs: Pair<String, String?>) {
        val ed = prefs?.edit()
        for ((k, v) in pairs) {
            if (v == null) {
                memPrefs.remove(k)
                ed?.remove(k)
            } else {
                memPrefs[k] = v
                ed?.putString(k, v)
            }
        }
        ed?.apply()
    }

    private val changes = LinkedHashMap<String, TrackedFileChange>()
    private val turnChangesBySession = LinkedHashMap<String, LinkedHashMap<String, TrackedFileChange>>()
    private val scopedWs = ThreadLocal<String?>()
    private val scopedSession = ThreadLocal<String?>()
    private val scopedFullAccess = ThreadLocal<Boolean?>()

    fun <T> withScope(wsId: String?, sessionId: String? = null, fullAccess: Boolean? = null, block: () -> T): T {
        val prevWs = scopedWs.get()
        val prevSess = scopedSession.get()
        val prevFull = scopedFullAccess.get()
        if (!wsId.isNullOrBlank()) scopedWs.set(wsId)
        if (!sessionId.isNullOrBlank()) scopedSession.set(sessionId)
        if (fullAccess != null) scopedFullAccess.set(fullAccess)
        return try {
            block()
        } finally {
            scopedWs.set(prevWs)
            scopedSession.set(prevSess)
            scopedFullAccess.set(prevFull)
        }
    }

    fun isFullAccessScope(): Boolean = scopedFullAccess.get() == true || SandboxPolicy.isCurrentThreadFullAccess()

    fun currentSessionScope(): String = scopedSession.get()?.takeIf { it.isNotBlank() } ?: "main"

    fun beginTurnChanges(sessionId: String = currentSessionScope()) = synchronized(changes) {
        turnChangesBySession.getOrPut(sessionId) { LinkedHashMap() }.clear()
    }

    fun takeTurnChanges(sessionId: String = currentSessionScope()): List<TrackedFileChange> = synchronized(changes) {
        val map = turnChangesBySession[sessionId] ?: return@synchronized emptyList()
        val out = map.values.toList()
        map.clear()
        out
    }

    fun listWorkspaces(): List<WorkspaceInfo> {
        val out = ArrayList<WorkspaceInfo>()
        out.add(WorkspaceInfo("default", "workshop", "workshop"))
        val extra = JsonCodec.parseList(prefGet("extra_ws", "[]"))
        for (item in extra) {
            val m = item as? Map<*, *> ?: continue
            val id = HarnessCore.mapStr(m, "id")
            val name = HarnessCore.mapStr(m, "name")
            val saf = HarnessCore.mapStr(m, "safUri")
            if (id.isNotBlank() && name.isNotBlank()) {
                out.add(WorkspaceInfo(id, name, if (saf.isNotBlank()) name else "ws/$id", saf.isNotBlank(), saf))
            }
        }
        val legacySaf = prefGet("saf_uri", "")
        val legacyName = prefGet("saf_name", "")
        if (legacySaf.isNotBlank() && out.none { it.safUri == legacySaf }) {
            out.add(WorkspaceInfo("saf_main", legacyName.ifBlank { "Authorized Folder" }, legacyName.ifBlank { "folder" }, true, legacySaf))
        }
        return out
    }

    fun activeWorkspaceId(): String =
        scopedWs.get()?.takeIf { it.isNotBlank() } ?: prefGet("active_ws", "default")

    fun infoForWorkspace(id: String): WorkspaceInfo =
        listWorkspaces().firstOrNull { it.id == id } ?: listWorkspaces().first()

    fun dirForWorkspace(id: String): File {
        val cur = infoForWorkspace(id)
        if (cur.id == "default") return baseDir
        if (cur.isSaf) {
            resolveDirectSafDir(cur.safUri)?.let { return it }
            return File(wsContainer, cur.id).apply { if (!isDirectory) mkdirs() }
        }
        return File(wsContainer, cur.id).apply { if (!isDirectory) mkdirs() }
    }

    fun setActiveWorkspace(id: String) {
        prefPut("active_ws" to id)
    }

    fun workspaceGoal(wsId: String): String =
        prefGet("goal_${wsId.trim().ifBlank { "default" }}", "")

    fun setWorkspaceGoal(wsId: String, goal: String) {
        val key = "goal_${wsId.trim().ifBlank { "default" }}"
        prefPut(key to goal.trim().take(240))
    }

    fun addLocalWorkspace(name: String): WorkspaceInfo {
        val clean = name.trim()
        val id = "ws_" + System.currentTimeMillis().toString(36)
        val finalName = clean.ifBlank { id }
        File(wsContainer, id).mkdirs()
        val list = JsonCodec.parseList(prefGet("extra_ws", "[]")).toMutableList()
        list.add(mapOf("id" to id, "name" to finalName))
        prefPut("extra_ws" to JsonCodec.write(list), "active_ws" to id)
        return WorkspaceInfo(id, finalName, "ws/$id")
    }

    fun bindSafFolder(uri: String, displayName: String): WorkspaceInfo {
        val cleanName = displayName.ifBlank { "Authorized Folder" }
        val list = JsonCodec.parseList(prefGet("extra_ws", "[]")).mapNotNull { it as? Map<*, *> }.toMutableList()
        val existing = list.firstOrNull { HarnessCore.mapStr(it, "safUri") == uri }
        val wsId = if (existing != null) {
            HarnessCore.mapStr(existing, "id")
        } else {
            val newId = "saf_" + Integer.toHexString(uri.hashCode())
            list.add(mapOf("id" to newId, "name" to cleanName, "safUri" to uri))
            newId
        }
        if (existing != null && HarnessCore.mapStr(existing, "name") != cleanName) {
            val idx = list.indexOfFirst { HarnessCore.mapStr(it, "id") == wsId }
            if (idx >= 0) list[idx] = mapOf("id" to wsId, "name" to cleanName, "safUri" to uri)
        }
        prefPut(
            "extra_ws" to JsonCodec.write(list),
            "saf_uri" to uri,
            "saf_name" to cleanName,
            "active_ws" to wsId
        )
        return WorkspaceInfo(wsId, cleanName, cleanName, true, uri)
    }

    fun clearSafFolder(targetId: String? = null) {
        val list = JsonCodec.parseList(prefGet("extra_ws", "[]")).mapNotNull { it as? Map<*, *> }.filter { m ->
            val saf = HarnessCore.mapStr(m, "safUri")
            val id = HarnessCore.mapStr(m, "id")
            if (targetId != null) id != targetId else saf.isBlank()
        }
        val updates = ArrayList<Pair<String, String?>>()
        updates.add("extra_ws" to JsonCodec.write(list))
        val curSaf = prefGet("saf_uri", "")
        val removedCurrentLegacy = targetId == null || targetId == "saf_main" || listWorkspaces().firstOrNull { it.id == targetId }?.safUri == curSaf
        if (removedCurrentLegacy) {
            val fallbackSaf = list.firstOrNull { HarnessCore.mapStr(it, "safUri").isNotBlank() }
            if (fallbackSaf != null) {
                updates.add("saf_uri" to HarnessCore.mapStr(fallbackSaf, "safUri"))
                updates.add("saf_name" to HarnessCore.mapStr(fallbackSaf, "name"))
            } else {
                updates.add("saf_uri" to null)
                updates.add("saf_name" to null)
            }
        }
        if (activeWorkspaceId() == targetId || (targetId == null && activeInfo().isSaf) || activeWorkspaceId() == "saf_main") {
            updates.add("active_ws" to "default")
        }
        prefPut(*updates.toTypedArray())
    }

    fun resolveDirectSafDir(safUri: String): File? {
        if (safUri.isBlank()) return null
        val canDirect = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Environment.isExternalStorageManager()
        } else true
        if (!canDirect) return null
        return runCatching {
            val u = Uri.parse(safUri)
            if (u.authority != "com.android.externalstorage.documents") return null
            val docId = DocumentsContract.getTreeDocumentId(u) ?: return null
            if (!docId.startsWith("primary:", ignoreCase = true)) return null
            val rel = docId.substringAfter(':').trimStart('/')
            val root = Environment.getExternalStorageDirectory()
            val dir = if (rel.isEmpty()) root else File(root, rel)
            if (dir.isDirectory && dir.canWrite()) dir else null
        }.getOrNull()
    }

    fun activeInfo(): WorkspaceInfo {
        val id = activeWorkspaceId()
        return listWorkspaces().firstOrNull { it.id == id } ?: listWorkspaces().first()
    }

    fun activeDir(): File {
        val cur = activeInfo()
        if (cur.id == "default") return baseDir
        if (cur.isSaf) {
            resolveDirectSafDir(cur.safUri)?.let { return it }
            return File(wsContainer, cur.id).apply { if (!isDirectory) mkdirs() }
        }
        return File(wsContainer, cur.id).apply { if (!isDirectory) mkdirs() }
    }

    /** When a scoped SAF workspace has no MANAGE_EXTERNAL_STORAGE direct path, mirror changes from mirrorDir -> DocKit. */
    fun pullSafToMirrorIfNeeded() {
        val cur = activeInfo()
        if (!cur.isSaf || resolveDirectSafDir(cur.safUri) != null) return
        val c = ctx ?: return
        val mirror = File(wsContainer, cur.id).apply { if (!isDirectory) mkdirs() }
        val kit = DocKit(c, cur.safUri, cur.name)
        val rootNode = kit.at("") ?: return
        runCatching {
            for (remote in rootNode.walkFiles().take(80)) {
                val sz = remote.size()
                if (sz > 2_000_000L) continue
                val rel = remote.label.removePrefix("${cur.name}/")
                if (rel.isBlank()) continue
                val local = HarnessCore.inside(mirror, rel) ?: continue
                if (!local.exists() || local.length() != sz) {
                    val data = remote.bytes() ?: continue
                    local.parentFile?.mkdirs()
                    local.writeBytes(data)
                }
            }
        }
    }

    fun syncMirrorToSafSince(sinceMs: Long) {
        val cur = activeInfo()
        if (!cur.isSaf || resolveDirectSafDir(cur.safUri) != null) return
        val c = ctx ?: return
        val mirror = File(wsContainer, cur.id)
        if (!mirror.isDirectory) return
        val kit = DocKit(c, cur.safUri, cur.name)
        val skip = setOf(".drawork", ".git", "node_modules", "__pycache__", "build")
        fun walk(dir: File, prefix: String) {
            for (f in dir.listFiles() ?: emptyArray()) {
                if (f.name in skip) continue
                val rel = if (prefix.isEmpty()) f.name else "$prefix/${f.name}"
                if (f.isDirectory) {
                    walk(f, rel)
                } else if (f.isFile && f.lastModified() >= sinceMs - 1000L && f.length() <= 20_000_000L) {
                    runCatching { kit.at(rel)?.putBytes(f.readBytes(), append = false) }
                }
            }
        }
        walk(mirror, "")
    }

    fun rootNode(pathHint: String? = null): Pair<FsNode, String> {
        val rawTrimmed = (pathHint ?: "").trim().replace('\\', '/')
        if (isFullAccessScope()) {
            val extRoot = runCatching { Environment.getExternalStorageDirectory() }.getOrNull() ?: File("/storage/emulated/0")
            val mappedExt: Pair<File, String>? = when {
                rawTrimmed == "/sdcard" || rawTrimmed.startsWith("/sdcard/") ->
                    extRoot to rawTrimmed.removePrefix("/sdcard").trimStart('/')
                rawTrimmed == "/storage/emulated/0" || rawTrimmed.startsWith("/storage/emulated/0/") ->
                    extRoot to rawTrimmed.removePrefix("/storage/emulated/0").trimStart('/')
                rawTrimmed == "/storage/self/primary" || rawTrimmed.startsWith("/storage/self/primary/") ->
                    extRoot to rawTrimmed.removePrefix("/storage/self/primary").trimStart('/')
                rawTrimmed == "/data/local/tmp" || rawTrimmed.startsWith("/data/local/tmp/") ->
                    File("/data/local/tmp") to rawTrimmed.removePrefix("/data/local/tmp").trimStart('/')
                else -> null
            }
            if (mappedExt != null) {
                return FileNode(mappedExt.first, mappedExt.second, mappedExt.first.absolutePath) to mappedExt.second
            }
        }
        val p = HarnessCore.norm(pathHint ?: "")
        val allWs = listWorkspaces()
        val cur = activeInfo()
        // 当处于特定会话工具作用域（scopedWs 非空）时禁止通过 ws/<otherId>/ 跨工作区越权访问
        val inToolScope = !scopedWs.get().isNullOrBlank()
        val explicitWs = if (p.startsWith("ws/")) {
            val wsId = p.removePrefix("ws/").substringBefore('/')
            if (inToolScope && wsId != cur.id) null else allWs.firstOrNull { it.id == wsId }
        } else null
        val target = explicitWs ?: cur
        // Only strip workspace display-name prefix if no real directory of that name exists at workspace root
        // (prevents stripping `"app/"` from a real `app/Main.kt` inside a workspace named `"app"`).
        val targetRootDir = if (target.id == "default") baseDir else File(wsContainer, target.id)
        val prefixes = listOf("ws/${target.id}", target.pathPrefix, "saf", "workshop")
            .filter { it.isNotBlank() }
            .distinct()
        var rel = p
        var stripped = false
        for (pre in prefixes) {
            if (rel == pre) {
                rel = ""; stripped = true; break
            }
            if (rel.startsWith("$pre/")) {
                rel = rel.removePrefix("$pre/"); stripped = true; break
            }
        }
        if (!stripped && !File(targetRootDir, "workspace").exists()) {
            if (rel == "workspace") {
                rel = ""; stripped = true
            } else if (rel.startsWith("workspace/")) {
                rel = rel.removePrefix("workspace/"); stripped = true
            }
        }
        if (!stripped && target.name.isNotBlank() && !File(targetRootDir, target.name).exists()) {
            if (rel == target.name) rel = ""
            else if (rel.startsWith("${target.name}/")) rel = rel.removePrefix("${target.name}/")
        }
        if (target.isSaf) {
            resolveDirectSafDir(target.safUri)?.let { realDir ->
                return FileNode(realDir, rel, target.name) to rel
            }
            val c = ctx
            if (c != null) {
                val kit = DocKit(c, target.safUri, target.name)
                val node = kit.at(rel)
                if (node != null) return node to rel
            }
        }
        val dir = if (target.id == "default") baseDir else File(wsContainer, target.id).apply { if (!isDirectory) mkdirs() }
        return FileNode(dir, rel, target.pathPrefix) to rel
    }

    fun nodeFor(path: String): FsNode? {
        val (node, _) = rootNode(path)
        return node
    }

    /** Public Download sub-folder (`Download/Drawork/<ws>/`) visible in Mi File Manager & Google Files. */
    fun publicWorkspaceFolderName(wsId: String = activeWorkspaceId()): String {
        val info = infoForWorkspace(wsId)
        val clean = HarnessCore.safeName(info.name, "workshop").replace(Regex("\\s+"), "_")
        return clean.take(40).ifBlank { "workshop" }
    }

    fun publicRelativePathFor(pathOrRel: String, wsId: String = activeWorkspaceId()): String? {
        val (_, rel) = rootNode(pathOrRel)
        val clean = rel.trimStart('/')
        if (clean.isBlank()) return null
        val segs = clean.split('/')
        if (segs.any { it.startsWith(".") || it in setOf("node_modules", "__pycache__", "build", "checkpoints") }) return null
        return "Download/Drawork/${publicWorkspaceFolderName(wsId)}/$clean"
    }

    fun publicMirrorFile(pathOrRel: String, wsId: String = activeWorkspaceId()): File? {
        val (_, rel) = rootNode(pathOrRel)
        val clean = rel.trimStart('/')
        if (clean.isBlank()) return null
        val dl = runCatching { Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS) }.getOrNull()
            ?: File("/storage/emulated/0/Download")
        return HarnessCore.inside(File(dl, "Drawork/${publicWorkspaceFolderName(wsId)}"), clean)
    }

    fun resolvePublicMirrorFile(pathOrRel: String, wsId: String = activeWorkspaceId()): File? {
        val f = publicMirrorFile(pathOrRel, wsId)
        if (f != null && f.exists()) return f
        val dl = runCatching { Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS) }.getOrNull()
            ?: File("/storage/emulated/0/Download")
        val folder = File(dl, "Drawork/${publicWorkspaceFolderName(wsId)}")
        return if (folder.isDirectory) folder else dl.takeIf { it.isDirectory }
    }

    @Volatile var publicMirrorEnabled: Boolean = false

    internal fun containsSensitiveMirrorContent(fileName: String, bytes: ByteArray): Boolean {
        val ext = fileName.substringAfterLast('.', "").lowercase()
        val textLike = ext in setOf("", "txt", "md", "json", "yaml", "yml", "csv", "tsv", "log", "env", "ini", "conf", "properties", "xml", "sh", "py", "js", "ts", "kt", "java")
        if (!textLike || bytes.size > 2 * 1024 * 1024) return false
        val sample = runCatching { String(bytes, 0, minOf(bytes.size, 256_000), Charsets.UTF_8) }.getOrDefault("")
        return MemoryStore.containsSensitiveSecret(sample)
    }

    fun mirrorBytesToPublicDownloads(pathOrRel: String, bytes: ByteArray, wsId: String = activeWorkspaceId()): String? {
        if (!publicMirrorEnabled) return null
        if (bytes.size > 50 * 1024 * 1024) return null
        val publicRel = publicRelativePathFor(pathOrRel, wsId) ?: return null
        val (_, rel) = rootNode(pathOrRel)
        val cleanRel = rel.trimStart('/')
        val wsFolder = publicWorkspaceFolderName(wsId)
        val subDir = cleanRel.substringBeforeLast('/', "")
        val fileName = cleanRel.substringAfterLast('/')
        if (fileName.isBlank() || isSensitiveMirrorFileName(fileName)) return null
        if (containsSensitiveMirrorContent(fileName, bytes)) return null

        // If target already IS in public external storage (e.g. /sdcard/Download/...), don't duplicate
        val rawNorm = pathOrRel.trim().lowercase().replace('\\', '/')
        if (rawNorm.startsWith("/sdcard/download/drawork") || rawNorm.startsWith("/storage/emulated/0/download/drawork")) {
            return publicRel
        }

        // 1. Direct write when permitted (Android <= 9 or MANAGE_EXTERNAL_STORAGE)
        val destFile = publicMirrorFile(pathOrRel, wsId)
        if (destFile != null) {
            val directOk = runCatching {
                destFile.parentFile?.mkdirs()
                destFile.writeBytes(bytes)
                if (destFile.isFile) {
                    runCatching {
                        MediaScannerConnection.scanFile(ctx, arrayOf(destFile.absolutePath), null, null)
                    }
                    true
                } else false
            }.getOrDefault(false)
            if (directOk) return publicRel
        }

        // 2. Android 10+ Scoped Storage MediaStore.Downloads (works with ZERO storage permissions!)
        val c = ctx ?: return null
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val relCol = if (subDir.isBlank()) {
                "${Environment.DIRECTORY_DOWNLOADS}/Drawork/$wsFolder/"
            } else {
                "${Environment.DIRECTORY_DOWNLOADS}/Drawork/$wsFolder/$subDir/"
            }
            val msOk = runCatching {
                val resolver = c.contentResolver
                val collection = MediaStore.Downloads.EXTERNAL_CONTENT_URI
                val sel = "${MediaStore.MediaColumns.RELATIVE_PATH}=? AND ${MediaStore.MediaColumns.DISPLAY_NAME}=?"
                resolver.delete(collection, sel, arrayOf(relCol, fileName))
                val cv = ContentValues().apply {
                    put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
                    put(MediaStore.MediaColumns.RELATIVE_PATH, relCol)
                    put(MediaStore.MediaColumns.MIME_TYPE, guessMimeForPath(fileName))
                    put(MediaStore.MediaColumns.IS_PENDING, 1)
                }
                val uri = resolver.insert(collection, cv) ?: return@runCatching false
                resolver.openOutputStream(uri)?.use { it.write(bytes) }
                val done = ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }
                resolver.update(uri, done, null, null)
                true
            }.getOrDefault(false)
            if (msOk) return publicRel
        }
        return null
    }

    fun mirrorNodeToPublicDownloads(pathOrRel: String, node: FsNode, wsId: String = activeWorkspaceId()): String? {
        if (!node.exists() || node.isDir()) return null
        val bytes = node.bytes() ?: return null
        return mirrorBytesToPublicDownloads(pathOrRel, bytes, wsId)
    }

    fun syncDeliverablesToPublicSince(sinceMs: Long, wsId: String = activeWorkspaceId()): List<String> {
        val root = dirForWorkspace(wsId)
        if (!root.isDirectory) return emptyList()
        val rootAbs = root.absolutePath.lowercase().replace('\\', '/')
        if (rootAbs.contains("/download/drawork")) return emptyList()
        val synced = ArrayList<String>()
        val skip = setOf(".git", ".drawork", "node_modules", "__pycache__", "build", "checkpoints")
        fun walk(dir: File, prefix: String, depth: Int) {
            if (depth > 5 || synced.size >= 24) return
            val kids = dir.listFiles() ?: return
            for (f in kids) {
                if (synced.size >= 24) break
                val nm = f.name
                if (nm in skip || nm.startsWith(".")) continue
                val rel = if (prefix.isEmpty()) nm else "$prefix/$nm"
                if (f.isDirectory) {
                    walk(f, rel, depth + 1)
                } else if (f.isFile && f.lastModified() >= sinceMs - 1_500L && f.length() in 1L..(30 * 1024 * 1024L)) {
                    val bytes = runCatching { f.readBytes() }.getOrNull() ?: continue
                    mirrorBytesToPublicDownloads(rel, bytes, wsId)?.let { synced += it }
                }
            }
        }
        walk(root, "", 0)
        return synced
    }

    private fun guessMimeForPath(name: String): String = when (name.substringAfterLast('.', "").lowercase()) {
        "txt", "md", "csv", "log", "json", "xml", "yaml", "yml", "py", "js", "ts", "kt", "java" -> "text/plain"
        "html", "htm" -> "text/html"
        "pdf" -> "application/pdf"
        "xlsx" -> "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
        "docx" -> "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
        "png" -> "image/png"
        "jpg", "jpeg" -> "image/jpeg"
        "webp" -> "image/webp"
        "mp4" -> "video/mp4"
        else -> "application/octet-stream"
    }

    /** Record before/after state for Files/Diff/Accept/Revert UI. */
    fun recordChange(label: String, before: String?, after: String?) {
        if (before == after) return
        val wsId = activeWorkspaceId()
        val (adds, dels, unified) = computeUnifiedDiff(label, before.orEmpty(), after.orEmpty())
        synchronized(changes) {
            val prevBefore = changes[label]?.beforeContent ?: before
            val item = TrackedFileChange(
                path = label,
                status = if (prevBefore == null && after != null) "A" else if (after == null) "D" else "M",
                additions = adds,
                deletions = dels,
                diffText = unified,
                beforeContent = prevBefore,
                afterContent = after,
                accepted = false,
                workspaceId = wsId
            )
            changes[label] = item
            val sessBucket = turnChangesBySession.getOrPut(currentSessionScope()) { LinkedHashMap() }
            val turnPrev = sessBucket[label]
            val turnBefore = if (turnPrev != null) turnPrev.beforeContent else before
            val (tAdds, tDels, tDiff) = if (turnPrev != null) {
                computeUnifiedDiff(label, turnBefore.orEmpty(), after.orEmpty())
            } else Triple(adds, dels, unified)
            sessBucket[label] = TrackedFileChange(
                path = label,
                status = if (turnBefore == null && after != null) "A" else if (after == null) "D" else "M",
                additions = tAdds,
                deletions = tDels,
                diffText = tDiff,
                beforeContent = turnBefore,
                afterContent = after,
                accepted = false,
                workspaceId = wsId
            )
        }
    }

    fun getChanges(workspaceId: String? = null): List<TrackedFileChange> = synchronized(changes) {
        val list = if (workspaceId.isNullOrBlank()) changes.values else changes.values.filter { it.workspaceId == workspaceId }
        list.toList().reversed()
    }

    fun acceptChange(path: String): Boolean = synchronized(changes) {
        val c = changes[path] ?: return false
        changes[path] = c.copy(accepted = true)
        true
    }

    fun revertChange(path: String): Boolean {
        val c = synchronized(changes) { changes[path] } ?: return false
        val ok = withScope(c.workspaceId, "") {
            val node = nodeFor(path) ?: return@withScope false
            if (c.beforeContent == null) node.delete() else node.put(c.beforeContent, append = false)
        }
        if (ok) synchronized(changes) { changes.remove(path) }
        return ok
    }

    fun listRelativeFiles(workspaceId: String? = null, maxFiles: Int = 200): List<String> {
        val targetId = workspaceId?.takeIf { it.isNotBlank() } ?: activeWorkspaceId()
        val root = dirForWorkspace(targetId)
        if (!root.isDirectory) return emptyList()
        val skipDirs = setOf(".git", "node_modules", "build", ".gradle", "__pycache__", ".idea", "checkpoints")
        val collected = ArrayList<Pair<String, Long>>()
        fun walk(dir: File, prefix: String, depth: Int) {
            if (depth > 5 || collected.size >= maxFiles * 2) return
            val children = dir.listFiles() ?: return
            for (f in children) {
                if (collected.size >= maxFiles * 2) break
                val name = f.name
                if (f.isDirectory) {
                    if (name !in skipDirs && !name.startsWith(".")) {
                        walk(f, if (prefix.isEmpty()) name else "$prefix/$name", depth + 1)
                    }
                } else if (f.isFile) {
                    val rel = if (prefix.isEmpty()) name else "$prefix/$name"
                    collected.add(rel to f.lastModified())
                }
            }
        }
        walk(root, "", 0)
        return collected.sortedByDescending { it.second }.take(maxFiles).map { it.first }
    }

    fun clearAll() {
        synchronized(changes) { changes.clear() }
        baseDir.listFiles()?.forEach { it.deleteRecursively() }
        wsContainer.listFiles()?.forEach { it.deleteRecursively() }
    }

    companion object {
        fun fuzzyFilterFiles(paths: List<String>, query: String, limit: Int = 10): List<String> {
            val q = query.trim().lowercase()
            if (q.isEmpty()) return paths.take(limit)
            fun isSubseq(hay: String, needle: String): Boolean {
                var j = 0
                for (c in hay) {
                    if (j < needle.length && c == needle[j]) j++
                }
                return j == needle.length
            }
            return paths.mapNotNull { rel ->
                val low = rel.lowercase()
                val name = low.substringAfterLast('/')
                val score = when {
                    name == q -> 100
                    name.startsWith(q) -> 85
                    name.contains(q) -> 70
                    low.contains(q) -> 55
                    isSubseq(name, q) -> 35
                    isSubseq(low, q) -> 20
                    else -> 0
                }
                if (score > 0) rel to score else null
            }.sortedWith(compareByDescending<Pair<String, Int>> { it.second }.thenBy { it.first.length })
                .take(limit)
                .map { it.first }
        }
        fun computeUnifiedDiff(label: String, before: String, after: String): Triple<Int, Int, String> {
            val a = if (before.isEmpty()) emptyList() else before.lines()
            val b = if (after.isEmpty()) emptyList() else after.lines()
            val out = StringBuilder()
            out.append("--- a/").append(label).append('\n')
            out.append("+++ b/").append(label).append('\n')
            // Simple line LCS diff bounded efficiently
            val n = a.size; val m = b.size
            if (n + m > 2000) {
                var adds = 0; var dels = 0
                a.take(40).forEach { out.append("-").append(it).append('\n'); dels++ }
                b.take(40).forEach { out.append("+").append(it).append('\n'); adds++ }
                return Triple(adds, dels, out.toString())
            }
            val dp = Array(n + 1) { IntArray(m + 1) }
            for (i in n - 1 downTo 0) {
                for (j in m - 1 downTo 0) {
                    dp[i][j] = if (a[i] == b[j]) dp[i + 1][j + 1] + 1
                    else maxOf(dp[i + 1][j], dp[i][j + 1])
                }
            }
            var i = 0; var j = 0; var adds = 0; var dels = 0
            while (i < n && j < m) {
                when {
                    a[i] == b[j] -> { out.append(" ").append(a[i]).append('\n'); i++; j++ }
                    dp[i + 1][j] >= dp[i][j + 1] -> { out.append("-").append(a[i]).append('\n'); dels++; i++ }
                    else -> { out.append("+").append(b[j]).append('\n'); adds++; j++ }
                }
            }
            while (i < n) { out.append("-").append(a[i]).append('\n'); dels++; i++ }
            while (j < m) { out.append("+").append(b[j]).append('\n'); adds++; j++ }
            return Triple(adds, dels, out.toString().trimEnd())
        }

        internal fun isSensitiveMirrorFileName(pathOrName: String): Boolean {
            val lo = pathOrName.trim().replace('\\', '/').substringAfterLast('/').lowercase()
            if (lo.isBlank()) return true
            if (lo.startsWith(".env") || lo == "id_rsa" || lo == "id_ed25519") return true
            val ext = lo.substringAfterLast('.', "")
            if (ext in setOf("pem", "key", "jks", "keystore", "p12", "pfx", "kdbx", "env")) return true
            if (lo.contains("credentials") || lo.contains("secret") || lo.contains("keystore") || lo.contains("dra_byok")) return true
            return false
        }
    }
}
