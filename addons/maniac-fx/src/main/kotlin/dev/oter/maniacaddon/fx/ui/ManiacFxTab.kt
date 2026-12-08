package dev.oter.maniacaddon.fx.ui

import dev.oter.maniacaddon.fx.common.FxEffectSpec
import dev.oter.maniacaddon.fx.common.FxPresetLibrary
import dev.oter.maniacaddon.fx.common.ManiacFxApi
import dev.oter.maniacaddon.fx.config.FxConfig
import dev.oter.maniacaddon.fx.config.QualityMode
import dev.oter.maniacaddon.fx.opt.AdaptiveFpsGovernor
import dev.oter.maniacaddon.fx.opt.ShaderCompat
import dev.oter.maniacaddon.fx.opt.VanillaOptimizer
import dev.oter.maniacaddon.fx.render.ParticlePool
import dev.oter.maniacaddon.fx.vfx.FxManager
import net.minecraft.client.Minecraft
import net.minecraft.core.BlockPos
import dev.oter.maniaccore.api.ui.ButtonVariant
import dev.oter.maniaccore.api.ui.HollowTheme
import dev.oter.maniaccore.api.ui.HubTab
import dev.oter.maniaccore.api.ui.ToastKind
import dev.oter.maniaccore.api.ui.UiCanvas
import kotlin.math.floor
import kotlin.math.roundToInt

class ManiacFxTab : HubTab {
    override val id = "maniacfx"
    override val title = "ManiacFX"
    override val subtitle = "Оптимизация FPS, пресеты частиц и студия VFX"
    override val order = 35
    override val accentColor = HollowTheme.ACCENT_CYAN

    private var filterBuiltInOnly: Boolean? = null // null = все, true = встроенные, false = свои
    private var selectedId: String = "abyss_portal"

    override fun badgeText(): String = "${AdaptiveFpsGovernor.emaFps.roundToInt()} FPS"

    override fun render(ui: UiCanvas) {
        val x = ui.contentX
        val y = ui.contentY
        val w = ui.contentW
        val h = ui.contentH

        // Верхняя полоса фильтров и быстрых тумблеров оптимизации
        var fx = x
        fx += ui.pill("mfx:filter:all", "Все", fx, y, filterBuiltInOnly == null, HollowTheme.ACCENT_CYAN) {
            filterBuiltInOnly = null
        } + 6
        fx += ui.pill("mfx:filter:builtin", "Встроенные", fx, y, filterBuiltInOnly == true, HollowTheme.ACCENT_GOLD) {
            filterBuiltInOnly = true
        } + 6
        fx += ui.pill("mfx:filter:user", "Мои пресеты", fx, y, filterBuiltInOnly == false, HollowTheme.ACCENT_EMERALD) {
            filterBuiltInOnly = false
        } + 12

        ui.pill(
            "mfx:hud_toggle",
            if (FxConfig.current.showProfilerHud) "HUD (Правый угол): ВКЛ" else "HUD (Правый угол): ВЫКЛ",
            fx, y,
            FxConfig.current.showProfilerHud,
            HollowTheme.ACCENT_EMERALD
        ) {
            FxConfig.current.showProfilerHud = !FxConfig.current.showProfilerHud
        }

        val bodyY = y + 26
        val bodyH = (h - 26).coerceAtLeast(140)
        val gap = 10
        val leftW = (w * 0.57f).toInt()
        val rightX = x + leftW + gap
        val rightW = w - leftW - gap

        // Левая зона: каталог эффектов + пресетов
        val all = FxPresetLibrary.all()
        val filtered = all.filter { spec ->
            when (filterBuiltInOnly) {
                null -> true
                true -> spec.builtIn
                false -> !spec.builtIn
            }
        }
        if (filtered.none { it.id == selectedId } && filtered.isNotEmpty()) {
            selectedId = filtered.first().id
        }

        ui.card(x, bodyY, leftW, bodyH, HollowTheme.BG_SURFACE, HollowTheme.BORDER)

        if (filtered.isEmpty()) {
            ui.text("Нет пользовательских пресетов. Создайте в редакторе!", x + 14, bodyY + 18, HollowTheme.TEXT_MUTED)
        } else {
            val cols = 2
            val cardGap = 8
            val cardW = (leftW - 24 - cardGap) / cols
            val cardH = 66
            val rows = (filtered.size + cols - 1) / cols
            val totalH = rows * (cardH + cardGap) + 8

            ui.scrollRegion("mfx:presets", x + 8, bodyY + 8, leftW - 16, bodyH - 16, totalH) { scroll ->
                for ((idx, spec) in filtered.withIndex()) {
                    val col = idx % cols
                    val row = idx / cols
                    val cx = x + 10 + col * (cardW + cardGap)
                    val cy = bodyY + 10 + row * (cardH + cardGap) - scroll

                    val isSel = spec.id == selectedId
                    val hovered = ui.isHovered(cx, cy, cardW, cardH)
                    val accent = if (spec.builtIn) HollowTheme.ACCENT_CYAN else HollowTheme.ACCENT_EMERALD
                    val bg = when {
                        isSel -> 0xFF23293A.toInt()
                        hovered -> HollowTheme.BG_CARD_HOVER
                        else -> HollowTheme.BG_CARD
                    }

                    ui.card(cx, cy, cardW, cardH, bg, if (isSel) accent else HollowTheme.BORDER, accent)
                    ui.textClipped(spec.name, cx + 10, cy + 10, cardW - 20, HollowTheme.TEXT_PRIMARY)
                    ui.text("Нод: ${spec.nodes.size} • ${spec.timeline.duration}с", cx + 10, cy + 25, HollowTheme.TEXT_SECONDARY)
                    ui.badge(
                        if (spec.builtIn) "ВСТРОЕННЫЙ" else "ПОЛЬЗОВАТЕЛЬСКИЙ",
                        cx + 10,
                        cy + 44,
                        0xFF151822.toInt(),
                        accent
                    )

                    ui.clickableArea("mfx:select:${spec.id}", cx, cy, cardW, cardH) {
                        selectedId = spec.id
                    }
                }
            }
        }

        // Правая зона: оптимизация FPS + действия с выбранным эффектом + кнопка полноэкранного редактора
        val selected = FxPresetLibrary.get(selectedId) ?: all.first()
        renderRightPanel(ui, rightX, bodyY, rightW, bodyH, selected)
    }

    private fun renderRightPanel(
        ui: UiCanvas,
        x: Int,
        y: Int,
        w: Int,
        h: Int,
        spec: FxEffectSpec
    ) {
        ui.card(x, y, w, h, HollowTheme.BG_SURFACE, HollowTheme.BORDER, HollowTheme.ACCENT_CYAN)

        var cy = y + 12
        // Блок 1: Живая телеметрия и режим оптимизации
        val fps = AdaptiveFpsGovernor.emaFps.roundToInt()
        val ms = String.format("%.1f", AdaptiveFpsGovernor.emaFrameMs)
        val tier = AdaptiveFpsGovernor.activeTier
        val shaders = if (ShaderCompat.isShaderPackActive()) "Шейдеры: ВКЛ" else "Шейдеры: ВЫКЛ"

        ui.card(x + 12, cy, w - 24, 54, HollowTheme.BG_CARD, HollowTheme.BORDER)
        ui.text("ПРОИЗВОДИТЕЛЬНОСТЬ: $fps FPS ($ms мс)", x + 20, cy + 8, HollowTheme.ACCENT_EMERALD, shadow = true)
        ui.text("Тир: ${tier.label} • Частиц: ${ParticlePool.count}/${tier.particleBudget}", x + 20, cy + 22, HollowTheme.TEXT_PRIMARY)
        ui.text(shaders, x + 20, cy + 36, HollowTheme.TEXT_MUTED)
        cy += 62

        // Выбор режима качества
        ui.text("РЕЖИМ ОПТИМИЗАЦИИ", x + 12, cy, HollowTheme.TEXT_MUTED)
        cy += 12
        var px = x + 12
        for (mode in QualityMode.entries) {
            val shortName = when (mode) {
                QualityMode.AUTO -> "Авто"
                QualityMode.ULTRA -> "Ультра"
                QualityMode.BALANCED -> "Баланс"
                QualityMode.PERFORMANCE -> "Буст"
                QualityMode.POTATO -> "Макс"
            }
            val pw = ui.pill("mfx:qual:${mode.name}", shortName, px, cy, FxConfig.current.qualityMode == mode, HollowTheme.ACCENT_GOLD) {
                FxConfig.current.qualityMode = mode
                ui.toast("Режим: ${mode.displayName}", ToastKind.INFO)
            }
            px += pw + 4
        }
        cy += 24

        // Тумблеры оптимизации
        val halfW = (w - 28) / 2
        ui.button(
            "mfx:opt_vanilla",
            if (FxConfig.current.autoOptimizeVanilla) "Авто-буст MC: ВКЛ" else "Авто-буст MC: ВЫКЛ",
            x + 12, cy, halfW, 20,
            if (FxConfig.current.autoOptimizeVanilla) ButtonVariant.SUCCESS else ButtonVariant.SECONDARY
        ) {
            FxConfig.current.autoOptimizeVanilla = !FxConfig.current.autoOptimizeVanilla
            if (!FxConfig.current.autoOptimizeVanilla) VanillaOptimizer.restoreDefaults()
        }
        ui.button(
            "mfx:clear_fx",
            "Очистить мир",
            x + 16 + halfW, cy, halfW, 20,
            ButtonVariant.DANGER
        ) {
            FxManager.clearAll()
            ui.toast("Эффекты очищены", ToastKind.INFO)
        }
        cy += 28

        // Блок 2: Выбранный эффект
        ui.outlineRect(x + 12, cy, w - 24, 1, HollowTheme.BORDER, HollowTheme.BORDER)
        cy += 8

        ui.textClipped(spec.name, x + 12, cy, w - 24, HollowTheme.TEXT_PRIMARY)
        cy += 14
        for (line in wrapText(ui, spec.description.ifBlank { "Эффект ManiacFX" }, w - 24).take(2)) {
            ui.text(line, x + 12, cy, HollowTheme.TEXT_SECONDARY)
            cy += 11
        }

        // Кнопки снизу панели
        val spawnY = y + h - 68
        ui.button("mfx:spawn_world", "Призвать перед собой в мире", x + 12, spawnY, w - 24, 24, ButtonVariant.SUCCESS) {
            spawnPreviewInWorld(spec)
            ui.toast("Эффект '${spec.name}' запущен", ToastKind.INFO)
        }

        // Кнопка полноэкранного VFX-редактора
        val editorBtnY = y + h - 38
        ui.button("mfx:open_editor", "Открыть 3D-редактор частиц ➔", x + 12, editorBtnY, w - 24, 26, ButtonVariant.PRIMARY) {
            ManiacFxApi.openEditor(spec.id)
        }
    }

    private fun spawnPreviewInWorld(spec: FxEffectSpec) {
        val player = Minecraft.getInstance().player ?: return
        val look = player.lookAngle
        val tx = player.x + look.x * 3.5
        val tz = player.z + look.z * 3.5
        val level = Minecraft.getInstance().level
        var ty = player.y
        if (level != null) {
            val pos = BlockPos.MutableBlockPos(floor(tx).toInt(), floor(ty + 1.0).toInt(), floor(tz).toInt())
            for (step in 0 until 6) {
                if (!level.getBlockState(pos).getCollisionShape(level, pos).isEmpty) {
                    ty = (pos.y + 1).toDouble()
                    break
                }
                pos.y -= 1
            }
        }
        ManiacFxApi.playSpec(spec, tx, ty, tz, 1.0f, -1f)
    }

    private fun wrapText(ui: UiCanvas, text: String, maxWidth: Int): List<String> {
        val words = text.split(" ")
        val lines = mutableListOf<String>()
        var current = ""
        for (word in words) {
            val candidate = if (current.isEmpty()) word else "$current $word"
            if (ui.textWidth(candidate) <= maxWidth) {
                current = candidate
            } else {
                if (current.isNotEmpty()) lines += current
                current = word
            }
        }
        if (current.isNotEmpty()) lines += current
        return lines
    }
}