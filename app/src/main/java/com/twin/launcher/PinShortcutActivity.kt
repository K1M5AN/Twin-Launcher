package com.twin.launcher

import android.app.Activity
import android.content.pm.LauncherApps
import android.os.Bundle

/**
 * "Add to home screen" from another app (Winlator → a game → Add to home screen, Chrome …).
 * Android asks the home app to confirm through this screen. Twin takes the shortcut right away
 * (no extra question) and closes again, so you stay in the app you were in.
 * Windows games (Winlator & co.) go straight into your game list; other shortcuts go to ••• Apps.
 */
class PinShortcutActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        LauncherState.init(this)
        val la = getSystemService(LauncherApps::class.java)
        val req = try { la?.getPinItemRequest(intent) } catch (_: Throwable) { null }
        if (req == null || !req.isValid) { finish(); return }
        if (req.requestType != LauncherApps.PinItemRequest.REQUEST_TYPE_SHORTCUT) {
            Notes.show(this, "Twin has no room for widgets")
            finish(); return
        }
        val si = req.shortcutInfo
        val ok = try { req.accept() } catch (_: Throwable) { false }
        if (ok && si != null) {
            val pc = AppEntry.isPcPackage(si.`package`)
            if (pc) LauncherState.addGameAppKey(si.`package` + "/" + AppEntry.SHORTCUT + si.id)
            val name = (si.shortLabel ?: si.longLabel ?: "Shortcut").toString()
            Notes.show(this, "“$name” added to " + if (pc) "your games (Windows)" else "••• Apps")
            LauncherState.reloadApps()
        } else {
            Notes.show(this, "Couldn't add this shortcut")
        }
        finish()
    }
}
