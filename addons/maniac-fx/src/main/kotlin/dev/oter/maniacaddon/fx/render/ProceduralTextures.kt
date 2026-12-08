package dev.oter.maniacaddon.fx.render

import com.mojang.blaze3d.platform.NativeImage
import net.minecraft.client.Minecraft
import net.minecraft.client.renderer.texture.DynamicTexture
import net.minecraft.resources.ResourceLocation
import kotlin.math.*

/**
 * Сверхчёткий процедурный атлас 2048x2048 без мыльных краёв.
 */
enum class SpriteTile(
    val px: Int, val py: Int, val pw: Int, val ph: Int
) {
    ABYSS_CIRCLE(0, 0, 1024, 1024),
    ABYSS_VORTEX(1024, 0, 1024, 1024),
    SOFT_GLOW(0, 1024, 512, 512),
    SPARK_STREAK(512, 1024, 512, 512),
    SMOKE_PUFF(0, 1536, 512, 512),
    RUNE_GLYPH(512, 1536, 512, 512),
    FORCE_HEX(1024, 1024, 512, 512),
    BEAM_STRIP(1536, 1024, 512, 512);

    val u0: Float = (px + 4f) / ProceduralTextures.ATLAS_SIZE
    val v0: Float = (py + 4f) / ProceduralTextures.ATLAS_SIZE
    val u1: Float = (px + pw - 4f) / ProceduralTextures.ATLAS_SIZE
    val v1: Float = (py + ph - 4f) / ProceduralTextures.ATLAS_SIZE
}

object ProceduralTextures {
    const val ATLAS_SIZE = 2048

    val atlasLocation: ResourceLocation =
        ResourceLocation.fromNamespaceAndPath("maniacfx", "dynamic/fx_atlas")

    val atlasPixels = IntArray(ATLAS_SIZE * ATLAS_SIZE)
    private var initialized = false

    fun init() {
        if (initialized) return
        val image = NativeImage(NativeImage.Format.RGBA, ATLAS_SIZE, ATLAS_SIZE, false)

        paintAbyssCircle(image, 0, 0, 1024)
        paintAbyssVortex(image, 1024, 0, 1024)
        paintSoftGlow(image, 0, 1024, 512)
        paintSparkStreak(image, 512, 1024, 512)
        paintSmokePuff(image, 0, 1536, 512)
        paintRuneGlyph(image, 512, 1536, 512)
        paintForceHex(image, 1024, 1024, 512)
        paintBeamStrip(image, 1536, 1024, 512)

        val texture = DynamicTexture({ "maniacfx_atlas_hd" }, image)
        texture.setClamp(true)
        texture.setFilter(true, false)
        Minecraft.getInstance().textureManager.register(atlasLocation, texture)
        initialized = true
    }

    fun dispose() {
        if (!initialized) return
        Minecraft.getInstance().textureManager.release(atlasLocation)
        initialized = false
    }

    private fun putRgba(img: NativeImage, x: Int, y: Int, r: Float, g: Float, b: Float, a: Float) {
        val ri = (r.coerceIn(0f, 1f) * 255f + 0.5f).toInt()
        val gi = (g.coerceIn(0f, 1f) * 255f + 0.5f).toInt()
        val bi = (b.coerceIn(0f, 1f) * 255f + 0.5f).toInt()
        val ai = (a.coerceIn(0f, 1f) * 255f + 0.5f).toInt()
        val argb = (ai shl 24) or (ri shl 16) or (gi shl 8) or bi
        atlasPixels[y * ATLAS_SIZE + x] = argb
        img.setPixel(x, y, argb)
    }

    private fun paintAbyssCircle(img: NativeImage, ox: Int, oy: Int, size: Int) {
        val half = size * 0.5f
        val vx = FloatArray(5)
        val vy = FloatArray(5)
        val starR = 0.73f
        for (k in 0 until 5) {
            val angle = k * (2f * PI.toFloat() / 5f) - PI.toFloat() / 2f
            vx[k] = cos(angle) * starR
            vy[k] = sin(angle) * starR
        }

        for (py in 0 until size) {
            val ny = (py + 0.5f - half) / half
            for (px in 0 until size) {
                val nx = (px + 0.5f - half) / half
                val r = sqrt(nx * nx + ny * ny)
                if (r > 0.985f) {
                    putRgba(img, ox + px, oy + py, 1f, 1f, 1f, 0f)
                    continue
                }

                // Более тонкие и резкие линии колец (без мыльного ореола)
                val outerRing = ringGlow(r, 0.90f, 0.008f, 0.022f)
                val midRing = ringGlow(r, 0.73f, 0.007f, 0.019f)
                val portalRim = ringGlow(r, 0.48f, 0.013f, 0.036f)

                var star = 0f
                if (r in 0.46f..0.75f) {
                    var minDist = 999f
                    for (k in 0 until 5) {
                        val next = (k + 2) % 5
                        val d = distToSegment(nx, ny, vx[k], vy[k], vx[next], vy[next])
                        if (d < minDist) minDist = d
                    }
                    val core = exp(-(minDist / 0.007f).pow(2f))
                    val halo = exp(-(minDist / 0.018f).pow(2f)) * 0.35f
                    star = (core + halo) * smoothstep(0.46f, 0.485f, r)
                }

                var runes = 0f
                if (r in 0.755f..0.875f) {
                    val theta = atan2(ny, nx) + PI.toFloat()
                    val sector = floor(theta / (2f * PI.toFloat()) * 16f).toInt()
                    val localA = (theta / (2f * PI.toFloat()) * 16f) - sector
                    val wave = sin(localA * PI.toFloat() * 2f + sector * 1.9f)
                    val band = exp(-((r - 0.815f) / 0.025f).pow(2f))
                    val cut = smoothstep(0.14f, 0.24f, localA) * (1f - smoothstep(0.76f, 0.86f, localA))
                    val stroke = smoothstep(0.22f, 0.58f, abs(wave))
                    val dots = if (localA in 0.46f..0.54f && r in 0.79f..0.84f) 1.0f else 0f
                    runes = (band * cut * stroke + dots * band)
                }

                val intensity = (outerRing + midRing + portalRim * 1.1f + star + runes).coerceIn(0f, 1f)
                putRgba(img, ox + px, oy + py, 1f, 1f, 1f, intensity)
            }
        }
    }

    private fun paintAbyssVortex(img: NativeImage, ox: Int, oy: Int, size: Int) {
        val half = size * 0.5f
        for (py in 0 until size) {
            val ny = (py + 0.5f - half) / half
            for (px in 0 until size) {
                val nx = (px + 0.5f - half) / half
                val r = sqrt(nx * nx + ny * ny)
                if (r > 0.98f) {
                    putRgba(img, ox + px, oy + py, 0f, 0f, 0f, 0f)
                    continue
                }
                val angle = atan2(ny, nx)
                val swirl = angle + (1f - r) * 4.4f
                val u = cos(swirl) * r * 2.8f
                val v = sin(swirl) * r * 2.8f
                val n = fbm(u + 3.1f, v - 2.3f, 4)
                val streak = (1f - abs(n * 2f - 1f)).pow(4.6f)

                val edgeMask = 1f - smoothstep(0.78f, 0.96f, r)
                val rimGlow = exp(-((r - 0.80f) / 0.09f).pow(2f))
                val coreDark = smoothstep(0.12f, 0.70f, r)

                val red = (0.03f + streak * 0.38f * coreDark + rimGlow * 0.75f).coerceIn(0f, 1f)
                val green = (0.01f + streak * 0.16f * coreDark + rimGlow * 0.48f).coerceIn(0f, 1f)
                val blue = (0.06f + streak * 0.78f * coreDark + rimGlow * 1.0f).coerceIn(0f, 1f)
                val alpha = ((0.98f * edgeMask) + rimGlow * 0.9f).coerceIn(0f, 1f)

                putRgba(img, ox + px, oy + py, red, green, blue, alpha)
            }
        }
    }

    private fun paintSoftGlow(img: NativeImage, ox: Int, oy: Int, size: Int) {
        val half = size * 0.5f
        for (py in 0 until size) {
            val ny = (py + 0.5f - half) / half
            for (px in 0 until size) {
                val nx = (px + 0.5f - half) / half
                val r2 = nx * nx + ny * ny
                val core = exp(-r2 * 18f) * 0.65f
                val halo = exp(-r2 * 6.5f) * 0.55f * (1f - smoothstep(0.72f, 0.98f, sqrt(r2)))
                putRgba(img, ox + px, oy + py, 1f, 1f, 1f, (core + halo).coerceIn(0f, 1f))
            }
        }
    }

    private fun paintSparkStreak(img: NativeImage, ox: Int, oy: Int, size: Int) {
        val half = size * 0.5f
        for (py in 0 until size) {
            val ny = (py + 0.5f - half) / half
            for (px in 0 until size) {
                val nx = (px + 0.5f - half) / half
                val d = sqrt((nx * 3.0f).pow(2f) + (ny * 1.05f).pow(2f))
                val a = (exp(-d * d * 9.5f) * (1f - smoothstep(0.75f, 1.0f, abs(ny)))).coerceIn(0f, 1f)
                putRgba(img, ox + px, oy + py, 1f, 1f, 1f, a)
            }
        }
    }

    private fun paintSmokePuff(img: NativeImage, ox: Int, oy: Int, size: Int) {
        val half = size * 0.5f
        for (py in 0 until size) {
            val ny = (py + 0.5f - half) / half
            for (px in 0 until size) {
                val nx = (px + 0.5f - half) / half
                val r = sqrt(nx * nx + ny * ny)
                if (r >= 0.98f) {
                    putRgba(img, ox + px, oy + py, 1f, 1f, 1f, 0f)
                    continue
                }
                val n = fbm(nx * 3.0f + 11.3f, ny * 3.0f + 5.7f, 4)
                val mask = 1f - smoothstep(0.28f, 0.95f, r)
                val a = (mask * (0.48f + 0.52f * n)).coerceIn(0f, 1f)
                val shade = 0.78f + 0.22f * n
                putRgba(img, ox + px, oy + py, shade, shade, shade, a)
            }
        }
    }

    private fun paintRuneGlyph(img: NativeImage, ox: Int, oy: Int, size: Int) {
        val half = size * 0.5f
        for (py in 0 until size) {
            val ny = (py + 0.5f - half) / half
            for (px in 0 until size) {
                val nx = (px + 0.5f - half) / half
                val r = sqrt(nx * nx + ny * ny)
                val diamond = abs(nx) + abs(ny)
                val outer = exp(-((diamond - 0.65f) / 0.045f).pow(2f))
                val vBar = exp(-(nx / 0.045f).pow(2f)) * (1f - smoothstep(0.56f, 0.68f, abs(ny)))
                val hBar = exp(-((ny - 0.14f) / 0.045f).pow(2f)) * (1f - smoothstep(0.32f, 0.44f, abs(nx)))
                val glow = exp(-r * r * 6f) * 0.25f
                val a = (outer + vBar + hBar + glow).coerceIn(0f, 1f)
                putRgba(img, ox + px, oy + py, 1f, 1f, 1f, a)
            }
        }
    }

    private fun paintForceHex(img: NativeImage, ox: Int, oy: Int, size: Int) {
        for (py in 0 until size) {
            val v = py.toFloat() / size
            for (px in 0 until size) {
                val u = px.toFloat() / size
                val gx = u * 6f
                val gy = v * 6f
                val fx = abs((gx - floor(gx)) - 0.5f)
                val fy = abs((gy - floor(gy)) - 0.5f)
                val grid = max(smoothstep(0.44f, 0.49f, fx), smoothstep(0.44f, 0.49f, fy))
                val a = (0.10f + 0.90f * grid).coerceIn(0f, 1f)
                putRgba(img, ox + px, oy + py, 1f, 1f, 1f, a)
            }
        }
    }

    /** Резкая светящаяся полоса для лучей, молний и шлейфов (без мыльных краёв). */
    private fun paintBeamStrip(img: NativeImage, ox: Int, oy: Int, size: Int) {
        for (py in 0 until size) {
            val v = py.toFloat() / size
            val fadeEnd = sin(v * PI.toFloat()).pow(0.22f)
            for (px in 0 until size) {
                val u = px.toFloat() / size
                val dist = abs(u - 0.5f) * 2f
                val core = exp(-dist * dist * 22f)
                val glow = exp(-dist * dist * 5.2f) * 0.45f * (1f - smoothstep(0.65f, 1.0f, dist))
                val a = ((core + glow) * fadeEnd).coerceIn(0f, 1f)
                putRgba(img, ox + px, oy + py, 1f, 1f, 1f, a)
            }
        }
    }

    private fun ringGlow(r: Float, target: Float, coreW: Float, haloW: Float): Float {
        val d = abs(r - target)
        return exp(-(d / coreW).pow(2f)) + exp(-(d / haloW).pow(2f)) * 0.38f
    }

    private fun distToSegment(px: Float, py: Float, ax: Float, ay: Float, bx: Float, by: Float): Float {
        val abx = bx - ax; val aby = by - ay
        val apx = px - ax; val apy = py - ay
        val denom = abx * abx + aby * aby
        val t = if (denom > 1e-6f) ((apx * abx + apy * aby) / denom).coerceIn(0f, 1f) else 0f
        val dx = px - (ax + abx * t); val dy = py - (ay + aby * t)
        return sqrt(dx * dx + dy * dy)
    }

    private fun smoothstep(e0: Float, e1: Float, x: Float): Float {
        val t = ((x - e0) / (e1 - e0)).coerceIn(0f, 1f)
        return t * t * (3f - 2f * t)
    }

    private fun hash2(x: Int, y: Int): Float {
        var n = x * 374761393 + y * 668265263
        n = (n xor (n shr 13)) * 1274126177
        return ((n xor (n shr 16)) and 0x7FFFFFFF).toFloat() / 2147483647f
    }

    private fun valueNoise(x: Float, y: Float): Float {
        val ix = floor(x).toInt(); val iy = floor(y).toInt()
        val fx = x - ix; val fy = y - iy
        val ux = fx * fx * (3f - 2f * fx); val uy = fy * fy * (3f - 2f * fy)
        val a = hash2(ix, iy); val b = hash2(ix + 1, iy)
        val c = hash2(ix, iy + 1); val d = hash2(ix + 1, iy + 1)
        return (a + (b - a) * ux) + (c - a) * uy + (a - b - c + d) * ux * uy
    }

    private fun fbm(x: Float, y: Float, octaves: Int): Float {
        var sum = 0f; var amp = 0.5f; var freq = 1f; var norm = 0f
        for (i in 0 until octaves) {
            sum += valueNoise(x * freq, y * freq) * amp
            norm += amp; amp *= 0.5f; freq *= 2.02f
        }
        return sum / norm
    }
}