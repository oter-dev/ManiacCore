package dev.oter.maniaccore.client.ui

import dev.oter.maniaccore.Maniaccore
import dev.oter.maniaccore.api.ManiacApi
import dev.oter.maniaccore.api.game.DormRole
import dev.oter.maniaccore.api.ui.HollowTheme
import dev.oter.maniaccore.api.ui.HudCanvas
import dev.oter.maniaccore.client.CorePromptService
import net.minecraft.client.DeltaTracker
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiGraphics
import net.minecraft.client.gui.components.PlayerFaceRenderer
import net.minecraft.resources.ResourceLocation
import net.neoforged.neoforge.client.event.RegisterGuiLayersEvent
import net.neoforged.neoforge.client.event.RenderGuiLayerEvent
import net.neoforged.neoforge.client.gui.VanillaGuiLayers
import kotlin.math.sin

object DormHudOverlay {
    val HUD_LAYER_ID: ResourceLocation = ResourceLocation.fromNamespaceAndPath(Maniaccore.MOD_ID, "dorm_hud")

    fun registerLayers(event: RegisterGuiLayersEvent) {
        event.registerAboveAll(HUD_LAYER_ID, ::renderLayer)
    }

    fun onRenderGuiLayerPre(event: RenderGuiLayerEvent.Pre) {
        val inVent = ManiacApi.ventsOrNull()?.isLocalPlayerInVent() == true
        if (inVent) {
            if (event.name.namespace == "minecraft") {
                event.setCanceled(true)
            }
            return
        }

        if (event.name == VanillaGuiLayers.PLAYER_HEALTH ||
            event.name == VanillaGuiLayers.ARMOR_LEVEL ||
            event.name == VanillaGuiLayers.FOOD_LEVEL
        ) {
            event.setCanceled(true)
        }
    }

    private fun renderLayer(guiGraphics: GuiGraphics, deltaTracker: DeltaTracker) {
        val mc = Minecraft.getInstance()
        val player = mc.player ?: return
        if (mc.options.hideGui) return

        if (ManiacApi.ventsOrNull()?.isLocalPlayerInVent() == true) return

        val font = mc.font
        val screenW = mc.window.guiScaledWidth
        val screenH = mc.window.guiScaledHeight
        val match = ManiacApi.game().matchState.value
        val balance = ManiacApi.economy().localBalance.value
        val myRole = match.players[player.uuid]?.role ?: DormRole.LOBBY
        val cfg = ManiacApi.config().config.value

        // 1. ВЕРХ-ЛЕВО: Лицо игрока + полосы ХП и Стамины
        val boxX = 10
        val boxY = 10
        val avatarSize = 28

        guiGraphics.fill(boxX, boxY, boxX + avatarSize + 6, boxY + avatarSize + 6, 0xE609090B.toInt())
        drawBorder(guiGraphics, boxX, boxY, avatarSize + 6, avatarSize + 6, myRole.accentHex)
        runCatching {
            PlayerFaceRenderer.draw(guiGraphics, player.skin, boxX + 3, boxY + 3, avatarSize)
        }

        val barX = boxX + avatarSize + 10
        val barW = 132

        val timeText = if (match.remainingSeconds > 0) {
            "%02d:%02d".format(match.remainingSeconds / 60, match.remainingSeconds % 60)
        } else ""
        guiGraphics.drawString(font, "${myRole.displayName} ${if (timeText.isNotEmpty()) "• $timeText" else ""}", barX, boxY + 1, myRole.accentHex, true)

        val hpRatio = (player.health / player.maxHealth.coerceAtLeast(1f)).coerceIn(0f, 1f)
        val hpY = boxY + 12
        val hpH = 9
        guiGraphics.fill(barX, hpY, barX + barW, hpY + hpH, 0xCC111116.toInt())
        drawBorder(guiGraphics, barX, hpY, barW, hpH, 0xFF3A1D26.toInt())
        val hpFill = ((barW - 2) * hpRatio).toInt()
        if (hpFill > 0) {
            guiGraphics.fill(barX + 1, hpY + 1, barX + 1 + hpFill, hpY + hpH - 1, 0xFFE11D48.toInt())
            guiGraphics.fill(barX + 1, hpY + 1, barX + 1 + hpFill, hpY + 3, 0xFFFB7185.toInt())
        }
        val hpText = "${player.health.toInt()}/${player.maxHealth.toInt()}"
        guiGraphics.drawString(font, hpText, barX + barW + 6, hpY + 1, 0xFFF4F4F5.toInt(), true)

        val maxStam = cfg.maxStamina.coerceAtLeast(1f)
        val stamRatio = (BlixHudAnimator.currentStamina / maxStam).coerceIn(0f, 1f)
        val stamY = hpY + 12
        val stamH = 7
        guiGraphics.fill(barX, stamY, barX + barW, stamY + stamH, 0xCC111116.toInt())
        drawBorder(guiGraphics, barX, stamY, barW, stamH, 0xFF1F2A38.toInt())
        val stamFill = ((barW - 2) * stamRatio).toInt()
        if (stamFill > 0) {
            val stamColor = if (stamRatio < 0.2f) 0xFFF59E0B.toInt() else 0xFF38BDF8.toInt()
            guiGraphics.fill(barX + 1, stamY + 1, barX + 1 + stamFill, stamY + stamH - 1, stamColor)
        }

        val phaseLine = "${match.phase.displayName}" +
                if (match.totalSurvivors > 0) " • Выживших: ${match.survivorsAlive}/${match.totalSurvivors}" else ""
        guiGraphics.drawString(font, phaseLine, boxX, boxY + avatarSize + 10, HollowTheme.TEXT_SECONDARY, true)

        // 2. НИЗ-ЛЕВО: [F] плашка подсказки
        val prompt = CorePromptService.currentPrompt()
        if (prompt != null) {
            val label = "[${prompt.keyLabel}] ${prompt.subject}: ${prompt.action}"
            val pw = (font.width(label) + 26).coerceAtLeast(170)
            val ph = 26
            val px = 12
            val py = screenH - 58

            guiGraphics.fill(px, py, px + pw, py + ph, 0xD80A0D0E.toInt())
            drawBorder(guiGraphics, px, py, pw, ph, prompt.accentColor and 0xAAFFFFFF.toInt())
            guiGraphics.fill(px, py, px + 3, py + ph, prompt.accentColor)
            guiGraphics.drawString(font, label, px + 11, py + 9, HollowTheme.TEXT_PRIMARY, true)
        }

        // 3. НИЗ-ПРАВО: Бликсы и сферы
        val now = System.currentTimeMillis()
        BlixHudAnimator.cleanupExpired(now)
        val remainingMs = BlixHudAnimator.popupUntilMs - now
        if (remainingMs > 0L || BlixHudAnimator.orbs.isNotEmpty()) {
            val slideProgress = if (remainingMs < 350L) (remainingMs.coerceAtLeast(0L) / 350f) else 1f
            val bx = screenW - 10 - (86 * slideProgress).toInt().coerceAtLeast(1)
            val by = screenH - 40
            val bw = 86
            val bh = 30

            guiGraphics.fill(bx, by, bx + bw, by + bh, 0xE009090D.toInt())
            drawBorder(guiGraphics, bx, by, bw, bh, HollowTheme.ACCENT_GOLD)

            val pulse = if (BlixHudAnimator.orbs.isNotEmpty()) ((sin(now / 70.0) * 1.5).toInt()) else 0
            val ix = bx + 8
            val iy = by + 7 + pulse / 2
            guiGraphics.fill(ix + 4, iy, ix + 12, iy + 16, 0xFFFBBF24.toInt())
            guiGraphics.fill(ix + 1, iy + 3, ix + 15, iy + 13, 0xFFF59E0B.toInt())
            guiGraphics.fill(ix + 5, iy + 4, ix + 10, iy + 10, 0xFFFEF3C7.toInt())

            val countText = "$balance"
            guiGraphics.drawString(font, countText, bx + 30, by + 6, HollowTheme.ACCENT_GOLD, true)
            if (BlixHudAnimator.lastDelta > 0) {
                guiGraphics.drawString(font, "+${BlixHudAnimator.lastDelta} Бл.", bx + 30, by + 17, HollowTheme.ACCENT_EMERALD, false)
            }

            val targetX = bx + 16f
            val targetY = by + 15f
            for (orb in BlixHudAnimator.orbs) {
                if (now < orb.createdMs) continue
                val t = ((now - orb.createdMs).toFloat() / orb.durationMs.toFloat()).coerceIn(0f, 1f)
                val eased = t * t * (3f - 2f * t)
                val sx = screenW * orb.startXRatio
                val sy = screenH * orb.startYRatio
                val ox = (sx + (targetX - sx) * eased).toInt()
                val oy = (sy + (targetY - sy) * eased + sin(t * Math.PI) * orb.curveOffset).toInt()
                val size = if (t > 0.75f) 3 else 5
                guiGraphics.fill(ox - size / 2, oy - size / 2, ox + size / 2 + 1, oy + size / 2 + 1, 0xFFFDE047.toInt())
                guiGraphics.fill(ox - 1, oy - 1, ox + 1, oy + 1, 0xFFFFFFFF.toInt())
            }
        }

        val canvas = object : HudCanvas {
            override val screenW: Int = screenW
            override val screenH: Int = screenH
            override fun rect(x: Int, y: Int, w: Int, h: Int, color: Int) = guiGraphics.fill(x, y, x + w, y + h, color)
            override fun outlineRect(x: Int, y: Int, w: Int, h: Int, fillColor: Int, borderColor: Int) {
                guiGraphics.fill(x, y, x + w, y + h, fillColor)
                drawBorder(guiGraphics, x, y, w, h, borderColor)
            }
            override fun text(text: String, x: Int, y: Int, color: Int, shadow: Boolean) {
                guiGraphics.drawString(font, text, x, y, color, shadow)
            }
            override fun textWidth(text: String): Int = font.width(text)
            override fun badge(label: String, x: Int, y: Int, bgColor: Int, textColor: Int): Int {
                val w = font.width(label) + 10
                outlineRect(x, y, w, 14, bgColor, textColor)
                guiGraphics.drawString(font, label, x + 5, y + 3, textColor, false)
                return w
            }
        }
        for (widget in ManiacApi.hud().widgets()) {
            widget.render(canvas)
        }
    }

    private fun drawBorder(g: GuiGraphics, x: Int, y: Int, w: Int, h: Int, color: Int) {
        g.fill(x, y, x + w, y + 1, color)
        g.fill(x, y + h - 1, x + w, y + h, color)
        g.fill(x, y, x + 1, y + h, color)
        g.fill(x + w - 1, y, x + w, y + h, color)
    }
}