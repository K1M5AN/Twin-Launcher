package com.twin.launcher

import android.app.AlertDialog
import android.content.Context
import android.graphics.Canvas
import android.graphics.RectF
import android.text.InputType
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/**
 * RetroAchievements in the options of a game (Y): your progress, every achievement with its badge, and which
 * RetroAchievements game it is. Drawn by the options card, so it takes on the look you use.
 * Nothing at all for a game without achievements, or while you're signed out. Plus the sign-in box for Settings.
 */
object RaSheets {
    private val st = LauncherState
    /** The trophy's gold (the pill on the achievements page; white writing on it). */
    private const val GOLD = 0xFFB7791F.toInt()

    /** Back from a page inside the options (after Android has finished with the tap). */
    private fun back() = Menus.sheet?.let { it.post { it.backFromSub() } }

    private fun art(g: Game): (Canvas, RectF) -> Unit = { c, r -> TileDraw.game(c, g, r, r.width() * 0.2f, badge = false, title = false) }

    private fun howText(how: Int) = when (how) {
        Ra.BY_NAME -> " · by name"
        Ra.BY_YOU -> " · your pick"
        else -> ""
    }

    /** The RetroAchievements group in a game's options; null = nothing to show (signed out, no achievements, an app). */
    fun section(ctx: Context, item: GameItem): SheetSection? {
        val g = item.game
        if (g.isApp || !Ra.signedIn) return null
        Ra.want(g, now = true)
        val s = Ra.status(g) ?: return null
        val p = s.progress
        val all = p != null && p.total > 0 && p.earned >= p.total
        val value = when {
            p != null -> "${p.earned} / ${p.total} · ${p.percent} %"
            s.error != null && !s.loading -> "Couldn't load"
            else -> "Loading…"
        }
        return SheetSection("RETROACHIEVEMENTS", listOf(
            SheetRow(if (all) "trophyF" else "trophy", "Achievements", value = value, nav = true,
                valueColor = if (all) st.accent else null, stay = true) {
                Menus.sheet?.openSub { achievementsPage(ctx, item) }
            },
            SheetRow("swap", "RetroAchievements game", value = (s.title.ifEmpty { "…" }) + howText(s.how), nav = true, stay = true) {
                Menus.sheet?.openSub { matchPage(ctx, item) }
            },
        ), key = "ra")
    }

    /** Inside the options: every achievement of the game, unlocked ones first, with their badges. */
    private fun achievementsPage(ctx: Context, item: GameItem): SheetPage =
        achievements(ctx, item.game, site = true) ?: run {
            // Gone meanwhile (signed out, picked "none", no achievements after all): back to the options
            back()
            SheetPage(item.title, "RetroAchievements", art = art(item.game))
        }

    /**
     * Now playing's Achievements, tapped while you play: all of [g]'s achievements on the bottom screen (no web page: it
     * would open over the game's second screen). Null: nothing to show any more (it closes, back to Now playing).
     */
    fun nowPlayingPage(ctx: Context, g: Game): SheetPage? = achievements(ctx, g, site = false)

    /** Every achievement of [g], unlocked ones first, with their badges; [site]: with its page on retroachievements.org. */
    private fun achievements(ctx: Context, g: Game, site: Boolean): SheetPage? {
        Ra.want(g, now = true)
        val s = Ra.status(g) ?: return null
        val p = s.progress
        val chips = ArrayList<Triple<String, Int?, Boolean>>()
        val secs = ArrayList<SheetSection>()
        if (p == null) {
            val row = if (s.error != null && !s.loading) {
                SheetRow("refresh", "Couldn't load your achievements", desc = s.error, value = "Try again", stay = true) { Ra.retry(g) }
            } else {
                SheetRow("trophy", "Loading your achievements…", stay = true) { }
            }
            secs += SheetSection(null, listOf(row))
        } else {
            chips += Triple("${p.earned} / ${p.total}", GOLD, false)
            chips += Triple("${p.earnedPoints} / ${p.points} points", null, false)
            Ra.awardText(p.award).takeIf { it.isNotEmpty() }?.let { chips += Triple("★ $it", null, true) }
            val (got, left) = p.list.partition { it.earned }
            if (got.isNotEmpty()) secs += SheetSection("UNLOCKED · ${got.size}", got.map { row(ctx, it) })
            if (left.isNotEmpty()) secs += SheetSection("LOCKED · ${left.size}", left.map { row(ctx, it) })
            // (Older news than this? Asked again: it says so when that fails)
            if (s.error != null && !s.loading) {
                secs += SheetSection(null, listOf(
                    SheetRow("refresh", "Couldn't update", desc = s.error, value = "Try again", stay = true) { Ra.retry(g) }))
            }
        }
        if (site) {
            val id = s.id
            secs += SheetSection(null, listOf(
                SheetRow("info", "Open on retroachievements.org", desc = s.title.ifEmpty { null }, nav = true, stay = true) {
                    Launch.openUrl(ctx, Ra.gamePage(id))
                }))
        }
        val kind = "RetroAchievements" + (p?.console?.takeIf { it.isNotEmpty() }?.let { " · $it" } ?: "")
        return SheetPage(g.title, kind, chips, art(g), emptyList(), secs)
    }

    /** One achievement: its badge (grey while locked), name, what to do, points. A tells all of it. */
    private fun row(ctx: Context, a: Ra.Ach): SheetRow {
        val missable = a.type == "missable"
        val desc = (if (missable) "Missable · " else "") + a.desc
        return SheetRow("trophy", a.title, value = (if (a.earned) "✓ " else "") + "${a.points} pts", desc = desc,
            pic = { Ra.badge(a.badge, !a.earned) }, valueColor = if (a.earned) st.accent else null, stay = true) {
            val sb = StringBuilder()
            sb.append(a.title).append(" · ").append(a.points).append(if (a.points == 1) " point" else " points")
            if (a.desc.isNotEmpty()) sb.append('\n').append(a.desc)
            if (missable) sb.append("\nMissable: you can miss it for good in a playthrough")
            if (a.earned) {
                val whenText = Ra.dateText(a.dateHardcore.ifEmpty { a.date })
                sb.append("\nUnlocked").append(if (whenText.isNotEmpty()) " $whenText" else "").append(if (a.hardcore) " · hardcore" else "")
            } else {
                sb.append("\nNot unlocked yet")
            }
            Notes.show(ctx, sb.toString(), long = true)
        }
    }

    /** Inside the options: which RetroAchievements game this is – found by Twin, one with a name like it, or none. */
    private fun matchPage(ctx: Context, item: GameItem): SheetPage {
        val g = item.game
        val s = Ra.status(g)
        val chosen = Ra.choice(g)
        val rows = ArrayList<SheetRow>()
        rows += SheetRow(if (chosen == null) "check" else "refresh", "Find it automatically",
            desc = "By the game file, the same way your emulator does", value = if (chosen == null) "In use" else null, stay = true) {
            Ra.choose(g, null)
            back()
        }
        if (s != null) {
            rows += SheetRow("check", s.title.ifEmpty { "Game ${s.id}" }, desc = "In use" + howText(s.how).replace(" · ", " – "),
                value = s.progress?.let { "${it.total} achievements" }, stay = true) { back() }
        }
        val found = Ra.candidates(g)
        when {
            found == null -> rows += SheetRow("refresh", "Looking for games with a similar name…")
            found.none { it.id != s?.id } -> rows += SheetRow("x", "No other game with a similar name")
            else -> for (rg in found) {
                if (rg.id == s?.id) continue
                rows += SheetRow("trophy", rg.title, value = "${rg.count} achievements", stay = true) {
                    Ra.choose(g, rg.id)
                    back()
                }
            }
        }
        val secs = ArrayList<SheetSection>()
        secs += SheetSection("RETROACHIEVEMENTS GAME", rows)
        secs += SheetSection(null, listOf(
            SheetRow("hide", "Not on RetroAchievements", desc = "No achievements shown for this game", red = true, stay = true) {
                Ra.choose(g, -1)
                Notes.show(ctx, "Achievements hidden for this game. Undo: Settings → Achievements → Games you picked", long = true)
                back()
            }))
        return SheetPage(item.title, "RetroAchievements", emptyList(), art(g), emptyList(), secs)
    }

    // ================================================================ signing in (Settings)

    /**
     * Sign in to RetroAchievements: your username and your Web API key (like Cocoon), checked with RetroAchievements
     * before it's kept. The box stays open while it's checked, and says what was wrong. [done]: signed in.
     */
    fun signInDialog(ctx0: Context, done: (() -> Unit)? = null) {
        val ctx = Dialogs.screenFor(ctx0)
        val b = Dialogs.builder(ctx)
        val tc = b.context              // (with the window's own colors)
        // Just copied the key on retroachievements.org? Fill it in (never the SteamGridDB key).
        val copied = clipText(ctx)
        val keyStart = if (copied != null && copied.matches(Regex("[A-Za-z0-9]{32}")) && copied != Sgdb.apiKey) copied else ""
        val dp = ctx.resources.displayMetrics.density
        fun label(t: String) = TextView(tc).apply {
            text = t
            textSize = 13f
            alpha = 0.75f
            setPadding(0, (10 * dp).toInt(), 0, 0)
        }
        val name = EditText(tc).apply {
            setText(Ra.lastUser)
            hint = "Username"
            isSingleLine = true
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            imeOptions = EditorInfo.IME_ACTION_NEXT or EditorInfo.IME_FLAG_NO_EXTRACT_UI or EditorInfo.IME_FLAG_NO_FULLSCREEN
        }
        val key = EditText(tc).apply {
            setText(keyStart)
            hint = "Web API key"
            isSingleLine = true
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            imeOptions = EditorInfo.IME_ACTION_DONE or EditorInfo.IME_FLAG_NO_EXTRACT_UI or EditorInfo.IME_FLAG_NO_FULLSCREEN
        }
        val error = TextView(tc).apply {
            setTextColor(0xFFE5484D.toInt())
            textSize = 14f
            setPadding(0, (8 * dp).toInt(), 0, 0)
            visibility = android.view.View.GONE
        }
        val pad = (20 * dp).toInt()
        // The text boxes first and what they're about under them: a keyboard on this screen leaves little room
        val box = ScrollView(tc).apply {
            isFocusable = false         // (the D-pad goes from the text boxes straight to the buttons)
            addView(LinearLayout(tc).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(pad, pad / 4, pad, 0)
                addView(label("Username"))
                addView(name)
                addView(label("Web API key"))
                addView(key)
                addView(error)
                addView(TextView(tc).apply {
                    text = "Sign in with your username and your Web API key – not your password.\n" +
                        "The key: sign in at retroachievements.org, open Settings → Authentication, and copy your Web API key."
                    textSize = 14f
                    setPadding(0, pad / 2, 0, 0)
                })
            })
        }
        val dialog = b
            .setTitle("RetroAchievements")
            .setView(box)
            .setPositiveButton("Sign in", null)            // (set below: the box stays open while it's checked)
            .setNegativeButton("Cancel", null)
            .setNeutralButton("Show key", null)
            .create()
        @Suppress("DEPRECATION")
        dialog.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE or
            WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)        // (it stays whole above the keyboard)
        // No screenshots / screen recording of the key (only on a secure screen: elsewhere the box couldn't be used)
        if (Ui.secureScreen(ctx)) dialog.window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        Dialogs.show(dialog)
        val ok = dialog.getButton(AlertDialog.BUTTON_POSITIVE)
        var checking = false
        // Cancel (or Back) while it's being checked: that sign-in doesn't count, whatever RetroAchievements answers
        dialog.setOnDismissListener { if (checking) { checking = false; Ra.cancelSignIn() } }
        fun signIn() {
            if (checking) return
            Dialogs.keysAway(key)           // ("Checking…" and what was wrong are under it)
            val u = name.text.toString().trim()
            val k = key.text.toString().trim()
            when {
                u.isEmpty() -> { showError(error, "Fill in your username"); name.requestFocus(); return }
                k.isEmpty() -> { showError(error, "Paste your Web API key"); key.requestFocus(); return }
            }
            checking = true
            error.visibility = android.view.View.GONE
            ok?.isEnabled = false
            ok?.text = "Checking…"
            Ra.signIn(ctx, u, k) { err ->
                checking = false
                if (err == null) {
                    clearClipboardIf(ctx, k)
                    try { if (dialog.isShowing) dialog.dismiss() } catch (_: Exception) { }
                    Notes.show(ctx, "Signed in to RetroAchievements as ${Ra.user} ✓")
                    done?.invoke()
                } else if (dialog.isShowing) {
                    ok?.isEnabled = true
                    ok?.text = "Sign in"
                    showError(error, err)
                } else {
                    Notes.show(ctx, err, long = true)
                }
            }
        }
        ok?.setOnClickListener { signIn() }
        key.setOnEditorActionListener { _, _, _ -> signIn(); true }
        var shown = false
        dialog.getButton(AlertDialog.BUTTON_NEUTRAL)?.setOnClickListener { b ->
            shown = !shown
            key.transformationMethod = if (shown) null else android.text.method.PasswordTransformationMethod.getInstance()
            key.setSelection(key.text.length)
            (b as Button).text = if (shown) "Hide key" else "Show key"
        }
        val first = if (name.text.isEmpty()) name else key
        first.requestFocus()
        Dialogs.typeIn(first)
    }

    private fun showError(v: TextView, text: String) {
        v.text = text
        v.visibility = android.view.View.VISIBLE
        v.post { v.requestRectangleOnScreen(android.graphics.Rect(0, 0, v.width, v.height)) }     // (above the keyboard)
    }

    private fun clipText(ctx: Context): String? = try {
        val cm = ctx.getSystemService(android.content.ClipboardManager::class.java)
        cm?.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(ctx)?.toString()?.trim()
    } catch (_: Exception) { null }

    /** The key you just signed in with shouldn't stay on the clipboard where any app could read it. */
    private fun clearClipboardIf(ctx: Context, key: String) {
        if (key.isEmpty()) return
        try {
            if (clipText(ctx) == key) ctx.getSystemService(android.content.ClipboardManager::class.java)?.clearPrimaryClip()
        } catch (_: Exception) { }
    }
}
