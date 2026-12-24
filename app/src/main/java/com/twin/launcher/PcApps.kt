package com.twin.launcher

import android.content.Context
import android.content.pm.ApplicationInfo
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.zip.ZipFile

/**
 * Which apps run Windows games: Winlator and its forks, GameHub and its builds, GameNative, MiceWine, Mobox …
 *
 * Their package name often doesn't tell: many builds borrow another app's (a benchmark's, a big game's), so the phone gives
 * them full speed. So Twin looks at the name you see too, and at the parts they bring along (Wine, Box64 …).
 */
object PcApps {
    /** In the package name (dots and dashes left out). */
    private val PACKAGES = listOf("winlator", "mobox", "gamehub", "egggame", "bannerhub", "bannerlator", "gamenative", "pluvia", "winnative",
        "winhub", "exagear", "eltechs", "boxedwine", "micewine", "box64droid", "cassia", "gamefusion", "winemu", "droiddeck", "termuxx11")
    /** In the name you see (spaces and dashes left out). */
    private val NAMES = listOf("winlator", "mobox", "gamehub", "bannerhub", "bannerlator", "gamenative", "pluvia", "winnative", "winhub",
        "exagear", "boxedwine", "micewine", "box64", "gamefusion", "winemu", "droiddeck")
    /** In the names of the parts inside (its .so files). */
    private val PARTS = listOf("winlator", "wine", "box64", "box86", "vortek", "winemu")
    /** Mobox, Box64Droid … run inside Termux and show the game with its screen app: with that one installed, Termux counts. */
    private const val TERMUX = "com.termux"
    private const val TERMUX_SCREEN = "com.termux.x11"

    /** The same by its names alone (doesn't look inside the app). */
    fun named(pkg: String, label: String) = matches(pkg, PACKAGES) || matches(label, NAMES)

    private val known = ConcurrentHashMap<String, Boolean>()

    /** True if [pkg] runs Windows games (looked up once, then remembered while Twin runs). */
    fun runs(ctx: Context, pkg: String): Boolean = known.getOrPut(pkg) { look(ctx, pkg) }

    private fun look(ctx: Context, pkg: String): Boolean {
        if (matches(pkg, PACKAGES)) return true
        val pm = ctx.packageManager
        return try {
            if (pkg == TERMUX) { pm.getApplicationInfo(TERMUX_SCREEN, 0); return true }
            val ai = pm.getApplicationInfo(pkg, 0)
            matches(pm.getApplicationLabel(ai).toString(), NAMES) || parts(ai).any { f -> PARTS.any { it in f } }
        } catch (_: Throwable) { false }
    }

    /** The names of [ai]'s .so files: unpacked in its folder, or still inside its APKs (only their list is read). */
    private fun parts(ai: ApplicationInfo): List<String> {
        val files = File(ai.nativeLibraryDir.orEmpty()).list().orEmpty()
        if (files.isNotEmpty()) return files.map { it.lowercase() }
        return (listOfNotNull(ai.sourceDir) + ai.splitSourceDirs.orEmpty()).flatMap { apk ->
            try {
                ZipFile(apk).use { z ->
                    z.entries().asSequence().map { it.name }.filter { it.startsWith("lib/") && it.endsWith(".so") }
                        .map { it.substringAfterLast('/').lowercase() }.toList()
                }
            } catch (_: Exception) { emptyList() }
        }
    }

    private fun matches(text: String, words: List<String>): Boolean {
        val plain = text.lowercase().filter { it.isLetterOrDigit() }
        return words.any { it in plain }
    }
}
