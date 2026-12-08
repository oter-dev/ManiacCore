package dev.oter.maniacaddon.emotes.content

import com.google.gson.GsonBuilder
import com.google.gson.reflect.TypeToken
import dev.oter.maniacaddon.emotes.engine.AnimationClip
import dev.oter.maniacaddon.emotes.engine.EasingCurve
import dev.oter.maniacaddon.emotes.engine.Keyframe
import dev.oter.maniacaddon.emotes.engine.PlayerAnimationState
import dev.oter.maniacaddon.emotes.math.BoneTransform
import dev.oter.maniacaddon.emotes.rig.BoneId
import dev.oter.maniaccore.common.utils.math.Vec3f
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
        "catch_breath" to "ОТДЫШКА",
        "tense_check" to "НАЧЕКУ",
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
                    "greet" -> "Живой взмах рукой с переносом веса и затуханием"
                    "panic" -> "Резкое вздрагивание, защитная стойка и дрожь"
                    "point" -> "Уверенный вынос руки точно по линии взгляда"
                    "survey" -> "Заслониться от света и просканировать горизонт"
                    "catch_breath" -> "Опора ладонями в колени и глубокая отдышка"
                    "tense_check" -> "Тактическая стойка и проверка тыла"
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
                    put(BoneId.TORSO, BoneTransform(rotDeg = Vec3f(4f, -10f, 0f)))
                    put(BoneId.RIGHT_UPPER_ARM, BoneTransform(rotDeg = Vec3f(-85f, -8f, 18f)))
                    put(BoneId.RIGHT_FOREARM, BoneTransform(rotDeg = Vec3f(-42f, 0f, 0f)))
                }, EasingCurve.SPRING_OVERSHOOT),
                Keyframe(2.0f, EnumMap(BoneId::class.java), EasingCurve.CUBIC_OUT)
            )
        )
        clips[id] = clip
        return clip
    }

    fun deleteCustomClip(id: String): Boolean {
        if (!id.startsWith("custom_")) return false
        val removed = clips.remove(id) != null
        if (removed) saveToDisk()
        return removed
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
                    BoneId.TORSO to BoneTransform(rotDeg = Vec3f(5f, 8f, 3f)),
                    BoneId.HEAD to BoneTransform(rotDeg = Vec3f(3f, -4f, -2f)),
                    BoneId.RIGHT_UPPER_ARM to BoneTransform(rotDeg = Vec3f(14f, 0f, 10f)),
                    BoneId.RIGHT_FOREARM to BoneTransform(rotDeg = Vec3f(-22f, 0f, 0f)),
                    BoneId.LEFT_UPPER_ARM to BoneTransform(rotDeg = Vec3f(6f, 0f, -6f)),
                    BoneId.LEFT_FOREARM to BoneTransform(rotDeg = Vec3f(-16f, 0f, 0f))
                ),
                kf(0.38f, EasingCurve.SPRING_OVERSHOOT,
                    BoneId.TORSO to BoneTransform(rotDeg = Vec3f(-6f, -12f, -7f)),
                    BoneId.HEAD to BoneTransform(rotDeg = Vec3f(-5f, 10f, 5f)),
                    BoneId.RIGHT_UPPER_ARM to BoneTransform(rotDeg = Vec3f(-124f, -14f, 32f)),
                    BoneId.RIGHT_FOREARM to BoneTransform(rotDeg = Vec3f(-48f, 0f, 0f)),
                    BoneId.LEFT_UPPER_ARM to BoneTransform(rotDeg = Vec3f(10f, 6f, -10f)),
                    BoneId.LEFT_FOREARM to BoneTransform(rotDeg = Vec3f(-26f, 0f, 0f))
                ),
                kf(0.55f, EasingCurve.CUBIC_OUT,
                    BoneId.TORSO to BoneTransform(rotDeg = Vec3f(-4f, -10f, -5f)),
                    BoneId.HEAD to BoneTransform(rotDeg = Vec3f(-3f, 8f, 4f)),
                    BoneId.RIGHT_UPPER_ARM to BoneTransform(rotDeg = Vec3f(-118f, -12f, 30f)),
                    BoneId.RIGHT_FOREARM to BoneTransform(rotDeg = Vec3f(-24f, 0f, 0f)),
                    BoneId.LEFT_UPPER_ARM to BoneTransform(rotDeg = Vec3f(8f, 4f, -8f)),
                    BoneId.LEFT_FOREARM to BoneTransform(rotDeg = Vec3f(-20f, 0f, 0f))
                ),
                kf(2.45f, EasingCurve.SMOOTHSTEP,
                    BoneId.TORSO to BoneTransform(rotDeg = Vec3f(-2f, -6f, -3f)),
                    BoneId.HEAD to BoneTransform(rotDeg = Vec3f(-2f, 4f, 2f)),
                    BoneId.RIGHT_UPPER_ARM to BoneTransform(rotDeg = Vec3f(-110f, -10f, 26f)),
                    BoneId.RIGHT_FOREARM to BoneTransform(rotDeg = Vec3f(-20f, 0f, 0f))
                ),
                kf(3.0f, EasingCurve.CUBIC_OUT)
            )
        ),

        "panic" to AnimationClip(
            id = "panic", durationSec = 3.2f, loop = false, upperBodyOnly = true,
            keyframes = mutableListOf(
                kf(0.0f, EasingCurve.SMOOTHSTEP),
                kf(0.11f, EasingCurve.CUBIC_OUT,
                    BoneId.TORSO to BoneTransform(rotDeg = Vec3f(-10f, 0f, 0f)),
                    BoneId.HEAD to BoneTransform(rotDeg = Vec3f(-12f, 0f, 0f)),
                    BoneId.RIGHT_UPPER_ARM to BoneTransform(rotDeg = Vec3f(-32f, 0f, 28f)),
                    BoneId.LEFT_UPPER_ARM to BoneTransform(rotDeg = Vec3f(-32f, 0f, -28f))
                ),
                kf(0.30f, EasingCurve.SPRING_OVERSHOOT,
                    BoneId.TORSO to BoneTransform(rotDeg = Vec3f(20f, -8f, -2f)),
                    BoneId.HEAD to BoneTransform(rotDeg = Vec3f(-16f, 16f, -5f)),
                    BoneId.RIGHT_UPPER_ARM to BoneTransform(rotDeg = Vec3f(-68f, 22f, 12f)),
                    BoneId.RIGHT_FOREARM to BoneTransform(rotDeg = Vec3f(-86f, 0f, 0f)),
                    BoneId.LEFT_UPPER_ARM to BoneTransform(rotDeg = Vec3f(-76f, -20f, -14f)),
                    BoneId.LEFT_FOREARM to BoneTransform(rotDeg = Vec3f(-90f, 0f, 0f))
                ),
                kf(1.30f, EasingCurve.SMOOTHSTEP,
                    BoneId.TORSO to BoneTransform(rotDeg = Vec3f(18f, 12f, 2f)),
                    BoneId.HEAD to BoneTransform(rotDeg = Vec3f(-14f, -22f, 5f)),
                    BoneId.RIGHT_UPPER_ARM to BoneTransform(rotDeg = Vec3f(-62f, 18f, 14f)),
                    BoneId.RIGHT_FOREARM to BoneTransform(rotDeg = Vec3f(-78f, 0f, 0f)),
                    BoneId.LEFT_UPPER_ARM to BoneTransform(rotDeg = Vec3f(-70f, -18f, -14f)),
                    BoneId.LEFT_FOREARM to BoneTransform(rotDeg = Vec3f(-80f, 0f, 0f))
                ),
                kf(2.50f, EasingCurve.SMOOTHSTEP,
                    BoneId.TORSO to BoneTransform(rotDeg = Vec3f(14f, -4f, 0f)),
                    BoneId.HEAD to BoneTransform(rotDeg = Vec3f(-10f, 8f, -2f)),
                    BoneId.RIGHT_UPPER_ARM to BoneTransform(rotDeg = Vec3f(-54f, 14f, 10f)),
                    BoneId.RIGHT_FOREARM to BoneTransform(rotDeg = Vec3f(-68f, 0f, 0f)),
                    BoneId.LEFT_UPPER_ARM to BoneTransform(rotDeg = Vec3f(-58f, -14f, -10f)),
                    BoneId.LEFT_FOREARM to BoneTransform(rotDeg = Vec3f(-70f, 0f, 0f))
                ),
                kf(3.2f, EasingCurve.CUBIC_OUT)
            )
        ),

        "point" to AnimationClip(
            id = "point", durationSec = 2.6f, loop = false, upperBodyOnly = true,
            keyframes = mutableListOf(
                kf(0.0f, EasingCurve.SMOOTHSTEP),
                kf(0.12f, EasingCurve.SMOOTHSTEP,
                    BoneId.TORSO to BoneTransform(rotDeg = Vec3f(-4f, 8f, 2f)),
                    BoneId.RIGHT_UPPER_ARM to BoneTransform(rotDeg = Vec3f(14f, 0f, 8f)),
                    BoneId.RIGHT_FOREARM to BoneTransform(rotDeg = Vec3f(-38f, 0f, 0f)),
                    BoneId.LEFT_UPPER_ARM to BoneTransform(rotDeg = Vec3f(6f, 0f, -6f))
                ),
                kf(0.32f, EasingCurve.SPRING_OVERSHOOT,
                    BoneId.TORSO to BoneTransform(rotDeg = Vec3f(7f, 14f, -3f)),
                    BoneId.RIGHT_UPPER_ARM to BoneTransform(rotDeg = Vec3f(-92f, -6f, 5f)),
                    BoneId.RIGHT_FOREARM to BoneTransform(rotDeg = Vec3f(-4f, 0f, 0f)),
                    BoneId.LEFT_UPPER_ARM to BoneTransform(rotDeg = Vec3f(14f, -8f, -12f)),
                    BoneId.LEFT_FOREARM to BoneTransform(rotDeg = Vec3f(-26f, 0f, 0f))
                ),
                kf(2.2f, EasingCurve.SMOOTHSTEP,
                    BoneId.TORSO to BoneTransform(rotDeg = Vec3f(6f, 12f, -2f)),
                    BoneId.RIGHT_UPPER_ARM to BoneTransform(rotDeg = Vec3f(-90f, -5f, 5f)),
                    BoneId.RIGHT_FOREARM to BoneTransform(rotDeg = Vec3f(-4f, 0f, 0f)),
                    BoneId.LEFT_UPPER_ARM to BoneTransform(rotDeg = Vec3f(12f, -6f, -10f)),
                    BoneId.LEFT_FOREARM to BoneTransform(rotDeg = Vec3f(-22f, 0f, 0f))
                ),
                kf(2.6f, EasingCurve.CUBIC_OUT)
            )
        ),

        "survey" to AnimationClip(
            id = "survey", durationSec = 3.6f, loop = false, upperBodyOnly = true,
            keyframes = mutableListOf(
                kf(0.0f, EasingCurve.SMOOTHSTEP),
                kf(0.16f, EasingCurve.SMOOTHSTEP,
                    BoneId.TORSO to BoneTransform(rotDeg = Vec3f(4f, 6f, 0f)),
                    BoneId.RIGHT_UPPER_ARM to BoneTransform(rotDeg = Vec3f(8f, 0f, 12f))
                ),
                kf(0.48f, EasingCurve.SMOOTHSTEP,
                    BoneId.TORSO to BoneTransform(rotDeg = Vec3f(7f, -26f, -3f)),
                    BoneId.HEAD to BoneTransform(rotDeg = Vec3f(-5f, -20f, 3f)),
                    BoneId.RIGHT_UPPER_ARM to BoneTransform(rotDeg = Vec3f(-94f, 26f, 18f)),
                    BoneId.RIGHT_FOREARM to BoneTransform(rotDeg = Vec3f(-102f, 0f, 0f)),
                    BoneId.LEFT_UPPER_ARM to BoneTransform(rotDeg = Vec3f(12f, 4f, -12f)),
                    BoneId.LEFT_FOREARM to BoneTransform(rotDeg = Vec3f(-26f, 0f, 0f))
                ),
                kf(1.95f, EasingCurve.SMOOTHSTEP,
                    BoneId.TORSO to BoneTransform(rotDeg = Vec3f(6f, 28f, 3f)),
                    BoneId.HEAD to BoneTransform(rotDeg = Vec3f(-4f, 22f, -3f)),
                    BoneId.RIGHT_UPPER_ARM to BoneTransform(rotDeg = Vec3f(-94f, 28f, 18f)),
                    BoneId.RIGHT_FOREARM to BoneTransform(rotDeg = Vec3f(-102f, 0f, 0f)),
                    BoneId.LEFT_UPPER_ARM to BoneTransform(rotDeg = Vec3f(14f, -4f, -12f)),
                    BoneId.LEFT_FOREARM to BoneTransform(rotDeg = Vec3f(-28f, 0f, 0f))
                ),
                kf(3.05f, EasingCurve.SMOOTHSTEP,
                    BoneId.TORSO to BoneTransform(rotDeg = Vec3f(3f, 6f, 0f)),
                    BoneId.RIGHT_UPPER_ARM to BoneTransform(rotDeg = Vec3f(-68f, 18f, 10f)),
                    BoneId.RIGHT_FOREARM to BoneTransform(rotDeg = Vec3f(-72f, 0f, 0f))
                ),
                kf(3.6f, EasingCurve.CUBIC_OUT)
            )
        ),

        "catch_breath" to AnimationClip(
            id = "catch_breath", durationSec = 3.5f, loop = false, upperBodyOnly = false,
            keyframes = mutableListOf(
                kf(0.0f, EasingCurve.SMOOTHSTEP),
                kf(0.45f, EasingCurve.CUBIC_OUT,
                    BoneId.TORSO to BoneTransform(rotDeg = Vec3f(36f, 0f, 0f)),
                    BoneId.HEAD to BoneTransform(rotDeg = Vec3f(12f, 0f, 0f)),
                    BoneId.RIGHT_UPPER_ARM to BoneTransform(rotDeg = Vec3f(-40f, -10f, 12f)),
                    BoneId.RIGHT_FOREARM to BoneTransform(rotDeg = Vec3f(-24f, 0f, 0f)),
                    BoneId.LEFT_UPPER_ARM to BoneTransform(rotDeg = Vec3f(-40f, 10f, -12f)),
                    BoneId.LEFT_FOREARM to BoneTransform(rotDeg = Vec3f(-24f, 0f, 0f)),
                    BoneId.RIGHT_THIGH to BoneTransform(rotDeg = Vec3f(-38f, 0f, 6f)),
                    BoneId.RIGHT_SHIN to BoneTransform(rotDeg = Vec3f(68f, 0f, 0f)),
                    BoneId.LEFT_THIGH to BoneTransform(rotDeg = Vec3f(-32f, 0f, -6f)),
                    BoneId.LEFT_SHIN to BoneTransform(rotDeg = Vec3f(58f, 0f, 0f))
                ),
                kf(2.90f, EasingCurve.SMOOTHSTEP,
                    BoneId.TORSO to BoneTransform(rotDeg = Vec3f(32f, 0f, 0f)),
                    BoneId.HEAD to BoneTransform(rotDeg = Vec3f(8f, 0f, 0f)),
                    BoneId.RIGHT_UPPER_ARM to BoneTransform(rotDeg = Vec3f(-34f, -8f, 10f)),
                    BoneId.RIGHT_FOREARM to BoneTransform(rotDeg = Vec3f(-22f, 0f, 0f)),
                    BoneId.LEFT_UPPER_ARM to BoneTransform(rotDeg = Vec3f(-34f, 8f, -10f)),
                    BoneId.LEFT_FOREARM to BoneTransform(rotDeg = Vec3f(-22f, 0f, 0f)),
                    BoneId.RIGHT_THIGH to BoneTransform(rotDeg = Vec3f(-34f, 0f, 6f)),
                    BoneId.RIGHT_SHIN to BoneTransform(rotDeg = Vec3f(60f, 0f, 0f)),
                    BoneId.LEFT_THIGH to BoneTransform(rotDeg = Vec3f(-30f, 0f, -6f)),
                    BoneId.LEFT_SHIN to BoneTransform(rotDeg = Vec3f(54f, 0f, 0f))
                ),
                kf(3.5f, EasingCurve.CUBIC_OUT)
            )
        ),

        "tense_check" to AnimationClip(
            id = "tense_check", durationSec = 3.0f, loop = false, upperBodyOnly = true,
            keyframes = mutableListOf(
                kf(0.0f, EasingCurve.SMOOTHSTEP),
                kf(0.32f, EasingCurve.CUBIC_OUT,
                    BoneId.TORSO to BoneTransform(rotDeg = Vec3f(12f, -42f, -4f)),
                    BoneId.HEAD to BoneTransform(rotDeg = Vec3f(-5f, -38f, 2f)),
                    BoneId.RIGHT_UPPER_ARM to BoneTransform(rotDeg = Vec3f(-36f, 14f, 12f)),
                    BoneId.RIGHT_FOREARM to BoneTransform(rotDeg = Vec3f(-76f, 0f, 0f)),
                    BoneId.LEFT_UPPER_ARM to BoneTransform(rotDeg = Vec3f(-30f, -12f, -14f)),
                    BoneId.LEFT_FOREARM to BoneTransform(rotDeg = Vec3f(-68f, 0f, 0f))
                ),
                kf(1.65f, EasingCurve.SMOOTHSTEP,
                    BoneId.TORSO to BoneTransform(rotDeg = Vec3f(12f, 42f, 4f)),
                    BoneId.HEAD to BoneTransform(rotDeg = Vec3f(-5f, 38f, -2f)),
                    BoneId.RIGHT_UPPER_ARM to BoneTransform(rotDeg = Vec3f(-36f, 14f, 12f)),
                    BoneId.RIGHT_FOREARM to BoneTransform(rotDeg = Vec3f(-76f, 0f, 0f)),
                    BoneId.LEFT_UPPER_ARM to BoneTransform(rotDeg = Vec3f(-30f, -12f, -14f)),
                    BoneId.LEFT_FOREARM to BoneTransform(rotDeg = Vec3f(-68f, 0f, 0f))
                ),
                kf(3.0f, EasingCurve.CUBIC_OUT)
            )
        ),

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

        val idleW = (1f - walkW).coerceIn(0f, 1f) * (1f - highFallW)
        val weightShift = sin(timeSec * 0.65f)
        val idlePelvisShiftX = weightShift * 0.42f * idleW

        val rIdleKnee = (6.0f + max(0f, weightShift) * 6.0f) * idleW
        val lIdleKnee = (6.0f + max(0f, -weightShift) * 6.0f) * idleW
        val swingSin = sin(walkPhase); val swingCos = cos(walkPhase)
        val armFollowSin = sin(walkPhase - 0.38f); val shinLagCos = cos(walkPhase - 0.26f)

        val legSwingAmp = (28f + 22f * sprintW) * (1f - 0.25f * sneakW) * walkW * (1f - highFallW)
        val armSwingAmp = (24f + 26f * sprintW) * (1f - 0.35f * sneakW) * walkW * (1f - highFallW)

        val rKneeSwing = (36f + 32f * sprintW) * max(0f, -shinLagCos) * walkW * (1f - highFallW)
        val lKneeSwing = (36f + 32f * sprintW) * max(0f, shinLagCos) * walkW * (1f - highFallW)

        val baseElbow = -10f - 48f * sprintW - 14f * sneakW
        val rElbow = (baseElbow - max(0f, -armFollowSin) * (20f + 18f * sprintW) * walkW).coerceIn(-120f, -4f)
        val lElbow = (baseElbow - max(0f, armFollowSin) * (20f + 18f * sprintW) * walkW).coerceIn(-120f, -4f)

        val sneakHipR = sneakW * (-28f * idleW - 22f * walkW); val sneakHipL = sneakW * (-18f * idleW - 22f * walkW)
        val sneakKneeR = sneakW * (52f * idleW + 44f * walkW); val sneakKneeL = sneakW * (38f * idleW + 44f * walkW)

        val vy = lerp(state.prevMotion.verticalVel, state.currMotion.verticalVel, partialTick)
        val normalAirW = airW * (1f - highFallW)
        val airLegTrail = (-vy * 36f).coerceIn(-22f, 22f) * normalAirW
        val airKneeTuck = (26f + (-vy * 36f).coerceIn(0f, 32f)) * normalAirW

        val flailA = sin(timeSec * 22f); val flailB = cos(timeSec * 26f); val flailLeg = sin(timeSec * 17f)
        val bobPx = (-abs(swingSin) * (0.55f + 0.75f * sprintW) * walkW) + (landDrop * 0.14f)
        val pelvisYaw = swingSin * (5f + 6f * sprintW) * walkW
        val pelvisRoll = swingCos * (2.2f + 1.4f * sprintW) * walkW
        val torsoPitch = sneakW * 24f + landDrop * 0.9f + (if (sprintW > 0.1f) 8f * sprintW else 0f) + (-14f + sin(timeSec * 28f) * 5f) * highFallW
        val torsoYaw = -pelvisYaw * 0.65f + (idleW * weightShift * 1.2f)
        val torsoRoll = -pelvisRoll * 0.45f + (flailA * 7f) * highFallW

        out[BoneId.PELVIS] = BoneTransform(offsetPx = Vec3f(idlePelvisShiftX, bobPx, 0f), rotDeg = Vec3f(0f, pelvisYaw, pelvisRoll))
        out[BoneId.TORSO] = BoneTransform(rotDeg = Vec3f(torsoPitch, torsoYaw, torsoRoll))
        out[BoneId.HEAD] = BoneTransform(rotDeg = Vec3f(
            headPitch - torsoPitch * 0.80f + (30f + cos(timeSec * 24f) * 6f) * highFallW,
            headYaw - torsoYaw * 0.70f + (sin(timeSec * 16f) * 14f) * highFallW,
            -torsoRoll * 0.90f
        ))

        out[BoneId.RIGHT_THIGH] = BoneTransform(rotDeg = Vec3f(swingSin * legSwingAmp + sneakHipR + airLegTrail - landDrop * 1.4f - rIdleKnee * 0.5f + (flailLeg * 34f - 10f) * highFallW, 0f, 1.5f + sneakW * 2.5f + highFallW * 8f))
        out[BoneId.RIGHT_SHIN] = BoneTransform(rotDeg = Vec3f(rKneeSwing + sneakKneeR + airKneeTuck + landDrop * 2.8f + rIdleKnee + (44f + cos(timeSec * 17f) * 30f) * highFallW, 0f, 0f))
        out[BoneId.LEFT_THIGH] = BoneTransform(rotDeg = Vec3f(-swingSin * legSwingAmp + sneakHipL - airLegTrail * 0.6f - landDrop * 1.4f - lIdleKnee * 0.5f + (-flailLeg * 34f - 10f) * highFallW, 0f, -1.5f - sneakW * 2.5f - highFallW * 8f))
        out[BoneId.LEFT_SHIN] = BoneTransform(rotDeg = Vec3f(lKneeSwing + sneakKneeL + airKneeTuck * 0.7f + landDrop * 2.8f + lIdleKnee + (44f - cos(timeSec * 17f) * 30f) * highFallW, 0f, 0f))

        out[BoneId.RIGHT_UPPER_ARM] = BoneTransform(rotDeg = Vec3f(-armFollowSin * armSwingAmp * (1f - highFallW) - sneakW * 14f + sin(timeSec * 1.1f) * 2f * idleW - normalAirW * 16f + (-132f + flailA * 28f) * highFallW, (-12f + flailB * 14f) * highFallW, 4.5f + 16f * normalAirW + sneakW * 4f + (34f + flailB * 18f) * highFallW))
        out[BoneId.RIGHT_FOREARM] = BoneTransform(rotDeg = Vec3f(rElbow * (1f - highFallW) + (-46f + flailB * 34f) * highFallW, 0f, 0f))
        out[BoneId.LEFT_UPPER_ARM] = BoneTransform(rotDeg = Vec3f(armFollowSin * armSwingAmp * (1f - highFallW) - sneakW * 14f + cos(timeSec * 1.0f) * 2f * idleW - normalAirW * 16f + (-128f - flailA * 28f) * highFallW, (12f - flailB * 14f) * highFallW, -4.5f - 16f * normalAirW - sneakW * 4f + (-34f - flailB * 18f) * highFallW))
        out[BoneId.LEFT_FOREARM] = BoneTransform(rotDeg = Vec3f(lElbow * (1f - highFallW) + (-46f - flailB * 34f) * highFallW, 0f, 0f))

        @Suppress("UNUSED_VARIABLE") val unusedSpeed = speed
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
                    out[BoneId.RIGHT_THIGH] = BoneTransform(rotDeg = Vec3f(-6f, 0f, 2.5f))
                    out[BoneId.RIGHT_SHIN] = BoneTransform(rotDeg = Vec3f(12f, 0f, 0f))
                    out[BoneId.LEFT_THIGH] = BoneTransform(rotDeg = Vec3f(-4f, 0f, -2.5f))
                    out[BoneId.LEFT_SHIN] = BoneTransform(rotDeg = Vec3f(8f, 0f, 0f))
                }
            }
            "panic" -> {
                val jitterX = (sin(elapsedSec * 36f) * 0.65f + sin(elapsedSec * 57f) * 0.35f) * 5.2f
                val jitterZ = (cos(elapsedSec * 41f) * 0.7f + sin(elapsedSec * 69f) * 0.3f) * 4.2f
                val jitterHead = sin(elapsedSec * 29f) * 4.8f
                out[BoneId.TORSO] = (out[BoneId.TORSO] ?: BoneTransform.IDENTITY).add(BoneTransform(rotDeg = Vec3f(jitterX * 0.3f, 0f, jitterZ * 0.3f)))
                out[BoneId.HEAD] = (out[BoneId.HEAD] ?: BoneTransform.IDENTITY).add(BoneTransform(rotDeg = Vec3f(jitterX * 0.45f, jitterHead, jitterZ * 0.4f)))
                out[BoneId.RIGHT_UPPER_ARM] = (out[BoneId.RIGHT_UPPER_ARM] ?: BoneTransform.IDENTITY).add(BoneTransform(rotDeg = Vec3f(jitterX, 0f, jitterZ)))
                out[BoneId.LEFT_UPPER_ARM] = (out[BoneId.LEFT_UPPER_ARM] ?: BoneTransform.IDENTITY).add(BoneTransform(rotDeg = Vec3f(-jitterX, 0f, -jitterZ)))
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
            "catch_breath" -> {
                val heave = sin(elapsedSec * 6.5f) * 4.2f
                out[BoneId.TORSO] = (out[BoneId.TORSO] ?: BoneTransform.IDENTITY).add(BoneTransform(rotDeg = Vec3f(heave, 0f, 0f)))
                out[BoneId.HEAD] = (out[BoneId.HEAD] ?: BoneTransform.IDENTITY).add(BoneTransform(rotDeg = Vec3f(-heave * 0.7f, sin(elapsedSec * 1.9f) * 4f, 0f)))
            }
            "tense_check" -> {
                val micro = sin(elapsedSec * 18f) * 1.2f
                out[BoneId.RIGHT_UPPER_ARM] = (out[BoneId.RIGHT_UPPER_ARM] ?: BoneTransform.IDENTITY).add(BoneTransform(rotDeg = Vec3f(micro, 0f, 0f)))
            }
        }
    }

    private fun lerp(a: Float, b: Float, t: Float) = a + (b - a) * t
}