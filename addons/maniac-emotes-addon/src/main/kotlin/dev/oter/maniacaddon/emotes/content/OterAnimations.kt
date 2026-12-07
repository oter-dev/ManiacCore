package dev.oter.maniacaddon.emotes.content

import com.google.gson.GsonBuilder
import com.google.gson.reflect.TypeToken
import dev.oter.maniacaddon.emotes.engine.AnimationClip
import dev.oter.maniacaddon.emotes.engine.EasingCurve
import dev.oter.maniacaddon.emotes.engine.Keyframe
import dev.oter.maniacaddon.emotes.engine.PlayerAnimationState
import dev.oter.maniacaddon.emotes.math.BoneTransform
import dev.oter.maniacaddon.emotes.math.Vec3f
import dev.oter.maniacaddon.emotes.rig.BoneId
import java.io.File
import java.util.EnumMap
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.sin

object OterAnimations {

    data class WheelItem(val id: String, val title: String, val durationSec: Float, val desc: String)

    private val gson = GsonBuilder().setPrettyPrinting().create()
    private val saveFile = File("maniaccore/oter_emotes.json")

    val builtinTitles = mapOf(
        "greet" to "ПРИВЕТСТВИЕ",
        "panic" to "ПАНИКА",
        "point" to "УКАЗАТЬ",
        "survey" to "ОСМОТР",
        "pose_idle" to "ПОЗА: СТОЙКА",
        "pose_walk" to "ПОЗА: ХОДЬБА",
        "pose_sprint" to "ПОЗА: БЕГ",
        "pose_sneak" to "ПОЗА: ПРИСЕД",
        "pose_fall" to "ПОЗА: ПАДЕНИЕ"
    )

    val clips: LinkedHashMap<String, AnimationClip> = linkedMapOf()

    init {
        resetToDefaults(saveDisk = false)
        loadFromDisk()
    }

    fun wheelEmotes(): List<WheelItem> {
        return clips.values
            .filter { !it.id.startsWith("pose_") }
            .map { c ->
                val title = builtinTitles[c.id] ?: c.id.uppercase()
                val desc = when (c.id) {
                    "greet" -> "Взмах рукой с затухающей инерцией"
                    "panic" -> "Нервная стойка и дрожь перед маньяком"
                    "point" -> "Указание рукой точно по взгляду"
                    "survey" -> "Приложить ладонь ко лбу и осмотреться"
                    else -> "Пользовательская анимация (${c.keyframes.size} к.)"
                }
                WheelItem(c.id, title, c.durationSec, desc)
            }
    }

    fun resetToDefaults(saveDisk: Boolean = true) {
        clips.clear()
        clips.putAll(buildDefaultClips())
        if (saveDisk) saveToDisk()
    }

    fun createCustomClip(): AnimationClip {
        var idx = 1
        while (clips.containsKey("custom_$idx")) idx++
        val id = "custom_$idx"
        val clip = AnimationClip(
            id = id,
            durationSec = 2.0f,
            loop = false,
            upperBodyOnly = true,
            keyframes = mutableListOf(
                Keyframe(0.0f, EnumMap(BoneId::class.java), EasingCurve.SMOOTHSTEP),
                Keyframe(1.0f, EnumMap<BoneId, BoneTransform>(BoneId::class.java).apply {
                    put(BoneId.RIGHT_UPPER_ARM, BoneTransform(rotDeg = Vec3f(-75f, 0f, 15f)))
                    put(BoneId.RIGHT_FOREARM, BoneTransform(rotDeg = Vec3f(-45f, 0f, 0f)))
                }, EasingCurve.SMOOTHSTEP),
                Keyframe(2.0f, EnumMap(BoneId::class.java), EasingCurve.CUBIC_OUT)
            )
        )
        clips[id] = clip
        return clip
    }

    private data class SerializableBone(val o: FloatArray, val r: FloatArray, val s: FloatArray)
    private data class SerializableKf(val t: Float, val e: String, val b: Map<String, SerializableBone>)
    private data class SerializableClip(val id: String, val dur: Float, val loop: Boolean, val upper: Boolean, val kfs: List<SerializableKf>)

    fun saveToDisk() {
        runCatching {
            saveFile.parentFile?.mkdirs()
            val payload = clips.values.map { c ->
                SerializableClip(
                    id = c.id,
                    dur = c.durationSec,
                    loop = c.loop,
                    upper = c.upperBodyOnly,
                    kfs = c.keyframes.map { kf ->
                        SerializableKf(
                            t = kf.timeSec,
                            e = kf.easing.name,
                            b = kf.bones.entries.associate { (bone, tr) ->
                                bone.name to SerializableBone(
                                    o = floatArrayOf(tr.offsetPx.x, tr.offsetPx.y, tr.offsetPx.z),
                                    r = floatArrayOf(tr.rotDeg.x, tr.rotDeg.y, tr.rotDeg.z),
                                    s = floatArrayOf(tr.scale.x, tr.scale.y, tr.scale.z)
                                )
                            }
                        )
                    }
                )
            }
            saveFile.writeText(gson.toJson(payload), Charsets.UTF_8)
        }
    }

    fun loadFromDisk() {
        if (!saveFile.isFile) return
        runCatching {
            val type = object : TypeToken<List<SerializableClip>>() {}.type
            val loaded: List<SerializableClip> = gson.fromJson(saveFile.readText(Charsets.UTF_8), type) ?: return
            for (sc in loaded) {
                val kfs = sc.kfs.map { sk ->
                    val map = EnumMap<BoneId, BoneTransform>(BoneId::class.java)
                    for ((bName, sb) in sk.b) {
                        val bId = runCatching { BoneId.valueOf(bName) }.getOrNull() ?: continue
                        map[bId] = BoneTransform(
                            offsetPx = Vec3f(sb.o.getOrElse(0) { 0f }, sb.o.getOrElse(1) { 0f }, sb.o.getOrElse(2) { 0f }),
                            rotDeg = Vec3f(sb.r.getOrElse(0) { 0f }, sb.r.getOrElse(1) { 0f }, sb.r.getOrElse(2) { 0f }),
                            scale = Vec3f(sb.s.getOrElse(0) { 1f }, sb.s.getOrElse(1) { 1f }, sb.s.getOrElse(2) { 1f })
                        )
                    }
                    Keyframe(
                        timeSec = sk.t,
                        bones = map,
                        easing = runCatching { EasingCurve.valueOf(sk.e) }.getOrDefault(EasingCurve.SMOOTHSTEP)
                    )
                }.toMutableList()
                clips[sc.id] = AnimationClip(sc.id, sc.dur, sc.loop, sc.upper, kfs)
            }
        }
    }

    private fun buildDefaultClips(): LinkedHashMap<String, AnimationClip> = linkedMapOf(
        "greet" to AnimationClip(
            id = "greet", durationSec = 3.0f, loop = false, upperBodyOnly = true,
            keyframes = mutableListOf(
                kf(0.0f, EasingCurve.SMOOTHSTEP),
                kf(0.14f, EasingCurve.SMOOTHSTEP,
                    BoneId.TORSO to BoneTransform(rotDeg = Vec3f(4f, 6f, 2f)),
                    BoneId.RIGHT_UPPER_ARM to BoneTransform(rotDeg = Vec3f(10f, 0f, 8f)),
                    BoneId.RIGHT_FOREARM to BoneTransform(rotDeg = Vec3f(-16f, 0f, 0f))
                ),
                kf(0.36f, EasingCurve.SPRING_OVERSHOOT,
                    BoneId.TORSO to BoneTransform(rotDeg = Vec3f(-5f, -10f, -6f)),
                    BoneId.HEAD to BoneTransform(rotDeg = Vec3f(-4f, 8f, 4f)),
                    BoneId.RIGHT_UPPER_ARM to BoneTransform(rotDeg = Vec3f(-116f, -16f, 36f)),
                    BoneId.RIGHT_FOREARM to BoneTransform(rotDeg = Vec3f(-54f, 0f, 0f)),
                    BoneId.LEFT_UPPER_ARM to BoneTransform(rotDeg = Vec3f(8f, 0f, -8f)),
                    BoneId.LEFT_FOREARM to BoneTransform(rotDeg = Vec3f(-16f, 0f, 0f))
                ),
                kf(0.46f, EasingCurve.CUBIC_OUT,
                    BoneId.TORSO to BoneTransform(rotDeg = Vec3f(-4f, -8f, -5f)),
                    BoneId.HEAD to BoneTransform(rotDeg = Vec3f(-3f, 6f, 3f)),
                    BoneId.RIGHT_UPPER_ARM to BoneTransform(rotDeg = Vec3f(-112f, -14f, 34f)),
                    BoneId.RIGHT_FOREARM to BoneTransform(rotDeg = Vec3f(-28f, 0f, 0f)),
                    BoneId.LEFT_UPPER_ARM to BoneTransform(rotDeg = Vec3f(6f, 0f, -7f)),
                    BoneId.LEFT_FOREARM to BoneTransform(rotDeg = Vec3f(-14f, 0f, 0f))
                ),
                kf(2.45f, EasingCurve.SMOOTHSTEP,
                    BoneId.TORSO to BoneTransform(rotDeg = Vec3f(-2f, -5f, -3f)),
                    BoneId.RIGHT_UPPER_ARM to BoneTransform(rotDeg = Vec3f(-108f, -10f, 30f)),
                    BoneId.RIGHT_FOREARM to BoneTransform(rotDeg = Vec3f(-24f, 0f, 0f))
                ),
                kf(3.0f, EasingCurve.CUBIC_OUT)
            )
        ),

        "panic" to AnimationClip(
            id = "panic", durationSec = 3.2f, loop = false, upperBodyOnly = true,
            keyframes = mutableListOf(
                kf(0.0f, EasingCurve.SMOOTHSTEP),
                kf(0.12f, EasingCurve.CUBIC_OUT,
                    BoneId.TORSO to BoneTransform(rotDeg = Vec3f(-8f, 0f, 0f)),
                    BoneId.HEAD to BoneTransform(rotDeg = Vec3f(-10f, 0f, 0f)),
                    BoneId.RIGHT_UPPER_ARM to BoneTransform(rotDeg = Vec3f(-25f, 0f, 24f)),
                    BoneId.LEFT_UPPER_ARM to BoneTransform(rotDeg = Vec3f(-25f, 0f, -24f))
                ),
                kf(0.32f, EasingCurve.SPRING_OVERSHOOT,
                    BoneId.TORSO to BoneTransform(rotDeg = Vec3f(18f, -6f, 0f)),
                    BoneId.HEAD to BoneTransform(rotDeg = Vec3f(-14f, 12f, -4f)),
                    BoneId.RIGHT_UPPER_ARM to BoneTransform(rotDeg = Vec3f(-64f, 24f, 14f)),
                    BoneId.RIGHT_FOREARM to BoneTransform(rotDeg = Vec3f(-76f, 0f, 0f)),
                    BoneId.LEFT_UPPER_ARM to BoneTransform(rotDeg = Vec3f(-72f, -22f, -18f)),
                    BoneId.LEFT_FOREARM to BoneTransform(rotDeg = Vec3f(-82f, 0f, 0f))
                ),
                kf(1.65f, EasingCurve.SMOOTHSTEP,
                    BoneId.TORSO to BoneTransform(rotDeg = Vec3f(16f, 8f, 0f)),
                    BoneId.HEAD to BoneTransform(rotDeg = Vec3f(-12f, -16f, 4f)),
                    BoneId.RIGHT_UPPER_ARM to BoneTransform(rotDeg = Vec3f(-60f, 20f, 16f)),
                    BoneId.RIGHT_FOREARM to BoneTransform(rotDeg = Vec3f(-72f, 0f, 0f)),
                    BoneId.LEFT_UPPER_ARM to BoneTransform(rotDeg = Vec3f(-68f, -20f, -16f)),
                    BoneId.LEFT_FOREARM to BoneTransform(rotDeg = Vec3f(-74f, 0f, 0f))
                ),
                kf(2.85f, EasingCurve.SMOOTHSTEP,
                    BoneId.TORSO to BoneTransform(rotDeg = Vec3f(14f, -2f, 0f)),
                    BoneId.RIGHT_UPPER_ARM to BoneTransform(rotDeg = Vec3f(-56f, 16f, 12f)),
                    BoneId.RIGHT_FOREARM to BoneTransform(rotDeg = Vec3f(-66f, 0f, 0f)),
                    BoneId.LEFT_UPPER_ARM to BoneTransform(rotDeg = Vec3f(-60f, -16f, -12f)),
                    BoneId.LEFT_FOREARM to BoneTransform(rotDeg = Vec3f(-66f, 0f, 0f))
                ),
                kf(3.2f, EasingCurve.CUBIC_OUT)
            )
        ),

        "point" to AnimationClip(
            id = "point", durationSec = 2.6f, loop = false, upperBodyOnly = true,
            keyframes = mutableListOf(
                kf(0.0f, EasingCurve.SMOOTHSTEP),
                kf(0.12f, EasingCurve.SMOOTHSTEP,
                    BoneId.TORSO to BoneTransform(rotDeg = Vec3f(-3f, 6f, 0f)),
                    BoneId.RIGHT_UPPER_ARM to BoneTransform(rotDeg = Vec3f(12f, 0f, 6f)),
                    BoneId.RIGHT_FOREARM to BoneTransform(rotDeg = Vec3f(-34f, 0f, 0f))
                ),
                kf(0.32f, EasingCurve.SPRING_OVERSHOOT,
                    BoneId.TORSO to BoneTransform(rotDeg = Vec3f(5f, 8f, -2f)),
                    BoneId.RIGHT_UPPER_ARM to BoneTransform(rotDeg = Vec3f(-90f, 0f, 6f)),
                    BoneId.RIGHT_FOREARM to BoneTransform(rotDeg = Vec3f(-4f, 0f, 0f)),
                    BoneId.LEFT_UPPER_ARM to BoneTransform(rotDeg = Vec3f(10f, 0f, -10f)),
                    BoneId.LEFT_FOREARM to BoneTransform(rotDeg = Vec3f(-22f, 0f, 0f))
                ),
                kf(2.2f, EasingCurve.SMOOTHSTEP,
                    BoneId.TORSO to BoneTransform(rotDeg = Vec3f(4f, 6f, -2f)),
                    BoneId.RIGHT_UPPER_ARM to BoneTransform(rotDeg = Vec3f(-88f, 0f, 6f)),
                    BoneId.RIGHT_FOREARM to BoneTransform(rotDeg = Vec3f(-4f, 0f, 0f))
                ),
                kf(2.6f, EasingCurve.CUBIC_OUT)
            )
        ),

        "survey" to AnimationClip(
            id = "survey", durationSec = 3.5f, loop = false, upperBodyOnly = true,
            keyframes = mutableListOf(
                kf(0.0f, EasingCurve.SMOOTHSTEP),
                kf(0.15f, EasingCurve.SMOOTHSTEP,
                    BoneId.TORSO to BoneTransform(rotDeg = Vec3f(4f, 6f, 0f)),
                    BoneId.RIGHT_UPPER_ARM to BoneTransform(rotDeg = Vec3f(8f, 0f, 10f))
                ),
                kf(0.45f, EasingCurve.SMOOTHSTEP,
                    BoneId.TORSO to BoneTransform(rotDeg = Vec3f(6f, -24f, -3f)),
                    BoneId.HEAD to BoneTransform(rotDeg = Vec3f(-4f, -18f, 3f)),
                    BoneId.RIGHT_UPPER_ARM to BoneTransform(rotDeg = Vec3f(-88f, 30f, 16f)),
                    BoneId.RIGHT_FOREARM to BoneTransform(rotDeg = Vec3f(-96f, 0f, 0f)),
                    BoneId.LEFT_UPPER_ARM to BoneTransform(rotDeg = Vec3f(10f, 0f, -10f)),
                    BoneId.LEFT_FOREARM to BoneTransform(rotDeg = Vec3f(-22f, 0f, 0f))
                ),
                kf(1.85f, EasingCurve.SMOOTHSTEP,
                    BoneId.TORSO to BoneTransform(rotDeg = Vec3f(5f, 26f, 3f)),
                    BoneId.HEAD to BoneTransform(rotDeg = Vec3f(-3f, 20f, -3f)),
                    BoneId.RIGHT_UPPER_ARM to BoneTransform(rotDeg = Vec3f(-88f, 32f, 16f)),
                    BoneId.RIGHT_FOREARM to BoneTransform(rotDeg = Vec3f(-96f, 0f, 0f)),
                    BoneId.LEFT_UPPER_ARM to BoneTransform(rotDeg = Vec3f(12f, 0f, -10f)),
                    BoneId.LEFT_FOREARM to BoneTransform(rotDeg = Vec3f(-24f, 0f, 0f))
                ),
                kf(2.95f, EasingCurve.SMOOTHSTEP,
                    BoneId.TORSO to BoneTransform(rotDeg = Vec3f(2f, 6f, 0f)),
                    BoneId.RIGHT_UPPER_ARM to BoneTransform(rotDeg = Vec3f(-68f, 18f, 10f)),
                    BoneId.RIGHT_FOREARM to BoneTransform(rotDeg = Vec3f(-72f, 0f, 0f))
                ),
                kf(3.5f, EasingCurve.CUBIC_OUT)
            )
        ),

        // Редактируемые базовые позы (добавляются как поправки из редактора)
        "pose_idle" to AnimationClip("pose_idle", 1.0f, true, false, mutableListOf(kf(0.0f, EasingCurve.LINEAR))),
        "pose_walk" to AnimationClip("pose_walk", 1.0f, true, false, mutableListOf(kf(0.0f, EasingCurve.LINEAR))),
        "pose_sprint" to AnimationClip("pose_sprint", 1.0f, true, false, mutableListOf(kf(0.0f, EasingCurve.LINEAR))),
        "pose_sneak" to AnimationClip("pose_sneak", 1.0f, true, false, mutableListOf(kf(0.0f, EasingCurve.LINEAR))),
        "pose_fall" to AnimationClip("pose_fall", 1.0f, true, false, mutableListOf(kf(0.0f, EasingCurve.LINEAR)))
    )

    private fun kf(timeSec: Float, easing: EasingCurve, vararg entries: Pair<BoneId, BoneTransform>): Keyframe {
        val map = EnumMap<BoneId, BoneTransform>(BoneId::class.java)
        for ((b, t) in entries) map[b] = t
        return Keyframe(timeSec, map, easing)
    }

    fun evaluateLocomotion(
        state: PlayerAnimationState,
        partialTick: Float,
        timeSec: Float,
        walkPhase: Float,
        speed: Float,
        headYaw: Float,
        headPitch: Float,
        out: MutableMap<BoneId, BoneTransform>
    ) {
        val walkW = lerp(state.prevWalkWeight, state.walkWeight, partialTick)
        val sprintW = lerp(state.prevSprintWeight, state.sprintWeight, partialTick)
        val sneakW = lerp(state.prevSneakWeight, state.sneakWeight, partialTick)
        val airW = lerp(state.prevAirWeight, state.airWeight, partialTick)
        val highFallW = lerp(state.prevHighFallWeight, state.highFallWeight, partialTick)
        val landDrop = state.landingSpring.sample(partialTick).coerceIn(0f, 14f)

        // ============================================================
        // 1. IDLE С ФИКСИРОВАННЫМИ НА ЗЕМЛЕ СТОПАМИ (БЕЗ ЛЕВИТАЦИИ)
        // ============================================================
        // В реальности таз смещается горизонтально к опорной ноге, обе ноги чуть сгибаются,
        // а hip = -0.5 * knee удерживает стопы обеих ног ровно на y = 12px!
        val idleW = (1f - walkW).coerceIn(0f, 1f) * (1f - highFallW)
        val weightShift = sin(timeSec * 0.65f) // -1..+1 плавный перенос веса
        val idlePelvisShiftX = weightShift * 0.42f * idleW

        val baseIdleKnee = 8.0f
        val rIdleKnee = (baseIdleKnee + max(0f, weightShift) * 7.0f) * idleW
        val lIdleKnee = (baseIdleKnee + max(0f, -weightShift) * 7.0f) * idleW
        // Ровно -0.5 * knee, чтобы y = 6*cos(-k/2) + 6*cos(+k/2) = 12*cos(k/2) было одинаковым!
        val rIdleHip = -rIdleKnee * 0.5f
        val lIdleHip = -lIdleKnee * 0.5f

        val idleArmDriftR = sin(timeSec * 1.1f) * 2.0f * idleW
        val idleArmDriftL = cos(timeSec * 1.0f) * 2.0f * idleW

        // ============================================================
        // 2. ХОДЬБА И СПРИНТ С ЗАХЛЁСТОМ
        // ============================================================
        val swingSin = sin(walkPhase)
        val swingCos = cos(walkPhase)
        val armFollowSin = sin(walkPhase - 0.38f)
        val shinLagCos = cos(walkPhase - 0.26f)

        val legSwingAmp = (28f + 22f * sprintW) * (1f - 0.25f * sneakW) * walkW * (1f - highFallW)
        val armSwingAmp = (24f + 26f * sprintW) * (1f - 0.35f * sneakW) * walkW * (1f - highFallW)

        val rKneeSwing = (36f + 32f * sprintW) * max(0f, -shinLagCos) * walkW * (1f - highFallW)
        val lKneeSwing = (36f + 32f * sprintW) * max(0f, shinLagCos) * walkW * (1f - highFallW)

        val baseElbow = -10f - 48f * sprintW - 14f * sneakW
        val rElbow = (baseElbow - max(0f, -armFollowSin) * (20f + 18f * sprintW) * walkW).coerceIn(-120f, -4f)
        val lElbow = (baseElbow - max(0f, armFollowSin) * (20f + 18f * sprintW) * walkW).coerceIn(-120f, -4f)

        // ============================================================
        // 3. ПРИСЕД (SNEAK)
        // ============================================================
        val sneakHipR = sneakW * (-26f * idleW - 20f * walkW)
        val sneakHipL = sneakW * (-16f * idleW - 20f * walkW)
        val sneakKneeR = sneakW * (46f * idleW + 40f * walkW)
        val sneakKneeL = sneakW * (34f * idleW + 40f * walkW)
        val sneakSpine = sneakW * 18f
        val sneakArmGuard = sneakW * -14f

        // ============================================================
        // 4. ПРЫЖОК, ПРИЗЕМЛЕНИЕ И ПАНИКА ПРИ ПАДЕНИИ С БОЛЬШОЙ ВЫСОТЫ
        // ============================================================
        val vy = lerp(state.prevMotion.verticalVel, state.currMotion.verticalVel, partialTick)
        val normalAirW = airW * (1f - highFallW)
        val airLegTrail = (-vy * 36f).coerceIn(-22f, 22f) * normalAirW
        val airKneeTuck = (26f + (-vy * 36f).coerceIn(0f, 32f)) * normalAirW
        val airArmFlare = 16f * normalAirW

        // Высотное падение: паническое размахивание руками и бег ногами в воздухе!
        val flailA = sin(timeSec * 22f)
        val flailB = cos(timeSec * 26f)
        val flailLeg = sin(timeSec * 17f)
        val fallTorsoPitch = (-14f + sin(timeSec * 28f) * 5f) * highFallW
        val fallTorsoRoll = (flailA * 7f) * highFallW
        val fallHeadPitch = (30f + cos(timeSec * 24f) * 6f) * highFallW
        val fallHeadYaw = (sin(timeSec * 16f) * 14f) * highFallW

        val fallArmRPitch = (-132f + flailA * 28f) * highFallW
        val fallArmRYaw = (-12f + flailB * 14f) * highFallW
        val fallArmRRoll = (34f + flailB * 18f) * highFallW
        val fallForeRPitch = (-46f + flailB * 34f) * highFallW

        val fallArmLPitch = (-128f - flailA * 28f) * highFallW
        val fallArmLYaw = (12f - flailB * 14f) * highFallW
        val fallArmLRoll = (-34f - flailB * 18f) * highFallW
        val fallForeLPitch = (-46f - flailB * 34f) * highFallW

        val fallThighR = (flailLeg * 34f - 10f) * highFallW
        val fallShinR = (44f + cos(timeSec * 17f) * 30f) * highFallW
        val fallThighL = (-flailLeg * 34f - 10f) * highFallW
        val fallShinL = (44f - cos(timeSec * 17f) * 30f) * highFallW

        val landHipCrouch = -landDrop * 1.4f
        val landKneeFlex = landDrop * 2.8f
        val landTorsoDip = landDrop * 0.9f

        // ============================================================
        // 5. СБОРКА И ВЕСТИБУЛЯРНАЯ СТАБИЛИЗАЦИЯ ГОЛОВЫ
        // ============================================================
        val bobPx = (-abs(swingSin) * (0.55f + 0.75f * sprintW) * walkW) + (landDrop * 0.14f)
        val pelvisYaw = swingSin * (5f + 6f * sprintW) * walkW
        val pelvisRoll = swingCos * (2.2f + 1.4f * sprintW) * walkW

        val torsoPitch = sneakSpine + landTorsoDip + (if (sprintW > 0.1f) 8f * sprintW else 0f) + fallTorsoPitch
        val torsoYaw = -pelvisYaw * 0.65f + (idleW * weightShift * 1.2f)
        val torsoRoll = -pelvisRoll * 0.45f + fallTorsoRoll

        val headPitchComp = headPitch - torsoPitch * 0.80f + fallHeadPitch
        val headYawComp = headYaw - torsoYaw * 0.70f + fallHeadYaw
        val headRollComp = -torsoRoll * 0.90f

        out[BoneId.PELVIS] = BoneTransform(
            offsetPx = Vec3f(idlePelvisShiftX, bobPx, 0f),
            rotDeg = Vec3f(0f, pelvisYaw, pelvisRoll)
        )
        out[BoneId.TORSO] = BoneTransform(rotDeg = Vec3f(torsoPitch, torsoYaw, torsoRoll))
        out[BoneId.HEAD] = BoneTransform(rotDeg = Vec3f(headPitchComp, headYawComp, headRollComp))

        out[BoneId.RIGHT_THIGH] = BoneTransform(
            rotDeg = Vec3f(
                swingSin * legSwingAmp + sneakHipR + airLegTrail + landHipCrouch + rIdleHip + fallThighR,
                0f,
                1.5f + sneakW * 2.5f + highFallW * 8f
            )
        )
        out[BoneId.RIGHT_SHIN] = BoneTransform(
            rotDeg = Vec3f(rKneeSwing + sneakKneeR + airKneeTuck + landKneeFlex + rIdleKnee + fallShinR, 0f, 0f)
        )

        out[BoneId.LEFT_THIGH] = BoneTransform(
            rotDeg = Vec3f(
                -swingSin * legSwingAmp + sneakHipL - airLegTrail * 0.6f + landHipCrouch + lIdleHip + fallThighL,
                0f,
                -1.5f - sneakW * 2.5f - highFallW * 8f
            )
        )
        out[BoneId.LEFT_SHIN] = BoneTransform(
            rotDeg = Vec3f(lKneeSwing + sneakKneeL + airKneeTuck * 0.7f + landKneeFlex + lIdleKnee + fallShinL, 0f, 0f)
        )

        out[BoneId.RIGHT_UPPER_ARM] = BoneTransform(
            rotDeg = Vec3f(
                -armFollowSin * armSwingAmp * (1f - highFallW) + sneakArmGuard + idleArmDriftR - normalAirW * 16f + fallArmRPitch,
                fallArmRYaw,
                4.5f + airArmFlare + sneakW * 4f + fallArmRRoll
            )
        )
        out[BoneId.RIGHT_FOREARM] = BoneTransform(
            rotDeg = Vec3f(rElbow * (1f - highFallW) + fallForeRPitch, 0f, 0f)
        )

        out[BoneId.LEFT_UPPER_ARM] = BoneTransform(
            rotDeg = Vec3f(
                armFollowSin * armSwingAmp * (1f - highFallW) + sneakArmGuard + idleArmDriftL - normalAirW * 16f + fallArmLPitch,
                fallArmLYaw,
                -4.5f - airArmFlare - sneakW * 4f + fallArmLRoll
            )
        )
        out[BoneId.LEFT_FOREARM] = BoneTransform(
            rotDeg = Vec3f(lElbow * (1f - highFallW) + fallForeLPitch, 0f, 0f)
        )

        // Накладываем пользовательские правки базовых поз из 3D-редактора (pose_idle, pose_walk, ...)
        applyPoseOverride("pose_idle", idleW, out)
        applyPoseOverride("pose_walk", walkW * (1f - sprintW), out)
        applyPoseOverride("pose_sprint", sprintW, out)
        applyPoseOverride("pose_sneak", sneakW, out)
        applyPoseOverride("pose_fall", highFallW, out)
    }

    private fun applyPoseOverride(clipId: String, weight: Float, out: MutableMap<BoneId, BoneTransform>) {
        if (weight <= 0.01f) return
        val clip = clips[clipId] ?: return
        val kf = clip.keyframes.firstOrNull() ?: return
        if (kf.bones.isEmpty()) return
        for ((bone, delta) in kf.bones) {
            out[bone] = (out[bone] ?: BoneTransform.IDENTITY).add(delta, weight)
        }
    }

    fun applyEmoteProcedural(
        emoteId: String,
        elapsedSec: Float,
        headPitch: Float,
        headYaw: Float,
        standingFactor: Float,
        out: MutableMap<BoneId, BoneTransform>
    ) {
        when (emoteId) {
            "greet" -> {
                if (elapsedSec > 0.34f) {
                    val wt = elapsedSec - 0.34f
                    val dampedSwing = exp(-1.05f * wt) * sin(wt * 11.0f) * 28f
                    val microSway = sin(elapsedSec * 2.6f) * 2.5f
                    out[BoneId.RIGHT_UPPER_ARM] = (out[BoneId.RIGHT_UPPER_ARM] ?: BoneTransform.IDENTITY)
                        .add(BoneTransform(rotDeg = Vec3f(microSway, 0f, dampedSwing * 0.35f)))
                    out[BoneId.RIGHT_FOREARM] = (out[BoneId.RIGHT_FOREARM] ?: BoneTransform.IDENTITY)
                        .add(BoneTransform(rotDeg = Vec3f(0f, 0f, dampedSwing)))
                }
                if (standingFactor > 0.2f) {
                    out[BoneId.RIGHT_THIGH] = BoneTransform(rotDeg = Vec3f(-6f, 0f, 2f))
                    out[BoneId.RIGHT_SHIN] = BoneTransform(rotDeg = Vec3f(12f, 0f, 0f))
                    out[BoneId.LEFT_THIGH] = BoneTransform(rotDeg = Vec3f(-4f, 0f, -2f))
                    out[BoneId.LEFT_SHIN] = BoneTransform(rotDeg = Vec3f(8f, 0f, 0f))
                }
            }

            "panic" -> {
                val jitterX = (sin(elapsedSec * 36f) * 0.65f + sin(elapsedSec * 57f) * 0.35f) * 5.2f
                val jitterZ = (cos(elapsedSec * 41f) * 0.7f + sin(elapsedSec * 69f) * 0.3f) * 4.2f
                val jitterHead = sin(elapsedSec * 29f) * 4.8f
                out[BoneId.TORSO] = (out[BoneId.TORSO] ?: BoneTransform.IDENTITY)
                    .add(BoneTransform(rotDeg = Vec3f(jitterX * 0.3f, 0f, jitterZ * 0.3f)))
                out[BoneId.HEAD] = (out[BoneId.HEAD] ?: BoneTransform.IDENTITY)
                    .add(BoneTransform(rotDeg = Vec3f(jitterX * 0.45f, jitterHead, jitterZ * 0.4f)))
                out[BoneId.RIGHT_UPPER_ARM] = (out[BoneId.RIGHT_UPPER_ARM] ?: BoneTransform.IDENTITY)
                    .add(BoneTransform(rotDeg = Vec3f(jitterX, 0f, jitterZ)))
                out[BoneId.LEFT_UPPER_ARM] = (out[BoneId.LEFT_UPPER_ARM] ?: BoneTransform.IDENTITY)
                    .add(BoneTransform(rotDeg = Vec3f(-jitterX, 0f, -jitterZ)))
                if (standingFactor > 0.2f) {
                    val kneeJitter = abs(sin(elapsedSec * 28f)) * 4f
                    out[BoneId.RIGHT_THIGH] = BoneTransform(rotDeg = Vec3f(-14f, 0f, 3f))
                    out[BoneId.RIGHT_SHIN] = BoneTransform(rotDeg = Vec3f(28f + kneeJitter, 0f, 0f))
                    out[BoneId.LEFT_THIGH] = BoneTransform(rotDeg = Vec3f(-14f, 0f, -3f))
                    out[BoneId.LEFT_SHIN] = BoneTransform(rotDeg = Vec3f(28f + kneeJitter, 0f, 0f))
                }
            }

            "point" -> {
                val extend = EasingCurve.SPRING_OVERSHOOT.eval(((elapsedSec - 0.10f) / 0.24f).coerceIn(0f, 1f))
                val targetYaw = headYaw.coerceIn(-45f, 45f)
                val micro = sin(elapsedSec * 2.4f) * 1.4f
                out[BoneId.HEAD] = BoneTransform(rotDeg = Vec3f(headPitch * 0.85f, targetYaw * 0.65f, 0f))
                out[BoneId.RIGHT_UPPER_ARM] = (out[BoneId.RIGHT_UPPER_ARM] ?: BoneTransform.IDENTITY)
                    .add(BoneTransform(rotDeg = Vec3f((headPitch * 0.85f + micro) * extend, targetYaw * 0.72f * extend, 0f)))
                if (standingFactor > 0.2f) {
                    out[BoneId.RIGHT_THIGH] = BoneTransform(rotDeg = Vec3f(-8f * extend, 0f, 2f))
                    out[BoneId.RIGHT_SHIN] = BoneTransform(rotDeg = Vec3f(14f * extend, 0f, 0f))
                    out[BoneId.LEFT_THIGH] = BoneTransform(rotDeg = Vec3f(-4f * extend, 0f, -2f))
                    out[BoneId.LEFT_SHIN] = BoneTransform(rotDeg = Vec3f(8f * extend, 0f, 0f))
                }
            }

            "survey" -> {
                if (standingFactor > 0.2f) {
                    val shift = sin(elapsedSec * 1.6f)
                    out[BoneId.RIGHT_THIGH] = BoneTransform(rotDeg = Vec3f(-6f - shift * 3f, 0f, 2f))
                    out[BoneId.RIGHT_SHIN] = BoneTransform(rotDeg = Vec3f(12f + max(0f, shift) * 6f, 0f, 0f))
                    out[BoneId.LEFT_THIGH] = BoneTransform(rotDeg = Vec3f(-6f + shift * 3f, 0f, -2f))
                    out[BoneId.LEFT_SHIN] = BoneTransform(rotDeg = Vec3f(12f + max(0f, -shift) * 6f, 0f, 0f))
                }
            }
        }
    }

    private fun lerp(a: Float, b: Float, t: Float) = a + (b - a) * t
}