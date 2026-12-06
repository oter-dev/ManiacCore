package dev.oter.maniaccore.client.ui

import dev.oter.maniaccore.Maniaccore
import dev.oter.maniaccore.api.ManiacApi
import dev.oter.maniaccore.api.game.DormRole
import dev.oter.maniaccore.api.ui.HollowTheme
import dev.oter.maniaccore.api.ui.HudCanvas
import dev.oter.maniaccore.client.ClientEvents
import dev.oter.maniaccore.client.CorePromptService
import net.minecraft.client.DeltaTracker
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiGraphics
import net.minecraft.client.gui.components.PlayerFaceRenderer
import net.minecraft.client.renderer.RenderPipelines
import net.minecraft.resources.ResourceLocation
import net.neoforged.neoforge.client.event.RegisterGuiLayersEvent
import net.neoforged.neoforge.client.event.RenderGuiLayerEvent
import net.neoforged.neoforge.client.gui.VanillaGuiLayers
import kotlin.math.abs
import kotlin.math.sin

object DormHudOverlay {
    val HUD_LAYER_ID: ResourceLocation = ResourceLocation.fromNamespaceAndPath(Maniaccore.MOD_ID, "dorm_hud")

    private val HIDDEN_VANILLA_PATHS = setOf(
        "experience_bar",
        "experience_level",
        "contextual_info_bar",
        "contextual_info_bar_background",
        "jump_meter",
        "locator_bar",
        "hotbar",
        "selected_item_name",
        "chat",
        "crosshair",
        "player_list"
    )

    object Textures {
        val FRAME_AVATAR = ResourceLocation.fromNamespaceAndPath(Maniaccore.MOD_ID, "textures/gui/hud/frame_avatar.png")
        val BAR_HP_BG = ResourceLocation.fromNamespaceAndPath(Maniaccore.MOD_ID, "textures/gui/hud/bar_hp_bg.png")
        val BAR_HP_FILL = ResourceLocation.fromNamespaceAndPath(Maniaccore.MOD_ID, "textures/gui/hud/bar_hp_fill.png")
        val BAR_STAMINA_BG = ResourceLocation.fromNamespaceAndPath(Maniaccore.MOD_ID, "textures/gui/hud/bar_stamina_bg.png")
        val BAR_STAMINA_FILL = ResourceLocation.fromNamespaceAndPath(Maniaccore.MOD_ID, "textures/gui/hud/bar_stamina_fill.png")
        val PROMPT_BG = ResourceLocation.fromNamespaceAndPath(Maniaccore.MOD_ID, "textures/gui/hud/prompt_bg.png")
        val BLIX_ICON = ResourceLocation.fromNamespaceAndPath(Maniaccore.MOD_ID, "textures/gui/hud/blix_icon.png")
        val BLIX_ORB = ResourceLocation.fromNamespaceAndPath(Maniaccore.MOD_ID, "textures/gui/hud/blix_orb.png")
        val HOTBAR_BG = ResourceLocation.fromNamespaceAndPath(Maniaccore.MOD_ID, "textures/gui/hud/hotbar_bg.png")
        val HOTBAR_CREATIVE_BG = ResourceLocation.fromNamespaceAndPath(Maniaccore.MOD_ID, "textures/gui/hud/hotbar_creative_bg.png")
        val HOTBAR_SELECTED = ResourceLocation.fromNamespaceAndPath(Maniaccore.MOD_ID, "textures/gui/hud/hotbar_selected.png")
        val HOTBAR_OFFHAND = ResourceLocation.fromNamespaceAndPath(Maniaccore.MOD_ID, "textures/gui/hud/hotbar_offhand.png")
        val CROSSHAIR = ResourceLocation.fromNamespaceAndPath(Maniaccore.MOD_ID, "textures/gui/hud/crosshair.png")
    }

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
            event.name == VanillaGuiLayers.FOOD_LEVEL ||
            (event.name.namespace == "minecraft" && event.name.path in HIDDEN_VANILLA_PATHS)
        ) {
            event.setCanceled(true)
        }
    }

    private fun renderLayer(guiGraphics: GuiGraphics, deltaTracker: DeltaTracker) {
        val mc = Minecraft.getInstance()
        val player = mc.player ?: return
        if (mc.options.hideGui) return
        if (ManiacApi.ventsOrNull()?.isLocalPlayerInVent() == true) return

        val screenW = mc.window.guiScaledWidth
        val screenH = mc.window.guiScaledHeight
        val font = mc.font
        val match = ManiacApi.game().matchState.value
        val balance = ManiacApi.economy().localBalance.value
        val myRole = match.players[player.uuid]?.role ?: DormRole.LOBBY
        val cfg = ManiacApi.config().config.value

        // 1. ВЕРХ-ЛЕВО: Аватар (32x32) + ХП (128x16) + Стамина (128x12) строго 1-в-1 к текстурам!
        val boxX = 12
        val boxY = 12
        val frameSize = 32
        val avatarSize = 24

        runCatching {
            PlayerFaceRenderer.draw(guiGraphics, player.skin, boxX + 4, boxY + 4, avatarSize)
        }
        guiGraphics.blit(RenderPipelines.GUI_TEXTURED, Textures.FRAME_AVATAR, boxX, boxY, 0f, 0f, frameSize, frameSize, frameSize, frameSize)

        val barX = boxX + frameSize + 8
        val barW = 128

        val timeText = if (match.remainingSeconds > 0) {
            " • %02d:%02d".format(match.remainingSeconds / 60, match.remainingSeconds % 60)
        } else ""
        guiGraphics.drawString(font, "${myRole.displayName}$timeText", barX, boxY - 2, myRole.accentHex, true)

        val hpRatio = (player.health / player.maxHealth.coerceAtLeast(1f)).coerceIn(0f, 1f)
        val hpY = boxY + 8
        val hpH = 16
        guiGraphics.blit(RenderPipelines.GUI_TEXTURED, Textures.BAR_HP_BG, barX, hpY, 0f, 0f, barW, hpH, barW, hpH)
        val hpFillW = ((barW - 4) * hpRatio).toInt()
        if (hpFillW > 0) {
            guiGraphics.enableScissor(barX + 2, hpY + 2, barX + 2 + hpFillW, hpY + hpH - 2)
            guiGraphics.blit(RenderPipelines.GUI_TEXTURED, Textures.BAR_HP_FILL, barX + 2, hpY + 2, 0f, 0f, barW - 4, hpH - 4, barW - 4, hpH - 4)
            guiGraphics.disableScissor()
        }
        guiGraphics.drawString(font, "${player.health.toInt()}/${player.maxHealth.toInt()}", barX + barW + 6, hpY + 4, HollowTheme.TEXT_PRIMARY, true)

        val maxStam = cfg.maxStamina.coerceAtLeast(1f)
        val stamRatio = (BlixHudAnimator.currentStamina / maxStam).coerceIn(0f, 1f)
        val trailRatio = (ClientEvents.displayTrailStamina / maxStam).coerceIn(0f, 1f)
        val stamY = hpY + hpH + 2
        val stamH = 12

        guiGraphics.blit(RenderPipelines.GUI_TEXTURED, Textures.BAR_STAMINA_BG, barX, stamY, 0f, 0f, barW, stamH, barW, stamH)
        val trailW = ((barW - 4) * trailRatio).toInt()
        if (trailW > 0) {
            guiGraphics.fill(barX + 2, stamY + 2, barX + 2 + trailW, stamY + stamH - 2, 0x88FBBF24.toInt())
        }
        val stamFillW = ((barW - 4) * stamRatio).toInt()
        if (stamFillW > 0) {
            guiGraphics.enableScissor(barX + 2, stamY + 2, barX + 2 + stamFillW, stamY + stamH - 2)
            guiGraphics.blit(RenderPipelines.GUI_TEXTURED, Textures.BAR_STAMINA_FILL, barX + 2, stamY + 2, 0f, 0f, barW - 4, stamH - 4, barW - 4, stamH - 4)
            guiGraphics.disableScissor()
            if (ClientEvents.isExhausted) {
                guiGraphics.fill(barX + 2, stamY + 2, barX + 2 + stamFillW, stamY + stamH - 2, 0x88E11D48.toInt())
            }
        }
        val stamLabel = if (ClientEvents.isExhausted) "УСТАЛОСТЬ" else "${BlixHudAnimator.currentStamina.toInt()}%"
        val stamColor = if (ClientEvents.isExhausted) HollowTheme.ACCENT_CRIMSON else HollowTheme.ACCENT_CYAN
        guiGraphics.drawString(font, stamLabel, barX + barW + 6, stamY + 2, stamColor, true)

        val phaseLine = match.phase.displayName +
                if (match.totalSurvivors > 0) " • Выживших: ${match.survivorsAlive}/${match.totalSurvivors}" else ""
        guiGraphics.drawString(font, phaseLine, boxX, boxY + frameSize + 6, HollowTheme.TEXT_SECONDARY, true)

        // 2. НОВЫЙ КАСТОМНЫЙ ХОТБАР
        if (myRole != DormRole.SPECTATOR) {
            renderCustomHotbar(guiGraphics, player, screenW, screenH)
        }

        // 3. ПРОЕКЦИЯ 3D-ЭЛЕМЕНТОВ И GTA 6 КАРТОЧЕК В МИРЕ
        val prompt = CorePromptService.currentPrompt()
        val pwx = prompt?.worldX
        val pwy = prompt?.worldY
        val pwz = prompt?.worldZ

        // Этап 1 (издалека): мягкая пульсирующая точка-ромбик
        for (dot in CorePromptService.nearbyDots()) {
            if (pwx != null && pwz != null &&
                abs(dot.worldX - pwx) < 0.3 &&
                abs(dot.worldZ - pwz) < 0.3
            ) continue

            HorrorFeedbackSystem.projectWorldPoint(dot.worldX, dot.worldY, dot.worldZ, screenW, screenH)?.let { (dx, dy, _) ->
                if (dx in 12..(screenW - 12) && dy in 12..(screenH - 12)) {
                    val pulse = 0.7f + 0.3f * sin(System.currentTimeMillis() * 0.006).toFloat()
                    val outerA = ((0x66 * pulse).toInt()).shl(24)
                    guiGraphics.fill(dx - 5, dy - 5, dx + 5, dy + 5, outerA or 0xFFFFFF)
                    guiGraphics.fill(dx - 3, dy - 3, dx + 3, dy + 3, 0xEE0A0B10.toInt())
                    guiGraphics.fill(dx - 2, dy - 2, dx + 2, dy + 2, 0xFFFAFAFA.toInt())
                }
            }
        }

        // Этап 2 (вблизи при наведении): раскрытая GTA 6 карточка прямо у объекта в мире, либо компактно по центру внизу если нет worldX
        if (prompt != null) {
            if (pwx != null && pwy != null && pwz != null) {
                HorrorFeedbackSystem.projectWorldPoint(pwx, pwy, pwz, screenW, screenH)?.let { (sx, sy, _) ->
                    val title = prompt.action.uppercase()
                    val sub = prompt.subject
                    val textW = maxOf(font.width(title), font.width(sub))
                    val cardW = (textW + 44).coerceIn(130, 250)
                    val cardH = 32
                    val px = (sx - cardW / 2).coerceIn(12, screenW - cardW - 12)
                    val py = (sy - cardH - 10).coerceIn(12, screenH - cardH - 42)

                    // Полуматовая стеклянная подложка GTA 6
                    guiGraphics.fill(px, py, px + cardW, py + cardH, 0xDC0B0D14.toInt())
                    guiGraphics.fill(px, py + cardH - 2, px + cardW, py + cardH, prompt.accentColor)
                    guiGraphics.fill(px, py, px + cardW, py + 1, 0x55FFFFFF)
                    guiGraphics.fill(px, py, px + 1, py + cardH, 0x33FFFFFF)
                    guiGraphics.fill(px + cardW - 1, py, px + cardW, py + cardH, 0x33FFFFFF)

                    // Неоновый бейдж клавиши [F] слева
                    val kx = px + 6
                    val ky = py + 6
                    guiGraphics.fill(kx, ky, kx + 20, ky + 20, 0xFF161925.toInt())
                    guiGraphics.fill(kx, ky, kx + 20, ky + 1, prompt.accentColor)
                    guiGraphics.fill(kx, ky + 19, kx + 20, ky + 20, prompt.accentColor)
                    guiGraphics.fill(kx, ky, kx + 1, ky + 20, prompt.accentColor)
                    guiGraphics.fill(kx + 19, ky, kx + 20, ky + 20, prompt.accentColor)
                    guiGraphics.drawCenteredString(font, prompt.keyLabel, kx + 10, ky + 6, 0xFFFFFFFF.toInt())

                    // Действие + Название предмета
                    guiGraphics.drawString(font, title, px + 32, py + 6, prompt.accentColor, true)
                    guiGraphics.drawString(font, sub, px + 32, py + 17, HollowTheme.TEXT_SECONDARY, false)
                }
            } else {
                // Компактно по центру внизу если нет мировых координат
                val title = prompt.action.uppercase()
                val sub = prompt.subject
                val textW = maxOf(font.width(title), font.width(sub))
                val cardW = (textW + 44).coerceIn(160, 280)
                val cardH = 32
                val px = (screenW - cardW) / 2
                val py = screenH - cardH - 42

                guiGraphics.fill(px, py, px + cardW, py + cardH, 0xDC0B0D14.toInt())
                guiGraphics.fill(px, py + cardH - 2, px + cardW, py + cardH, prompt.accentColor)
                guiGraphics.fill(px, py, px + cardW, py + 1, 0x55FFFFFF)
                guiGraphics.fill(px, py, px + 1, py + cardH, 0x33FFFFFF)
                guiGraphics.fill(px + cardW - 1, py, px + cardW, py + cardH, 0x33FFFFFF)

                val kx = px + 6
                val ky = py + 6
                guiGraphics.fill(kx, ky, kx + 20, ky + 20, 0xFF161925.toInt())
                guiGraphics.fill(kx, ky, kx + 20, ky + 1, prompt.accentColor)
                guiGraphics.fill(kx, ky + 19, kx + 20, ky + 20, prompt.accentColor)
                guiGraphics.fill(kx, ky, kx + 1, ky + 20, prompt.accentColor)
                guiGraphics.fill(kx + 19, ky, kx + 20, ky + 20, prompt.accentColor)
                guiGraphics.drawCenteredString(font, prompt.keyLabel, kx + 10, ky + 6, 0xFFFFFFFF.toInt())

                guiGraphics.drawString(font, title, px + 32, py + 6, prompt.accentColor, true)
                guiGraphics.drawString(font, sub, px + 32, py + 17, HollowTheme.TEXT_SECONDARY, false)
            }
        }

        // 4. НИЗ-ПРАВО: Всплывающий счётчик Бликсов
        val now = System.currentTimeMillis()
        BlixHudAnimator.cleanupExpired(now)
        val remainingMs = BlixHudAnimator.popupUntilMs - now
        if (remainingMs > 0L || BlixHudAnimator.orbs.isNotEmpty()) {
            val slideProgress = if (remainingMs < 350L) (remainingMs.coerceAtLeast(0L) / 350f) else 1f
            val bw = 104
            val bh = 32
            val bx = screenW - 10 - (bw * slideProgress).toInt().coerceAtLeast(1)
            val by = screenH - 42

            guiGraphics.fill(bx, by, bx + bw, by + bh, 0xE009090D.toInt())
            drawBorder(guiGraphics, bx, by, bw, bh, HollowTheme.ACCENT_GOLD)

            val pulse = if (BlixHudAnimator.orbs.isNotEmpty()) ((sin(now / 70.0) * 1.5).toInt()) else 0
            val ix = bx + 10
            val iy = by + 7 + pulse / 2
            guiGraphics.blit(RenderPipelines.GUI_TEXTURED, Textures.BLIX_ICON, ix, iy, 0f, 0f, 18, 18, 18, 18)

            guiGraphics.drawString(font, "$balance", bx + 34, by + 6, HollowTheme.ACCENT_GOLD, true)
            if (BlixHudAnimator.lastDelta > 0) {
                guiGraphics.drawString(font, "+${BlixHudAnimator.lastDelta} Бл.", bx + 34, by + 18, HollowTheme.ACCENT_EMERALD, false)
            }

            val targetX = bx + 19f
            val targetY = by + 16f
            for (orb in BlixHudAnimator.orbs) {
                if (now < orb.createdMs) continue
                val t = ((now - orb.createdMs).toFloat() / orb.durationMs.toFloat()).coerceIn(0f, 1f)
                val eased = t * t * (3f - 2f * t)
                val sx = screenW * orb.startXRatio
                val sy = screenH * orb.startYRatio
                val ox = (sx + (targetX - sx) * eased).toInt()
                val oy = (sy + (targetY - sy) * eased + sin(t * Math.PI) * orb.curveOffset).toInt()
                guiGraphics.blit(RenderPipelines.GUI_TEXTURED, Textures.BLIX_ORB, ox - 5, oy - 5, 0f, 0f, 10, 10, 10, 10)
            }
        }

        // 5. МИНИМАЛИСТИЧНЫЙ ПРИЦЕЛ
        val cx = screenW / 2
        val cy = screenH / 2
        val crossColor = prompt?.accentColor ?: 0xCCFAFAFA.toInt()
        guiGraphics.fill(cx - 1, cy - 1, cx + 1, cy + 1, crossColor)
        if (prompt != null) {
            guiGraphics.fill(cx - 5, cy - 1, cx - 3, cy + 1, crossColor)
            guiGraphics.fill(cx + 3, cy - 1, cx + 5, cy + 1, crossColor)
        }
        guiGraphics.blit(RenderPipelines.GUI_TEXTURED, Textures.CROSSHAIR, cx - 8, cy - 8, 0f, 0f, 16, 16, 16, 16)

        // 6. КОМПАКТНЫЙ ЧАТ ПО ЦЕНТРУ НАД ХОТБАРОМ
        ManiacChatManager.renderCompactOverlay(guiGraphics, screenW, screenH)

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

        HorrorFeedbackSystem.renderHudOverlay(guiGraphics, screenW, screenH)
    }

    private fun renderCustomHotbar(
        g: GuiGraphics,
        player: net.minecraft.client.player.LocalPlayer,
        screenW: Int,
        screenH: Int
    ) {
        val mc = Minecraft.getInstance()
        val font = mc.font
        val isCreative = player.isCreative
        val slotCount = if (isCreative) 9 else 5
        val slotStep = 20
        val barW = slotCount * slotStep + 12
        val barH = 26
        val barX = (screenW - barW) / 2
        val barY = screenH - barH - 6

        val bgTex = if (isCreative) Textures.HOTBAR_CREATIVE_BG else Textures.HOTBAR_BG
        g.blit(RenderPipelines.GUI_TEXTURED, bgTex, barX, barY, 0f, 0f, barW, barH, barW, barH)

        val offhand = player.offhandItem
        if (!offhand.isEmpty) {
            val ox = barX - 30
            val oy = barY
            g.blit(RenderPipelines.GUI_TEXTURED, Textures.HOTBAR_OFFHAND, ox, oy, 0f, 0f, 26, 26, 26, 26)
            g.renderItem(offhand, ox + 5, oy + 5)
            g.renderItemDecorations(font, offhand, ox + 5, oy + 5)
        }

        val selected = player.inventory.selectedSlot.coerceIn(0, slotCount - 1)
        for (i in 0 until slotCount) {
            val sx = barX + 8 + i * slotStep
            val sy = barY + 5
            val stack = player.inventory.getItem(i)
            if (!stack.isEmpty) {
                g.renderItem(stack, sx, sy)
                g.renderItemDecorations(font, stack, sx, sy)
            }
            if (i == selected) {
                g.blit(RenderPipelines.GUI_TEXTURED, Textures.HOTBAR_SELECTED, barX + 4 + i * slotStep, barY + 1, 0f, 0f, 24, 24, 24, 24)
            }
        }

        val held = player.inventory.getItem(selected)
        if (!held.isEmpty) {
            val name = held.hoverName.string
            val tw = font.width(name)
            g.drawString(font, name, (screenW - tw) / 2, barY - 13, HollowTheme.TEXT_PRIMARY, true)
        }
    }

    private fun drawBorder(g: GuiGraphics, x: Int, y: Int, w: Int, h: Int, color: Int) {
        g.fill(x, y, x + w, y + 1, color)
        g.fill(x, y + h - 1, x + w, y + h, color)
        g.fill(x, y, x + 1, y + h, color)
        g.fill(x + w - 1, y, x + w, y + h, color)
    }
}