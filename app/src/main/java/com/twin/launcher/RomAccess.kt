package com.twin.launcher

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import java.io.File

/**
 * Folders you shared with Twin through Android's folder picker ("Use this folder").
 *
 * Twin itself reads games with All files access, but many emulators can't: they only open a game
 * through Android's folder-access link (content://com.android.externalstorage.documents/…), the
 * way ES-DE and NeoStation hand games over. Twin can only pass such a link on when you have
 * shared a folder holding the game, so the first time an emulator needs one, Twin asks once.
 */
object RomAccess {
    const val DOCS = "com.android.externalstorage.documents"
    private const val RW = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION

    /** A shared folder's link to one game, and the folder (tree) it came from. */
    class Hit(val doc: Uri, val tree: Uri)

    /** Folders you said no to this time: not asked again until Twin restarts. */
    private val declined = HashSet<String>()

    /** Keeps the folder you just picked shared after a restart. True if it worked. */
    fun keep(ctx: Context, tree: Uri, resultFlags: Int): Boolean {
        if (tree.authority != DOCS) return false
        cache = null
        val want = (resultFlags and RW).takeIf { it != 0 } ?: Intent.FLAG_GRANT_READ_URI_PERMISSION
        return try {
            ctx.contentResolver.takePersistableUriPermission(tree, want); true
        } catch (_: Exception) {
            try { ctx.contentResolver.takePersistableUriPermission(tree, Intent.FLAG_GRANT_READ_URI_PERMISSION); true }
            catch (_: Exception) { false }
        }
    }

    fun forget(ctx: Context, tree: Uri) {
        cache = null
        try { ctx.contentResolver.releasePersistableUriPermission(tree, RW) } catch (_: Exception) {
            try { ctx.contentResolver.releasePersistableUriPermission(tree, Intent.FLAG_GRANT_READ_URI_PERMISSION) } catch (_: Exception) { }
        }
    }

    private var cache: List<Pair<String, Uri>>? = null
    private var cacheAt = 0L

    /** Shared folders: real path → the folder's link. (Asked again every few seconds at most: Settings draws it.) */
    fun shared(ctx: Context): List<Pair<String, Uri>> {
        val now = android.os.SystemClock.uptimeMillis()
        cache?.let { if (now - cacheAt < 3000) return it }
        val list = try {
            ctx.contentResolver.persistedUriPermissions
                .filter { it.isReadPermission && it.uri.authority == DOCS && isTree(it.uri) }
                .mapNotNull { p -> Launch.treeToPath(p.uri)?.let { it to p.uri } }
                .sortedBy { it.first.lowercase() }
        } catch (_: Exception) {
            emptyList()
        }
        cache = list; cacheAt = now
        return list
    }

    private fun isTree(u: Uri) = u.pathSegments.firstOrNull() == "tree"

    /** /sdcard/… and /storage/self/primary/… are the same place as /storage/emulated/0/…. */
    fun norm(path: String): String = when {
        path.startsWith("/sdcard/") -> "/storage/emulated/0/" + path.removePrefix("/sdcard/")
        path.startsWith("/storage/self/primary/") -> "/storage/emulated/0/" + path.removePrefix("/storage/self/primary/")
        path.startsWith("/mnt/sdcard/") -> "/storage/emulated/0/" + path.removePrefix("/mnt/sdcard/")
        else -> path
    }

    /** The shared folder's link to this game, or null when no shared folder holds it. */
    fun find(ctx: Context, f: File): Hit? {
        val path = norm(f.absolutePath)
        // The widest folder first, so the emulator also gets the files next to the game (.bin of a .cue …)
        val tree = shared(ctx)
            .filter { (base, _) -> path.startsWith("$base/") }
            .minByOrNull { it.first.length } ?: return null
        val (base, treeUri) = tree
        return try {
            val treeId = DocumentsContract.getTreeDocumentId(treeUri)
            val rel = path.removePrefix(base).trimStart('/')
            val docId = if (treeId.endsWith(":")) treeId + rel else "$treeId/$rel"
            Hit(DocumentsContract.buildDocumentUriUsingTree(treeUri, docId), treeUri)
        } catch (_: Exception) {
            null
        }
    }

    /** Android's own id for a place on storage: primary:ROMs/ps2, 7BFF-F5A8:Emulator/roms … */
    fun docId(path: String): String {
        val p = norm(path).trimEnd('/')
        return if (p == "/storage/emulated/0" || p.startsWith("/storage/emulated/0/")) {
            "primary:" + p.removePrefix("/storage/emulated/0").trimStart('/')
        } else {
            val rest = p.removePrefix("/storage/")
            rest.substringBefore('/') + ":" + rest.substringAfter('/', "")
        }
    }

    /** Where the folder picker opens: the game folder you added (its parent for a one-system folder). */
    fun suggestFor(g: Game): File {
        val path = norm(g.path)
        val roots = (LauncherState.folders.keys + LauncherState.autoRoots).map { norm(it).trimEnd('/') }
        val root = roots.filter { path.startsWith("$it/") && !isVolume(it) }.minByOrNull { it.length }
        val dir = File(root ?: (File(path).parent ?: path))
        // .../roms/ps2 → .../roms: one "Use this folder" then covers every system
        val up = dir.parentFile
        return if (Systems.forFolder(dir.name) != null && up != null && !isVolume(up.path)) up else dir
    }

    /** /storage/emulated/0 or /storage/7BFF-F5A8: Android doesn't let you share a whole storage. */
    private fun isVolume(path: String): Boolean {
        val p = norm(path).trimEnd('/')
        return p == "/storage/emulated/0" || p == "/storage" || p.count { it == '/' } <= 2
    }

    fun initialUri(dir: File): Uri? = try {
        DocumentsContract.buildDocumentUri(DOCS, docId(dir.absolutePath))
    } catch (_: Exception) {
        null
    }

    /**
     * True if this emulator needs a folder-access link for this game: it only takes such links, or
     * the game is a .cue / .gdi … whose other files the emulator must find next to it.
     */
    fun needs(e: Emu, multiFile: Boolean): Boolean = !e.custom && e.raCore == null &&
        (e.data == Rom.SAF || e.extras.any { (it.second as? String)?.contains("{saf}") == true } ||
            multiFile && (e.data == Rom.PROVIDER || e.extras.any { (it.second as? String)?.contains("{provider}") == true }))

    private fun key(dir: File) = norm(dir.absolutePath)
    fun declinedFor(dir: File) = key(dir) in declined
    fun decline(dir: File) { declined += key(dir) }
}
