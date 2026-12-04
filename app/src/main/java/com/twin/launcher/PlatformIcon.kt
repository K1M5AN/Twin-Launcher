package com.twin.launcher

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF

/**
 * Simple platform pictures drawn in code (no image files, no official logos): a handheld,
 * a two-screen clamshell, a disc console, a cartridge console, an arcade cabinet, a PC …
 * Each system folder shows the one that matches its platform, plus the platform's name.
 */
object PlatformIcon {

    enum class Shape { TALL_HANDHELD, WIDE_HANDHELD, CLAMSHELL, HYBRID, CART_CONSOLE, DISC_CONSOLE, ARCADE, PC, PHONE, VISOR }

    fun shapeOf(systemId: String): Shape = when (systemId) {
        "gb", "gbc" -> Shape.TALL_HANDHELD
        "gba", "gg", "lynx", "ngp", "ws", "psp" -> Shape.WIDE_HANDHELD
        "nds", "3ds" -> Shape.CLAMSHELL
        "switch" -> Shape.HYBRID
        "psx", "ps2", "gc", "wii", "saturn", "dc", "segacd", "pcecd" -> Shape.DISC_CONSOLE
        "arcade" -> Shape.ARCADE
        "dos", Game.PC -> Shape.PC
        Game.ANDROID -> Shape.PHONE
        "vb" -> Shape.VISOR
        else -> Shape.CART_CONSOLE
    }

    private val p = Ui.paint()
    private val line = Ui.paint(Paint.Style.STROKE).apply { strokeCap = Paint.Cap.ROUND }
    private val r = RectF()
    private var bx = 0f
    private var by = 0f
    private var s = 1f

    // Coordinates below are 0..1 inside the square [box].
    private fun rr(x0: Float, y0: Float, x1: Float, y1: Float, rad: Float, c: Canvas, color: Int) {
        p.color = color
        r.set(bx + x0 * s, by + y0 * s, bx + x1 * s, by + y1 * s)
        c.drawRoundRect(r, rad * s, rad * s, p)
    }

    private fun dot(x: Float, y: Float, rad: Float, c: Canvas, color: Int) {
        p.color = color
        c.drawCircle(bx + x * s, by + y * s, rad * s, p)
    }

    private fun cross(x: Float, y: Float, size: Float, c: Canvas, color: Int) {
        val t = size / 3
        rr(x - size / 2, y - t / 2, x + size / 2, y + t / 2, t * 0.25f, c, color)
        rr(x - t / 2, y - size / 2, x + t / 2, y + size / 2, t * 0.25f, c, color)
    }

    /** Screen: dark frame with a soft lit area inside. */
    private fun screen(x0: Float, y0: Float, x1: Float, y1: Float, c: Canvas, dark: Int) {
        rr(x0, y0, x1, y1, 0.025f, c, dark)
        val i = (x1 - x0) * 0.1f
        rr(x0 + i, y0 + i, x1 - i, y1 - i, 0.015f, c, 0x40FFFFFF)
    }

    /** Small game pad under a console. */
    private fun pad(cx: Float, y0: Float, c: Canvas, white: Int, dark: Int) {
        rr(cx - 0.17f, y0, cx + 0.17f, y0 + 0.15f, 0.07f, c, white)
        cross(cx - 0.085f, y0 + 0.075f, 0.075f, c, dark)
        dot(cx + 0.07f, y0 + 0.055f, 0.018f, c, dark)
        dot(cx + 0.11f, y0 + 0.09f, 0.018f, c, dark)
    }

    /**
     * Draw the platform picture for [systemId] in white into [box] (a square).
     * [dark] = the color used for screens and details (usually a dark shade of the system color).
     */
    fun draw(c: Canvas, systemId: String, box: RectF, dark: Int) {
        s = minOf(box.width(), box.height())
        bx = box.centerX() - s / 2
        by = box.centerY() - s / 2
        val w = 0xFFFFFFFF.toInt()
        when (shapeOf(systemId)) {
            Shape.TALL_HANDHELD -> {
                rr(0.27f, 0.04f, 0.73f, 0.96f, 0.07f, c, w)
                screen(0.32f, 0.10f, 0.68f, 0.46f, c, dark)
                cross(0.39f, 0.63f, 0.13f, c, dark)
                dot(0.62f, 0.60f, 0.035f, c, dark)
                dot(0.54f, 0.66f, 0.035f, c, dark)
                rr(0.40f, 0.80f, 0.48f, 0.83f, 0.015f, c, dark)
                rr(0.52f, 0.80f, 0.60f, 0.83f, 0.015f, c, dark)
            }
            Shape.WIDE_HANDHELD -> {
                rr(0.04f, 0.28f, 0.96f, 0.72f, 0.17f, c, w)
                screen(0.29f, 0.34f, 0.71f, 0.66f, c, dark)
                cross(0.16f, 0.50f, 0.11f, c, dark)
                dot(0.83f, 0.46f, 0.032f, c, dark)
                dot(0.88f, 0.55f, 0.032f, c, dark)
            }
            Shape.CLAMSHELL -> {
                rr(0.18f, 0.06f, 0.82f, 0.47f, 0.05f, c, w)
                screen(0.25f, 0.11f, 0.75f, 0.42f, c, dark)
                rr(0.18f, 0.53f, 0.82f, 0.94f, 0.05f, c, w)
                screen(0.36f, 0.58f, 0.64f, 0.88f, c, dark)
                cross(0.27f, 0.69f, 0.09f, c, dark)
                dot(0.74f, 0.66f, 0.022f, c, dark)
                dot(0.70f, 0.72f, 0.022f, c, dark)
                rr(0.30f, 0.475f, 0.70f, 0.53f, 0.02f, c, 0xB3FFFFFF.toInt())   // hinge
            }
            Shape.HYBRID -> {
                rr(0.04f, 0.27f, 0.22f, 0.73f, 0.08f, c, w)
                rr(0.78f, 0.27f, 0.96f, 0.73f, 0.08f, c, w)
                rr(0.23f, 0.27f, 0.77f, 0.73f, 0.03f, c, w)
                screen(0.27f, 0.32f, 0.73f, 0.68f, c, dark)
                dot(0.13f, 0.40f, 0.04f, c, dark)
                dot(0.87f, 0.58f, 0.04f, c, dark)
                cross(0.13f, 0.58f, 0.07f, c, dark)
                dot(0.87f, 0.40f, 0.02f, c, dark)
            }
            Shape.CART_CONSOLE -> {
                rr(0.33f, 0.16f, 0.67f, 0.40f, 0.02f, c, w)                       // cartridge
                rr(0.38f, 0.20f, 0.62f, 0.32f, 0.015f, c, dark)                  // its label
                rr(0.10f, 0.38f, 0.90f, 0.66f, 0.05f, c, w)                       // console
                rr(0.30f, 0.38f, 0.70f, 0.41f, 0.01f, c, dark)                    // slot
                rr(0.16f, 0.55f, 0.26f, 0.59f, 0.015f, c, dark)
                rr(0.30f, 0.55f, 0.40f, 0.59f, 0.015f, c, dark)
                dot(0.82f, 0.57f, 0.02f, c, dark)
                pad(0.5f, 0.73f, c, w, dark)
            }
            Shape.DISC_CONSOLE -> {
                dot(0.5f, 0.27f, 0.19f, c, w)                                     // disc
                line.color = dark
                line.strokeWidth = s * 0.012f
                c.drawCircle(bx + 0.5f * s, by + 0.27f * s, 0.13f * s, line)
                dot(0.5f, 0.27f, 0.05f, c, dark)
                dot(0.5f, 0.27f, 0.02f, c, w)
                rr(0.10f, 0.36f, 0.90f, 0.64f, 0.05f, c, w)                       // console
                rr(0.18f, 0.45f, 0.62f, 0.48f, 0.015f, c, dark)                   // disc slot
                dot(0.76f, 0.47f, 0.025f, c, dark)
                dot(0.83f, 0.47f, 0.025f, c, dark)
                pad(0.5f, 0.71f, c, w, dark)
            }
            Shape.ARCADE -> {
                rr(0.30f, 0.05f, 0.70f, 0.95f, 0.03f, c, w)
                rr(0.34f, 0.09f, 0.66f, 0.17f, 0.015f, c, dark)                   // marquee
                screen(0.34f, 0.21f, 0.66f, 0.47f, c, dark)
                rr(0.25f, 0.51f, 0.75f, 0.60f, 0.02f, c, w)                       // control panel
                line.color = dark
                line.strokeWidth = s * 0.02f
                c.drawLine(bx + 0.38f * s, by + 0.55f * s, bx + 0.38f * s, by + 0.49f * s, line)
                dot(0.38f, 0.485f, 0.025f, c, dark)                               // joystick
                dot(0.54f, 0.555f, 0.022f, c, dark)
                dot(0.62f, 0.555f, 0.022f, c, dark)
                rr(0.45f, 0.70f, 0.55f, 0.84f, 0.015f, c, dark)                   // coin door
            }
            Shape.PC -> {
                rr(0.16f, 0.10f, 0.84f, 0.58f, 0.04f, c, w)
                screen(0.21f, 0.15f, 0.79f, 0.53f, c, dark)
                rr(0.44f, 0.58f, 0.56f, 0.66f, 0.01f, c, w)
                rr(0.32f, 0.66f, 0.68f, 0.70f, 0.02f, c, w)
                rr(0.12f, 0.75f, 0.88f, 0.91f, 0.03f, c, w)                       // keyboard
                for (row in 0 until 2) for (k in 0 until 8) {
                    val x = 0.16f + k * 0.087f
                    val y = 0.78f + row * 0.055f
                    rr(x, y, x + 0.06f, y + 0.035f, 0.008f, c, dark)
                }
            }
            Shape.PHONE -> {
                rr(0.31f, 0.05f, 0.69f, 0.95f, 0.08f, c, w)
                rr(0.35f, 0.12f, 0.65f, 0.86f, 0.03f, c, dark)
                for (row in 0 until 3) for (k in 0 until 2) {
                    val x = 0.40f + k * 0.11f
                    val y = 0.20f + row * 0.15f
                    rr(x, y, x + 0.09f, y + 0.09f, 0.025f, c, 0x66FFFFFF)
                }
                rr(0.45f, 0.89f, 0.55f, 0.91f, 0.01f, c, dark)
            }
            Shape.VISOR -> {
                rr(0.10f, 0.28f, 0.90f, 0.58f, 0.13f, c, w)
                dot(0.34f, 0.43f, 0.09f, c, dark)
                dot(0.66f, 0.43f, 0.09f, c, dark)
                rr(0.46f, 0.58f, 0.54f, 0.82f, 0.02f, c, w)
                rr(0.28f, 0.82f, 0.72f, 0.88f, 0.03f, c, w)
            }
        }
    }
}
