package dev.oter.maniacaddon.emotes.physics

import net.minecraft.client.Minecraft
import net.minecraft.core.Holder
import net.minecraft.sounds.SoundEvent
import net.minecraft.sounds.SoundEvents
import net.minecraft.world.InteractionHand
import net.minecraft.world.entity.player.Player
import net.minecraft.world.item.Item
import net.minecraft.world.item.ItemStack
import java.util.IdentityHashMap
import kotlin.math.exp

/**
 * Оценка реального физического веса инвентаря, брони и предметов в руках с кешированием весов по Item.
 */
object InventoryLoadEstimator {

    data class LoadSnapshot(
        val totalMassKg: Float,
        val normalizedLoad: Float,   // 0.0 (налегке) .. 1.0+ (тяжёлая нагрузка)
        val rightHandMassKg: Float,
        val leftHandMassKg: Float
    )

    private val weightCache = IdentityHashMap<Item, Float>()

    fun evaluate(player: Player): LoadSnapshot {
        val isLocal = player == Minecraft.getInstance().player
        var totalKg = 0f

        if (isLocal) {
            val inv = player.inventory
            val size = inv.containerSize
            for (i in 0 until size) {
                val stack = inv.getItem(i)
                if (!stack.isEmpty) {
                    totalKg += estimateStackWeightKg(stack)
                }
            }
        } else {
            // Для удалённых игроков оцениваем по видимой броне и предметам в руках (0 сетевых пакетов)
            val inv = player.inventory
            val size = inv.containerSize
            for (i in 36 until size) {
                val stack = inv.getItem(i)
                if (!stack.isEmpty) totalKg += estimateStackWeightKg(stack) * 1.4f
            }
            val main = player.mainHandItem
            if (!main.isEmpty) totalKg += estimateStackWeightKg(main) * 1.8f
            val off = player.getItemInHand(InteractionHand.OFF_HAND)
            if (!off.isEmpty) totalKg += estimateStackWeightKg(off) * 1.8f
        }

        val rMass = player.mainHandItem.let { if (it.isEmpty) 0f else estimateStackWeightKg(it) }
        val lMass = player.getItemInHand(InteractionHand.OFF_HAND).let { if (it.isEmpty) 0f else estimateStackWeightKg(it) }

        // 0 кг -> 0.0; ~90 кг (полный инвентарь руды/брони) -> ~1.0; экстремальный перегруз -> до 1.35
        val normalized = (totalKg / 88f).coerceIn(0f, 1.35f)
        return LoadSnapshot(totalKg, normalized, rMass, lMass)
    }

    private fun estimateStackWeightKg(stack: ItemStack): Float {
        val unitKg = weightCache.computeIfAbsent(stack.item) { item ->
            classifyUnitWeightKg(item.toString().lowercase(), stack.maxStackSize)
        }
        return unitKg * stack.count
    }

    private fun classifyUnitWeightKg(id: String, maxStack: Int): Float {
        return when {
            "anvil" in id || "netherite_block" in id -> 8.5f
            "iron_block" in id || "gold_block" in id || "obsidian" in id || "crying_obsidian" in id -> 5.0f
            "chestplate" in id -> 14.0f
            "leggings" in id -> 10.5f
            "helmet" in id || "boots" in id -> 6.5f
            "shield" in id -> 8.0f
            "sword" in id || "axe" in id || "pickaxe" in id || "shovel" in id || "trident" in id || "mace" in id -> 4.2f
            "ingot" in id || "raw_" in id || "ore" in id -> 0.95f
            "deepslate" in id || "cobblestone" in id || "stone" in id || "brick" in id -> 0.45f
            "bucket" in id -> 2.8f
            "shulker_box" in id -> 9.0f
            "feather" in id || "paper" in id || "torch" in id || "string" in id -> 0.04f
            maxStack == 1 -> 3.0f
            maxStack <= 16 -> 0.35f
            else -> 0.14f
        }
    }
}

/**
 * Контроллер стамины с зависимостью расхода от веса инвентаря, блокировкой спринта (<20%),
 * гистерезисом восстановления и аудио-триггерами дыхания/сердцебиения.
 */
class PlayerStaminaController {
    var prevStamina: Float = 1.0f
        private set
    var stamina: Float = 1.0f
        private set
    var isExhausted: Boolean = false
        private set
    var prevFatigueIntensity: Float = 0f
        private set
    var fatigueIntensity: Float = 0f
        private set

    private var breathCooldownTicks: Int = 0
    private var heartbeatCooldownTicks: Int = 0
    private var stepDrainAccumulator: Float = 0f
    private var wasOnGround: Boolean = true

    fun stepTick(
        player: Player,
        isLocalPlayer: Boolean,
        horizSpeed: Float,
        phaseDelta: Float,
        isSprinting: Boolean,
        isSneaking: Boolean,
        onGround: Boolean,
        loadNormalized: Float,
        isManiacRole: Boolean
    ) {
        prevStamina = stamina
        prevFatigueIntensity = fatigueIntensity

        val roleDrainScale = if (isManiacRole) 0.55f else 1.0f
        val weightMultiplier = 1.0f + loadNormalized * 1.45f
        val hungerPenalty = if (player.foodData.foodLevel <= 6) 1.35f else 1.0f

        if (player.isCreative || player.isSpectator) {
            stamina = 1.0f
            isExhausted = false
            fatigueIntensity = 0f
            wasOnGround = onGround
            return
        }

        // Прыжок с нагрузкой тратит заметный кусок стамины
        if (wasOnGround && !onGround && player.deltaMovement.y > 0.2) {
            stamina = (stamina - 0.055f * weightMultiplier * roleDrainScale).coerceAtLeast(0f)
        }
        wasOnGround = onGround

        // Расход на каждый шаг по фазовому генератору * коэффициент веса
        stepDrainAccumulator += phaseDelta
        if (isSprinting && horizSpeed > 0.08f) {
            val baseSprintDrain = (0.0085f + horizSpeed * 0.022f) * weightMultiplier * hungerPenalty * roleDrainScale
            val stepImpulse = if (stepDrainAccumulator >= 1.5f) {
                stepDrainAccumulator = 0f
                0.006f * weightMultiplier * roleDrainScale
            } else 0f
            stamina = (stamina - baseSprintDrain - stepImpulse).coerceAtLeast(0f)
        } else {
            // Восстановление: стоя быстрее, на ходу медленнее, под тяжелым грузом еще медленнее
            val moving = horizSpeed > 0.025f
            val baseRegen = when {
                !moving && isSneaking -> 0.0115f
                !moving -> 0.0105f
                else -> 0.0048f
            }
            val regenPenalty = 1f / (1f + loadNormalized * 0.85f)
            val stepLoadDrain = if (moving && loadNormalized > 0.65f && stepDrainAccumulator >= 2.2f) {
                stepDrainAccumulator = 0f
                0.002f * loadNormalized
            } else 0f
            stamina = (stamina + baseRegen * regenPenalty - stepLoadDrain).coerceIn(0f, 1f)
        }

        // Порог деградации < 20% с гистерезисом до 30%, чтобы спринт не мигал на границе
        if (stamina < 0.20f) {
            isExhausted = true
        } else if (stamina >= 0.30f) {
            isExhausted = false
        }

        val targetFatigue = if (stamina < 0.25f) {
            ((0.25f - stamina) / 0.25f).coerceIn(0f, 1f)
        } else 0f
        fatigueIntensity += (targetFatigue - fatigueIntensity) * (1f - exp(-7f * 0.05f))

        // Жёсткая блокировка спринта при истощении (<20%) у локального игрока
        if (isLocalPlayer && isExhausted) {
            enforceSprintLock(player)
        }

        // Аудио-триггер частого дыхания при перегрузке или стамине < 42%
        if (isLocalPlayer) {
            updateBreathingAudio(player, loadNormalized)
        }
    }

    fun enforceSprintLock(player: Player) {
        if (player.isCreative || player.isSpectator) return
        if (player.isSprinting) {
            player.isSprinting = false
        }
        val mc = Minecraft.getInstance()
        if (player == mc.player) {
            mc.options.keySprint.setDown(false)
        }
    }

    fun consumeCollisionStumble() {
        stamina = (stamina - 0.08f).coerceAtLeast(0f)
        if (stamina < 0.20f) isExhausted = true
    }

    fun sampleStamina(pt: Float): Float = prevStamina + (stamina - prevStamina) * pt
    fun sampleFatigue(pt: Float): Float = prevFatigueIntensity + (fatigueIntensity - prevFatigueIntensity) * pt

    private fun updateBreathingAudio(player: Player, loadNormalized: Float) {
        if (breathCooldownTicks > 0) breathCooldownTicks--
        if (heartbeatCooldownTicks > 0) heartbeatCooldownTicks--

        val stress = ((1f - stamina) * 0.85f + loadNormalized * 0.35f).coerceIn(0f, 1.2f)
        if (stamina < 0.42f || (loadNormalized > 0.72f && stamina < 0.75f)) {
            if (breathCooldownTicks <= 0) {
                val intervalTicks = (34f - stress * 18f).toInt().coerceIn(13, 36)
                breathCooldownTicks = intervalTicks
                val vol = (0.045f + fatigueIntensity * 0.075f).coerceIn(0.03f, 0.14f)
                val pitch = (1.12f + fatigueIntensity * 0.22f).coerceIn(0.95f, 1.42f)
                breathSound?.let { player.playSound(it, vol, pitch) }
            }
        }
        if (isExhausted && heartbeatCooldownTicks <= 0) {
            heartbeatCooldownTicks = (24f - fatigueIntensity * 8f).toInt().coerceIn(12, 24)
            heartbeatSound?.let { player.playSound(it, 0.18f + fatigueIntensity * 0.18f, 1.05f) }
        }
    }

    companion object {
        private val breathSound: SoundEvent? by lazy {
            resolveSound("HORSE_BREATHE") ?: resolveSound("PHANTOM_FLAP")
        }
        private val heartbeatSound: SoundEvent? by lazy {
            resolveSound("WARDEN_HEARTBEAT")
        }

        private fun resolveSound(fieldName: String): SoundEvent? = runCatching {
            val value = SoundEvents::class.java.getField(fieldName).get(null)
            when (value) {
                is SoundEvent -> value
                is Holder<*> -> value.value() as? SoundEvent
                else -> null
            }
        }.getOrNull()
    }
}