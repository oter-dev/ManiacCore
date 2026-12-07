package dev.oter.maniacaddon.webui

import net.minecraft.client.Minecraft
import net.minecraft.client.gui.Font
import net.minecraft.client.gui.GuiGraphics
import kotlin.math.hypot
import kotlin.math.sin

object DormHorrorBackground {

    private var smoothMx = 0.5f
    private var smoothMy = 0.5f

    private data class Dust(var x: Float, var y: Float, val speed: Float, val size: Int)
    private val dusts = List(18) { i ->
        Dust(
            x = ((i * 41) % 100) / 100f,
            y = ((i * 67) % 100) / 100f,
            speed = 0.00025f + (i % 4) * 0.00012f,
            size = if (i % 3 == 0) 2 else 1
        )
    }

    fun render(g: GuiGraphics, font: Font, w: Int, h: Int, mouseX: Int, mouseY: Int, pageTag: String) {
        val mc = Minecraft.getInstance()
        if (mc.level != null) {
            // Внутри игры — чистый затемнённый фон поверх живого 3D-мира
            g.fill(0, 0, w, h, 0xB807080C.toInt())
            drawMinimalTopBar(g, font, w, pageTag, inWorld = true)
            return
        }

        val targetMx = (mouseX.toFloat() / w.coerceAtLeast(1)).coerceIn(0f, 1f)
        val targetMy = (mouseY.toFloat() / h.coerceAtLeast(1)).coerceIn(0f, 1f)
        smoothMx += (targetMx - smoothMx) * 0.10f
        smoothMy += (targetMy - smoothMy) * 0.10f

        val now = System.currentTimeMillis()
        val time = now / 1000.0

        // Едва заметное дыхание лампы без резкого стробоскопа
        val lampDim = (now % 7600L) in 140L..210L
        val parX = ((smoothMx - 0.5f) * 28f).toInt()
        val parY = ((smoothMy - 0.5f) * 14f).toInt()
        val vpX = (w * 0.67f).toInt() - parX
        val vpY = (h * 0.45f).toInt() - parY

        // База
        g.fill(0, 0, w, h, 0xFF07080CL.toInt())

        // Дальний торец коридора
        val farW = (w * 0.17f).toInt().coerceAtLeast(120)
        val farH = (h * 0.30f).toInt().coerceAtLeast(130)
        val fx1 = vpX - farW / 2
        val fy1 = vpY - farH / 2
        val fx2 = vpX + farW / 2
        val fy2 = vpY + farH / 2

        g.fill(fx1, fy1, fx2, fy2, if (lampDim) 0xFF0A0B10L.toInt() else 0xFF10121AL.toInt())

        // Холодный лунный проём в конце коридора
        val winW = (farW * 0.48f).toInt()
        val winH = (farH * 0.46f).toInt()
        val wx1 = vpX - winW / 2
        val wy1 = fy1 + 14
        g.fill(wx1, wy1, wx1 + winW, wy1 + winH, 0xFF172033L.toInt())
        g.fill(wx1 + winW / 2 - 1, wy1, wx1 + winW / 2 + 1, wy1 + winH, 0xFF07080CL.toInt())
        g.fill(wx1, wy1 + winH / 2 - 1, wx1 + winW, wy1 + winH / 2 + 1, 0xFF07080CL.toInt())

        // Чистая перспектива стен, пола и потолка общежития
        val steps = 22
        for (i in 0 until steps) {
            val t0 = i.toFloat() / steps
            val t1 = (i + 1).toFloat() / steps
            val xL0 = lerp(0, fx1, t0)
            val xL1 = lerp(0, fx1, t1)
            val xR0 = lerp(w, fx2, t0)
            val xR1 = lerp(w, fx2, t1)
            val yT0 = lerp(0, fy1, t0)
            val yB0 = lerp(h, fy2, t0)
            val yT1 = lerp(0, fy1, t1)
            val yB1 = lerp(h, fy2, t1)

            val k = (1f - t0 * 0.62f) * (if (lampDim) 0.55f else 1f)
            val wallC = shade(0x18, 0x1A, 0x24, k)
            val wainscotC = shade(0x12, 0x18, 0x1D, k)
            val floorC = if (i % 2 == 0) shade(0x0E, 0x10, 0x16, k) else shade(0x0B, 0x0C, 0x11, k)
            val ceilC = shade(0x09, 0x0A, 0x0E, k)

            g.fill(xL0, yT0, xL1 + 1, yB0, wallC)
            g.fill(xR1 - 1, yT0, xR0, yB0, wallC)

            val midY = (yT0 + yB0) / 2
            g.fill(xL0, midY, xL1 + 1, yB0, wainscotC)
            g.fill(xR1 - 1, midY, xR0, yB0, wainscotC)

            g.fill(xL0, yT0, xR0, yT1 + 1, ceilC)
            g.fill(xL0, yB1 - 1, xR0, yB0, floorC)
        }

        // Двери комнат общежития
        drawDormDoor(g, font, vpX, vpY, farW, farH, -1, 0.36f, "301", lit = true, w = w, h = h)
        drawDormDoor(g, font, vpX, vpY, farW, farH, 1, 0.30f, "302", lit = false, w = w, h = h)
        drawDormDoor(g, font, vpX, vpY, farW, farH, 1, 0.64f, "304", lit = !lampDim, w = w, h = h)

        // Силуэт маньяка в конце коридора (реагирует на наведение курсора)
        val dist = hypot((mouseX - vpX).toDouble(), (mouseY - vpY).toDouble())
        val manW = 16
        val manH = (farH * 0.58f).toInt()
        val mx = vpX - manW / 2 + 12
        val my = fy2 - manH
        g.fill(mx, my + 10, mx + manW, fy2, 0xFF040507L.toInt())
        g.fill(mx + 3, my, mx + manW - 3, my + 10, 0xFF040507L.toInt())
        if (dist < 130.0 || lampDim) {
            val eye = if (dist < 95.0) 0xFFFF2E54L.toInt() else 0xFFA31C36L.toInt()
            g.fill(mx + 4, my + 4, mx + 6, my + 5, eye)
            g.fill(mx + 10, my + 4, mx + 12, my + 5, eye)
        }

        // Лампа под потолком
        val sway = (sin(time * 1.1) * 4.0).toInt()
        val lampX = vpX + sway
        val lampY = (fy1 * 0.64f).toInt()
        g.fill(vpX, 0, lampX + 1, lampY, 0xFF1A1C24L.toInt())
        g.fill(lampX - 24, lampY, lampX + 24, lampY + 4, if (lampDim) 0xFF313646L.toInt() else 0xFFE6ECF8L.toInt())

        // Пыль в воздухе
        for (d in dusts) {
            d.y -= d.speed
            if (d.y < 0f) d.y = 1f
            val dx = (d.x * w).toInt()
            val dy = (d.y * h).toInt()
            g.fill(dx, dy, dx + d.size, dy + d.size, 0x2EDCE2F2L.toInt())
        }

        // Лёгкое затемнение слева под меню (однотонное полупрозрачное, без полосатого градиента)
        g.fill(0, 0, (w * 0.36f).toInt().coerceAtLeast(320), h, 0x5506070AL.toInt())

        drawMinimalTopBar(g, font, w, pageTag, inWorld = false)
    }

    private fun drawMinimalTopBar(g: GuiGraphics, font: Font, w: Int, pageTag: String, inWorld: Boolean) {
        g.fill(0, 0, w, 34, 0xCC07080CL.toInt())
        g.fill(0, 34, w, 35, 0xFF1A1D28L.toInt())

        val title = if (inWorld) "MANIAC // В ИГРЕ [$pageTag]" else "MANIAC // ОБЩЕЖИТИЕ [$pageTag]"
        g.drawString(font, title, 24, 13, 0xFF8C92A8L.toInt(), false)

        val dotOn = (System.currentTimeMillis() / 700L) % 2L == 0L
        val status = if (inWorld) "LIVE" else "ONLINE"
        val sw = font.width(status)
        g.fill(w - sw - 38, 15, w - sw - 33, 20, if (dotOn) 0xFFFF2E54L.toInt() else 0xFF5A1624L.toInt())
        g.drawString(font, status, w - sw - 24, 13, 0xFFD7DCE8L.toInt(), false)
    }

    private fun drawDormDoor(
        g: GuiGraphics,
        font: Font,
        vpX: Int,
        vpY: Int,
        farW: Int,
        farH: Int,
        side: Int,
        dist: Float,
        room: String,
        lit: Boolean,
        w: Int,
        h: Int
    ) {
        val fx = if (side < 0) vpX - farW / 2 else vpX + farW / 2
        val sx = if (side < 0) 0 else w
        val x0 = lerp(sx, fx, dist)
        val x1 = lerp(sx, fx, (dist + 0.13f).coerceAtMost(0.95f))
        val left = minOf(x0, x1)
        val right = maxOf(x0, x1)

        val topWall = lerp(0, vpY - farH / 2, dist)
        val botWall = lerp(h, vpY + farH / 2, dist)
        val doorTop = topWall + ((botWall - topWall) * 0.25f).toInt()
        if (right - left < 8 || botWall - doorTop < 16) return

        g.fill(left, doorTop, right, botWall, 0xFF090A0EL.toInt())
        g.fill(left + 2, doorTop + 2, right - 2, botWall - 1, 0xFF151720L.toInt())
        g.fill(left + 3, doorTop + 3, right - 3, doorTop + 9, if (lit) 0x55FF2E54L.toInt() else 0xFF0C0D12L.toInt())

        if (right - left >= 26) {
            g.drawString(font, room, left + 5, doorTop + 14, 0xFF5E6478L.toInt(), false)
        }
    }

    private fun lerp(a: Int, b: Int, t: Float): Int = (a + (b - a) * t).toInt()

    private fun shade(r: Int, g: Int, b: Int, k: Float): Int {
        val rr = (r * k).toInt().coerceIn(0, 255)
        val gg = (g * k).toInt().coerceIn(0, 255)
        val bb = (b * k).toInt().coerceIn(0, 255)
        return (0xFF shl 24) or (rr shl 16) or (gg shl 8) or bb
    }
}