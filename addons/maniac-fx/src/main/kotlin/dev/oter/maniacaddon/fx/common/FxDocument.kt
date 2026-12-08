package dev.oter.maniacaddon.fx.common

import kotlin.math.cos
import kotlin.math.PI

data class FxKeyframe(
    val time: Float,
    val value: Float,
    val interp: FxInterp = FxInterp.LINEAR
)

data class FxTrack(
    val nodeId: String,
    val property: FxAnimProperty,
    val keys: List<FxKeyframe> = emptyList()
) {
    fun sample(time: Float, fallback: Float): Float {
        if (keys.isEmpty()) return fallback
        if (keys.size == 1 || time <= keys.first().time) return keys.first().value
        if (time >= keys.last().time) return keys.last().value

        for (i in 0 until keys.lastIndex) {
            val a = keys[i]
            val b = keys[i + 1]
            if (time in a.time..b.time) {
                val span = b.time - a.time
                if (span <= 1e-5f || a.interp == FxInterp.STEP) return a.value
                val rawT = ((time - a.time) / span).coerceIn(0f, 1f)
                val t = when (a.interp) {
                    FxInterp.LINEAR -> rawT
                    FxInterp.EASE_IN_OUT -> 0.5f - 0.5f * cos(rawT * PI.toFloat())
                    FxInterp.STEP -> 0f
                }
                return a.value + (b.value - a.value) * t
            }
        }
        return keys.last().value
    }
}

data class FxTimeline(
    val duration: Float = 4.0f,
    val loop: Boolean = true,
    val tracks: List<FxTrack> = emptyList()
) {
    fun sample(nodeId: String, prop: FxAnimProperty, time: Float, fallback: Float): Float {
        val tr = tracks.firstOrNull { it.nodeId == nodeId && it.property == prop } ?: return fallback
        return tr.sample(time, fallback)
    }

    fun withKey(nodeId: String, prop: FxAnimProperty, key: FxKeyframe): FxTimeline {
        val existing = tracks.firstOrNull { it.nodeId == nodeId && it.property == prop }
        val nextKeys = ((existing?.keys ?: emptyList()).filter { kotlin.math.abs(it.time - key.time) > 0.02f } + key)
            .sortedBy { it.time }
        val newTrack = FxTrack(nodeId, prop, nextKeys)
        val nextTracks = if (existing == null) tracks + newTrack else tracks.map {
            if (it === existing) newTrack else it
        }
        return copy(tracks = nextTracks)
    }

    fun withoutKeyAt(nodeId: String, prop: FxAnimProperty, time: Float): FxTimeline {
        val nextTracks = tracks.mapNotNull { tr ->
            if (tr.nodeId == nodeId && tr.property == prop) {
                val filtered = tr.keys.filter { kotlin.math.abs(it.time - time) > 0.03f }
                if (filtered.isEmpty()) null else tr.copy(keys = filtered)
            } else tr
        }
        return copy(tracks = nextTracks)
    }
}

data class FxEmitterConfig(
    val sprite: FxSpriteKind = FxSpriteKind.SOFT_GLOW,
    val blend: FxBlendMode = FxBlendMode.ADDITIVE,
    val shape: FxSpawnShape = FxSpawnShape.SPHERE,
    val radius: Float = 0.6f,
    val coneAngle: Float = 22f,
    val rate: Float = 24f,
    val burst: Int = 0,
    val lifetimeMin: Float = 0.8f,
    val lifetimeMax: Float = 1.6f,
    val speedMin: Float = 0.4f,
    val speedMax: Float = 1.4f,
    val gravity: Float = -0.3f,
    val drag: Float = 0.5f,
    val noiseStrength: Float = 0.35f,
    val sizeStart: Float = 0.16f,
    val sizeEnd: Float = 0.04f,
    val spinSpeed: Float = 0f,
    val colorStart: FxRgba = FxRgba.CYAN,
    val colorEnd: FxRgba = FxRgba(0.2f, 0.5f, 1f, 0f),
    val velocityAligned: Boolean = false,
    val collideWithWorld: Boolean = false,
    val trailWidth: Float = 0f,
    val trailLifetime: Float = 0.25f
)

data class FxCircleConfig(
    val sprite: FxSpriteKind = FxSpriteKind.ABYSS_CIRCLE,
    val blend: FxBlendMode = FxBlendMode.ADDITIVE,
    val radius: Float = 2.2f,
    val spinSpeedDeg: Float = 22f,
    val pulseAmp: Float = 0.05f,
    val pulseFreq: Float = 3.0f,
    val color: FxRgba = FxRgba.WHITE
)

data class FxBeamConfig(
    val endOffset: FxVec3 = FxVec3(0f, 8f, 0f),
    val width: Float = 0.35f,
    val segments: Int = 20,
    val noiseAmp: Float = 0.25f,
    val noiseFreq: Float = 2.2f,
    val noiseSpeed: Float = 10f,
    val color: FxRgba = FxRgba.CYAN,
    val taperEnd: Boolean = false
)

data class FxDomeConfig(
    val sprite: FxSpriteKind = FxSpriteKind.FORCE_HEX,
    val radius: Float = 1.4f,
    val fresnelPower: Float = 2.2f,
    val color: FxRgba = FxRgba(0.35f, 0.72f, 1.0f, 0.35f)
)

data class FxShakeConfig(
    val strength: Float = 1.2f,
    val maxDistance: Float = 36f
)

data class FxFlashConfig(
    val color: FxRgba = FxRgba(1f, 0.85f, 0.45f, 0.25f),
    val triggerTime: Float = 0f
)

data class FxNodeSpec(
    val id: String,
    val name: String,
    val kind: FxNodeKind,
    val enabled: Boolean = true,
    val position: FxVec3 = FxVec3.ZERO,
    val rotation: FxVec3 = FxVec3.ZERO,
    val scale: FxVec3 = FxVec3.ONE,
    val emitter: FxEmitterConfig? = null,
    val circle: FxCircleConfig? = null,
    val beam: FxBeamConfig? = null,
    val dome: FxDomeConfig? = null,
    val shake: FxShakeConfig? = null,
    val flash: FxFlashConfig? = null
)

data class FxEffectSpec(
    val id: String,
    val name: String,
    val description: String = "",
    val builtIn: Boolean = false,
    val boundingRadius: Float = 5.0f,
    val nodes: List<FxNodeSpec> = emptyList(),
    val timeline: FxTimeline = FxTimeline()
) {
    fun node(id: String): FxNodeSpec? = nodes.firstOrNull { it.id == id }

    fun withNode(updated: FxNodeSpec): FxEffectSpec =
        copy(nodes = nodes.map { if (it.id == updated.id) updated else it })

    fun addNode(node: FxNodeSpec): FxEffectSpec = copy(nodes = nodes + node)

    fun removeNode(id: String): FxEffectSpec =
        copy(
            nodes = nodes.filterNot { it.id == id },
            timeline = timeline.copy(tracks = timeline.tracks.filterNot { it.nodeId == id })
        )

    fun nextUniqueId(base: String): String {
        var idx = 1
        while (nodes.any { it.id == "${base}_$idx" }) idx++
        return "${base}_$idx"
    }
}