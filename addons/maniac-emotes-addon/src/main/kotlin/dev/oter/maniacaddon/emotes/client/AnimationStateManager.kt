package dev.oter.maniacaddon.emotes.client

import dev.oter.maniacaddon.emotes.engine.PlayerAnimationState
import dev.oter.maniacaddon.emotes.engine.PlayerMotionSnapshot
import dev.oter.maniacaddon.emotes.physics.BiomechanicalSolver
import net.minecraft.client.Minecraft
import net.neoforged.neoforge.client.event.ClientTickEvent
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

object AnimationStateManager {
    private val states = ConcurrentHashMap<UUID, PlayerAnimationState>()
    private val activeUuidsScratch = HashSet<UUID>(32)
    private var pruneTicker = 0

    fun getOrCreate(uuid: UUID): PlayerAnimationState =
        states.computeIfAbsent(uuid) { PlayerAnimationState() }

    fun triggerEmote(uuid: UUID, emoteId: String, durationSec: Float) {
        getOrCreate(uuid).startEmote(emoteId, durationSec)
    }

    fun clearAll() {
        states.clear()
        BiomechanicalSolver.clearAll()
    }

    /**
     * Выполняется ДО тика физики игрока (ClientTickEvent.Pre):
     * если стамина упала ниже 20%, жёстко блокирует спринт до восстановления >= 30%.
     */
    fun onClientPreTick() {
        val player = Minecraft.getInstance().player ?: return
        val bio = BiomechanicalSolver.get(player.uuid)
        if (bio.staminaController.isExhausted) {
            bio.staminaController.enforceSprintLock(player)
        }
    }

    fun onClientTick(event: ClientTickEvent.Post) {
        val level = Minecraft.getInstance().level ?: return
        val players = level.players()

        val doPrune = (pruneTicker++ % 80 == 0)
        if (doPrune) activeUuidsScratch.clear()

        for (player in players) {
            if (doPrune) activeUuidsScratch.add(player.uuid)

            BiomechanicalSolver.stepPlayer(player)
            val bio = BiomechanicalSolver.get(player.uuid)
            val st = getOrCreate(player.uuid)

            val vx = (player.x - player.xo).toFloat()
            val vz = (player.z - player.zo).toFloat()
            val speed = hypot(vx, vz)

            val yawRad = Math.toRadians(player.yBodyRot.toDouble())
            val fwdX = -sin(yawRad).toFloat()
            val fwdZ = cos(yawRad).toFloat()
            val rightX = fwdZ
            val rightZ = -fwdX

            val fwdDot = if (speed > 1e-4f) (vx * fwdX + vz * fwdZ) / speed else 0f
            val strafeDot = if (speed > 1e-4f) (vx * rightX + vz * rightZ) / speed else 0f

            st.stepTick(
                PlayerMotionSnapshot(
                    speedBlocksPerTick = speed,
                    verticalVel = (player.y - player.yo).toFloat(),
                    forwardDot = fwdDot,
                    strafeDot = strafeDot,
                    isSprinting = player.isSprinting && !bio.staminaController.isExhausted,
                    isSneaking = player.isShiftKeyDown,
                    onGround = player.onGround(),
                    bodyYawDeg = player.yBodyRot,
                    headYawRelDeg = (player.yHeadRot - player.yBodyRot).coerceIn(-60f, 60f),
                    headPitchDeg = player.xRot,
                    hasMainHandItem = !player.mainHandItem.isEmpty
                )
            )
        }

        if (doPrune) {
            states.keys.removeIf { it !in activeUuidsScratch }
            BiomechanicalSolver.pruneMissing(activeUuidsScratch)
        }
    }
}