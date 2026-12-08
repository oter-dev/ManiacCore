package dev.oter.maniacaddon.fx.render

import com.mojang.blaze3d.vertex.VertexConsumer
import dev.oter.maniacaddon.fx.opt.AdaptiveFpsGovernor
import org.joml.Matrix4f
import kotlin.math.PI
import kotlin.math.min
import kotlin.math.sqrt
import kotlin.math.cos
import kotlin.math.sin

object TrailPool {
    const val MAX_TRAILS = 512
    const val MAX_POINTS = 14

    private val active = BooleanArray(MAX_TRAILS)
    private val ownerAlive = BooleanArray(MAX_TRAILS)
    private val pointCount = IntArray(MAX_TRAILS)
    private val headIdx = IntArray(MAX_TRAILS)
    private val fadeAge = FloatArray(MAX_TRAILS)
    private val lifetime = FloatArray(MAX_TRAILS)
    private val width = FloatArray(MAX_TRAILS)
    private val tr = FloatArray(MAX_TRAILS)
    private val tg = FloatArray(MAX_TRAILS)
    private val tb = FloatArray(MAX_TRAILS)
    private val ta = FloatArray(MAX_TRAILS)
    private val additive = BooleanArray(MAX_TRAILS)

    private val pts = FloatArray(MAX_TRAILS * MAX_POINTS * 3)

    var activeCount = 0
        private set

    fun clear() {
        active.fill(false)
        ownerAlive.fill(false)
        activeCount = 0
    }

    fun allocate(
        maxLife: Float,
        w: Float,
        r: Float, g: Float, b: Float, a: Float,
        isAdditive: Boolean
    ): Int {
        for (i in 0 until MAX_TRAILS) {
            if (!active[i]) {
                active[i] = true
                ownerAlive[i] = true
                pointCount[i] = 0
                headIdx[i] = 0
                fadeAge[i] = 0f
                lifetime[i] = maxLife.coerceAtLeast(0.05f)
                width[i] = w
                tr[i] = r; tg[i] = g; tb[i] = b; ta[i] = a
                additive[i] = isAdditive
                activeCount++
                return i
            }
        }
        return -1
    }

    fun pushPoint(id: Int, x: Float, y: Float, z: Float) {
        if (id < 0 || id >= MAX_TRAILS || !active[id]) return
        val cnt = pointCount[id]
        if (cnt > 0) {
            val prevSlot = (headIdx[id] - 1 + MAX_POINTS) % MAX_POINTS
            val base = (id * MAX_POINTS + prevSlot) * 3
            val dx = x - pts[base]
            val dy = y - pts[base + 1]
            val dz = z - pts[base + 2]
            if (dx * dx + dy * dy + dz * dz < 0.0025f) return
        }

        val slot = headIdx[id]
        val base = (id * MAX_POINTS + slot) * 3
        pts[base] = x
        pts[base + 1] = y
        pts[base + 2] = z

        headIdx[id] = (slot + 1) % MAX_POINTS
        if (cnt < MAX_POINTS) pointCount[id] = cnt + 1
    }

    fun release(id: Int) {
        if (id in 0 until MAX_TRAILS && active[id]) {
            ownerAlive[id] = false
        }
    }

    fun tick(dt: Float) {
        for (i in 0 until MAX_TRAILS) {
            if (!active[i]) continue
            if (!ownerAlive[i]) {
                fadeAge[i] += dt
                if (fadeAge[i] >= lifetime[i]) {
                    active[i] = false
                    activeCount--
                }
            }
        }
    }

    fun emitAll(
        vc: VertexConsumer,
        pose: Matrix4f,
        camX: Double, camY: Double, camZ: Double,
        isAdditivePass: Boolean
    ) {
        val tile = SpriteTile.BEAM_STRIP
        for (i in 0 until MAX_TRAILS) {
            if (!active[i] || additive[i] != isAdditivePass) continue
            val cnt = pointCount[i]
            if (cnt < 2) continue

            val lifeFade = if (ownerAlive[i]) 1f else (1f - fadeAge[i] / lifetime[i]).coerceIn(0f, 1f)
            if (lifeFade <= 0.01f) continue

            val baseW = width[i]
            val r = tr[i]; val g = tg[i]; val b = tb[i]; val aBase = ta[i] * lifeFade

            var prevX = 0f; var prevY = 0f; var prevZ = 0f
            var prevSx = 0f; var prevSy = 0f; var prevSz = 0f
            var prevAlpha = 0f

            for (step in 0 until cnt) {
                val ringPos = (headIdx[i] - cnt + step + MAX_POINTS * 2) % MAX_POINTS
                val idx = (i * MAX_POINTS + ringPos) * 3
                val wx = (pts[idx] - camX).toFloat()
                val wy = (pts[idx + 1] - camY).toFloat()
                val wz = (pts[idx + 2] - camZ).toFloat()

                val frac = step.toFloat() / (cnt - 1).toFloat()
                val halfW = baseW * frac * 0.5f
                val alpha = aBase * frac

                val nextStep = min(step + 1, cnt - 1)
                val nextRing = (headIdx[i] - cnt + nextStep + MAX_POINTS * 2) % MAX_POINTS
                val nIdx = (i * MAX_POINTS + nextRing) * 3
                val tx = if (step < cnt - 1) (pts[nIdx] - camX).toFloat() - wx else wx - prevX
                val ty = if (step < cnt - 1) (pts[nIdx + 1] - camY).toFloat() - wy else wy - prevY
                val tz = if (step < cnt - 1) (pts[nIdx + 2] - camZ).toFloat() - wz else wz - prevZ

                var sx = ty * (-wz) - tz * (-wy)
                var sy = tz * (-wx) - tx * (-wz)
                var sz = tx * (-wy) - ty * (-wx)
                val len = sqrt(sx * sx + sy * sy + sz * sz)
                if (len > 1e-5f) {
                    val inv = halfW / len
                    sx *= inv; sy *= inv; sz *= inv
                } else {
                    sx = halfW; sy = 0f; sz = 0f
                }

                if (step > 0) {
                    vc.fxVertex(pose, prevX - prevSx, prevY - prevSy, prevZ - prevSz, tile.u0, tile.v0, r, g, b, prevAlpha, isAdditivePass)
                    vc.fxVertex(pose, prevX + prevSx, prevY + prevSy, prevZ + prevSz, tile.u1, tile.v0, r, g, b, prevAlpha, isAdditivePass)
                    vc.fxVertex(pose, wx + sx, wy + sy, wz + sz, tile.u1, tile.v1, r, g, b, alpha, isAdditivePass)
                    vc.fxVertex(pose, wx - sx, wy - sy, wz - sz, tile.u0, tile.v1, r, g, b, alpha, isAdditivePass)
                }

                prevX = wx; prevY = wy; prevZ = wz
                prevSx = sx; prevSy = sy; prevSz = sz
                prevAlpha = alpha
            }
        }
    }
}

object BeamRenderer {
    fun emitBeam(
        vc: VertexConsumer,
        pose: Matrix4f,
        camX: Double, camY: Double, camZ: Double,
        sxWorld: Double, syWorld: Double, szWorld: Double,
        exWorld: Double, eyWorld: Double, ezWorld: Double,
        baseWidth: Float,
        segments: Int,
        noiseAmp: Float,
        noiseFreq: Float,
        noiseSpeed: Float,
        time: Float,
        r: Float, g: Float, b: Float, a: Float,
        taperEnd: Boolean = false
    ) {
        val segs = (segments * AdaptiveFpsGovernor.activeTier.beamSegmentsScale).toInt().coerceIn(2, 48)
        val tile = SpriteTile.BEAM_STRIP

        val x0 = (sxWorld - camX).toFloat()
        val y0 = (syWorld - camY).toFloat()
        val z0 = (szWorld - camZ).toFloat()
        val x1 = (exWorld - camX).toFloat()
        val y1 = (eyWorld - camY).toFloat()
        val z1 = (ezWorld - camZ).toFloat()

        var px = x0; var py = y0; var pz = z0
        var psx = 0f; var psy = 0f; var psz = 0f

        for (i in 0..segs) {
            val t = i.toFloat() / segs
            var wx = x0 + (x1 - x0) * t
            var wy = y0 + (y1 - y0) * t
            var wz = z0 + (z1 - z0) * t

            if (noiseAmp > 0f && i in 1 until segs) {
                val env = sin(t * PI.toFloat())
                val phase = t * noiseFreq * 8f + time * noiseSpeed
                wx += (sin(phase) * 0.65f + cos(phase * 1.9f) * 0.35f) * noiseAmp * env
                wy += (cos(phase * 1.3f) * 0.5f) * noiseAmp * env
                wz += (cos(phase * 0.9f) * 0.65f + sin(phase * 2.1f) * 0.35f) * noiseAmp * env
            }

            val halfW = baseWidth * 0.5f * if (taperEnd) (1f - t * 0.85f) else 1f
            val tx = (x1 - x0); val ty = (y1 - y0); val tz = (z1 - z0)
            var sx = ty * (-wz) - tz * (-wy)
            var sy = tz * (-wx) - tx * (-wz)
            var sz = tx * (-wy) - ty * (-wx)
            val len = sqrt(sx * sx + sy * sy + sz * sz)
            if (len > 1e-5f) {
                val inv = halfW / len
                sx *= inv; sy *= inv; sz *= inv
            } else {
                sx = halfW; sy = 0f; sz = 0f
            }

            if (i > 0) {
                vc.fxVertex(pose, px - psx, py - psy, pz - psz, tile.u0, tile.v0, r, g, b, a, true)
                vc.fxVertex(pose, px + psx, py + psy, pz + psz, tile.u1, tile.v0, r, g, b, a, true)
                vc.fxVertex(pose, wx + sx, wy + sy, wz + sz, tile.u1, tile.v1, r, g, b, a, true)
                vc.fxVertex(pose, wx - sx, wy - sy, wz - sz, tile.u0, tile.v1, r, g, b, a, true)
            }

            px = wx; py = wy; pz = wz
            psx = sx; psy = sy; psz = sz
        }
    }
}