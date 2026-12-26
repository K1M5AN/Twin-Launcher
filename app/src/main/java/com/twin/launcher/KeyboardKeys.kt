package com.twin.launcher

import android.view.KeyEvent

/**
 * Twin keyboard's keys: 3 sets (ABC, ?123, PC), each 4 rows of 10 columns (a key can be 2, 3 or 5 wide).
 * ?123 has a second page with more signs ([SYM2]), like Android's own keyboard.
 * Plain Kotlin, nothing of Android's screens: [KeyboardView] draws them, [KbState] says what a press does,
 * [KeyboardPanel] sends it.
 */
object KbLayout {
    enum class Kind { CH, SPACE, ENTER, DEL, SHIFT, MOD, KEY, ARROW, COMBO, LAYER }

    /**
     * One key: what it is, its label, how many columns wide, the Android key it sends (KEY, ARROW, COMBO) and,
     * for a COMBO, the modifiers that go with it. A LAYER shows another set of keys: [code] says which.
     * [rot]: an arrow's direction (0 = up). [c0] / [c1]: its columns.
     */
    class Key(val kind: Kind, val label: String, val u: Int = 1, val code: Int = 0, val meta: Int = 0, val rot: Float = 0f) {
        var c0 = 0; internal set
        var c1 = 0; internal set
        /** A letter Shift makes a capital (not a sign like π). */
        val isLetter get() = kind == Kind.CH && label[0] in 'a'..'z'
    }

    const val ABC = 0
    const val SYM = 1
    const val PC = 2
    /** The second page of ?123: no name of its own on the top line, its key in [SYM] opens it. */
    const val SYM2 = 3
    /** The top line's sets, and what L1 / R1 go through. */
    val NAMES = arrayOf("ABC", "?123", "PC")

    /** Which of [NAMES] the set [layer] belongs to. */
    fun tabOf(layer: Int) = if (layer == SYM2) SYM else layer

    /**
     * The top line's Copy, Paste and Cut (in that order): Ctrl + C, Ctrl + V, Ctrl + X, what any text box and any PC
     * program knows (the app decides: Copy and Cut take what's selected there, and a password box gives nothing).
     */
    val EDITS = listOf(
        Key(Kind.COMBO, "Copy", 1, KeyEvent.KEYCODE_C, KbState.CTRL),
        Key(Kind.COMBO, "Paste", 1, KeyEvent.KEYCODE_V, KbState.CTRL),
        Key(Kind.COMBO, "Cut", 1, KeyEvent.KEYCODE_X, KbState.CTRL),
    )

    private fun ch(s: String) = s.map { Key(Kind.CH, it.toString()) }
    private fun key(label: String, code: Int) = Key(Kind.KEY, label, 1, code)

    /** A key to another set of keys: [label] shows the set [to]. */
    private fun go(label: String, to: Int, u: Int = 1) = Key(Kind.LAYER, label, u, to)

    /** The keys to other sets ([first], 2 columns), space, ".", Enter: the bottom row of ABC and ?123. */
    private fun bottom(vararg first: Key) = first.toList() +
        listOf(Key(Kind.SPACE, "space", 5), Key(Kind.CH, "."), Key(Kind.ENTER, "Enter", 2))

    private fun build(rows: List<List<Key>>): List<List<Key>> {
        for (row in rows) {
            var c = 0
            for (k in row) { k.c0 = c; c += k.u; k.c1 = c }
        }
        return rows
    }

    /** The sets, in the order of [ABC], [SYM], [PC], [SYM2]. Each key belongs to one set only. */
    val sets: List<List<List<Key>>> = listOf(
        build(listOf(
            ch("qwertyuiop"),
            ch("asdfghjkl'"),
            listOf(Key(Kind.SHIFT, "Shift")) + ch("zxcvbnm") + Key(Kind.DEL, "Backspace", 2),
            bottom(go("?123", SYM, 2)),
        )),
        build(listOf(
            ch("1234567890"),
            ch("!@#$%&*()-"),
            ch("_=+?,\"/:;") + Key(Kind.DEL, "Backspace"),
            bottom(go("ABC", ABC), go("=\\<", SYM2)),
        )),
        build(listOf(
            (1..10).map { key("F$it", KeyEvent.KEYCODE_F1 + it - 1) },
            listOf(key("F11", KeyEvent.KEYCODE_F11), key("F12", KeyEvent.KEYCODE_F12), key("Ins", KeyEvent.KEYCODE_INSERT),
                key("Del", KeyEvent.KEYCODE_FORWARD_DEL), key("Home", KeyEvent.KEYCODE_MOVE_HOME), key("End", KeyEvent.KEYCODE_MOVE_END),
                key("PgUp", KeyEvent.KEYCODE_PAGE_UP), key("PgDn", KeyEvent.KEYCODE_PAGE_DOWN), Key(Kind.DEL, "Backspace", 2)),
            listOf(Key(Kind.MOD, "Ctrl", 2), Key(Kind.MOD, "Alt", 2), Key(Kind.SHIFT, "Shift", 2),
                Key(Kind.ARROW, "Left", 1, KeyEvent.KEYCODE_DPAD_LEFT, rot = 270f), Key(Kind.ARROW, "Up", 1, KeyEvent.KEYCODE_DPAD_UP),
                Key(Kind.ARROW, "Down", 1, KeyEvent.KEYCODE_DPAD_DOWN, rot = 180f), Key(Kind.ARROW, "Right", 1, KeyEvent.KEYCODE_DPAD_RIGHT, rot = 90f)),
            listOf(key("Esc", KeyEvent.KEYCODE_ESCAPE), key("Tab", KeyEvent.KEYCODE_TAB),
                Key(Kind.COMBO, "Alt + Tab", 2, KeyEvent.KEYCODE_TAB, KbState.ALT),
                Key(Kind.COMBO, "Alt + Enter", 2, KeyEvent.KEYCODE_ENTER, KbState.ALT),
                Key(Kind.COMBO, "Alt + F4", 2, KeyEvent.KEYCODE_F4, KbState.ALT),
                Key(Kind.ENTER, "Enter", 2)),
        )),
        // (Android's own second page, with its < and > in the third row)
        build(listOf(
            ch("~`|•√π÷×§∆"),
            ch("£¢€¥^°={}\\"),
            ch("%©®™✓[]<>") + Key(Kind.DEL, "Backspace"),
            bottom(go("ABC", ABC), go("?123", SYM)),
        )),
    )

    private const val US_SHIFTED = "!@#$%^&*()"
    private const val US_PUNCT = "-=[]\\;',./`"
    private const val US_PUNCT_SHIFTED = "_+{}|:\"<>?~"
    private val US_PUNCT_KEYS = intArrayOf(KeyEvent.KEYCODE_MINUS, KeyEvent.KEYCODE_EQUALS, KeyEvent.KEYCODE_LEFT_BRACKET,
        KeyEvent.KEYCODE_RIGHT_BRACKET, KeyEvent.KEYCODE_BACKSLASH, KeyEvent.KEYCODE_SEMICOLON, KeyEvent.KEYCODE_APOSTROPHE,
        KeyEvent.KEYCODE_COMMA, KeyEvent.KEYCODE_PERIOD, KeyEvent.KEYCODE_SLASH, KeyEvent.KEYCODE_GRAVE)

    /**
     * The key of a US PC keyboard that types [c], and whether it needs Shift ("!" = Shift + 1), or null.
     * What a game gets from a USB keyboard, so Windows games (and their emulators) read it the same way.
     */
    fun usKey(c: Char): Pair<Int, Boolean>? = when (c) {
        in 'a'..'z' -> KeyEvent.KEYCODE_A + (c - 'a') to false
        in 'A'..'Z' -> KeyEvent.KEYCODE_A + (c - 'A') to true
        in '0'..'9' -> KeyEvent.KEYCODE_0 + (c - '0') to false
        ' ' -> KeyEvent.KEYCODE_SPACE to false
        else -> {
            val s = US_SHIFTED.indexOf(c)
            val p = US_PUNCT.indexOf(c)
            val ps = US_PUNCT_SHIFTED.indexOf(c)
            when {
                s >= 0 -> KeyEvent.KEYCODE_0 + (s + 1) % 10 to true        // ! … ( are Shift + 1 … 9, ) is Shift + 0
                p >= 0 -> US_PUNCT_KEYS[p] to false
                ps >= 0 -> US_PUNCT_KEYS[ps] to true
                else -> null
            }
        }
    }

    /** The Thor button that does a key's job, shown on the key (Y Shift, B Backspace, X space, START Enter). */
    fun padLabel(k: Key): String = when (k.kind) {
        Kind.SHIFT -> "Y"
        Kind.DEL -> "B"
        Kind.SPACE -> "X"
        Kind.ENTER -> "START"
        else -> ""
    }
}

/**
 * What's going on in Twin keyboard: the set of keys shown, Shift (off, once, caps), Ctrl and Alt (on for the next key),
 * and the ring the controller moves. [press] says what a key sends; the keyboard on screen and the buttons both use it.
 */
class KbState {
    /** What a key press sends. [label]: for the "Sent" note (keys that type nothing you can see). */
    sealed class Out(val meta: Int, val label: String) {
        class Text(val c: Char, meta: Int, label: String) : Out(meta, label)
        class Code(val code: Int, meta: Int, label: String) : Out(meta, label)
        class Backspace(meta: Int, label: String) : Out(meta, label)
        class Enter(meta: Int, label: String) : Out(meta, label)
    }

    /** What a button of the Thor did. */
    sealed class Pad {
        /** Not one of the keyboard's buttons: it goes on to the app. */
        object NotOurs : Pad()
        /** Used (the ring moved, the keys changed, or nothing to do). */
        object Used : Pad()
        object Hide : Pad()
        class Press(val out: Out?, val row: Int, val index: Int) : Pad()
    }

    var layer = KbLayout.ABC; private set
    /** 0 off, 1 the next letter, 2 caps lock. */
    var shift = 0; private set
    var ctrl = false; private set
    var alt = false; private set
    /** The ring: row, key in the row, and the column it aims for going up and down. */
    var row = 0; private set
    var index = 0; private set
    private var aim = 0.5f

    val rows: List<List<KbLayout.Key>> get() = KbLayout.sets[layer]
    val ringKey: KbLayout.Key get() = rows[row][index]

    /** Opening: the ring on the first key (Q in ABC), Shift / Ctrl / Alt off. The set stays the one you used. */
    fun reset() {
        shift = 0; ctrl = false; alt = false
        row = 0; index = 0; aim = 0.5f
    }

    /** "Ctrl + Alt + " while they're on (for the keyboard's top line), else "". */
    fun modsText(): String = (if (ctrl) "Ctrl + " else "") + (if (alt) "Alt + " else "")

    fun ringTo(r: Int, i: Int) {
        val k = KbLayout.sets[layer].getOrNull(r)?.getOrNull(i) ?: return
        row = r; index = i; aim = (k.c0 + k.c1) / 2f
    }

    /** The D-pad: left / right go round the row, up / down keep the column. False at the top / bottom edge. */
    fun move(dr: Int, dc: Int): Boolean {
        if (dc != 0) {
            val r = rows[row]
            index = ((index + dc) % r.size + r.size) % r.size
            aim = (r[index].c0 + r[index].c1) / 2f
            return true
        }
        val to = row + dr
        if (dr == 0 || to !in rows.indices) return false
        row = to
        index = keyUnder(rows[to])
        return true
    }

    private fun keyUnder(r: List<KbLayout.Key>): Int {
        val i = r.indexOfFirst { aim >= it.c0 && aim < it.c1 }
        return if (i >= 0) i else r.size - 1
    }

    /** Another set of keys; the ring keeps its row and column. */
    fun setLayer(l: Int) {
        if (l !in KbLayout.sets.indices) return
        layer = l
        index = keyUnder(rows[row])
    }

    /** L1 / R1: the set before or after this one (?123's second page counts as ?123). */
    fun stepLayer(d: Int) = KbLayout.NAMES.size.let { n -> setLayer(((KbLayout.tabOf(layer) + d) % n + n) % n) }

    /** Where the first key of [kind] is in this set, or null. */
    fun find(kind: KbLayout.Kind): Pair<Int, Int>? {
        rows.forEachIndexed { r, row -> row.forEachIndexed { i, k -> if (k.kind == kind) return r to i } }
        return null
    }

    /**
     * Pressing key [i] of row [r]: what it sends (null: it only changes Shift / Ctrl / Alt, or the set of keys).
     * Shift "once" goes off after the next key; Ctrl and Alt go off after the next key too.
     */
    fun press(r: Int, i: Int): Out? {
        val k = rows.getOrNull(r)?.getOrNull(i) ?: return null
        val shiftOnce = shift == 1
        val mods = (if (ctrl) CTRL else 0) or (if (alt) ALT else 0)
        val prefix = modsText()
        fun used() { if (shiftOnce) shift = 0; ctrl = false; alt = false }
        return when (k.kind) {
            KbLayout.Kind.CH, KbLayout.Kind.SPACE -> {
                val raw = if (k.kind == KbLayout.Kind.SPACE) ' ' else k.label[0]
                // (Caps with Ctrl / Alt: Ctrl + A stays Ctrl + A; only Shift itself adds Shift)
                val c = if (k.isLetter && (shift == 1 || (shift > 1 && mods == 0))) raw.uppercaseChar() else raw
                used()
                Out.Text(c, mods, if (mods != 0) prefix + (if (c == ' ') "Space" else c.uppercaseChar().toString()) else "")
            }
            KbLayout.Kind.DEL -> {
                val m = mods or (if (shiftOnce) SHIFT else 0)
                used()
                Out.Backspace(m, withShift(prefix, shiftOnce) + "Backspace")
            }
            KbLayout.Kind.ENTER -> {
                val m = mods or (if (shiftOnce) SHIFT else 0)
                used()
                Out.Enter(m, withShift(prefix, shiftOnce) + "Enter")
            }
            KbLayout.Kind.KEY, KbLayout.Kind.ARROW -> {
                val m = mods or (if (shiftOnce) SHIFT else 0)
                used()
                Out.Code(k.code, m, withShift(prefix, shiftOnce) + k.label)
            }
            KbLayout.Kind.COMBO -> { used(); Out.Code(k.code, k.meta, k.label) }
            KbLayout.Kind.MOD -> {
                if (k.label == "Ctrl") ctrl = !ctrl else alt = !alt
                null
            }
            KbLayout.Kind.SHIFT -> { shift = (shift + 1) % 3; null }
            KbLayout.Kind.LAYER -> { setLayer(k.code); null }
        }
    }

    private fun withShift(prefix: String, on: Boolean) = if (on) prefix + "Shift + " else prefix

    /**
     * Copy, Paste or Cut on the top line ([k], one of [KbLayout.EDITS]): its own Ctrl shortcut, like the PC set's
     * Alt + Tab; Shift (once), Ctrl and Alt go off as after any key.
     */
    fun shortcut(k: KbLayout.Key): Out {
        if (shift == 1) shift = 0
        ctrl = false; alt = false
        return Out.Code(k.code, k.meta, k.label)
    }

    /** A key of [kind] (the button's job, e.g. B = Backspace): the one in this set, or the job itself if it has none. */
    private fun pressKind(kind: KbLayout.Kind): Pad {
        val at = find(kind)
        if (at != null) return Pad.Press(press(at.first, at.second), at.first, at.second)
        return when (kind) {
            KbLayout.Kind.SPACE -> {
                // PC has no space key: X still types a space
                val mods = (if (ctrl) CTRL else 0) or (if (alt) ALT else 0)
                val label = if (mods != 0) modsText() + "Space" else ""
                if (shift == 1) shift = 0
                ctrl = false; alt = false
                Pad.Press(Out.Text(' ', mods, label), -1, -1)
            }
            KbLayout.Kind.SHIFT -> { shift = (shift + 1) % 3; Pad.Used }
            else -> Pad.Used
        }
    }

    /**
     * A button of the Thor while the keyboard shows. [first]: not a repeat (held down).
     * D-pad moves the ring, A presses its key, B deletes, X space, Y Shift, L1 / R1 the sets, START Enter, SELECT hides.
     */
    fun pad(code: Int, first: Boolean): Pad = when (code) {
        KeyEvent.KEYCODE_DPAD_UP -> { move(-1, 0); Pad.Used }
        KeyEvent.KEYCODE_DPAD_DOWN -> { move(1, 0); Pad.Used }
        KeyEvent.KEYCODE_DPAD_LEFT -> { move(0, -1); Pad.Used }
        KeyEvent.KEYCODE_DPAD_RIGHT -> { move(0, 1); Pad.Used }
        KeyEvent.KEYCODE_BUTTON_A, KeyEvent.KEYCODE_DPAD_CENTER -> if (first) Pad.Press(press(row, index), row, index) else Pad.Used
        KeyEvent.KEYCODE_BUTTON_B -> pressKind(KbLayout.Kind.DEL)           // held: keeps deleting
        KeyEvent.KEYCODE_BUTTON_X -> if (first) pressKind(KbLayout.Kind.SPACE) else Pad.Used
        KeyEvent.KEYCODE_BUTTON_Y -> if (first) pressKind(KbLayout.Kind.SHIFT) else Pad.Used
        KeyEvent.KEYCODE_BUTTON_L1 -> { if (first) stepLayer(-1); Pad.Used }
        KeyEvent.KEYCODE_BUTTON_R1 -> { if (first) stepLayer(1); Pad.Used }
        KeyEvent.KEYCODE_BUTTON_START -> if (first) pressKind(KbLayout.Kind.ENTER) else Pad.Used
        KeyEvent.KEYCODE_BUTTON_SELECT -> if (first) Pad.Hide else Pad.Used
        else -> Pad.NotOurs
    }

    companion object {
        const val CTRL = KeyEvent.META_CTRL_ON or KeyEvent.META_CTRL_LEFT_ON
        const val ALT = KeyEvent.META_ALT_ON or KeyEvent.META_ALT_LEFT_ON
        const val SHIFT = KeyEvent.META_SHIFT_ON or KeyEvent.META_SHIFT_LEFT_ON
    }
}
