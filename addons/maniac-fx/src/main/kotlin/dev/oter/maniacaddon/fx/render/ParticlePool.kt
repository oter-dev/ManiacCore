package dev.oter.maniacaddon.fx.render

import dev.oter.maniacaddon.fx.opt.AdaptiveFpsGovernor
import net.minecraft.core.BlockPos
import net.minecraft.world.level.Level
import kotlin.math.*
import kotlin.random.Random

/**
 * Zero-GC пул частиц в формате Structure-of-Arrays (SoA).
 * Никаких аллокаций объектов в тике или рендере.
 */
object ParticlePool {
    const val MAX_CAPACITY = 4096

    const val FLAG_ADDITIVE = 1 shl 0
    const val FLAG_VELOCITY_ALIGNED = 1 shl 1
    const val FLAG_GROUND_FLAT = 1 shl 2
    const val FLAG_COLLIDE = 1 shl 3
    const val FLAG_SUBEMIT_FIREWORK = 1 shl 4
    const val FLAG_CURL_NOISE = 1 shl 5

    var count = 0
        private set

    val px = FloatArray(MAX_CAPACITY)
    val py = FloatArray(MAX_CAPACITY)
    val pz = FloatArray(MAX_CAPACITY)
    val prevPx = FloatArray(MAX_CAPACITY)
    val prevPy = FloatArray(MAX_CAPACITY)
    val prevPz = FloatArray(MAX_CAPACITY)

    val vx = FloatArray(MAX_CAPACITY)
    val vy = FloatArray(MAX_CAPACITY)
    val vz = FloatArray(MAX_CAPACITY)

    val age = FloatArray(MAX_CAPACITY)
    val maxAge = FloatArray(MAX_CAPACITY)
    val gravity = FloatArray(MAX_CAPACITY)
    val drag = FloatArray(MAX_CAPACITY)
    val bounce = FloatArray(MAX_CAPACITY)
    val noiseAmp = FloatArray(MAX_CAPACITY)

    val sizeStart = FloatArray(MAX_CAPACITY)
    val sizeEnd = FloatArray(MAX_CAPACITY)
    val rot = FloatArray(MAX_CAPACITY)
    val rotSpeed = FloatArray(MAX_CAPACITY)

    val cr = FloatArray(MAX_CAPACITY)
    val cg = FloatArray(MAX_CAPACITY)
    val cb = FloatArray(MAX_CAPACITY)
    val ca = FloatArray(MAX_CAPACITY)

    val flags = IntArray(MAX_CAPACITY)
    val tileId = IntArray(MAX_CAPACITY)
    val lutId = IntArray(MAX_CAPACITY) // -1 = использовать cr/cg/cb/ca напрямую
    val trailId = IntArray(MAX_CAPACITY)
    val seed = FloatArray(MAX_CAPACITY)

    private val scratchPos = BlockPos.MutableBlockPos()

    fun clear() {
        for (i in 0 until count) {
            if (trailId[i] >= 0) TrailPool.release(trailId[i])
        }
        count = 0
    }

    fun spawn(
        x: Float, y: Float, z: Float,
        velX: Float, velY: Float, velZ: Float,
        lifetime: Float,
        grav: Float = 0f,
        dragVal: Float = 0.2f,
        bounceVal: Float = 0.3f,
        noiseVal: Float = 0f,
        s0: Float = 0.2f,
        s1: Float = s0,
        rotation: Float = 0f,
        rotationSpeed: Float = 0f,
        r: Float = 1f, g: Float = 1f, b: Float = 1f, a: Float = 1f,
        tile: SpriteTile = SpriteTile.SOFT_GLOW,
        lut: Int = -1,
        particleFlags: Int = FLAG_ADDITIVE,
        withTrailWidth: Float = 0f,
        trailLifetime: Float = 0.25f
    ): Int {
        val budget = AdaptiveFpsGovernor.activeTier.particleBudget.coerceAtMost(MAX_CAPACITY)
        if (count >= budget) return -1

        val i = count++
        px[i] = x; py[i] = y; pz[i] = z
        prevPx[i] = x; prevPy[i] = y; prevPz[i] = z
        vx[i] = velX; vy[i] = velY; vz[i] = velZ
        age[i] = 0f
        maxAge[i] = lifetime.coerceAtLeast(0.05f)
        gravity[i] = grav
        drag[i] = dragVal
        bounce[i] = bounceVal
        noiseAmp[i] = noiseVal
        sizeStart[i] = s0
        sizeEnd[i] = s1
        rot[i] = rotation
        rotSpeed[i] = rotationSpeed
        cr[i] = r; cg[i] = g; cb[i] = b; ca[i] = a
        flags[i] = particleFlags
        tileId[i] = tile.ordinal
        lutId[i] = lut
        seed[i] = Random.nextFloat()

        trailId[i] = if (withTrailWidth > 0f && AdaptiveFpsGovernor.activeTier.trailEnabled) {
            val tid = TrailPool.allocate(trailLifetime, withTrailWidth, r, g, b, a, (particleFlags and FLAG_ADDITIVE) != 0)
            if (tid >= 0) TrailPool.pushPoint(tid, x, y, z)
            tid
        } else -1

        return i
    }

    fun tick(dt: Float, level: Level?, globalTime: Float) {
        var i = 0
        while (i < count) {
            val newAge = age[i] + dt
            if (newAge >= maxAge[i]) {
                val f = flags[i]
                if ((f and FLAG_SUBEMIT_FIREWORK) != 0 && AdaptiveFpsGovernor.activeTier.subEmitsEnabled) {
                    spawnFireworkBurst(px[i], py[i], pz[i], vx[i], vy[i], vz[i], cr[i], cg[i], cb[i])
                }
                if (trailId[i] >= 0) {
                    TrailPool.release(trailId[i])
                }
                swapRemove(i)
                continue
            }

            age[i] = newAge
            prevPx[i] = px[i]
            prevPy[i] = py[i]
            prevPz[i] = pz[i]

            var velX = vx[i]
            var velY = vy[i]
            var velZ = vz[i]

            // Гравитация и сопротивление воздуха
            velY -= gravity[i] * dt
            val damp = exp(-drag[i] * dt)
            velX *= damp
            velY *= damp
            velZ *= damp

            // Процедурный curl-шум (без аллокаций)
            val f = flags[i]
            if ((f and FLAG_CURL_NOISE) != 0) {
                val nAmp = noiseAmp[i]
                val s = seed[i] * 17f + globalTime * 1.8f
                velX += sin(py[i] * 2.3f + s) * nAmp * dt
                velZ += cos(px[i] * 2.3f + s) * nAmp * dt
            }

            var nx = px[i] + velX * dt
            var ny = py[i] + velY * dt
            var nz = pz[i] + velZ * dt

            // Лёгкая коллизия с блоками только для помеченных искр
            if ((f and FLAG_COLLIDE) != 0 && level != null) {
                scratchPos.set(floor(nx).toInt(), floor(ny).toInt(), floor(nz).toInt())
                if (level.isLoaded(scratchPos) && !level.getBlockState(scratchPos).getCollisionShape(level, scratchPos).isEmpty) {
                    ny = floor(prevPy[i]) + 1.02f
                    velY = abs(velY) * bounce[i]
                    velX *= 0.72f
                    velZ *= 0.72f
                }
            }

            px[i] = nx; py[i] = ny; pz[i] = nz
            vx[i] = velX; vy[i] = velY; vz[i] = velZ
            rot[i] += rotSpeed[i] * dt

            val tid = trailId[i]
            if (tid >= 0) {
                TrailPool.pushPoint(tid, nx, ny, nz)
            }

            i++
        }
    }

    private fun spawnFireworkBurst(
        x: Float, y: Float, z: Float,
        pVx: Float, pVy: Float, pVz: Float,
        r: Float, g: Float, b: Float
    ) {
        val tierCount = (78 * AdaptiveFpsGovernor.activeTier.particleRateScale).toInt().coerceAtLeast(18)
        for (k in 0 until tierCount) {
            // Равномерное сферическое распределение Фибоначчи + случайный разброс
            val theta = Random.nextFloat() * (2f * PI.toFloat())
            val cosPhi = Random.nextFloat() * 2f - 1f
            val sinPhi = sqrt((1f - cosPhi * cosPhi).coerceAtLeast(0f))
            val speed = 5.5f + Random.nextFloat() * 3.8f
            val dx = sinPhi * cos(theta)
            val dy = cosPhi
            val dz = sinPhi * sin(theta)

            spawn(
                x = x, y = y, z = z,
                velX = dx * speed + pVx * 0.15f,
                velY = dy * speed + pVy * 0.15f,
                velZ = dz * speed + pVz * 0.15f,
                lifetime = 1.0f + Random.nextFloat() * 0.7f,
                grav = 2.6f,
                dragVal = 1.35f,
                s0 = 0.15f,
                s1 = 0.04f,
                r = r, g = g, b = b, a = 1f,
                tile = SpriteTile.SOFT_GLOW,
                particleFlags = FLAG_ADDITIVE,
                withTrailWidth = 0.045f,
                trailLifetime = 0.24f
            )
        }
    }

    private fun swapRemove(idx: Int) {
        val last = --count
        if (idx == last) return
        px[idx] = px[last]; py[idx] = py[last]; pz[idx] = pz[last]
        prevPx[idx] = prevPx[last]; prevPy[idx] = prevPy[last]; prevPz[idx] = prevPz[last]
        vx[idx] = vx[last]; vy[idx] = vy[last]; vz[idx] = vz[last]
        age[idx] = age[last]; maxAge[idx] = maxAge[last]
        gravity[idx] = gravity[last]; drag[idx] = drag[last]
        bounce[idx] = bounce[last]; noiseAmp[idx] = noiseAmp[last]
        sizeStart[idx] = sizeStart[last]; sizeEnd[idx] = sizeEnd[last]
        rot[idx] = rot[last]; rotSpeed[idx] = rotSpeed[last]
        cr[idx] = cr[last]; cg[idx] = cg[last]; cb[idx] = cb[last]; ca[idx] = ca[last]
        flags[idx] = flags[last]; tileId[idx] = tileId[last]
        lutId[idx] = lutId[last]; trailId[idx] = trailId[last]; seed[idx] = seed[last]
    }
}