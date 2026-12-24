package com.twin.launcher

import android.app.Activity
import android.app.ActivityOptions
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.hardware.display.DisplayManager
import android.net.Uri
import android.os.SystemClock
import android.provider.DocumentsContract
import android.provider.Settings
import android.view.Display
import java.io.File

/** Opening games and apps, and finding the Thor's bottom screen. */
object Launch {

    private val MULTI_FILE = setOf("cue", "gdi", "m3u", "ccd", "toc", "mds")

    /** Android's folder picker opened instead of the game (see [askAccessFirst]). */
    private var asking = false

    /** Opens right away. For the animated version (Play button on the top screen) use LauncherState.play. */
    fun item(ctx: Context, item: Item): Boolean {
        Rest.before(ctx, item)          // (a Windows game: Twin's bottom screen steps aside)
        val ok = when (item) {
            is AppItem -> app(ctx, item.app)
            is GameItem -> game(ctx, item.game)
            is FolderItem -> false          // folders open (LauncherState.play), they don't launch
        }
        if (asking) { asking = false; Rest.failed(); return true }      // (the game starts after it, from here again)
        if (!ok) Rest.failed()
        if (ok) LauncherState.recordPlayed(item)
        if (ok && item is GameItem) NowPlaying.started(item.game)     // the bottom screen: Now playing
        if (ok && item is GameItem) Art.gameStarted()                 // 3/4 of the pictures in memory go back
        return ok
    }

    /** "Open on top screen": there, even when a game or another app is up there already. */
    fun appOnTop(ctx: Context, e: AppEntry): Boolean {
        Rest.before(ctx, AppItem(e), smart = false)
        return app(ctx, e, smart = false).also { if (!it) Rest.failed() }
    }

    /** True when tapping this app now would put it on the bottom screen (the top one is in use). */
    fun opensOnBottom(ctx: Context, e: AppEntry, twoScreens: Boolean? = null): Boolean {
        val st = LauncherState
        return st.appsUseFreeScreen && st.topBusy && !st.bottomBusy &&
            e.pkg != st.lastTopPkg &&          // the app already up there: just bring it back
            (twoScreens ?: (secondaryDisplay(ctx) != null))
    }

    /**
     * "Open on bottom screen": puts an app (a guide, a video, chat…) on the bottom screen.
     * Our grid moves up to the top screen while it's there.
     */
    fun appOnBottom(ctx: Context, e: AppEntry): Boolean {
        val d = secondaryDisplay(ctx) ?: return app(ctx, e)
        LauncherState.markBottomOpen()
        if (e.shortcut != null) {
            return shortcut(ctx, e, d.displayId).also { if (it) LauncherState.backToGamesSoon() else toast(ctx, "Can't open this on the bottom screen") }
        }
        val i = Intent(Intent.ACTION_MAIN)
            .addCategory(e.category)          // TV-style apps answer to their own category
            .setComponent(ComponentName(e.pkg, e.cls))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
        return try {
            ctx.startActivity(i, ActivityOptions.makeBasic().setLaunchDisplayId(d.displayId).toBundle())
            LauncherState.backToGamesSoon()     // the launcher shows your games again, not ••• Apps
            true
        } catch (_: Exception) {
            toast(ctx, "Can't open this on the bottom screen")
            false
        }
    }

    /**
     * Apps open on the TOP screen, even when you tap them on the bottom screen.
     * [smart]: if a game or another app is already on the top screen, the new app opens on the
     * bottom screen instead of replacing it (Settings → Home & system → Two screens).
     */
    fun app(ctx: Context, e: AppEntry, smart: Boolean = true): Boolean {
        if (smart && opensOnBottom(ctx, e)) return appOnBottom(ctx, e)
        if (e.shortcut != null) {
            LauncherState.lastTopPkg = e.pkg
            return shortcut(ctx, e, Display.DEFAULT_DISPLAY).also { if (it) { LauncherState.backToGamesSoon(); NowPlaying.started(null) } }
        }
        val i = Intent(Intent.ACTION_MAIN)
            .addCategory(e.category)          // TV-style apps answer to their own category
            .setComponent(ComponentName(e.pkg, e.cls))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
        return onTop(ctx, i).also { if (it) { LauncherState.backToGamesSoon(); NowPlaying.started(null) } }
    }

    /**
     * A shortcut an app pinned to Twin (a Winlator game …). Android starts it for that app, so it
     * works even though the app's game screen can't be opened from outside (Winlator's can't).
     * Only the default home app may do this.
     */
    private fun shortcut(ctx: Context, e: AppEntry, displayId: Int): Boolean {
        val id = e.shortcut ?: return false
        val la = ctx.getSystemService(android.content.pm.LauncherApps::class.java) ?: return false
        if (!LauncherState.canUseShortcuts) {
            toast(ctx, "Make Twin your home screen to open shortcuts (Settings → Home & system)")
            return false
        }
        val now = SystemClock.elapsedRealtime()
        val waiting = leftStarting && "${e.pkg}/$id" == lastShortcut && now - lastShortcutAt < 30 * 60_000L
        leftStarting = false
        if (waiting && displayId == Display.DEFAULT_DISPLAY && isGameNative(ctx, e.pkg)) {
            val i = ctx.packageManager.getLaunchIntentForPackage(e.pkg)
            if (i != null && onTop(ctx, i, quiet = true)) return true
        }
        lastShortcut = "${e.pkg}/$id"
        lastShortcutAt = now
        val user = android.os.Process.myUserHandle()
        val opts = ActivityOptions.makeBasic().setLaunchDisplayId(displayId).toBundle()
        return try {
            la.startShortcut(e.pkg, id, null, opts, user); true
        } catch (_: SecurityException) {
            try { la.startShortcut(e.pkg, id, null, null, user); true } catch (_: Exception) { gone(ctx, e) }
        } catch (_: Exception) {
            gone(ctx, e)
        }
    }

    /** The shortcut started last, and when. */
    private var lastShortcut: String? = null
    private var lastShortcutAt = 0L
    /**
     * Home was pressed while that game was still starting. GameNative then goes on where it was when its own window comes
     * back, but started a second time in that state it waits forever ("Launching game…"): see [shortcut].
     */
    private var leftStarting = false

    /** Home, pressed in a game or app on the top screen, brought Twin back. */
    fun leftWithHome() { leftStarting = lastShortcut != null && SystemClock.elapsedRealtime() - lastShortcutAt < 45_000L }

    private fun isGameNative(ctx: Context, pkg: String) =
        listOf(pkg, appName(ctx, pkg)).any { n -> n.lowercase().filter { it.isLetterOrDigit() }.let { "gamenative" in it || "pluvia" in it } }

    private fun gone(ctx: Context, e: AppEntry): Boolean {
        toast(ctx, "“${e.label}” can't be opened any more – add it again from ${appName(ctx, e.pkg)}")
        LauncherState.reloadApps()
        return false
    }

    private fun appName(ctx: Context, pkg: String): String = try {
        ctx.packageManager.getApplicationLabel(ctx.packageManager.getApplicationInfo(pkg, 0)).toString()
    } catch (_: Exception) { "its app" }

    /**
     * Start a game with the chosen emulator for its system.
     * If that emulator refuses, the next installed one is tried.
     */
    fun game(ctx: Context, g: Game): Boolean {
        LauncherState.lastGamePkg = null
        if (g.isApp) {
            val app = LauncherState.appFor(g)
            if (app == null) { toast(ctx, "This app isn't installed any more"); return false }
            val opened = app(ctx, app, smart = false)   // games always take the big top screen
            if (opened) LauncherState.lastGamePkg = app.pkg
            return opened
        }
        val sys = Systems.byId[g.system] ?: return false
        val emus = LauncherState.installedEmus(sys)
        val first = firstEmu(g, sys)
        if (first == null) {
            toast(ctx, "No ${sys.short} emulator found. Press Y → Emulator → Other app… to pick yours.")
            return false
        }
        if (askAccessFirst(ctx, first, g)) { asking = true; return true }
        for (e in listOf(first) + emus.filter { it.id != first.id }) {
            try {
                startEmu(ctx, e, g)
                LauncherState.lastGamePkg = e.pkg
                if (e !== first) toast(ctx, "Opened with ${e.name}")
                return true
            } catch (_: ActivityNotFoundException) {
            } catch (_: SecurityException) {
            } catch (_: Exception) {
            }
        }
        toast(ctx, if (sys.id == Game.PC) "${first.name} doesn't open games from other apps. In ${first.name}: press on the game → Add to home screen, and it shows up in Twin."
                   else "${first.name} could not open this game")
        return false
    }

    /** The emulator tried first for [g]: its own (Y → Emulator on that game), else its system's. Null: none installed. */
    internal fun firstEmu(g: Game, sys: GameSystem): Emu? =
        LauncherState.ownEmu(g, sys) ?: LauncherState.emuFor(sys) ?: LauncherState.installedEmus(sys).firstOrNull()

    /**
     * Some emulators only open a game through a folder you shared with Android's folder picker
     * (like ES-DE and NeoStation do it). The first time, Twin opens the picker at your games folder;
     * after "Use this folder" the game starts. True if the picker opened (the game starts after it).
     */
    private fun askAccessFirst(ctx: Context, e: Emu, g: Game): Boolean {
        val f = romFor(e, g)
        if (!RomAccess.needs(e, f.extension.lowercase() in MULTI_FILE)) return false
        if (RomAccess.find(ctx, f) != null) return false
        val dir = RomAccess.suggestFor(g)
        if (RomAccess.declinedFor(dir)) return false
        val host = MainActivity.current?.takeIf { !it.isFinishing && !it.isDestroyed } ?: return false
        return host.askRomAccess(dir) { granted ->
            if (RomAccess.find(host, f) == null) {
                RomAccess.decline(dir)     // don't ask again for now: open it the other way
                if (granted) toast(host, "That folder doesn't hold this game – pick its games folder in Settings → Emulators")
            }
            item(host, GameItem(g))
        }
    }

    /**
     * An app you picked yourself: hand it the game the usual Android way and let Android find the
     * screen inside that app that opens it. If the app doesn't take files, just open the app.
     */
    private fun startCustom(ctx: Context, e: Emu, g: Game) {
        val f = File(g.path)
        val multi = g.ext in MULTI_FILE
        val saf = RomAccess.find(ctx, f)
        val typed = if (multi) null else try { RomProvider.uriFor(ctx, f) } catch (_: Exception) { null }
        val untyped = if (multi) null else try { RomProvider.uriFor(ctx, f, typed = false) } catch (_: Exception) { null }
        val file = fileUri(f)
        val real = RomProvider.typeOf(f.name)
        val opts = ActivityOptions.makeBasic().setLaunchDisplayId(Display.DEFAULT_DISPLAY).toBundle()
        fun attempt(uri: Uri?, type: String?): Boolean {
            if (uri == null) return false
            val i = Intent(Intent.ACTION_VIEW).setPackage(e.pkg)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            if (type != null) i.setDataAndType(uri, type) else i.data = uri
            grant(ctx, e.pkg, i, listOf(uri), saf)
            return try { ctx.startActivity(i, opts); true } catch (_: ActivityNotFoundException) { false }
        }
        if (attempt(typed, "*/*") || attempt(typed, real) || attempt(untyped, null)) return
        if (attempt(saf?.doc, "*/*") || attempt(saf?.doc, null)) return
        if (attempt(file, "*/*") || attempt(file, real) || attempt(file, null)) return
        // Doesn't open files directly: open the app, you pick the game in it.
        val launch = ctx.packageManager.getLaunchIntentForPackage(e.pkg) ?: throw ActivityNotFoundException()
        ctx.startActivity(launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), opts)
        toast(ctx, "${e.name} opened – choose the game there")
    }

    /**
     * Starts one emulator with the game, the way NeoStation / ES-DE hand games over:
     *  - Rom.PROVIDER: Twin's own content:// link to the game (what NeoStation's file sharer does).
     *  - Rom.SAF / {saf}: the link from a folder you shared ("Use this folder"), with access granted.
     *  - Rom.FILE / {path}: the real path, for emulators that read files themselves.
     * Since Android 13 an emulator only receives a link that matches its manifest, so when Android
     * says no, the same game is offered the next way (with / without a file type, then file://).
     */
    private fun startEmu(ctx: Context, e: Emu, g: Game) {
        if (e.custom) { startCustom(ctx, e, g); LauncherState.lastTopPkg = e.pkg; return }
        val f = romFor(e, g)
        val multi = f.extension.lowercase() in MULTI_FILE
        val saf = if (e.raCore == null) RomAccess.find(ctx, f) else null
        val mime = e.mime ?: RomProvider.typeOf(f.name)
        val file = fileUri(f)
        val typed by lazy { RomProvider.uriFor(ctx, f, typed = true) }
        val untyped by lazy { RomProvider.uriFor(ctx, f, typed = false) }

        // What goes in the intent's data, best first.
        val datas: List<Pair<Uri, String?>?> = when (e.data) {
            Rom.NONE -> listOf(null)
            Rom.PATH -> listOf(Uri.parse(f.absolutePath) to e.mime)
            Rom.FILE -> listOf(file to mime, file to e.mime)
            // .cue/.gdi/.m3u point to other files next to them, so the emulator needs the folder:
            // the shared folder's link (access to the files around it too), else the real path.
            Rom.PROVIDER -> when {
                multi && saf != null -> listOf(saf.doc to e.mime, file to mime, file to null)
                multi -> listOf(file to mime, file to null)
                else -> listOf(typed to mime, untyped to null, file to null)
            }
            Rom.SAF -> if (saf != null) listOf(saf.doc to e.mime, typed to mime, untyped to null)
                       else listOf(file to mime, file to null, typed to mime, untyped to null)
        }.distinct()

        // In extras: {saf} is the shared folder's link, or Twin's own link (or the real path for a .cue …).
        val safText = saf?.doc?.toString() ?: if (multi) file.toString() else typed.toString()
        fun expand(s: String): String {
            var r = s
            if ("{saf}" in r) r = r.replace("{saf}", safText)
            if ("{provider}" in r) r = r.replace("{provider}", if (multi) file.toString() else typed.toString())
            if ("{file}" in r) r = r.replace("{file}", file.toString())
            return r.replace("{path}", f.absolutePath)
        }

        val cls = if (e.activity.startsWith(".")) e.pkg + e.activity else e.activity
        var refused: RuntimeException? = null
        for (d in datas) {
            val i = Intent()
            i.component = ComponentName(e.pkg, cls)
            e.action?.let { i.action = it }
            val links = ArrayList<Uri>()
            if (d != null) {
                if (d.second != null) i.setDataAndType(d.first, d.second) else i.data = d.first
                links += d.first
            }
            for ((k, v) in e.extras) {
                when (v) {
                    is Boolean -> i.putExtra(k, v)
                    is Int -> i.putExtra(k, v)
                    else -> {
                        val x = expand(v.toString())
                        i.putExtra(k, x)
                        if (x.startsWith("content://")) links += Uri.parse(x)
                    }
                }
            }
            e.raCore?.let { core ->
                val dataDir = try { ctx.packageManager.getApplicationInfo(e.pkg, 0).dataDir } catch (_: Exception) { "/data/data/${e.pkg}" }
                // "azahar_libretro.so": some cores keep their own file name
                val lib = if (core.endsWith(".so")) core else "${core}_libretro_android.so"
                i.putExtra("ROM", f.absolutePath)
                i.putExtra("LIBRETRO", "$dataDir/cores/$lib")
                i.putExtra("CONFIGFILE", "/storage/emulated/0/Android/data/${e.pkg}/files/retroarch.cfg")
            }
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or e.flags)
            grant(ctx, e.pkg, i, links, saf)
            try {
                fire(ctx, i)
                LauncherState.lastTopPkg = e.pkg
                return
            } catch (x: ActivityNotFoundException) {
                refused = x                    // doesn't take this kind of link: try the next one
            } catch (x: SecurityException) {
                refused = x
            }
        }
        throw refused ?: ActivityNotFoundException()
    }

    /**
     * Lets the emulator open the links in [i]: an explicit grant first (it's in place before the
     * emulator starts reading), plus the usual grant flags. With a shared folder the emulator also
     * gets the folder, so it finds the files next to the game (.bin of a .cue, the other discs …).
     */
    private fun grant(ctx: Context, pkg: String, i: Intent, links: List<Uri>, saf: RomAccess.Hit?) {
        val content = links.filter { it.scheme == "content" }.distinct()
        if (content.isEmpty()) return
        val rw = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        var clip: ClipData? = null
        fun add(u: Uri, flags: Int) {
            val ok = try { ctx.grantUriPermission(pkg, u, flags); true } catch (_: Exception) {
                try { ctx.grantUriPermission(pkg, u, Intent.FLAG_GRANT_READ_URI_PERMISSION or (flags and Intent.FLAG_GRANT_PREFIX_URI_PERMISSION)); true }
                catch (_: Exception) { false }
            }
            if (!ok) return
            clip = clip?.also { it.addItem(ClipData.Item(u)) } ?: ClipData.newRawUri("rom", u)
        }
        for (u in content) add(u, rw)
        if (saf != null && content.any { it.authority == RomAccess.DOCS }) add(saf.tree, rw or Intent.FLAG_GRANT_PREFIX_URI_PERMISSION)
        clip?.let { i.clipData = it; i.addFlags(rw) }
    }

    /** Opens on the top screen. A refused write grant (a folder shared read-only) is retried read-only. */
    private fun fire(ctx: Context, i: Intent) {
        val opts = ActivityOptions.makeBasic().setLaunchDisplayId(Display.DEFAULT_DISPLAY).toBundle()
        try {
            ctx.startActivity(i, opts)
        } catch (_: SecurityException) {
            try {
                ctx.startActivity(i)   // display option refused: open normally
            } catch (s: SecurityException) {
                if (i.flags and Intent.FLAG_GRANT_WRITE_URI_PERMISSION == 0) throw s
                i.removeFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
                ctx.startActivity(i, opts)
            }
        }
    }

    /**
     * file:///storage/…/Game (USA).chd, written out like NeoStation does (spaces stay spaces): some
     * emulators take the text after file:// as the path. Names with # ? % need the encoded form.
     */
    private fun fileUri(f: File): Uri {
        val p = f.absolutePath
        return if (p.any { it == '#' || it == '?' || it == '%' }) Uri.fromFile(f) else Uri.parse("file://$p")
    }

    /** The file the emulator gets: a .m3u disc list opens as its first disc for emulators that can't read lists. */
    private fun romFor(e: Emu, g: Game): File {
        val whole = File(g.path)
        return if (e.m3u && g.ext == "m3u") firstDisc(whole) ?: whole else whole
    }

    /** The first disc listed in a .m3u (next to it, or a full path). */
    private fun firstDisc(m3u: File): File? = try {
        m3u.readLines()
            .map { it.trim().removePrefix("\uFEFF").replace('\\', '/') }
            .firstOrNull { it.isNotEmpty() && !it.startsWith("#") }
            ?.let { name -> File(name).takeIf { it.isAbsolute } ?: File(m3u.parentFile, name) }
            ?.takeIf { it.isFile }
    } catch (_: Exception) {
        null
    }

    /** Folder picked in the system picker → real path (needs All files access to read it). */
    fun treeToPath(uri: Uri): String? = try {
        val id = DocumentsContract.getTreeDocumentId(uri)
        val vol = id.substringBefore(':')
        val rel = id.substringAfter(':', "")
        val base = if (vol.equals("primary", true)) "/storage/emulated/0" else "/storage/$vol"
        if (rel.isEmpty()) base else "$base/$rel"
    } catch (_: Exception) {
        null
    }

    fun appInfo(ctx: Context, e: AppEntry) {
        onFree(ctx, Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${e.pkg}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    /** Android's "Default home app" page, to make Twin the home screen. */
    fun homeSettings(ctx: Context) {
        if (!onFree(ctx, Intent(Settings.ACTION_HOME_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), quiet = true)) {
            onFree(ctx, Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }

    fun ownAppInfo(ctx: Context) {
        onFree(ctx, Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${ctx.packageName}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    /** A web page in the browser: on the top screen, or on the bottom one while a game or app is up top (see [onFree]). */
    fun openUrl(ctx: Context, url: String) {
        onFree(ctx, Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    /** Play Store search (e.g. "PSP emulator"). */
    fun storeSearch(ctx: Context, query: String) {
        val q = Uri.encode(query)
        if (!onFree(ctx, Intent(Intent.ACTION_VIEW, Uri.parse("market://search?q=$q")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), quiet = true)) {
            onFree(ctx, Intent(Intent.ACTION_VIEW, Uri.parse("https://play.google.com/store/search?q=$q")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }

    /**
     * A web page, the store or one of Android's own pages opened from Twin: on the top screen, or on the bottom screen
     * while a game or app is up there (like apps, see [opensOnBottom]), so the game isn't covered.
     */
    private fun onFree(ctx: Context, i: Intent, quiet: Boolean = false): Boolean {
        val st = LauncherState
        val d = if (st.appsUseFreeScreen && st.topBusy && !st.bottomBusy) secondaryDisplay(ctx) else null
        if (d != null) {
            st.markBottomOpen()
            try {
                ctx.startActivity(i, ActivityOptions.makeBasic().setLaunchDisplayId(d.displayId).toBundle()); return true
            } catch (_: Exception) { }
        }
        return onTop(ctx, i, quiet)
    }

    fun settings(ctx: Context) {
        onFree(ctx, Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    /** Twin keyboard, step 1: Android's list of keyboards, to turn it on. */
    fun keyboardSettings(ctx: Context) {
        onFree(ctx, Intent(Settings.ACTION_INPUT_METHOD_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    /** Twin keyboard, step 2: "Display over other apps" for Twin (so it can show over an app on the bottom screen). */
    fun overlaySettings(ctx: Context) {
        val own = Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${ctx.packageName}"))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (!onFree(ctx, own, quiet = true)) {
            onFree(ctx, Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }

    /** Opens Android's "All files access" page for this app. */
    fun requestFileAccess(ctx: Context) {
        val own = Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:${ctx.packageName}"))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (!onFree(ctx, own, quiet = true)) {
            onFree(ctx, Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }

    /** Opens Android's "Usage access" page (Twin's own entry where the phone has it, else the list) for real play time. */
    fun requestUsageAccess(ctx: Context) {
        val own = Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS, Uri.parse("package:${ctx.packageName}"))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (!onFree(ctx, own, quiet = true)) {
            onFree(ctx, Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }

    private fun onTop(ctx: Context, i: Intent, quiet: Boolean = false): Boolean {
        val opts = ActivityOptions.makeBasic().setLaunchDisplayId(Display.DEFAULT_DISPLAY)
        LauncherState.lastTopPkg = i.component?.packageName ?: i.`package` ?: LauncherState.lastTopPkg
        return try {
            ctx.startActivity(i, opts.toBundle()); true
        } catch (_: Exception) {
            try {
                ctx.startActivity(i); true
            } catch (_: Exception) {
                if (!quiet) toast(ctx, "Can't open this")
                false
            }
        }
    }

    private fun toast(ctx: Context, s: String) = Notes.show(ctx, s, long = true)

    /** The second built-in screen (bottom screen on the Thor), or null in single-screen mode. */
    fun secondaryDisplay(ctx: Context): Display? {
        val dm = ctx.getSystemService(DisplayManager::class.java) ?: return null
        val others = dm.displays.filter { d ->
            d.displayId != Display.DEFAULT_DISPLAY && d.isValid && (d.flags and Display.FLAG_PRIVATE) == 0
        }
        // The built-in bottom screen, not a monitor on USB-C (Android marks monitors as "presentation" screens).
        // Built-in but turned off: none (Twin doesn't move to the monitor). No built-in one known: the first, as before.
        val builtIn = others.filter { (it.flags and Display.FLAG_PRESENTATION) == 0 }
        if (builtIn.isNotEmpty()) return builtIn.firstOrNull { it.state != Display.STATE_OFF }
        return others.firstOrNull { it.state != Display.STATE_OFF }
    }

    /** Put our touch panel on the bottom screen (if it isn't already showing). */
    fun showBottom(a: Activity) {
        val d = secondaryDisplay(a) ?: return
        if (BottomActivity.shownOnDisplay == d.displayId) return
        val opts = ActivityOptions.makeBasic().setLaunchDisplayId(d.displayId).toBundle()
        if (!homeIntentRefused) {
            // Ask for it as the bottom screen's HOME (no class name on purpose). Android then treats it
            // exactly like pressing Home down there, so it's the same screen the Home button brings back.
            val home = Intent(Intent.ACTION_MAIN)
                .addCategory(Intent.CATEGORY_SECONDARY_HOME)
                .setPackage(a.packageName)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            try { a.startActivity(home, opts); return } catch (_: Exception) { }
        }
        val i = Intent(a, BottomActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        try {
            a.startActivity(i, opts)
        } catch (_: Exception) {
            // The system refused (e.g. screen turned off). The top screen still works on its own.
        }
    }

    /** Set if Android ever puts our bottom screen on the top display when asked for it as "home". */
    @Volatile var homeIntentRefused = false
}
