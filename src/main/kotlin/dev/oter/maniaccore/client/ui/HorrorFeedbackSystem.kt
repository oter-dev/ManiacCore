package dev.oter.maniaccore.client.ui

import com.google.gson.JsonObject
import dev.oter.maniaccore.Maniaccore
import dev.oter.maniaccore.api.ManiacApi
import dev.oter.maniaccore.api.game.DormRole
import dev.oter.maniaccore.api.game.InjuryState
import dev.oter.maniaccore.api.game.MatchPhase
import dev.oter.maniaccore.api.ui.HollowTheme
import dev.oter.maniaccore.api.ui.ToastKind
import dev.oter.maniaccore.client.ClientEvents
import dev.oter.maniaccore.client.KeyInputHandler
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiGraphics
import net.minecraft.client.gui.components.PlayerFaceRenderer
import net.minecraft.client.gui.screens.Screen
import net.minecraft.network.chat.Component
import net.minecraft.sounds.SoundEvents
import net.neoforged.neoforge.client.event.ClientTickEvent
import net.neoforged.neoforge.client.event.RenderGuiLayerEvent
import net.neoforged.neoforge.client.event.ViewportEvent
import org.joml.Quaternionf
import org.joml.Vector3f
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.tan
import kotlin.random.Random

object HorrorFeedbackSystem {
    // --- Пинги в 3D-мире (от колеса команд G) ---
    data class WorldPing(val x: Double, val y: Double, val z: Double, val label: String, val color: Int, val expiresAtMs: Long)
    private val worldPings = mutableListOf<WorldPing>()

    // --- Скилл-чек QTE ---
    private var skillActive = false
    private var skillCursorAngle = 0f
    private var skillTargetStart = 210f
    private var skillTargetEnd = 265f
    private var skillSpeedDegPerTick = 7.5f
    private var skillLabel = "ПРОВЕРКА РЕАКЦИИ"
    private var skillOnResult: ((Boolean) -> Unit)? = null
    private var wasSpaceDownSkill = false

    // --- Колесо быстрых команд (G) ---
    private var radialOpen = false
    private var wasRadialKeyDown = false
    private val radialOptions = listOf(
        "Маньяк здесь!" to HollowTheme.ACCENT_CRIMSON,
        "Иду к цели" to HollowTheme.ACCENT_CYAN,
        "Нужна помощь!" to HollowTheme.ACCENT_GOLD,
        "Прячьтесь!" to HollowTheme.ACCENT_VIOLET,
        "Бежим к выходу!" to HollowTheme.ACCENT_EMERALD,
        "Здесь чисто" to HollowTheme.TEXT_SECONDARY
    )

    // --- Камера / Зум / Глитч / Тряска / Итоги / Рассудок / Взгляд назад ---
    private var currentZoomMul = 1.0f
    private var currentSprintFovOffset = 0.0f
    private var glitchUntilMs = 0L
    private var shakeUntilMs = 0L
    private var shakeIntensity = 0f
    private var lastHp = -1f
    private var lastMatchPhase: MatchPhase? = null

    private var nearestManiacDist = 999f
    private var nearestManiacYawDiff = 0f

    // --- Новые поля: Взгляд назад, Рассудок, Галлюцинации, Дуги угрозы ---
    private var lookBackAngle = 0f
    private var sanity = 100f // 0..100
    private var nextHallucinationMs = 0L
    private var phantomActiveUntilMs = 0L
    private var phantomX = 0.0
    private var phantomY = 0.0
    private var phantomZ = 0.0

    // --- Спотыкание, Наклон камеры (V/B) и Темнота ---
    private var stumblePitchOffset = 0f
    private var leanAngle = 0f
    private var leanPitchWasNoise = false

    @Volatile
    var worldPowerOn: Boolean = true

    @Volatile
    var holdingLitFlashlight: Boolean = false

    data class ThreatArc(val worldX: Double, val worldZ: Double, val color: Int, val expiresAtMs: Long)
    private val threatArcs = mutableListOf<ThreatArc>()

    fun projectWorldPoint(wx: Double, wy: Double, wz: Double, sw: Int, sh: Int): Triple<Int, Int, Float>? =
        projectToScreen(wx, wy, wz, sw, sh)

    fun initNetwork() {
        val net = ManiacApi.network()
        net.onClient(Maniaccore.MOD_ID, "world_ping") { _, payload ->
            val x = payload.get("x")?.asDouble ?: return@onClient
            val y = payload.get("y")?.asDouble ?: return@onClient
            val z = payload.get("z")?.asDouble ?: return@onClient
            val label = payload.get("label")?.asString ?: "Метка"
            val color = payload.get("color")?.asInt ?: HollowTheme.ACCENT_CYAN
            val sender = payload.get("sender")?.asString ?: "Игрок"
            val role = runCatching { DormRole.valueOf(payload.get("role")?.asString ?: "LOBBY") }.getOrDefault(DormRole.LOBBY)

            worldPings += WorldPing(x, y, z, "$sender: $label", color, System.currentTimeMillis() + 7000L)
            ManiacChatManager.pushLocalNotice(sender, role, label)
        }

        net.onClient(Maniaccore.MOD_ID, "start_skillcheck") { _, payload ->
            val title = payload.get("title")?.asString ?: "ПРОВЕРКА РЕАКЦИИ"
            startSkillCheck(title) { success ->
                net.sendToServer(Maniaccore.MOD_ID, "skillcheck_result", JsonObject().apply {
                    addProperty("success", success)
                })
            }
        }

        net.onClient(Maniaccore.MOD_ID, "noise_pulse") { _, payload ->
            val x = payload.get("x")?.asDouble ?: return@onClient
            val y = payload.get("y")?.asDouble ?: return@onClient
            val z = payload.get("z")?.asDouble ?: return@onClient
            val label = payload.get("label")?.asString ?: "ШУМ"
            val now = System.currentTimeMillis()
            worldPings += WorldPing(x, y + 1.2, z, label, HollowTheme.ACCENT_CRIMSON, now + 2200L)
            threatArcs += ThreatArc(x, z, HollowTheme.ACCENT_CRIMSON, now + 2000L)
        }

        net.onClient(Maniaccore.MOD_ID, "stumble") { _, payload ->
            triggerStumble(payload.get("reason")?.asString ?: "Вы споткнулись!")
        }

        net.onClient(Maniaccore.MOD_ID, "power_state") { _, payload ->
            worldPowerOn = payload.get("powerOn")?.asBoolean ?: true
        }
    }

    fun startSkillCheck(title: String = "ПРОВЕРКА РЕАКЦИИ", onResult: (Boolean) -> Unit) {
        skillActive = true
        skillLabel = title
        skillCursorAngle = 0f
        skillTargetStart = Random.nextInt(140, 260).toFloat()
        skillTargetEnd = skillTargetStart + 48f
        skillSpeedDegPerTick = 8.0f
        skillOnResult = onResult
        wasSpaceDownSkill = Minecraft.getInstance().options.keyJump.isDown
    }

    fun triggerGlitch(durationMs: Long = 350L, shake: Float = 1.6f) {
        val now = System.currentTimeMillis()
        glitchUntilMs = maxOf(glitchUntilMs, now + durationMs)
        shakeUntilMs = maxOf(shakeUntilMs, now + durationMs)
        shakeIntensity = maxOf(shakeIntensity, shake)
    }

    fun triggerStumble(reason: String) {
        stumblePitchOffset = 28f
        triggerGlitch(380L, 2.8f)
        ManiacApi.hubOrNull()?.showToast(reason, ToastKind.WARNING)
    }

    fun onRenderGuiLayerPre(event: RenderGuiLayerEvent.Pre) {
        if (event.name.namespace == "minecraft" && event.name.path == "player_list") {
            event.setCanceled(true)
        }
    }

    fun onClientTick(event: ClientTickEvent.Post) {
        val mc = Minecraft.getInstance()
        val player = mc.player ?: return
        val level = mc.level ?: return
        val now = System.currentTimeMillis()

        // 1. Отслеживаем урон для глитча, тряски камеры и дуги угрозы
        if (lastHp >= 0f && player.health < lastHp) {
            triggerGlitch(420L, 2.5f)
            threatArcs += ThreatArc(player.x + Random.nextDouble(-3.0, 3.0), player.z + Random.nextDouble(-3.0, 3.0), HollowTheme.ACCENT_CRIMSON, now + 2000L)
        }
        lastHp = player.health

        // 2. Авто-открытие экрана итогов матча при завершении раунда
        val match = ManiacApi.game().matchState.value
        if (lastMatchPhase != null && lastMatchPhase != MatchPhase.ENDED && match.phase == MatchPhase.ENDED) {
            mc.execute { mc.setScreen(MatchSummaryScreen()) }
        }
        lastMatchPhase = match.phase

        // 3. Поиск ближайшего Маньяка (радиус террора)
        val myRole = match.players[player.uuid]?.role ?: DormRole.LOBBY
        var minD = 999f
        var bestAngleDiff = 0f
        if (myRole != DormRole.MANIAC) {
            for (other in level.players()) {
                if (other.uuid == player.uuid) continue
                val r = match.players[other.uuid]?.role ?: continue
                if (r == DormRole.MANIAC) {
                    val d = player.distanceTo(other)
                    if (d < minD) {
                        minD = d
                        val dx = other.x - player.x
                        val dz = other.z - player.z
                        val targetYaw = Math.toDegrees(atan2(-dx, dz)).toFloat()
                        bestAngleDiff = wrapDegrees(targetYaw - player.yRot)
                    }
                }
            }
        }
        nearestManiacDist = minD
        nearestManiacYawDiff = bestAngleDiff

        // 4. Логика Рассудка (sanity) и Галлюцинаций
        val myInfo = match.players[player.uuid]
        val injured = myInfo?.injury == InjuryState.INJURED || myInfo?.injury == InjuryState.DOWNED
        if (nearestManiacDist < 16f || injured || player.health < 8f) {
            sanity = (sanity - 0.16f).coerceAtLeast(0f)
        } else {
            sanity = (sanity + 0.08f).coerceAtMost(100f)
        }

        // Галлюцинации при низком рассудке (< 45%)
        if (sanity < 45f && myRole == DormRole.SURVIVOR && now >= nextHallucinationMs) {
            nextHallucinationMs = now + Random.nextLong(7000L, 14000L)
            when (Random.nextInt(3)) {
                0 -> {
                    // Фантомный силуэт маньяка вдали на 1.3 сек
                    val angle = Math.toRadians(player.yRot.toDouble() + Random.nextDouble(-35.0, 35.0))
                    phantomX = player.x - sin(angle) * 11.0
                    phantomY = player.y
                    phantomZ = player.z + cos(angle) * 11.0
                    phantomActiveUntilMs = now + 1300L
                    triggerGlitch(220L, 0.8f)
                }
                1 -> {
                    // Ложное сердцебиение/шаги за спиной
                    player.playSound(SoundEvents.WARDEN_HEARTBEAT, 0.9f, 0.8f)
                }
                else -> {
                    // Глитч в чате
                    ManiacChatManager.pushLocalNotice("???", DormRole.MANIAC, "Не оборачивайся...", isSystem = false)
                    triggerGlitch(260L, 0.5f)
                }
            }
        }

        // Фантомные частицы силуэта
        if (now < phantomActiveUntilMs) {
            for (i in 0..3) {
                level.addParticle(
                    net.minecraft.core.particles.ParticleTypes.SMOKE,
                    phantomX + Random.nextDouble(-0.25, 0.25),
                    phantomY + Random.nextDouble(0.2, 1.8),
                    phantomZ + Random.nextDouble(-0.25, 0.25),
                    0.0, 0.02, 0.0
                )
            }
            level.addParticle(net.minecraft.core.particles.ParticleTypes.CRIMSON_SPORE, phantomX, phantomY + 1.65, phantomZ, 0.0, 0.01, 0.0)
        }

        threatArcs.removeIf { now > it.expiresAtMs }

        // 5. Скилл-чек (реакция на Пробел)
        if (skillActive && mc.screen == null) {
            skillCursorAngle += skillSpeedDegPerTick
            val spaceDown = mc.options.keyJump.isDown
            if (spaceDown && !wasSpaceDownSkill) {
                val ok = skillCursorAngle in skillTargetStart..skillTargetEnd
                finishSkillCheck(ok)
            } else if (skillCursorAngle >= 360f) {
                finishSkillCheck(false)
            }
            wasSpaceDownSkill = spaceDown
        }

        // 6. Колесо быстрых команд (G)
        if (mc.screen == null && ManiacApi.ventsOrNull()?.isLocalPlayerInVent() != true) {
            val gDown = KeyInputHandler.RADIAL_KEY.isDown
            if (gDown && !wasRadialKeyDown) {
                radialOpen = true
                mc.mouseHandler.releaseMouse()
            } else if (!gDown && wasRadialKeyDown && radialOpen) {
                radialOpen = false
                selectHoveredRadialSector(mc)
                mc.mouseHandler.grabMouse()
            }
            wasRadialKeyDown = gDown
        } else if (radialOpen) {
            radialOpen = false
        }

        worldPings.removeIf { now > it.expiresAtMs }
    }

    private fun finishSkillCheck(success: Boolean) {
        skillActive = false
        val player = Minecraft.getInstance().player
        if (success) {
            player?.playSound(SoundEvents.EXPERIENCE_ORB_PICKUP, 0.9f, 1.4f)
            ManiacApi.hubOrNull()?.showToast("Успешная проверка!", ToastKind.SUCCESS)
        } else {
            player?.playSound(SoundEvents.ANVIL_LAND, 0.6f, 0.8f)
            triggerGlitch(450L, 3.0f)
            ManiacApi.hubOrNull()?.showToast("Провал проверки!", ToastKind.ERROR)
        }
        skillOnResult?.invoke(success)
        skillOnResult = null
    }

    private fun selectHoveredRadialSector(mc: Minecraft) {
        val player = mc.player ?: return
        val sw = mc.window.guiScaledWidth
        val sh = mc.window.guiScaledHeight
        val mx = mc.mouseHandler.xpos() * sw / mc.window.screenWidth.coerceAtLeast(1)
        val my = mc.mouseHandler.ypos() * sh / mc.window.screenHeight.coerceAtLeast(1)
        val dx = mx - sw / 2.0
        val dy = my - sh / 2.0
        if (dx * dx + dy * dy < 16 * 16) return

        val idx = angleToSector(dx, dy, radialOptions.size)
        val (phrase, color) = radialOptions[idx]
        val role = ManiacApi.game().matchState.value.players[player.uuid]?.role ?: DormRole.LOBBY

        ManiacApi.network().sendToServer(Maniaccore.MOD_ID, "world_ping", JsonObject().apply {
            addProperty("x", player.x)
            addProperty("y", player.y + 1.8)
            addProperty("z", player.z)
            addProperty("label", phrase)
            addProperty("color", color)
            addProperty("sender", player.name.string)
            addProperty("role", role.name)
        })
    }

    fun onComputeFov(event: ViewportEvent.ComputeFov) {
        val mc = Minecraft.getInstance()
        val player = mc.player ?: return

        val zooming = KeyInputHandler.ZOOM_KEY.isDown && mc.screen == null
        val targetZoom = if (zooming) 0.35f else 1.0f
        currentZoomMul += (targetZoom - currentZoomMul) * 0.22f

        val targetSprint = if (player.isSprinting && !zooming) 6.5f else 0f
        currentSprintFovOffset += (targetSprint - currentSprintFovOffset) * 0.14f

        event.fov = (event.fov + currentSprintFovOffset) * currentZoomMul
    }

    fun onComputeCameraAngles(event: ViewportEvent.ComputeCameraAngles) {
        val mc = Minecraft.getInstance()
        val player = mc.player ?: return
        val now = System.currentTimeMillis()
        var shake = 0f

        if (now < shakeUntilMs) {
            shake = maxOf(shake, shakeIntensity)
        }
        if (ClientEvents.isExhausted && player.isMovingOnGround()) {
            shake = maxOf(shake, 0.45f)
        }
        if (nearestManiacDist < 10f) {
            shake = maxOf(shake, (10f - nearestManiacDist) * 0.08f)
        }

        if (shake > 0.02f) {
            val t = now * 0.045
            event.yaw += (sin(t * 1.7) * shake).toFloat()
            event.pitch += (cos(t * 2.3) * shake * 0.7).toFloat()
            event.roll += (sin(t * 3.1) * shake * 0.4).toFloat()
        }

        // Плавный возврат камеры после спотыкания
        if (stumblePitchOffset > 0.1f) {
            event.pitch = (event.pitch + stumblePitchOffset).coerceIn(-90f, 90f)
            stumblePitchOffset *= 0.84f
        }

        // Выглядывание / наклон за угол (V / B)
        val inVent = ManiacApi.ventsOrNull()?.isLocalPlayerInVent() == true
        val leanTarget = when {
            inVent || mc.screen != null -> 0f
            KeyInputHandler.LEAN_LEFT_KEY.isDown -> -15f
            KeyInputHandler.LEAN_RIGHT_KEY.isDown -> 15f
            else -> 0f
        }
        leanAngle += (leanTarget - leanAngle) * 0.25f
        event.roll += leanAngle
        if (kotlin.math.abs(leanAngle) > 1.0f) {
            event.yaw += leanAngle * 0.55f
            if (!leanPitchWasNoise && mc.player?.isSprinting == true) {
                leanPitchWasNoise = true
                ManiacApi.network().sendToServer(Maniaccore.MOD_ID, "lean_noise", JsonObject())
            }
        } else {
            leanPitchWasNoise = false
        }

        // Плавный Shoulder-Cam взгляд назад по Alt
        val lookingBack = KeyInputHandler.LOOK_BACK_KEY.isDown && mc.screen == null && !inVent
        val targetLookBack = if (lookingBack) 180f else 0f
        lookBackAngle += (targetLookBack - lookBackAngle) * 0.25f
        event.yaw += lookBackAngle
    }

    private fun net.minecraft.client.player.LocalPlayer.isMovingOnGround(): Boolean =
        onGround() && ((x - xo) * (x - xo) + (z - zo) * (z - zo)) > 0.001

    // --- Главный рендер всех хоррор-элементов на HUD ---
    fun renderHudOverlay(g: GuiGraphics, sw: Int, sh: Int) {
        val mc = Minecraft.getInstance()
        val player = mc.player ?: return
        val now = System.currentTimeMillis()
        val font = mc.font
        val match = ManiacApi.game().matchState.value
        val myRole = match.players[player.uuid]?.role ?: DormRole.LOBBY

        // 1. Атмосферная виньетка (Террор Маньяка + Низкое HP + Наблюдатель)
        val hpRatio = player.health / player.maxHealth.coerceAtLeast(1f)
        if (hpRatio < 0.35f) {
            val pulse = (0.5f + 0.5f * sin(now * 0.008).toFloat())
            val alpha = ((0.35f - hpRatio) * 2.2f * (0.6f + 0.4f * pulse)).coerceIn(0f, 0.55f)
            drawScreenVignette(g, sw, sh, (alpha * 255).toInt().shl(24) or 0x990F20)
        }
        if (nearestManiacDist < 18f) {
            val prox = (1f - nearestManiacDist / 18f).coerceIn(0f, 1f)
            val heartbeat = (0.5f + 0.5f * sin(now * (0.006 + prox * 0.014)).toFloat())
            val alpha = (prox * 0.5f * (0.45f + 0.55f * heartbeat)).coerceIn(0f, 0.6f)
            drawScreenVignette(g, sw, sh, (alpha * 255).toInt().shl(24) or 0xB00B22)
        }
        if (myRole == DormRole.SPECTATOR) {
            drawScreenVignette(g, sw, sh, 0x33102030)
            for (sy in 0 until sh step 4) {
                g.fill(0, sy, sw, sy + 1, 0x16000000)
            }
        }

        // Динамическая слепота в темноте (если выключен рубильник и нет фонарика)
        if (!worldPowerOn && !holdingLitFlashlight && myRole == DormRole.SURVIVOR) {
            val cx = sw / 2
            val cy = sh / 2
            val hole = 56
            g.fill(0, 0, sw, (cy - hole).coerceAtLeast(0), 0xF0020204.toInt())
            g.fill(0, (cy + hole).coerceAtMost(sh), sw, sh, 0xF0020204.toInt())
            g.fill(0, (cy - hole).coerceAtLeast(0), (cx - hole).coerceAtLeast(0), (cy + hole).coerceAtMost(sh), 0xF0020204.toInt())
            g.fill((cx + hole).coerceAtMost(sw), (cy - hole).coerceAtLeast(0), sw, (cy + hole).coerceAtMost(sh), 0xF0020204.toInt())
        }

        // 2. Глитч-помехи (при уроне или входе в вентиляцию)
        if (now < glitchUntilMs) {
            for (i in 0 until 6) {
                val gy = Random.nextInt(0, sh)
                val gh = Random.nextInt(2, 10)
                val gx = Random.nextInt(0, sw / 2)
                val gw = Random.nextInt(40, sw / 2)
                val col = if (i % 2 == 0) 0x55F43F5E else 0x5538BDF8
                g.fill(gx, gy, (gx + gw).coerceAtMost(sw), (gy + gh).coerceAtMost(sh), col)
            }
        }

        // 3. Красная дуга угрозы вокруг прицела (от близкого Маньяка или шума/удара)
        if (nearestManiacDist < 16f) {
            renderDirectionalArc(g, sw / 2, sh / 2, nearestManiacYawDiff, 0xDDFF2040.toInt())
        }
        for (arc in threatArcs) {
            val dx = arc.worldX - player.x
            val dz = arc.worldZ - player.z
            val targetYaw = Math.toDegrees(atan2(-dx, dz)).toFloat()
            renderDirectionalArc(g, sw / 2, sh / 2, wrapDegrees(targetYaw - player.yRot), arc.color)
        }

        // Фантомный маркер галлюцинации (алые глаза на секунду)
        if (now < phantomActiveUntilMs) {
            projectToScreen(phantomX, phantomY + 1.65, phantomZ, sw, sh)?.let { (px, py, _) ->
                g.fill(px - 4, py - 1, px - 1, py + 2, HollowTheme.ACCENT_CRIMSON)
                g.fill(px + 1, py - 1, px + 4, py + 2, HollowTheme.ACCENT_CRIMSON)
            }
        }

        // Индикатор состояния Ранен / Downed кровотечения / Рассудка
        val myInfo = match.players[player.uuid]
        if (myInfo?.injury == InjuryState.DOWNED) {
            val bleedText = "ВЫ ПОВЕРЖЕНЫ • КРОВОТЕЧЕНИЕ: ${myInfo.bleedoutSeconds}с"
            g.fill(sw / 2 - 125, 14, sw / 2 + 125, 34, 0xDD28070E.toInt())
            g.drawCenteredString(font, bleedText, sw / 2, 20, HollowTheme.ACCENT_CRIMSON)
            if (!myInfo.adrenalineUsed) {
                g.drawCenteredString(font, "[F] Использовать Адреналин (1 раз за матч)", sw / 2, 38, HollowTheme.ACCENT_GOLD)
            }
        } else if (myInfo?.injury == InjuryState.INJURED) {
            g.drawString(font, "РАНЕНИЕ (-30% Стамины)", 12, 62, HollowTheme.ACCENT_GOLD, true)
        }

        // 4. 3D-маркеры сквозь стены (Пинги от G + Шум выживших для Маньяка)
        for (ping in worldPings) {
            projectToScreen(ping.x, ping.y, ping.z, sw, sh)?.let { (sx, sy, dist) ->
                val text = "${ping.label} (${dist.toInt()}м)"
                val tw = font.width(text) + 10
                g.fill(sx - tw / 2, sy - 14, sx + tw / 2, sy, 0xCC09090E.toInt())
                g.fill(sx - tw / 2, sy - 14, sx + tw / 2, sy - 13, ping.color)
                g.drawCenteredString(font, text, sx, sy - 11, ping.color)
            }
        }

        if (myRole == DormRole.MANIAC) {
            val level = mc.level
            if (level != null) {
                for (other in level.players()) {
                    if (other.uuid == player.uuid) continue
                    val r = match.players[other.uuid]?.role ?: continue
                    if (r == DormRole.SURVIVOR && (other.isSprinting || other.health < other.maxHealth * 0.5f)) {
                        projectToScreen(other.x, other.y + 2.1, other.z, sw, sh)?.let { (sx, sy, dist) ->
                            if (dist < 35f) {
                                val tag = if (other.isSprinting) "ШУМ (${dist.toInt()}м)" else "РАНЕН (${dist.toInt()}м)"
                                g.drawCenteredString(font, tag, sx, sy, HollowTheme.ACCENT_CRIMSON)
                            }
                        }
                    }
                }
            }
        }

        // 5. Скилл-чек (QTE по центру экрана)
        if (skillActive) {
            renderSkillCheck(g, sw, sh)
        }

        // 6. Колесо быстрых команд (G)
        if (radialOpen) {
            renderRadialMenu(g, mc, sw, sh)
        }

        // 7. Кастомный TAB-лист (зажатие TAB когда не в вентиляции)
        if (mc.options.keyPlayerList.isDown && mc.screen == null && ManiacApi.ventsOrNull()?.isLocalPlayerInVent() != true) {
            renderCustomTabList(g, mc, sw)
        }
    }

    private fun renderDirectionalArc(g: GuiGraphics, cx: Int, cy: Int, relYawDeg: Float, color: Int) {
        val radius = 26
        val centerDeg = relYawDeg - 90f
        for (offset in -26..26 step 4) {
            val rad = Math.toRadians((centerDeg + offset).toDouble())
            val px = (cx + cos(rad) * radius).toInt()
            val py = (cy + sin(rad) * radius).toInt()
            val sz = if (kotlin.math.abs(offset) < 10) 3 else 2
            g.fill(px - sz / 2, py - sz / 2, px + sz / 2 + 1, py + sz / 2 + 1, color)
        }
    }

    private fun renderSkillCheck(g: GuiGraphics, sw: Int, sh: Int) {
        val cx = sw / 2
        val cy = sh / 2 + 44
        val radius = 26
        val font = Minecraft.getInstance().font

        g.fill(cx - 56, cy - 42, cx + 56, cy - 28, 0xCC09090E.toInt())
        g.drawCenteredString(font, skillLabel, cx, cy - 39, HollowTheme.TEXT_PRIMARY)

        // Кольцо по сегментам
        for (deg in 0 until 360 step 6) {
            val rad = Math.toRadians((deg - 90).toDouble())
            val px = (cx + cos(rad) * radius).toInt()
            val py = (cy + sin(rad) * radius).toInt()
            val inTarget = deg.toFloat() in skillTargetStart..skillTargetEnd
            val col = if (inTarget) HollowTheme.ACCENT_EMERALD else 0xAA3F3F4E.toInt()
            val sz = if (inTarget) 3 else 2
            g.fill(px - sz / 2, py - sz / 2, px + sz / 2 + 1, py + sz / 2 + 1, col)
        }

        // Красная стрелка курсора
        val cRad = Math.toRadians((skillCursorAngle - 90).toDouble())
        val kx = (cx + cos(cRad) * radius).toInt()
        val ky = (cy + sin(cRad) * radius).toInt()
        g.fill(kx - 2, ky - 2, kx + 3, ky + 3, HollowTheme.ACCENT_CRIMSON)
        g.drawCenteredString(font, "[ПРОБЕЛ]", cx, cy - 4, HollowTheme.TEXT_SECONDARY)
    }

    private fun renderRadialMenu(g: GuiGraphics, mc: Minecraft, sw: Int, sh: Int) {
        val cx = sw / 2
        val cy = sh / 2
        val font = mc.font
        val mx = mc.mouseHandler.xpos() * sw / mc.window.screenWidth.coerceAtLeast(1)
        val my = mc.mouseHandler.ypos() * sh / mc.window.screenHeight.coerceAtLeast(1)
        val dx = mx - cx
        val dy = my - cy
        val hoveredIdx = if (dx * dx + dy * dy >= 256) angleToSector(dx, dy, radialOptions.size) else -1

        val radius = 78
        for ((idx, opt) in radialOptions.withIndex()) {
            val angle = (idx.toDouble() / radialOptions.size) * PI * 2.0 - PI / 2.0
            val bx = (cx + cos(angle) * radius).toInt()
            val by = (cy + sin(angle) * radius).toInt()
            val isHov = idx == hoveredIdx
            val bw = font.width(opt.first) + 16
            g.fill(bx - bw / 2, by - 10, bx + bw / 2, by + 10, if (isHov) 0xEE1F2230.toInt() else 0xCC0B0C11.toInt())
            g.fill(bx - bw / 2, by - 10, bx + bw / 2, by - 9, if (isHov) opt.second else HollowTheme.BORDER)
            g.drawCenteredString(font, opt.first, bx, by - 4, if (isHov) opt.second else HollowTheme.TEXT_PRIMARY)
        }
        g.drawCenteredString(font, "Отпусти [G]", cx, cy - 4, HollowTheme.TEXT_MUTED)
    }

    private fun renderCustomTabList(g: GuiGraphics, mc: Minecraft, sw: Int) {
        val font = mc.font
        val online = mc.connection?.onlinePlayers?.toList().orEmpty()
        if (online.isEmpty()) return
        val match = ManiacApi.game().matchState.value

        val w = 270
        val h = 30 + online.size * 20
        val x = (sw - w) / 2
        val y = 16

        g.fill(x, y, x + w, y + h, 0xE609090D.toInt())
        g.fill(x, y, x + w, y + 2, HollowTheme.ACCENT_CRIMSON)
        g.drawString(font, "СПИСОК ОБЩЕЖИТИЯ (${online.size})", x + 10, y + 8, HollowTheme.TEXT_PRIMARY, true)

        var py = y + 24
        for (info in online) {
            val pInfo = match.players[info.profile.id]
            val role = pInfo?.role ?: DormRole.LOBBY
            val aliveStr = if (pInfo?.alive == false) " [ВЫБЫЛ]" else ""

            g.fill(x + 8, py, x + w - 8, py + 17, 0xAA14151E.toInt())
            runCatching {
                PlayerFaceRenderer.draw(g, info.skin, x + 11, py + 2, 13)
            }
            g.drawString(font, "${info.profile.name}$aliveStr", x + 28, py + 5, HollowTheme.TEXT_PRIMARY, true)
            val rText = role.displayName
            g.drawString(font, rText, x + w - 42 - font.width(rText), py + 5, role.accentHex, false)
            g.drawString(font, "${info.latency}ms", x + w - 36, py + 5, HollowTheme.TEXT_MUTED, false)
            py += 20
        }
    }

    private fun drawScreenVignette(g: GuiGraphics, sw: Int, sh: Int, color: Int) {
        val edge = 28
        g.fill(0, 0, sw, edge, color)
        g.fill(0, sh - edge, sw, sh, color)
        g.fill(0, edge, edge, sh - edge, color)
        g.fill(sw - edge, edge, sw, sh - edge, color)
    }

    private fun projectToScreen(wx: Double, wy: Double, wz: Double, sw: Int, sh: Int): Triple<Int, Int, Float>? {
        val mc = Minecraft.getInstance()
        val cam = mc.gameRenderer.mainCamera
        val camPos = cam.position
        val diff = Vector3f((wx - camPos.x).toFloat(), (wy - camPos.y).toFloat(), (wz - camPos.z).toFloat())
        val dist = diff.length()
        if (dist < 0.2f) return null

        val rot = Quaternionf().rotationYXZ(
            -Math.toRadians(cam.yRot.toDouble()).toFloat(),
            Math.toRadians(cam.xRot.toDouble()).toFloat(),
            0f
        )
        val look = Vector3f(0f, 0f, 1f).rotate(rot)
        val right = Vector3f(-1f, 0f, 0f).rotate(rot)
        val up = Vector3f(0f, 1f, 0f).rotate(rot)

        val z = diff.dot(look)
        if (z <= 0.1f) return null

        val xCam = diff.dot(right)
        val yCam = diff.dot(up)
        val fovRad = Math.toRadians(mc.options.fov().get().toDouble() * currentZoomMul)
        val tanHalf = tan(fovRad / 2.0).toFloat()
        val aspect = sw.toFloat() / sh.toFloat().coerceAtLeast(1f)

        val ndcX = xCam / (z * tanHalf * aspect)
        val ndcY = yCam / (z * tanHalf)
        val sx = (sw * 0.5f * (1f + ndcX)).toInt()
        val sy = (sh * 0.5f * (1f - ndcY)).toInt()
        if (sx < -60 || sx > sw + 60 || sy < -60 || sy > sh + 60) return null
        return Triple(sx, sy, dist)
    }

    private fun angleToSector(dx: Double, dy: Double, count: Int): Int {
        var deg = Math.toDegrees(atan2(dy, dx)) + 90.0
        if (deg < 0.0) deg += 360.0
        return ((deg / 360.0) * count).toInt().coerceIn(0, count - 1)
    }

    private fun wrapDegrees(value: Float): Float {
        var v = value % 360f
        if (v >= 180f) v -= 360f
        if (v < -180f) v += 360f
        return v
    }
}

class MatchSummaryScreen : Screen(Component.literal("Итоги матча")) {
    private val ui = CanvasUiRenderer()

    override fun renderBackground(guiGraphics: GuiGraphics, mouseX: Int, mouseY: Int, partialTick: Float) {
        guiGraphics.fill(0, 0, width, height, 0xCC050508.toInt())
    }

    override fun render(guiGraphics: GuiGraphics, mouseX: Int, mouseY: Int, partialTick: Float) {
        renderBackground(guiGraphics, mouseX, mouseY, partialTick)
        val mc = Minecraft.getInstance()
        val match = ManiacApi.game().matchState.value
        val w = 360
        val h = 250
        val x = (width - w) / 2
        val y = (height - h) / 2

        ui.beginFrame(guiGraphics, mc.font, x + 12, y + 36, w - 24, h - 74, mouseX, mouseY, partialTick, 0f)
        ui.card(x, y, w, h, HollowTheme.BG_WINDOW, HollowTheme.BORDER, HollowTheme.ACCENT_GOLD)
        ui.text("МАТЧ ЗАВЕРШЁН — ИТОГИ РАУНДА", x + 14, y + 12, HollowTheme.ACCENT_GOLD, shadow = true)

        val winner = if (match.survivorsAlive > 0) "ПОБЕДА ВЫЖИВШИХ!" else "ПОБЕДА МАНЬЯКА!"
        val winCol = if (match.survivorsAlive > 0) HollowTheme.ACCENT_EMERALD else HollowTheme.ACCENT_CRIMSON
        ui.textCentered(winner, x + w / 2, y + 34, winCol, shadow = true)

        val players = match.players.values.sortedByDescending { it.tasksDone }
        ui.scrollRegion("summary:list", x + 12, y + 52, w - 24, h - 92, players.size * 24) { scroll ->
            var py = y + 54 - scroll
            for (p in players) {
                ui.outlineRect(x + 14, py, w - 34, 20, HollowTheme.BG_CARD, HollowTheme.BORDER)
                ui.text(p.name, x + 22, py + 6, if (p.alive) HollowTheme.TEXT_PRIMARY else HollowTheme.TEXT_MUTED)
                ui.text("${p.role.displayName} • Заданий: ${p.tasksDone}", x + w - 165, py + 6, p.role.accentHex)
                py += 24
            }
        }

        ui.button("summary:ok", "Продолжить", x + w / 2 - 60, y + h - 30, 120, 22, dev.oter.maniaccore.api.ui.ButtonVariant.PRIMARY) {
            onClose()
        }
    }

    override fun mouseClicked(event: net.minecraft.client.input.MouseButtonEvent, doubleClick: Boolean): Boolean {
        if (event.button() == 0 && ui.handleClick(event.x(), event.y())) return true
        return super.mouseClicked(event, doubleClick)
    }

    override fun isPauseScreen(): Boolean = false
}