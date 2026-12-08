package dev.oter.maniacaddon.fx.vfx

import com.mojang.blaze3d.vertex.VertexConsumer
import dev.oter.maniacaddon.fx.common.*
import dev.oter.maniacaddon.fx.opt.AdaptiveFpsGovernor
import dev.oter.maniacaddon.fx.opt.ShaderCompat
import dev.oter.maniacaddon.fx.render.*
import org.joml.Matrix4f
import kotlin.math.*
import kotlin.random.Random

/**
 * Универсальный проигрыватель любого FxEffectSpec (созданного в редакторе, сохранённого в JSON
 * или вызванного другим аддоном через ManiacFxApi). Работает как в мире, так и в превью редактора.
 */
class CustomFxInstance(
    val handleId: Int,
    var spec: FxEffectSpec,
    var x: Double,
    var y: Double,
    var z: Double,
    val scale: Float = 1f,
    durationOverride: Float = -1f,
    val followEntityId: Int = -1
) {
    var age: Float = 0f
    private val totalDuration: Float = if (durationOverride > 0f) durationOverride else spec.timeline.duration.coerceAtLeast(0.1f)
    private val emitAccum = HashMap<String, Float>()
    private val burstDone = HashSet<String>()

    val isFinished: Boolean
        get() = !spec.timeline.loop && age >= totalDuration

    val timelineTime: Float
        get() = if (spec.timeline.loop && totalDuration > 0.05f) (age % totalDuration) else age.coerceAtMost(totalDuration)

    fun reset() {
        age = 0f
        emitAccum.clear()
        burstDone.clear()
    }

    fun tick(dt: Float, cameraDistanceSq: Float, allowParticles: Boolean = true): ScreenImpulse? {
        age += dt
        val t = timelineTime
        val rateScale = AdaptiveFpsGovernor.activeTier.particleRateScale
        var impulse: ScreenImpulse? = null

        for (node in spec.nodes) {
            if (!node.enabled) continue

            val px = x + spec.timeline.sample(node.id, FxAnimProperty.POS_X, t, node.position.x) * scale
            val py = y + spec.timeline.sample(node.id, FxAnimProperty.POS_Y, t, node.position.y) * scale
            val pz = z + spec.timeline.sample(node.id, FxAnimProperty.POS_Z, t, node.position.z) * scale
            val nodeScale = scale * spec.timeline.sample(node.id, FxAnimProperty.SCALE, t, node.scale.x).coerceAtLeast(0f)

            when (node.kind) {
                FxNodeKind.EMITTER -> if (allowParticles) {
                    val em = node.emitter ?: continue
                    val rateMult = spec.timeline.sample(node.id, FxAnimProperty.RATE, t, 1f).coerceAtLeast(0f)

                    if (em.burst > 0 && node.id !in burstDone) {
                        burstDone += node.id
                        val count = (em.burst * rateScale * rateMult).toInt().coerceAtLeast(if (em.burst > 0) 1 else 0)
                        repeat(count) { spawnFromEmitter(em, px, py, pz, nodeScale) }
                    }
                    if (em.rate > 0f && rateMult > 0.01f) {
                        val acc = (emitAccum[node.id] ?: 0f) + em.rate * rateScale * rateMult * dt
                        val toSpawn = acc.toInt()
                        emitAccum[node.id] = acc - toSpawn
                        repeat(toSpawn) { spawnFromEmitter(em, px, py, pz, nodeScale) }
                    }
                }

                FxNodeKind.CAMERA_SHAKE -> {
                    val sh = node.shake ?: continue
                    if (node.id !in burstDone) {
                        burstDone += node.id
                        val d = sqrt(cameraDistanceSq)
                        val atten = (1f - d / sh.maxDistance.coerceAtLeast(1f)).coerceIn(0f, 1f)
                        if (atten > 0f) {
                            impulse = ScreenImpulse(shake = sh.strength * atten)
                        }
                    }
                }

                FxNodeKind.SCREEN_FLASH -> {
                    val fl = node.flash ?: continue
                    if (node.id !in burstDone && t >= fl.triggerTime) {
                        burstDone += node.id
                        impulse = ScreenImpulse(
                            flashR = fl.color.r,
                            flashG = fl.color.g,
                            flashB = fl.color.b,
                            flashAlpha = fl.color.a
                        )
                    }
                }

                else -> Unit
            }
        }
        return impulse
    }

    private fun spawnFromEmitter(em: FxEmitterConfig, ox: Double, oy: Double, oz: Double, nodeScale: Float) {
        var sx = ox
        var sy = oy
        var sz = oz
        var dx = 0f
        var dy = 1f
        var dz = 0f

        when (em.shape) {
            FxSpawnShape.POINT -> {
                val th = Random.nextFloat() * 2f * PI.toFloat()
                val cz = Random.nextFloat() * 2f - 1f
                val sr = sqrt((1f - cz * cz).coerceAtLeast(0f))
                dx = sr * cos(th); dy = cz; dz = sr * sin(th)
            }
            FxSpawnShape.SPHERE -> {
                val th = Random.nextFloat() * 2f * PI.toFloat()
                val cz = Random.nextFloat() * 2f - 1f
                val sr = sqrt((1f - cz * cz).coerceAtLeast(0f))
                dx = sr * cos(th); dy = cz; dz = sr * sin(th)
                val r = Random.nextFloat() * em.radius * nodeScale
                sx += dx * r; sy += dy * r; sz += dz * r
            }
            FxSpawnShape.DISC -> {
                val th = Random.nextFloat() * 2f * PI.toFloat()
                val r = sqrt(Random.nextFloat()) * em.radius * nodeScale
                sx += cos(th) * r; sz += sin(th) * r
                dx = 0f; dy = 1f; dz = 0f
            }
            FxSpawnShape.RING -> {
                val th = Random.nextFloat() * 2f * PI.toFloat()
                val r = em.radius * nodeScale
                sx += cos(th) * r; sz += sin(th) * r
                dx = cos(th) * 0.4f; dy = 0.9f; dz = sin(th) * 0.4f
            }
            FxSpawnShape.CONE -> {
                val th = Random.nextFloat() * 2f * PI.toFloat()
                val r = Random.nextFloat() * em.radius * nodeScale
                sx += cos(th) * r; sz += sin(th) * r
                val spread = tan(Math.toRadians(em.coneAngle.toDouble())).toFloat() * Random.nextFloat()
                dx = cos(th) * spread; dy = 1f; dz = sin(th) * spread
                val len = sqrt(dx * dx + dy * dy + dz * dz).coerceAtLeast(1e-4f)
                dx /= len; dy /= len; dz /= len
            }
            FxSpawnShape.BOX -> {
                val h = em.radius * nodeScale
                sx += (Random.nextFloat() * 2f - 1f) * h
                sy += (Random.nextFloat() * 2f - 1f) * h
                sz += (Random.nextFloat() * 2f - 1f) * h
            }
        }

        val speed = lerp(em.speedMin, em.speedMax, Random.nextFloat()) * nodeScale
        val life = lerp(em.lifetimeMin, em.lifetimeMax, Random.nextFloat()).coerceAtLeast(0.05f)
        val tile = SpriteTile.entries[em.sprite.ordinal.coerceIn(0, SpriteTile.entries.lastIndex)]

        var flags = 0
        if (em.blend == FxBlendMode.ADDITIVE) flags = flags or ParticlePool.FLAG_ADDITIVE
        if (em.velocityAligned) flags = flags or ParticlePool.FLAG_VELOCITY_ALIGNED
        if (em.collideWithWorld) flags = flags or ParticlePool.FLAG_COLLIDE
        if (em.noiseStrength > 0.01f) flags = flags or ParticlePool.FLAG_CURL_NOISE

        ParticlePool.spawn(
            x = sx.toFloat(), y = sy.toFloat(), z = sz.toFloat(),
            velX = dx * speed, velY = dy * speed, velZ = dz * speed,
            lifetime = life,
            grav = em.gravity,
            dragVal = em.drag,
            noiseVal = em.noiseStrength,
            s0 = em.sizeStart * nodeScale,
            s1 = em.sizeEnd * nodeScale,
            rotation = Random.nextFloat() * 360f,
            rotationSpeed = em.spinSpeed,
            r = em.colorStart.r, g = em.colorStart.g, b = em.colorStart.b, a = em.colorStart.a,
            tile = tile,
            lut = -1,
            particleFlags = flags,
            withTrailWidth = em.trailWidth * nodeScale,
            trailLifetime = em.trailLifetime
        )
    }

    fun emitGeometry(
        vc: VertexConsumer,
        pose: Matrix4f,
        camX: Double, camY: Double, camZ: Double,
        additivePass: Boolean
    ) {
        val t = timelineTime
        val boost = if (ShaderCompat.isShaderPackActive()) 1.2f else 1.0f

        for (node in spec.nodes) {
            if (!node.enabled) continue
            val px = x + spec.timeline.sample(node.id, FxAnimProperty.POS_X, t, node.position.x) * scale
            val py = y + spec.timeline.sample(node.id, FxAnimProperty.POS_Y, t, node.position.y) * scale
            val pz = z + spec.timeline.sample(node.id, FxAnimProperty.POS_Z, t, node.position.z) * scale
            val nodeScale = scale * spec.timeline.sample(node.id, FxAnimProperty.SCALE, t, node.scale.x).coerceAtLeast(0f)
            val rotOffset = spec.timeline.sample(node.id, FxAnimProperty.ROT_Y, t, node.rotation.y)
            val alphaMult = spec.timeline.sample(node.id, FxAnimProperty.ALPHA, t, 1f).coerceIn(0f, 1f)
            if (nodeScale <= 0.001f || alphaMult <= 0.01f) continue

            val rx = (px - camX).toFloat()
            val ry = (py - camY).toFloat()
            val rz = (pz - camZ).toFloat()

            when (node.kind) {
                FxNodeKind.GROUND_CIRCLE -> {
                    val c = node.circle ?: continue
                    val isAdd = c.blend == FxBlendMode.ADDITIVE
                    if (isAdd != additivePass) continue
                    val tile = SpriteTile.entries[c.sprite.ordinal]
                    val pulse = 1f + c.pulseAmp * sin(age * c.pulseFreq)
                    val half = c.radius * nodeScale * pulse
                    val ang = Math.toRadians((rotOffset + age * c.spinSpeedDeg).toDouble()).toFloat()
                    val cr = (c.color.r * if (isAdd) boost else 1f).coerceAtMost(1f)
                    val cg = (c.color.g * if (isAdd) boost else 1f).coerceAtMost(1f)
                    val cb = (c.color.b * if (isAdd) boost else 1f).coerceAtMost(1f)
                    val ca = (c.color.a * alphaMult).coerceIn(0f, 1f)

                    val cs = cos(ang) * half
                    val sn = sin(ang) * half
                    vc.fxVertex(pose, rx - cs - sn, ry, rz + sn - cs, tile.u0, tile.v0, cr, cg, cb, ca, isAdd)
                    vc.fxVertex(pose, rx - cs + sn, ry, rz + sn + cs, tile.u0, tile.v1, cr, cg, cb, ca, isAdd)
                    vc.fxVertex(pose, rx + cs + sn, ry, rz - sn + cs, tile.u1, tile.v1, cr, cg, cb, ca, isAdd)
                    vc.fxVertex(pose, rx + cs - sn, ry, rz - sn - cs, tile.u1, tile.v0, cr, cg, cb, ca, isAdd)
                }

                FxNodeKind.BEAM -> if (additivePass) {
                    val b = node.beam ?: continue
                    BeamRenderer.emitBeam(
                        vc, pose, camX, camY, camZ,
                        px, py, pz,
                        px + b.endOffset.x * nodeScale,
                        py + b.endOffset.y * nodeScale,
                        pz + b.endOffset.z * nodeScale,
                        baseWidth = b.width * nodeScale,
                        segments = b.segments,
                        noiseAmp = b.noiseAmp * nodeScale,
                        noiseFreq = b.noiseFreq,
                        noiseSpeed = b.noiseSpeed,
                        time = age,
                        r = b.color.r, g = b.color.g, b = b.color.b, a = b.color.a * alphaMult,
                        taperEnd = b.taperEnd
                    )
                }

                FxNodeKind.SPHERE_DOME -> if (additivePass) {
                    val d = node.dome ?: continue
                    emitDome(vc, pose, rx, ry, rz, d.radius * nodeScale, d, alphaMult)
                }

                else -> Unit
            }
        }
    }

    private fun emitDome(
        vc: VertexConsumer, pose: Matrix4f,
        cx: Float, cy: Float, cz: Float,
        radius: Float, d: FxDomeConfig, alphaMult: Float
    ) {
        val stacks = 8
        val slices = 14
        val tile = SpriteTile.entries[d.sprite.ordinal]
        val dLen = sqrt(cx * cx + cy * cy + cz * cz).coerceAtLeast(0.001f)
        val vx = -cx / dLen; val vy = -cy / dLen; val vz = -cz / dLen
        val baseA = d.color.a * alphaMult

        for (st in 0 until stacks) {
            val phi0 = PI.toFloat() * st / stacks - PI.toFloat() / 2f
            val phi1 = PI.toFloat() * (st + 1) / stacks - PI.toFloat() / 2f
            val y0 = sin(phi0); val r0 = cos(phi0)
            val y1 = sin(phi1); val r1 = cos(phi1)

            for (sl in 0 until slices) {
                val th0 = 2f * PI.toFloat() * sl / slices
                val th1 = 2f * PI.toFloat() * (sl + 1) / slices
                val x00 = r0 * cos(th0); val z00 = r0 * sin(th0)
                val x10 = r0 * cos(th1); val z10 = r0 * sin(th1)
                val x11 = r1 * cos(th1); val z11 = r1 * sin(th1)
                val x01 = r1 * cos(th0); val z01 = r1 * sin(th0)

                val f00 = (1f - abs(x00 * vx + y0 * vy + z00 * vz).coerceIn(0f, 1f)).pow(d.fresnelPower) * baseA
                val f10 = (1f - abs(x10 * vx + y0 * vy + z10 * vz).coerceIn(0f, 1f)).pow(d.fresnelPower) * baseA
                val f11 = (1f - abs(x11 * vx + y1 * vy + z11 * vz).coerceIn(0f, 1f)).pow(d.fresnelPower) * baseA
                val f01 = (1f - abs(x01 * vx + y1 * vy + z01 * vz).coerceIn(0f, 1f)).pow(d.fresnelPower) * baseA

                vc.fxVertex(pose, cx + x00 * radius, cy + y0 * radius, cz + z00 * radius, tile.u0, tile.v0, d.color.r, d.color.g, d.color.b, f00, true)
                vc.fxVertex(pose, cx + x01 * radius, cy + y1 * radius, cz + z01 * radius, tile.u0, tile.v1, d.color.r, d.color.g, d.color.b, f01, true)
                vc.fxVertex(pose, cx + x11 * radius, cy + y1 * radius, cz + z11 * radius, tile.u1, tile.v1, d.color.r, d.color.g, d.color.b, f11, true)
                vc.fxVertex(pose, cx + x10 * radius, cy + y0 * radius, cz + z10 * radius, tile.u1, tile.v0, d.color.r, d.color.g, d.color.b, f10, true)
            }
        }
    }

    private fun lerp(a: Float, b: Float, t: Float) = a + (b - a) * t
}