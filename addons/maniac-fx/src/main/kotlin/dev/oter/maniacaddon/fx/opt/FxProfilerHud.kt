package dev.oter.maniacaddon.fx.opt

import dev.oter.maniacaddon.fx.config.FxConfig
import dev.oter.maniacaddon.fx.render.ParticlePool
import dev.oter.maniacaddon.fx.render.TrailPool
import dev.oter.maniacaddon.fx.vfx.FxManager
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiGraphics
import kotlin.math.roundToInt

/**
 * Профилировщик FPS, 1% low, пулов частиц и памяти в правом верхнем углу (/maniacfx hud).
 */
object FxProfilerHud {
    fun render(gui: GuiGraphics) {
        if (!FxConfig.current.showProfilerHud) return
        val mc = Minecraft.getInstance()
        val font = mc.font

        val fps = AdaptiveFpsGovernor.emaFps.roundToInt()
        val low1 = AdaptiveFpsGovernor.onePercentLowFps.roundToInt()
        val frameMs = String.format("%.1f", AdaptiveFpsGovernor.emaFrameMs)
        val tier = AdaptiveFpsGovernor.activeTier
        val shaders = if (ShaderCompat.isShaderPackActive()) "ON" else "OFF"

        val rt = Runtime.getRuntime()
        val usedMb = (rt.totalMemory() - rt.freeMemory()) / (1024 * 1024)
        val maxMb = rt.maxMemory() / (1024 * 1024)

        val lines = listOf(
            "§bManiacFX §7| §fFPS: §a$fps §7(1% low: §e$low1§7) §f${frameMs}ms",
            "§7Tier: §e${tier.label} §7| Shaders: §d$shaders §7| Mode: §f${FxConfig.current.qualityMode.name}",
            "§7VFX: §f${FxManager.activeCount} §7(culled: §8${FxManager.culledThisFrame}§7) | Particles: §f${ParticlePool.count}/${tier.particleBudget}",
            "§7Trails: §f${TrailPool.activeCount}/${TrailPool.MAX_TRAILS} | Heap: §f${usedMb}§7/${maxMb}MB"
        )

        val maxLineW = lines.maxOf { font.width(it) }
        val boxW = maxLineW + 12
        val boxH = lines.size * 11 + 8
        val margin = 8

        val x0 = (gui.guiWidth() - boxW - margin).coerceAtLeast(margin)
        val y0 = margin
        val x1 = x0 + boxW
        val y1 = y0 + boxH
        val border = 0xFF3A4E7A.toInt()

        gui.fill(x0, y0, x1, y1, 0xA80B0E17.toInt())
        gui.fill(x0, y0, x1, y0 + 1, border)
        gui.fill(x0, y1 - 1, x1, y1, border)
        gui.fill(x0, y0, x0 + 1, y1, border)
        gui.fill(x1 - 1, y0, x1, y1, border)

        var textY = y0 + 5
        for (line in lines) {
            gui.drawString(font, line, x0 + 6, textY, 0xFFFFFFFF.toInt(), true)
            textY += 11
        }
    }
}