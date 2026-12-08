package dev.oter.maniacaddon.fx.vfx

import com.mojang.blaze3d.vertex.VertexConsumer
import dev.oter.maniacaddon.fx.opt.AdaptiveFpsGovernor
import dev.oter.maniacaddon.fx.opt.ShaderCompat
import dev.oter.maniacaddon.fx.render.*
import org.joml.Matrix4f
import kotlin.math.*
import kotlin.random.Random

class ActiveEffect(
    val preset: FxPreset,
    var x: Double,
    var y: Double,
    var z: Double,
    val scale: Float,
    val duration: Float,
    val followEntityId: Int = -1
) {
    var age: Float = 0f
    private var emitAccum: Float = 0f
    private var burstDone: Boolean = false
    private var secondBoltDone: Boolean = false

    // Для орбитальных рун (ARCANE_WARD) без лишних объектов
    private val runeTrails = IntArray(6) { -1 }

    init {
        if (preset == FxPreset.ARCANE_WARD && AdaptiveFpsGovernor.activeTier.trailEnabled) {
            for (k in 0 until 6) {
                runeTrails[k] = TrailPool.allocate(0.55f, 0.11f * scale, 0.4f, 0.78f, 1.0f, 0.78f, true)
            }
        }
    }

    val isFinished: Boolean get() = age >= duration

    fun cleanup() {
        for (k in runeTrails.indices) {
            if (runeTrails[k] >= 0) {
                TrailPool.release(runeTrails[k])
                runeTrails[k] = -1
            }
        }
    }

    fun tick(dt: Float, cameraDistanceSq: Float): ScreenImpulse? {
        age += dt
        val rateScale = AdaptiveFpsGovernor.activeTier.particleRateScale
        var impulse: ScreenImpulse? = null

        when (preset) {
            FxPreset.ABYSS_PORTAL -> {
                val fade = fadeEnvelope(0.35f, 0.7f)
                emitAccum += 26f * rateScale * fade * dt
                while (emitAccum >= 1f) {
                    emitAccum -= 1f
                    val ang = Random.nextFloat() * 2f * PI.toFloat()
                    val rad = (1.05f + Random.nextFloat() * 0.95f) * scale
                    ParticlePool.spawn(
                        x = (x + cos(ang) * rad).toFloat(),
                        y = (y + 0.08f).toFloat(),
                        z = (z + sin(ang) * rad).toFloat(),
                        velX = -sin(ang) * 0.35f,
                        velY = 0.55f + Random.nextFloat() * 0.65f,
                        velZ = cos(ang) * 0.35f,
                        lifetime = 1.1f + Random.nextFloat() * 0.9f,
                        grav = -0.15f,
                        dragVal = 0.45f,
                        noiseVal = 0.45f,
                        s0 = 0.12f * scale,
                        s1 = 0.04f * scale,
                        tile = SpriteTile.SOFT_GLOW,
                        lut = LutRegistry.LUT_ABYSS_WISP,
                        particleFlags = ParticlePool.FLAG_ADDITIVE or ParticlePool.FLAG_CURL_NOISE,
                        withTrailWidth = if (Random.nextFloat() < 0.25f) 0.03f * scale else 0f,
                        trailLifetime = 0.25f
                    )
                }
            }

            FxPreset.ARCANE_WARD -> {
                val rotBase = age * 1.57f
                for (k in 0 until 6) {
                    val tid = runeTrails[k]
                    if (tid >= 0) {
                        val a = rotBase + k * (PI.toFloat() / 3f)
                        val rx = (x + cos(a) * 1.35f * scale).toFloat()
                        val ry = (y + 0.15f * scale).toFloat()
                        val rz = (z + sin(a) * 1.35f * scale).toFloat()
                        TrailPool.pushPoint(tid, rx, ry, rz)
                    }
                }
                emitAccum += 24f * rateScale * dt
                while (emitAccum >= 1f) {
                    emitAccum -= 1f
                    val ang = Random.nextFloat() * 2f * PI.toFloat()
                    val rad = sqrt(Random.nextFloat()) * 1.35f * scale
                    ParticlePool.spawn(
                        x = (x + cos(ang) * rad).toFloat(),
                        y = (y + 0.06f).toFloat(),
                        z = (z + sin(ang) * rad).toFloat(),
                        velX = 0f, velY = 0.45f + Random.nextFloat() * 0.4f, velZ = 0f,
                        lifetime = 1.4f + Random.nextFloat() * 0.9f,
                        grav = -0.2f, dragVal = 0.2f, noiseVal = 0.35f,
                        s0 = 0.09f * scale, s1 = 0.03f * scale,
                        tile = SpriteTile.SOFT_GLOW,
                        lut = LutRegistry.LUT_ARCANE_MOTE,
                        particleFlags = ParticlePool.FLAG_ADDITIVE or ParticlePool.FLAG_CURL_NOISE
                    )
                }
            }

            FxPreset.SKY_JUDGMENT -> {
                if (!burstDone) {
                    burstDone = true
                    val shake = distAtten(cameraDistanceSq, 64f) * 1.6f
                    impulse = ScreenImpulse(shake = shake, flashR = 1f, flashG = 0.85f, flashB = 0.4f, flashAlpha = 0.22f)
                    val sparkCount = (44 * rateScale).toInt().coerceAtLeast(10)
                    for (k in 0 until sparkCount) {
                        val ang = Random.nextFloat() * 2f * PI.toFloat()
                        val spd = 3f + Random.nextFloat() * 7f
                        ParticlePool.spawn(
                            x = x.toFloat(), y = (y + 0.2).toFloat(), z = z.toFloat(),
                            velX = cos(ang) * spd, velY = 1.5f + Random.nextFloat() * 5f, velZ = sin(ang) * spd,
                            lifetime = 0.6f + Random.nextFloat() * 0.6f,
                            grav = 8.5f, dragVal = 0.6f,
                            s0 = 0.08f * scale, s1 = 0.02f * scale,
                            tile = SpriteTile.SPARK_STREAK,
                            lut = LutRegistry.LUT_SPARK_GOLD,
                            particleFlags = ParticlePool.FLAG_ADDITIVE or ParticlePool.FLAG_VELOCITY_ALIGNED or ParticlePool.FLAG_COLLIDE
                        )
                    }
                }
            }

            FxPreset.STORM_SMITE -> {
                if (!burstDone) {
                    burstDone = true
                    val shake = distAtten(cameraDistanceSq, 28f) * 1.4f
                    impulse = ScreenImpulse(shake = shake, flashR = 0.75f, flashG = 0.9f, flashB = 1f, flashAlpha = 0.25f)

                    val cloudCount = (10 * rateScale).toInt().coerceAtLeast(4)
                    for (k in 0 until cloudCount) {
                        ParticlePool.spawn(
                            x = (x + (Random.nextFloat() - 0.5f) * 1.6f * scale).toFloat(),
                            y = (y + 3.8f * scale + Random.nextFloat() * 0.5f).toFloat(),
                            z = (z + (Random.nextFloat() - 0.5f) * 1.6f * scale).toFloat(),
                            velX = (Random.nextFloat() - 0.5f) * 0.2f,
                            velY = 0.05f,
                            velZ = (Random.nextFloat() - 0.5f) * 0.2f,
                            lifetime = 1.4f + Random.nextFloat() * 0.6f,
                            dragVal = 0.5f,
                            s0 = 1.2f * scale, s1 = 1.7f * scale,
                            rotation = Random.nextFloat() * 360f,
                            r = 0.16f, g = 0.17f, b = 0.22f, a = 0.65f,
                            tile = SpriteTile.SMOKE_PUFF,
                            particleFlags = 0
                        )
                    }
                    spawnLightningSparks(rateScale)
                }
                if (!secondBoltDone && age >= 0.2f) {
                    secondBoltDone = true
                    spawnLightningSparks(rateScale * 0.6f)
                }
            }

            FxPreset.THERMAL_BLAST -> {
                if (!burstDone) {
                    burstDone = true
                    val shake = distAtten(cameraDistanceSq, 36f) * 1.5f
                    impulse = ScreenImpulse(shake = shake, flashR = 1f, flashG = 0.78f, flashB = 0.4f, flashAlpha = 0.30f)

                    val fireCount = (48 * rateScale).toInt().coerceAtLeast(12)
                    for (k in 0 until fireCount) {
                        val theta = Random.nextFloat() * 2f * PI.toFloat()
                        val phi = Random.nextFloat() * PI.toFloat()
                        val spd = (1.8f + Random.nextFloat() * 3.0f) * scale
                        ParticlePool.spawn(
                            x = x.toFloat(), y = (y + 0.4f * scale).toFloat(), z = z.toFloat(),
                            velX = sin(phi) * cos(theta) * spd,
                            velY = abs(cos(phi)) * spd * 0.8f + 0.8f,
                            velZ = sin(phi) * sin(theta) * spd,
                            lifetime = 0.45f + Random.nextFloat() * 0.4f,
                            grav = -0.8f, dragVal = 2.4f,
                            s0 = 0.45f * scale, s1 = 1.25f * scale,
                            rotation = Random.nextFloat() * 360f, rotationSpeed = (Random.nextFloat() - 0.5f) * 120f,
                            tile = SpriteTile.SMOKE_PUFF,
                            lut = LutRegistry.LUT_FIRE,
                            particleFlags = ParticlePool.FLAG_ADDITIVE
                        )
                    }

                    val sparkCount = (64 * rateScale).toInt().coerceAtLeast(16)
                    for (k in 0 until sparkCount) {
                        val theta = Random.nextFloat() * 2f * PI.toFloat()
                        val spd = (5.0f + Random.nextFloat() * 6.0f) * scale
                        ParticlePool.spawn(
                            x = x.toFloat(), y = (y + 0.3f * scale).toFloat(), z = z.toFloat(),
                            velX = cos(theta) * spd,
                            velY = (2.0f + Random.nextFloat() * 6.5f) * scale,
                            velZ = sin(theta) * spd,
                            lifetime = 0.65f + Random.nextFloat() * 0.75f,
                            grav = 9.0f, dragVal = 0.6f, bounceVal = 0.35f,
                            s0 = 0.08f * scale, s1 = 0.03f * scale,
                            tile = SpriteTile.SPARK_STREAK,
                            lut = LutRegistry.LUT_SPARK_GOLD,
                            particleFlags = ParticlePool.FLAG_ADDITIVE or ParticlePool.FLAG_VELOCITY_ALIGNED or ParticlePool.FLAG_COLLIDE,
                            withTrailWidth = 0.04f * scale,
                            trailLifetime = 0.22f
                        )
                    }

                    val smokeCount = (20 * rateScale).toInt().coerceAtLeast(6)
                    for (k in 0 until smokeCount) {
                        val theta = Random.nextFloat() * 2f * PI.toFloat()
                        val rad = Random.nextFloat() * 0.6f * scale
                        ParticlePool.spawn(
                            x = (x + cos(theta) * rad).toFloat(),
                            y = (y + 0.5f * scale).toFloat(),
                            z = (z + sin(theta) * rad).toFloat(),
                            velX = cos(theta) * 0.5f, velY = 0.6f + Random.nextFloat() * 0.7f, velZ = sin(theta) * 0.5f,
                            lifetime = 1.5f + Random.nextFloat() * 1.1f,
                            grav = -0.3f, dragVal = 1.0f, noiseVal = 0.6f,
                            s0 = 0.7f * scale, s1 = 2.0f * scale,
                            rotation = Random.nextFloat() * 360f,
                            tile = SpriteTile.SMOKE_PUFF,
                            lut = LutRegistry.LUT_SMOKE,
                            particleFlags = ParticlePool.FLAG_CURL_NOISE
                        )
                    }
                }
            }

            FxPreset.CELEBRATION_SALVO -> {
                if (age < duration - 1.6f) {
                    emitAccum += 1.4f * rateScale.coerceAtLeast(0.4f) * dt
                    while (emitAccum >= 1f) {
                        emitAccum -= 1f
                        val h = Random.nextFloat() * 360f
                        val r = 0.5f + 0.5f * cos(Math.toRadians(h.toDouble())).toFloat()
                        val g = 0.5f + 0.5f * cos(Math.toRadians(h - 120.0)).toFloat()
                        val b = 0.5f + 0.5f * cos(Math.toRadians(h - 240.0)).toFloat()

                        val angle = Random.nextFloat() * 2f * PI.toFloat()
                        val spread = Random.nextFloat() * 1.6f
                        ParticlePool.spawn(
                            x = (x + (Random.nextFloat() - 0.5f) * 0.4f).toFloat(),
                            y = (y + 0.2f).toFloat(),
                            z = (z + (Random.nextFloat() - 0.5f) * 0.4f).toFloat(),
                            velX = cos(angle) * spread,
                            velY = (14.5f + Random.nextFloat() * 4.0f) * scale.coerceAtLeast(0.7f),
                            velZ = sin(angle) * spread,
                            lifetime = 1.0f + Random.nextFloat() * 0.4f,
                            grav = 6.0f, dragVal = 0.15f,
                            s0 = 0.22f, s1 = 0.22f,
                            r = r, g = g, b = b, a = 1f,
                            tile = SpriteTile.SOFT_GLOW,
                            particleFlags = ParticlePool.FLAG_ADDITIVE or ParticlePool.FLAG_SUBEMIT_FIREWORK,
                            withTrailWidth = 0.08f,
                            trailLifetime = 0.32f
                        )
                        for (s in 0 until 4) {
                            ParticlePool.spawn(
                                x = x.toFloat(), y = (y + 0.1f).toFloat(), z = z.toFloat(),
                                velX = (Random.nextFloat() - 0.5f) * 1.2f,
                                velY = 0.3f + Random.nextFloat() * 0.6f,
                                velZ = (Random.nextFloat() - 0.5f) * 1.2f,
                                lifetime = 1.2f + Random.nextFloat() * 0.8f,
                                dragVal = 0.8f,
                                s0 = 0.5f, s1 = 1.4f,
                                r = 0.55f, g = 0.55f, b = 0.6f, a = 0.35f,
                                tile = SpriteTile.SMOKE_PUFF,
                                particleFlags = 0
                            )
                        }
                    }
                }
            }

            FxPreset.SOUL_HARVEST -> {
                emitAccum += 36f * rateScale * dt
                while (emitAccum >= 1f) {
                    emitAccum -= 1f
                    val ang = age * 2.2f + Random.nextFloat() * 2f * PI.toFloat()
                    val rad = (0.45f + Random.nextFloat() * 0.35f) * scale
                    ParticlePool.spawn(
                        x = (x + cos(ang) * rad).toFloat(),
                        y = (y + Random.nextFloat() * 1.6f * scale).toFloat(),
                        z = (z + sin(ang) * rad).toFloat(),
                        velX = -sin(ang) * 0.5f, velY = 0.45f + Random.nextFloat() * 0.4f, velZ = cos(ang) * 0.5f,
                        lifetime = 1.1f + Random.nextFloat() * 0.7f,
                        grav = -0.35f, dragVal = 0.4f, noiseVal = 0.3f,
                        s0 = 0.09f * scale, s1 = 0.04f * scale,
                        tile = SpriteTile.SOFT_GLOW,
                        lut = LutRegistry.LUT_SOUL_WISP,
                        particleFlags = ParticlePool.FLAG_ADDITIVE or ParticlePool.FLAG_CURL_NOISE,
                        withTrailWidth = 0.035f * scale,
                        trailLifetime = 0.35f
                    )
                }
            }

            FxPreset.MANIAC_BLOODLUST -> {
                emitAccum += 28f * rateScale * dt
                while (emitAccum >= 1f) {
                    emitAccum -= 1f
                    val ang = Random.nextFloat() * 2f * PI.toFloat()
                    val rad = (0.3f + Random.nextFloat() * 0.85f) * scale
                    ParticlePool.spawn(
                        x = (x + cos(ang) * rad).toFloat(),
                        y = (y + 0.15f).toFloat(),
                        z = (z + sin(ang) * rad).toFloat(),
                        velX = (Random.nextFloat() - 0.5f) * 0.4f,
                        velY = 0.8f + Random.nextFloat() * 0.9f,
                        velZ = (Random.nextFloat() - 0.5f) * 0.4f,
                        lifetime = 0.9f + Random.nextFloat() * 0.6f,
                        grav = -0.25f, dragVal = 0.6f, noiseVal = 0.5f,
                        s0 = 0.11f * scale, s1 = 0.03f * scale,
                        tile = SpriteTile.SOFT_GLOW,
                        lut = LutRegistry.LUT_BLOOD_MOTE,
                        particleFlags = ParticlePool.FLAG_ADDITIVE or ParticlePool.FLAG_CURL_NOISE
                    )
                }
            }

            FxPreset.GENERATOR_SURGE -> {
                if (!burstDone) {
                    burstDone = true
                    val cnt = (32 * rateScale).toInt().coerceAtLeast(8)
                    for (k in 0 until cnt) {
                        val theta = Random.nextFloat() * 2f * PI.toFloat()
                        val spd = (2.5f + Random.nextFloat() * 4.5f) * scale
                        ParticlePool.spawn(
                            x = x.toFloat(), y = (y + 0.7f * scale).toFloat(), z = z.toFloat(),
                            velX = cos(theta) * spd, velY = 1.5f + Random.nextFloat() * 4f, velZ = sin(theta) * spd,
                            lifetime = 0.45f + Random.nextFloat() * 0.4f,
                            grav = 8.5f, dragVal = 0.7f,
                            s0 = 0.07f * scale, s1 = 0.02f * scale,
                            tile = SpriteTile.SPARK_STREAK,
                            lut = LutRegistry.LUT_SPARK_CYAN,
                            particleFlags = ParticlePool.FLAG_ADDITIVE or ParticlePool.FLAG_VELOCITY_ALIGNED or ParticlePool.FLAG_COLLIDE,
                            withTrailWidth = 0.025f * scale,
                            trailLifetime = 0.16f
                        )
                    }
                }
            }
        }
        return impulse
    }

    private fun spawnLightningSparks(rateScale: Float) {
        val sparkCount = (36 * rateScale).toInt().coerceAtLeast(8)
        for (k in 0 until sparkCount) {
            val theta = Random.nextFloat() * 2f * PI.toFloat()
            val spd = (2.2f + Random.nextFloat() * 4.5f) * scale
            ParticlePool.spawn(
                x = x.toFloat(), y = (y + 0.1f).toFloat(), z = z.toFloat(),
                velX = cos(theta) * spd, velY = 1.5f + Random.nextFloat() * 4.2f, velZ = sin(theta) * spd,
                lifetime = 0.4f + Random.nextFloat() * 0.45f,
                grav = 8.0f, dragVal = 0.5f, bounceVal = 0.3f,
                s0 = 0.06f * scale, s1 = 0.02f * scale,
                tile = SpriteTile.SPARK_STREAK,
                lut = LutRegistry.LUT_SPARK_CYAN,
                particleFlags = ParticlePool.FLAG_ADDITIVE or ParticlePool.FLAG_VELOCITY_ALIGNED or ParticlePool.FLAG_COLLIDE,
                withTrailWidth = 0.028f * scale,
                trailLifetime = 0.18f
            )
        }
    }

    fun emitAdditiveGeometry(
        vc: VertexConsumer,
        pose: Matrix4f,
        camX: Double, camY: Double, camZ: Double
    ) {
        val rx = (x - camX).toFloat()
        val ry = (y - camY).toFloat()
        val rz = (z - camZ).toFloat()
        val boost = if (ShaderCompat.isShaderPackActive()) 1.25f else 1.0f

        when (preset) {
            FxPreset.ABYSS_PORTAL -> {
                val open = fadeEnvelope(0.35f, 0.7f)
                val pulse = 0.92f + 0.08f * sin(age * 3.5f)
                val s = scale * open * pulse

                // 1) Нижний фиолетовый вихрь бездны
                emitGroundQuad(vc, pose, rx, ry + 0.018f, rz, 1.55f * s, -age * 0.55f,
                    SpriteTile.ABYSS_VORTEX, (0.52f * boost).coerceAtMost(1f), (0.25f * boost).coerceAtMost(1f), (0.95f * boost).coerceAtMost(1f), 0.92f * open)

                // 2) Второе контр-вращение вихря для глубины ободка
                emitGroundQuad(vc, pose, rx, ry + 0.022f, rz, 1.62f * s, age * 0.40f,
                    SpriteTile.ABYSS_VORTEX, (0.75f * boost).coerceAtMost(1f), (0.55f * boost).coerceAtMost(1f), 1.0f, 0.55f * open)

                // 3) Белый светящийся круг с пентаграммой и рунами (как на скриншоте)
                emitGroundQuad(vc, pose, rx, ry + 0.028f, rz, 2.55f * s, age * 0.28f,
                    SpriteTile.ABYSS_CIRCLE, 1.0f, 1.0f, 1.0f, 0.98f * open)

                // 4) Мягкий дополнительный слой bloom по контуру круга
                emitGroundQuad(vc, pose, rx, ry + 0.030f, rz, 2.68f * s, age * 0.28f,
                    SpriteTile.ABYSS_CIRCLE, 0.88f, 0.82f, 1.0f, 0.45f * open)
            }

            FxPreset.ARCANE_WARD -> {
                val env = fadeEnvelope(0.25f, 0.5f)
                val rot = age * 0.6f
                emitGroundQuad(vc, pose, rx, ry + 0.02f, rz, 2.2f * scale * env, rot,
                    SpriteTile.ABYSS_CIRCLE, 0.35f, 0.75f, 1.0f, 0.85f * env)

                emitGroundQuad(vc, pose, rx, ry + 0.025f, rz, 1.8f * scale * env, 0f,
                    SpriteTile.SOFT_GLOW, 0.3f, 0.65f, 1.0f, (0.35f + 0.12f * sin(age * 4f)) * env)

                val orbitRot = age * 1.57f
                for (k in 0 until 6) {
                    val a = orbitRot + k * (PI.toFloat() / 3f)
                    val gx = rx + cos(a) * 1.35f * scale
                    val gy = ry + 0.15f * scale
                    val gz = rz + sin(a) * 1.35f * scale
                    emitBillboardQuad(vc, pose, gx, gy, gz, 0.24f * scale * env, age * 2f + k,
                        SpriteTile.RUNE_GLYPH, 0.45f, 0.85f, 1.0f, 0.92f * env)
                }

                val tx = x + cos(orbitRot) * 1.35f * scale
                val ty = y + 0.15f * scale
                val tz = z + sin(orbitRot) * 1.35f * scale
                BeamRenderer.emitBeam(
                    vc, pose, camX, camY, camZ,
                    x, y + 0.12 * scale, z, tx, ty, tz,
                    baseWidth = 0.07f * scale, segments = 20, noiseAmp = 0.18f * scale,
                    noiseFreq = 2.0f, noiseSpeed = 9.0f, time = age,
                    r = 0.6f, g = 0.9f, b = 1.0f, a = (0.65f + 0.35f * sin(age * 24f)) * env
                )

                val shieldR = (1.35f + 0.12f * sin(age * 2.2f)) * scale * env
                emitFresnelSphere(vc, pose, rx, ry + 0.85f * scale, rz, shieldR,
                    0.35f, 0.72f, 1.0f, 0.32f * env)
            }

            FxPreset.SKY_JUDGMENT -> {
                val rise = (age * 6f).coerceIn(0f, 1f)
                val fade = (1f - (age - 1.2f) / 1.5f).coerceIn(0f, 1f)
                val alpha = rise * fade
                if (alpha > 0.01f) {
                    BeamRenderer.emitBeam(
                        vc, pose, camX, camY, camZ,
                        x, y, z, x, y + 140.0 * scale, z,
                        baseWidth = 2.3f * scale * alpha, segments = 28,
                        noiseAmp = 0.28f * scale, noiseFreq = 0.05f, noiseSpeed = 6f, time = age,
                        r = 1.0f, g = 0.78f, b = 0.35f, a = 0.85f * alpha, taperEnd = true
                    )
                    BeamRenderer.emitBeam(
                        vc, pose, camX, camY, camZ,
                        x, y, z, x, y + 140.0 * scale, z,
                        baseWidth = 0.7f * scale * alpha, segments = 4,
                        noiseAmp = 0f, noiseFreq = 0f, noiseSpeed = 0f, time = age,
                        r = 1.0f, g = 0.96f, b = 0.85f, a = 0.95f * alpha, taperEnd = true
                    )
                }
                if (age < 1.3f) {
                    val f = sin((age / 1.3f).coerceIn(0f, 1f) * PI.toFloat())
                    emitGroundQuad(vc, pose, rx, ry + 0.03f, rz, (1.2f + age * 4.5f) * scale, age,
                        SpriteTile.SOFT_GLOW, 1.0f, 0.85f, 0.45f, f * 0.85f)
                }
                val skyAlpha = (1f - (age - 3.5f) / 1.5f).coerceIn(0f, 1f)
                val skyRadius = ((age - 0.15f) * 8.5f).coerceIn(0f, 24f) * scale
                if (skyAlpha > 0.01f && skyRadius > 0.1f) {
                    emitGroundQuad(vc, pose, rx, ry + 48f * scale, rz, skyRadius, age * 0.2f,
                        SpriteTile.ABYSS_CIRCLE, 1.0f, 0.85f, 0.42f, skyAlpha * 0.75f)
                }
            }

            FxPreset.STORM_SMITE -> {
                val activeBolt = (age < 0.14f) || (age in 0.20f..0.32f)
                if (activeBolt) {
                    BeamRenderer.emitBeam(
                        vc, pose, camX, camY, camZ,
                        x, y + 3.8 * scale, z, x, y, z,
                        baseWidth = 0.16f * scale, segments = 24,
                        noiseAmp = 0.45f * scale, noiseFreq = 2.8f, noiseSpeed = 16f, time = age,
                        r = 0.78f, g = 0.90f, b = 1.0f, a = 1.0f
                    )
                    BeamRenderer.emitBeam(
                        vc, pose, camX, camY, camZ,
                        x, y + 1.9 * scale, z, x + 0.95 * scale, y + 0.3 * scale, z + 0.45 * scale,
                        baseWidth = 0.08f * scale, segments = 14,
                        noiseAmp = 0.28f * scale, noiseFreq = 3.2f, noiseSpeed = 16f, time = age,
                        r = 0.75f, g = 0.88f, b = 1.0f, a = 0.9f, taperEnd = true
                    )
                }
                if (age < 0.4f) {
                    val gAlpha = 1f - age / 0.4f
                    emitGroundQuad(vc, pose, rx, ry + 0.03f, rz, (0.5f + age * 4f) * scale, 0f,
                        SpriteTile.SOFT_GLOW, 0.75f, 0.88f, 1.0f, gAlpha)
                }
            }

            FxPreset.THERMAL_BLAST -> {
                if (age < 0.55f) {
                    val p = age / 0.55f
                    emitGroundQuad(vc, pose, rx, ry + 0.04f, rz, (0.5f + p * 5.2f) * scale, age,
                        SpriteTile.ABYSS_CIRCLE, 1.0f, 0.85f, 0.55f, (1f - p) * 0.85f)
                }
                if (age < 0.38f) {
                    val p = age / 0.38f
                    emitBillboardQuad(vc, pose, rx, ry + 0.45f * scale, rz, (0.8f + p * 2.4f) * scale, 0f,
                        SpriteTile.SOFT_GLOW, 1.0f, 0.82f, 0.42f, 1f - p)
                }
            }

            FxPreset.MANIAC_BLOODLUST -> {
                val env = fadeEnvelope(0.25f, 0.6f)
                val beat = 0.85f + 0.2f * sin(age * 7.5f)
                emitGroundQuad(vc, pose, rx, ry + 0.025f, rz, 1.35f * scale * beat, -age * 0.6f,
                    SpriteTile.ABYSS_CIRCLE, 0.95f, 0.08f, 0.12f, 0.75f * env)
            }

            FxPreset.GENERATOR_SURGE -> {
                if (age < 0.35f) {
                    val a = 1f - age / 0.35f
                    BeamRenderer.emitBeam(
                        vc, pose, camX, camY, camZ,
                        x, y + 0.2, z, x + 0.55 * scale, y + 1.2 * scale, z - 0.35 * scale,
                        baseWidth = 0.08f * scale, segments = 12, noiseAmp = 0.22f * scale,
                        noiseFreq = 3f, noiseSpeed = 18f, time = age,
                        r = 0.55f, g = 0.92f, b = 1.0f, a = a
                    )
                }
            }

            FxPreset.CELEBRATION_SALVO, FxPreset.SOUL_HARVEST -> Unit
        }
    }

    fun emitAlphaGeometry(
        vc: VertexConsumer,
        pose: Matrix4f,
        camX: Double, camY: Double, camZ: Double
    ) {
        if (preset != FxPreset.ABYSS_PORTAL) return
        val open = fadeEnvelope(0.35f, 0.7f)
        val rx = (x - camX).toFloat()
        val ry = (y - camY).toFloat()
        val rz = (z - camZ).toFloat()

        emitGroundQuad(vc, pose, rx, ry + 0.012f, rz, 1.48f * scale * open, -age * 0.22f,
            SpriteTile.ABYSS_VORTEX, 0.14f, 0.05f, 0.26f, 0.96f * open, premultiply = false)
    }

    private fun fadeEnvelope(inSec: Float, outSec: Float): Float {
        val fadeIn = (age / inSec).coerceIn(0f, 1f)
        val fadeOut = ((duration - age) / outSec).coerceIn(0f, 1f)
        return fadeIn * fadeOut
    }

    private fun distAtten(distSq: Float, maxDist: Float): Float {
        val d = sqrt(distSq)
        return (1f - d / maxDist).coerceIn(0f, 1f)
    }

    private fun emitGroundQuad(
        vc: VertexConsumer, pose: Matrix4f,
        cx: Float, cy: Float, cz: Float,
        halfSize: Float, angleRad: Float,
        tile: SpriteTile, r: Float, g: Float, b: Float, a: Float,
        premultiply: Boolean = true
    ) {
        val c = cos(angleRad) * halfSize
        val s = sin(angleRad) * halfSize
        vc.fxVertex(pose, cx - c - s, cy, cz + s - c, tile.u0, tile.v0, r, g, b, a, premultiply)
        vc.fxVertex(pose, cx - c + s, cy, cz + s + c, tile.u0, tile.v1, r, g, b, a, premultiply)
        vc.fxVertex(pose, cx + c + s, cy, cz - s + c, tile.u1, tile.v1, r, g, b, a, premultiply)
        vc.fxVertex(pose, cx + c - s, cy, cz - s - c, tile.u1, tile.v0, r, g, b, a, premultiply)
    }

    private fun emitBillboardQuad(
        vc: VertexConsumer, pose: Matrix4f,
        cx: Float, cy: Float, cz: Float,
        halfSize: Float, angleRad: Float,
        tile: SpriteTile, r: Float, g: Float, b: Float, a: Float
    ) {
        val right = FxRenderer.camRight
        val up = FxRenderer.camUp
        val c = cos(angleRad) * halfSize
        val s = sin(angleRad) * halfSize

        val rx = right.x * c + up.x * s
        val ry = right.y * c + up.y * s
        val rz = right.z * c + up.z * s
        val ux = -right.x * s + up.x * c
        val uy = -right.y * s + up.y * c
        val uz = -right.z * s + up.z * c

        vc.fxVertex(pose, cx - rx - ux, cy - ry - uy, cz - rz - uz, tile.u0, tile.v1, r, g, b, a, true)
        vc.fxVertex(pose, cx + rx - ux, cy + ry - uy, cz + rz - uz, tile.u1, tile.v1, r, g, b, a, true)
        vc.fxVertex(pose, cx + rx + ux, cy + ry + uy, cz + rz + uz, tile.u1, tile.v0, r, g, b, a, true)
        vc.fxVertex(pose, cx - rx + ux, cy - ry + uy, cz - rz + uz, tile.u0, tile.v0, r, g, b, a, true)
    }

    private fun emitFresnelSphere(
        vc: VertexConsumer, pose: Matrix4f,
        cx: Float, cy: Float, cz: Float, radius: Float,
        r: Float, g: Float, b: Float, baseAlpha: Float
    ) {
        val stacks = 8
        val slices = 14
        val tile = SpriteTile.FORCE_HEX
        val dLen = sqrt(cx * cx + cy * cy + cz * cz).coerceAtLeast(0.001f)
        val viewX = -cx / dLen
        val viewY = -cy / dLen
        val viewZ = -cz / dLen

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

                val f00 = fresnel(x00, y0, z00, viewX, viewY, viewZ) * baseAlpha
                val f10 = fresnel(x10, y0, z10, viewX, viewY, viewZ) * baseAlpha
                val f11 = fresnel(x11, y1, z11, viewX, viewY, viewZ) * baseAlpha
                val f01 = fresnel(x01, y1, z01, viewX, viewY, viewZ) * baseAlpha

                vc.fxVertex(pose, cx + x00 * radius, cy + y0 * radius, cz + z00 * radius, tile.u0, tile.v0, r, g, b, f00, true)
                vc.fxVertex(pose, cx + x01 * radius, cy + y1 * radius, cz + z01 * radius, tile.u0, tile.v1, r, g, b, f01, true)
                vc.fxVertex(pose, cx + x11 * radius, cy + y1 * radius, cz + z11 * radius, tile.u1, tile.v1, r, g, b, f11, true)
                vc.fxVertex(pose, cx + x10 * radius, cy + y0 * radius, cz + z10 * radius, tile.u1, tile.v0, r, g, b, f10, true)
            }
        }
    }

    private fun fresnel(nx: Float, ny: Float, nz: Float, vx: Float, vy: Float, vz: Float): Float {
        val ndotv = abs(nx * vx + ny * vy + nz * vz).coerceIn(0f, 1f)
        return (1f - ndotv).pow(2.2f)
    }
}

data class ScreenImpulse(
    val shake: Float = 0f,
    val flashR: Float = 1f,
    val flashG: Float = 1f,
    val flashB: Float = 1f,
    val flashAlpha: Float = 0f
)