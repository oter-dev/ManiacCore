package dev.oter.maniacaddon.fx.ui

import com.mojang.blaze3d.platform.NativeImage
import dev.oter.maniacaddon.fx.common.*
import dev.oter.maniacaddon.fx.render.ProceduralTextures
import dev.oter.maniacaddon.fx.render.SpriteTile
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiGraphics
import net.minecraft.client.renderer.RenderPipelines
import net.minecraft.client.renderer.texture.DynamicTexture
import net.minecraft.resources.ResourceLocation
import org.joml.Matrix4f
import org.joml.Vector3f
import org.joml.Vector4f
import kotlin.math.*
import kotlin.random.Random

enum class StudioGizmoMode(val label: String) {
    TRANSLATE("Перем. (G)"),
    SCALE("Масштаб (S)"),
    NONE("Скрыть")
}

data class GizmoAxisScreen(
    val axis: Int, // 0=X, 1=Y, 2=Z
    val ox: Float, val oy: Float,
    val tx: Float, val ty: Float,
    val worldPerPixel: Float
)

/**
 * Чёткий полноразмерный 3D Viewport для редактора:
 * - Сетка, формы, 3D-гизмо, лучи, молнии и частицы рисуются напрямую через GPU GuiGraphics
 *   в родном разрешении экрана (без пикселизации и мыла!).
 * - Перспективные круги Бездны на земле сэмплируются из 1024x1024 атласа в HD-слой (720x420).
 */
class VfxStudioViewport {
    companion object {
        private const val CIRCLE_W = 720
        private const val CIRCLE_H = 420
        private val CIRCLE_LOC = ResourceLocation.fromNamespaceAndPath("maniacfx", "dynamic/studio_circles_hd")
    }

    var yaw = 36f
    var pitch = 24f
    var distance = 4.6f
    var targetX = 0f
    var targetY = 0.65f
    var targetZ = 0f

    var showFloor = true
    var showShapeGizmo = true
    var gizmoMode = StudioGizmoMode.TRANSLATE
    var hoveredGizmoAxis: Int = -1
    var isPlaying = true
    var simTime = 0f
        private set

    val gizmoAxes = ArrayList<GizmoAxisScreen>(3)

    private val circleBuf = IntArray(CIRCLE_W * CIRCLE_H)
    private var circleImg: NativeImage? = null
    private var circleTex: DynamicTexture? = null
    private var registered = false

    // Изолированный пул частиц редактора
    private val maxParticles = 600
    private var pCount = 0
    private val px = FloatArray(maxParticles)
    private val py = FloatArray(maxParticles)
    private val pz = FloatArray(maxParticles)
    private val pvx = FloatArray(maxParticles)
    private val pvy = FloatArray(maxParticles)
    private val pvz = FloatArray(maxParticles)
    private val pAge = FloatArray(maxParticles)
    private val pMaxAge = FloatArray(maxParticles)
    private val pGrav = FloatArray(maxParticles)
    private val pDrag = FloatArray(maxParticles)
    private val pNoise = FloatArray(maxParticles)
    private val pSize0 = FloatArray(maxParticles)
    private val pSize1 = FloatArray(maxParticles)
    private val pRot = FloatArray(maxParticles)
    private val pRotSpd = FloatArray(maxParticles)
    private val pR0 = FloatArray(maxParticles); private val pG0 = FloatArray(maxParticles)
    private val pB0 = FloatArray(maxParticles); private val pA0 = FloatArray(maxParticles)
    private val pR1 = FloatArray(maxParticles); private val pG1 = FloatArray(maxParticles)
    private val pB1 = FloatArray(maxParticles); private val pA1 = FloatArray(maxParticles)
    private val pTile = IntArray(maxParticles)
    private val pVelAlign = BooleanArray(maxParticles)
    private val pSeed = FloatArray(maxParticles)

    private val emitAccum = HashMap<String, Float>()
    private val burstDone = HashSet<String>()
    private var lastNanos = 0L

    val liveParticleCount: Int get() = pCount

    fun initGl() {
        ProceduralTextures.init()
        if (registered) return
        val img = NativeImage(NativeImage.Format.RGBA, CIRCLE_W, CIRCLE_H, false)
        val tex = DynamicTexture({ "maniacfx_studio_circles" }, img)
        tex.setClamp(true)
        tex.setFilter(true, false)
        Minecraft.getInstance().textureManager.register(CIRCLE_LOC, tex)
        circleImg = img
        circleTex = tex
        registered = true
    }

    fun dispose() {
        if (!registered) return
        Minecraft.getInstance().textureManager.release(CIRCLE_LOC)
        circleImg = null
        circleTex = null
        registered = false
    }

    fun resetCamera() {
        yaw = 36f; pitch = 24f; distance = 4.6f
        targetX = 0f; targetY = 0.65f; targetZ = 0f
    }

    fun restart() {
        simTime = 0f; pCount = 0
        emitAccum.clear(); burstDone.clear()
        lastNanos = 0L
    }

    fun seekTo(t: Float, spec: FxEffectSpec) {
        val target = t.coerceIn(0f, spec.timeline.duration.coerceAtLeast(0.1f))
        if (target < simTime - 0.05f) restart()
        val step = 1f / 30f
        var steps = 0
        while (simTime + 0.001f < target && steps < 90) {
            stepSimulation(min(step, target - simTime), spec)
            steps++
        }
        simTime = target
    }

    fun render(gui: GuiGraphics, spec: FxEffectSpec, selectedNodeId: String?, vpX: Int, vpY: Int, vpW: Int, vpH: Int) {
        initGl()
        val now = System.nanoTime()
        val dt = if (lastNanos == 0L) 0f else ((now - lastNanos) / 1_000_000_000.0).toFloat().coerceIn(0f, 0.08f)
        lastNanos = now

        if (isPlaying && dt > 0f) {
            val dur = spec.timeline.duration.coerceAtLeast(0.2f)
            stepSimulation(dt, spec)
            if (simTime >= dur) {
                if (spec.timeline.loop) {
                    simTime %= dur; burstDone.clear()
                } else {
                    simTime = dur; isPlaying = false
                }
            }
        }

        // Фон вьюпорта (мягкий тёмный градиент как в IDE)
        gui.fillGradient(vpX, vpY, vpX + vpW, vpY + vpH, 0xFF0E1118.toInt(), 0xFF151924.toInt())

        val yawRad = Math.toRadians(yaw.toDouble()).toFloat()
        val pitchRad = Math.toRadians(pitch.toDouble()).toFloat()
        val backX = cos(pitchRad) * sin(yawRad)
        val backY = sin(pitchRad)
        val backZ = cos(pitchRad) * cos(yawRad)
        val eye = Vector3f(targetX + backX * distance, targetY + backY * distance, targetZ + backZ * distance)

        val aspect = (vpW.toFloat() / vpH.coerceAtLeast(1).toFloat()).coerceAtLeast(0.1f)
        val view = Matrix4f().setLookAt(eye.x, eye.y, eye.z, targetX, targetY, targetZ, 0f, 1f, 0f)
        val proj = Matrix4f().setPerspective(Math.toRadians(50.0).toFloat(), aspect, 0.05f, 250f)
        val vpMat = Matrix4f(proj).mul(view)

        val dur = spec.timeline.duration.coerceAtLeast(0.2f)
        val t = if (spec.timeline.loop) (simTime % dur) else simTime.coerceAtMost(dur)

        // 1) Кристально чёткая GPU-сетка пола
        if (showFloor) {
            for (step in -6..6) {
                val c = if (step == 0) 0x8CDCBF73.toInt() else 0x38AFC4E0
                val th = if (step == 0) 1.4f else 1.0f
                val f = step.toFloat()
                drawLine3DGpu(gui, vpMat, vpX, vpY, vpW, vpH, -6f, 0f, f, 6f, 0f, f, th, c)
                drawLine3DGpu(gui, vpMat, vpX, vpY, vpW, vpH, f, 0f, -6f, f, 0f, 6f, th, c)
            }
        }

        // 2) Перспективные круги на земле (HD 720x420 слой с 1024x1024 атласа)
        var hasGroundCircles = false
        circleBuf.fill(0)
        for (node in spec.nodes) {
            if (!node.enabled || node.kind != FxNodeKind.GROUND_CIRCLE) continue
            val c = node.circle ?: continue
            hasGroundCircles = true
            val nx = spec.timeline.sample(node.id, FxAnimProperty.POS_X, t, node.position.x)
            val ny = spec.timeline.sample(node.id, FxAnimProperty.POS_Y, t, node.position.y)
            val nz = spec.timeline.sample(node.id, FxAnimProperty.POS_Z, t, node.position.z)
            val ns = spec.timeline.sample(node.id, FxAnimProperty.SCALE, t, node.scale.x).coerceAtLeast(0f)
            val rotY = spec.timeline.sample(node.id, FxAnimProperty.ROT_Y, t, node.rotation.y)
            val alphaMult = spec.timeline.sample(node.id, FxAnimProperty.ALPHA, t, 1f).coerceIn(0f, 1f)
            val pulse = 1f + c.pulseAmp * sin(simTime * c.pulseFreq)
            val r = c.radius * ns * pulse
            val ang = Math.toRadians((rotY + simTime * c.spinSpeedDeg).toDouble()).toFloat()
            val cs = cos(ang) * r; val sn = sin(ang) * r
            val tile = SpriteTile.entries[c.sprite.ordinal]
            rasterizeGroundQuad(
                vpMat,
                nx - cs - sn, ny, nz + sn - cs,
                nx - cs + sn, ny, nz + sn + cs,
                nx + cs + sn, ny, nz - sn + cs,
                nx + cs - sn, ny, nz - sn - cs,
                tile, c.color.r, c.color.g, c.color.b, c.color.a * alphaMult,
                c.blend == FxBlendMode.ADDITIVE
            )
        }
        if (hasGroundCircles) {
            val img = circleImg; val tex = circleTex
            if (img != null && tex != null) {
                for (py in 0 until CIRCLE_H) {
                    val off = py * CIRCLE_W
                    for (px in 0 until CIRCLE_W) img.setPixel(px, py, circleBuf[off + px])
                }
                tex.upload()
                gui.blit(RenderPipelines.GUI_TEXTURED, CIRCLE_LOC, vpX, vpY, 0f, 0f, vpW, vpH, vpW, vpH)
            }
        }

        // 3) Лучи / Молнии и Купола — НАТИВНЫЕ GPU-полигоны и текстуры
        for (node in spec.nodes) {
            if (!node.enabled) continue
            val nx = spec.timeline.sample(node.id, FxAnimProperty.POS_X, t, node.position.x)
            val ny = spec.timeline.sample(node.id, FxAnimProperty.POS_Y, t, node.position.y)
            val nz = spec.timeline.sample(node.id, FxAnimProperty.POS_Z, t, node.position.z)
            val ns = spec.timeline.sample(node.id, FxAnimProperty.SCALE, t, node.scale.x).coerceAtLeast(0f)
            val alphaMult = spec.timeline.sample(node.id, FxAnimProperty.ALPHA, t, 1f).coerceIn(0f, 1f)

            when (node.kind) {
                FxNodeKind.BEAM -> {
                    val b = node.beam ?: continue
                    val segs = b.segments.coerceIn(2, 28)
                    var prevX = nx; var prevY = ny; var prevZ = nz
                    val outerCol = FxRgba(b.color.r, b.color.g, b.color.b, (b.color.a * alphaMult * 0.65f)).toArgbInt()
                    val coreCol = FxRgba(
                        (b.color.r * 0.5f + 0.5f), (b.color.g * 0.5f + 0.5f), (b.color.b * 0.5f + 0.5f),
                        (b.color.a * alphaMult)
                    ).toArgbInt()

                    for (s in 1..segs) {
                        val f = s.toFloat() / segs
                        var wx = nx + b.endOffset.x * ns * f
                        var wy = ny + b.endOffset.y * ns * f
                        var wz = nz + b.endOffset.z * ns * f
                        if (b.noiseAmp > 0f && s < segs) {
                            val env = sin(f * PI.toFloat())
                            val ph = f * b.noiseFreq * 8f + simTime * b.noiseSpeed
                            wx += (sin(ph) * 0.65f + cos(ph * 1.9f) * 0.35f) * b.noiseAmp * ns * env
                            wz += (cos(ph * 0.9f) * 0.65f + sin(ph * 2.1f) * 0.35f) * b.noiseAmp * ns * env
                        }
                        val wFactor = if (b.taperEnd) (1f - f * 0.8f) else 1f
                        drawBeamSegGpu(gui, vpMat, vpX, vpY, vpW, vpH, prevX, prevY, prevZ, wx, wy, wz, b.width * ns * wFactor, outerCol, coreCol)
                        prevX = wx; prevY = wy; prevZ = wz
                    }
                }

                FxNodeKind.SPHERE_DOME -> {
                    val d = node.dome ?: continue
                    val rad = d.radius * ns
                    val col = FxRgba(d.color.r, d.color.g, d.color.b, (d.color.a * 1.5f * alphaMult).coerceIn(0.2f, 0.9f)).toArgbInt()
                    drawCircle3DGpu(gui, vpMat, vpX, vpY, vpW, vpH, nx, ny, nz, rad, 0, 1.4f, col)
                    drawCircle3DGpu(gui, vpMat, vpX, vpY, vpW, vpH, nx, ny, nz, rad, 1, 1.4f, col)
                    drawCircle3DGpu(gui, vpMat, vpX, vpY, vpW, vpH, nx, ny, nz, rad, 2, 1.4f, col)
                }

                else -> Unit
            }
        }

        // 4) ВСЕ ЧАСТИЦЫ — НАТИВНЫМ GPU BLIT (кристально чёткие, с поворотом!)
        val tiles = SpriteTile.entries
        val pOut = FloatArray(3)
        for (i in 0 until pCount) {
            val f = (pAge[i] / pMaxAge[i]).coerceIn(0f, 1f)
            val worldSize = pSize0[i] + (pSize1[i] - pSize0[i]) * f
            if (worldSize <= 0.005f) continue
            if (!projectScreen(vpMat, vpX, vpY, vpW, vpH, px[i], py[i], pz[i], pOut)) continue

            val r = pR0[i] + (pR1[i] - pR0[i]) * f
            val g = pG0[i] + (pG1[i] - pG0[i]) * f
            val b = pB0[i] + (pB1[i] - pB0[i]) * f
            val a = pA0[i] + (pA1[i] - pA0[i]) * f
            if (a <= 0.01f) continue

            val pxSize = (worldSize * vpH * pOut[2] * 1.3f).coerceIn(3f, 220f)
            val tile = tiles[pTile[i]]
            val argb = FxRgba(r, g, b, a).toArgbInt()

            var angleRad = Math.toRadians(pRot[i].toDouble()).toFloat()
            var wDraw = pxSize
            var hDraw = pxSize
            if (pVelAlign[i]) {
                val p2 = FloatArray(3)
                if (projectScreen(vpMat, vpX, vpY, vpW, vpH, px[i] + pvx[i] * 0.08f, py[i] + pvy[i] * 0.08f, pz[i] + pvz[i] * 0.08f, p2)) {
                    val ddx = p2[0] - pOut[0]; val ddy = p2[1] - pOut[1]
                    if (ddx * ddx + ddy * ddy > 0.25f) {
                        angleRad = atan2(ddy, ddx) - PI.toFloat() * 0.5f
                        hDraw = (pxSize * 2.8f).coerceAtMost(96f)
                    }
                }
            }

            val wi = ceil(wDraw).toInt().coerceAtLeast(2)
            val hi = ceil(hDraw).toInt().coerceAtLeast(2)
            gui.pose().pushMatrix()
            gui.pose().translate(pOut[0], pOut[1])
            if (angleRad != 0f) gui.pose().rotate(angleRad)
            gui.blit(
                RenderPipelines.GUI_TEXTURED,
                ProceduralTextures.atlasLocation,
                -wi / 2, -hi / 2,
                (tile.px + 4).toFloat(), (tile.py + 4).toFloat(),
                wi, hi,
                tile.pw - 8, tile.ph - 8,
                ProceduralTextures.ATLAS_SIZE, ProceduralTextures.ATLAS_SIZE,
                argb
            )
            gui.pose().popMatrix()
        }

        // 5) Гизмо формы выбранного эмиттера + 3D Transform Gizmo (стрелки X/Y/Z)
        gizmoAxes.clear()
        val selNode = selectedNodeId?.let { spec.node(it) }
        if (selNode != null) {
            val nx = spec.timeline.sample(selNode.id, FxAnimProperty.POS_X, t, selNode.position.x)
            val ny = spec.timeline.sample(selNode.id, FxAnimProperty.POS_Y, t, selNode.position.y)
            val nz = spec.timeline.sample(selNode.id, FxAnimProperty.POS_Z, t, selNode.position.z)
            val ns = spec.timeline.sample(selNode.id, FxAnimProperty.SCALE, t, selNode.scale.x).coerceAtLeast(0.05f)

            if (showShapeGizmo && selNode.kind == FxNodeKind.EMITTER && selNode.emitter != null) {
                drawEmitterShapeGizmo(gui, vpMat, vpX, vpY, vpW, vpH, selNode.emitter, nx, ny, nz, ns)
            }
            if (gizmoMode != StudioGizmoMode.NONE) {
                drawTransformGizmo(gui, vpMat, eye, vpX, vpY, vpW, vpH, nx, ny, nz)
            }
        }
    }

    private fun drawTransformGizmo(
        gui: GuiGraphics, vpMat: Matrix4f, eye: Vector3f,
        vpX: Int, vpY: Int, vpW: Int, vpH: Int,
        nx: Float, ny: Float, nz: Float
    ) {
        val origin = FloatArray(3)
        if (!projectScreen(vpMat, vpX, vpY, vpW, vpH, nx, ny, nz, origin)) return

        val dist = sqrt((eye.x - nx) * (eye.x - nx) + (eye.y - ny) * (eye.y - ny) + (eye.z - nz) * (eye.z - nz)).coerceAtLeast(0.3f)
        val axisWorldLen = dist * 0.22f
        val worldPerPx = axisWorldLen / 48f

        val dirs = arrayOf(
            floatArrayOf(1f, 0f, 0f),
            floatArrayOf(0f, 1f, 0f),
            floatArrayOf(0f, 0f, 1f)
        )
        val baseColors = intArrayOf(0xFFF54D47.toInt(), 0xFF7AD455.toInt(), 0xFF4794FA.toInt())
        val hiColors = intArrayOf(0xFFFFB0AC.toInt(), 0xFFCCFFB5.toInt(), 0xFFADD2FF.toInt())
        val labels = arrayOf("X", "Y", "Z")

        val tip = FloatArray(3)
        for (ax in 0 until 3) {
            val dx = dirs[ax][0] * axisWorldLen
            val dy = dirs[ax][1] * axisWorldLen
            val dz = dirs[ax][2] * axisWorldLen
            if (!projectScreen(vpMat, vpX, vpY, vpW, vpH, nx + dx, ny + dy, nz + dz, tip)) continue

            val hot = hoveredGizmoAxis == ax
            val col = if (hot) hiColors[ax] else baseColors[ax]
            val thick = if (hot) 2.8f else 2.0f
            drawLine2D(gui, origin[0], origin[1], tip[0], tip[1], thick, col)

            // Наконечник (стрелка или куб масштаба)
            if (gizmoMode == StudioGizmoMode.SCALE) {
                val hs = if (hot) 4 else 3
                gui.fill(tip[0].roundToInt() - hs, tip[1].roundToInt() - hs, tip[0].roundToInt() + hs, tip[1].roundToInt() + hs, col)
            } else {
                val vx = tip[0] - origin[0]; val vy = tip[1] - origin[1]
                val l = sqrt(vx * vx + vy * vy).coerceAtLeast(1f)
                val ux = vx / l; val uy = vy / l
                val px = -uy; val py = ux
                val bx = tip[0] - ux * 8f; val by = tip[1] - uy * 8f
                drawLine2D(gui, tip[0], tip[1], bx + px * 4f, by + py * 4f, thick, col)
                drawLine2D(gui, tip[0], tip[1], bx - px * 4f, by - py * 4f, thick, col)
                drawLine2D(gui, bx + px * 4f, by + py * 4f, bx - px * 4f, by - py * 4f, 1.5f, col)
            }

            gizmoAxes += GizmoAxisScreen(ax, origin[0], origin[1], tip[0], tip[1], worldPerPx)
            gui.drawString(Minecraft.getInstance().font, labels[ax], tip[0].roundToInt() + 4, tip[1].roundToInt() - 4, col, true)
        }

        // Белый кружок центра
        val ox = origin[0].roundToInt(); val oy = origin[1].roundToInt()
        gui.fill(ox - 3, oy - 3, ox + 3, oy + 3, 0xFFF1F5F9.toInt())
    }

    private fun drawEmitterShapeGizmo(
        gui: GuiGraphics, vpMat: Matrix4f, vpX: Int, vpY: Int, vpW: Int, vpH: Int,
        em: FxEmitterConfig, nx: Float, ny: Float, nz: Float, ns: Float
    ) {
        val rad = em.radius * ns
        val col = 0xD8FACC15.toInt()
        when (em.shape) {
            FxSpawnShape.SPHERE -> {
                drawCircle3DGpu(gui, vpMat, vpX, vpY, vpW, vpH, nx, ny, nz, rad, 0, 1.2f, col)
                drawCircle3DGpu(gui, vpMat, vpX, vpY, vpW, vpH, nx, ny, nz, rad, 1, 1.2f, col)
                drawCircle3DGpu(gui, vpMat, vpX, vpY, vpW, vpH, nx, ny, nz, rad, 2, 1.2f, col)
            }
            FxSpawnShape.DISC, FxSpawnShape.RING -> drawCircle3DGpu(gui, vpMat, vpX, vpY, vpW, vpH, nx, ny, nz, rad, 0, 1.3f, col)
            FxSpawnShape.CONE -> {
                drawCircle3DGpu(gui, vpMat, vpX, vpY, vpW, vpH, nx, ny, nz, rad, 0, 1.3f, col)
                val topR = rad + tan(Math.toRadians(em.coneAngle.toDouble())).toFloat()
                drawCircle3DGpu(gui, vpMat, vpX, vpY, vpW, vpH, nx, ny + 1f, nz, topR, 0, 1.1f, 0x80FACC15.toInt())
            }
            FxSpawnShape.BOX -> {
                val h = rad
                drawLine3DGpu(gui, vpMat, vpX, vpY, vpW, vpH, nx - h, ny - h, nz - h, nx + h, ny - h, nz - h, 1.2f, col)
                drawLine3DGpu(gui, vpMat, vpX, vpY, vpW, vpH, nx + h, ny - h, nz - h, nx + h, ny - h, nz + h, 1.2f, col)
                drawLine3DGpu(gui, vpMat, vpX, vpY, vpW, vpH, nx + h, ny - h, nz + h, nx - h, ny - h, nz + h, 1.2f, col)
                drawLine3DGpu(gui, vpMat, vpX, vpY, vpW, vpH, nx - h, ny - h, nz + h, nx - h, ny - h, nz - h, 1.2f, col)
                drawLine3DGpu(gui, vpMat, vpX, vpY, vpW, vpH, nx - h, ny + h, nz - h, nx + h, ny + h, nz - h, 1.2f, col)
                drawLine3DGpu(gui, vpMat, vpX, vpY, vpW, vpH, nx + h, ny + h, nz - h, nx + h, ny + h, nz + h, 1.2f, col)
                drawLine3DGpu(gui, vpMat, vpX, vpY, vpW, vpH, nx + h, ny + h, nz + h, nx - h, ny + h, nz + h, 1.2f, col)
                drawLine3DGpu(gui, vpMat, vpX, vpY, vpW, vpH, nx - h, ny + h, nz + h, nx - h, ny + h, nz - h, 1.2f, col)
            }
            FxSpawnShape.POINT -> {
                drawLine3DGpu(gui, vpMat, vpX, vpY, vpW, vpH, nx - 0.12f, ny, nz, nx + 0.12f, ny, nz, 1.3f, col)
                drawLine3DGpu(gui, vpMat, vpX, vpY, vpW, vpH, nx, ny - 0.12f, nz, nx, ny + 0.12f, nz, 1.3f, col)
            }
        }
    }

    fun pickGizmoAxis(mx: Float, my: Float): GizmoAxisScreen? {
        var best: GizmoAxisScreen? = null
        var bestDist = 9f
        for (ax in gizmoAxes) {
            val d = pointToSegmentDist(mx, my, ax.ox, ax.oy, ax.tx, ax.ty)
            if (d < bestDist) {
                bestDist = d
                best = ax
            }
        }
        return best
    }

    private fun pointToSegmentDist(px: Float, py: Float, ax: Float, ay: Float, bx: Float, by: Float): Float {
        val abx = bx - ax; val aby = by - ay
        val denom = abx * abx + aby * aby
        val t = if (denom > 1e-4f) (((px - ax) * abx + (py - ay) * aby) / denom).coerceIn(0f, 1f) else 0f
        val dx = px - (ax + abx * t); val dy = py - (ay + aby * t)
        return sqrt(dx * dx + dy * dy)
    }

    private fun projectScreen(
        vp: Matrix4f, vpX: Int, vpY: Int, vpW: Int, vpH: Int,
        x: Float, y: Float, z: Float, out: FloatArray
    ): Boolean {
        val v = vp.transform(Vector4f(x, y, z, 1f))
        if (v.w <= 0.08f) return false
        out[0] = vpX + (v.x / v.w * 0.5f + 0.5f) * vpW
        out[1] = vpY + (0.5f - v.y / v.w * 0.5f) * vpH
        out[2] = 1f / v.w
        return true
    }

    private fun drawLine2D(gui: GuiGraphics, x0: Float, y0: Float, x1: Float, y1: Float, thickness: Float, argb: Int) {
        val dx = x1 - x0; val dy = y1 - y0
        val len = sqrt(dx * dx + dy * dy)
        if (len < 0.5f) return
        val angle = atan2(dy, dx)
        val halfT = (thickness * 0.5f).coerceAtLeast(0.5f)
        gui.pose().pushMatrix()
        gui.pose().translate(x0, y0)
        gui.pose().rotate(angle)
        gui.fill(0, (-halfT).roundToInt().coerceAtMost(0), ceil(len).toInt(), halfT.roundToInt().coerceAtLeast(1), argb)
        gui.pose().popMatrix()
    }

    private fun drawLine3DGpu(
        gui: GuiGraphics, vp: Matrix4f, vpX: Int, vpY: Int, vpW: Int, vpH: Int,
        x0: Float, y0: Float, z0: Float, x1: Float, y1: Float, z1: Float,
        thickness: Float, argb: Int
    ) {
        val a = FloatArray(3); val b = FloatArray(3)
        if (!projectScreen(vp, vpX, vpY, vpW, vpH, x0, y0, z0, a) ||
            !projectScreen(vp, vpX, vpY, vpW, vpH, x1, y1, z1, b)) return
        drawLine2D(gui, a[0], a[1], b[0], b[1], thickness, argb)
    }

    private fun drawCircle3DGpu(
        gui: GuiGraphics, vp: Matrix4f, vpX: Int, vpY: Int, vpW: Int, vpH: Int,
        cx: Float, cy: Float, cz: Float, r: Float, plane: Int, thickness: Float, argb: Int
    ) {
        val segs = 32
        var px0 = 0f; var py0 = 0f; var pz0 = 0f
        for (i in 0..segs) {
            val a = i * 2f * PI.toFloat() / segs
            val u = cos(a) * r; val v = sin(a) * r
            val wx = when (plane) { 0, 1 -> cx + u; else -> cx }
            val wy = when (plane) { 0 -> cy; else -> cy + v }
            val wz = when (plane) { 0 -> cz + v; 1 -> cz; else -> cz + u }
            if (i > 0) drawLine3DGpu(gui, vp, vpX, vpY, vpW, vpH, px0, py0, pz0, wx, wy, wz, thickness, argb)
            px0 = wx; py0 = wy; pz0 = wz
        }
    }

    private fun drawBeamSegGpu(
        gui: GuiGraphics, vp: Matrix4f, vpX: Int, vpY: Int, vpW: Int, vpH: Int,
        x0: Float, y0: Float, z0: Float, x1: Float, y1: Float, z1: Float,
        worldWidth: Float, outerArgb: Int, coreArgb: Int
    ) {
        val a = FloatArray(3); val b = FloatArray(3)
        if (!projectScreen(vp, vpX, vpY, vpW, vpH, x0, y0, z0, a) ||
            !projectScreen(vp, vpX, vpY, vpW, vpH, x1, y1, z1, b)) return
        val dx = b[0] - a[0]; val dy = b[1] - a[1]
        val len = sqrt(dx * dx + dy * dy)
        if (len < 0.5f) return

        val pxW = (worldWidth * vpH * ((a[2] + b[2]) * 0.5f) * 1.4f).coerceIn(3f, 84f)
        val angle = atan2(dy, dx) - PI.toFloat() * 0.5f
        val tile = SpriteTile.BEAM_STRIP
        val wOuter = ceil(pxW).toInt().coerceAtLeast(3)
        val wCore = ceil(pxW * 0.42f).toInt().coerceAtLeast(2)
        val hInt = ceil(len).toInt().coerceAtLeast(2)

        gui.pose().pushMatrix()
        gui.pose().translate(a[0], a[1])
        gui.pose().rotate(angle)
        gui.blit(
            RenderPipelines.GUI_TEXTURED, ProceduralTextures.atlasLocation,
            -wOuter / 2, 0, (tile.px + 4).toFloat(), (tile.py + 4).toFloat(),
            wOuter, hInt, tile.pw - 8, tile.ph - 8, ProceduralTextures.ATLAS_SIZE, ProceduralTextures.ATLAS_SIZE, outerArgb
        )
        gui.blit(
            RenderPipelines.GUI_TEXTURED, ProceduralTextures.atlasLocation,
            -wCore / 2, 0, (tile.px + 4).toFloat(), (tile.py + 4).toFloat(),
            wCore, hInt, tile.pw - 8, tile.ph - 8, ProceduralTextures.ATLAS_SIZE, ProceduralTextures.ATLAS_SIZE, coreArgb
        )
        gui.pose().popMatrix()
    }

    // --- Симуляция частиц и HD растеризация кругов земли ---
    private fun stepSimulation(dt: Float, spec: FxEffectSpec) {
        simTime += dt
        val dur = spec.timeline.duration.coerceAtLeast(0.2f)
        val t = if (spec.timeline.loop) (simTime % dur) else simTime.coerceAtMost(dur)

        for (node in spec.nodes) {
            if (!node.enabled || node.kind != FxNodeKind.EMITTER) continue
            val em = node.emitter ?: continue
            val nx = spec.timeline.sample(node.id, FxAnimProperty.POS_X, t, node.position.x)
            val ny = spec.timeline.sample(node.id, FxAnimProperty.POS_Y, t, node.position.y)
            val nz = spec.timeline.sample(node.id, FxAnimProperty.POS_Z, t, node.position.z)
            val nScale = spec.timeline.sample(node.id, FxAnimProperty.SCALE, t, node.scale.x).coerceAtLeast(0.05f)
            val rateMult = spec.timeline.sample(node.id, FxAnimProperty.RATE, t, 1f).coerceAtLeast(0f)

            if (em.burst > 0 && node.id !in burstDone) {
                burstDone += node.id
                repeat(em.burst.coerceAtMost(140)) { spawnParticle(em, nx, ny, nz, nScale) }
            }
            if (em.rate > 0f && rateMult > 0.01f) {
                val acc = (emitAccum[node.id] ?: 0f) + em.rate * rateMult * dt
                val n = acc.toInt()
                emitAccum[node.id] = acc - n
                repeat(n.coerceAtMost(32)) { spawnParticle(em, nx, ny, nz, nScale) }
            }
        }

        var i = 0
        while (i < pCount) {
            pAge[i] += dt
            if (pAge[i] >= pMaxAge[i]) {
                val last = --pCount
                if (i != last) copyParticle(last, i)
                continue
            }
            pvy[i] -= pGrav[i] * dt
            val damp = exp(-pDrag[i] * dt)
            pvx[i] *= damp; pvy[i] *= damp; pvz[i] *= damp
            if (pNoise[i] > 0.01f) {
                val s = pSeed[i] * 15f + simTime * 2f
                pvx[i] += sin(py[i] * 2.5f + s) * pNoise[i] * dt
                pvz[i] += cos(px[i] * 2.5f + s) * pNoise[i] * dt
            }
            px[i] += pvx[i] * dt
            py[i] += pvy[i] * dt
            pz[i] += pvz[i] * dt
            pRot[i] += pRotSpd[i] * dt
            i++
        }
    }

    private fun spawnParticle(em: FxEmitterConfig, ox: Float, oy: Float, oz: Float, s: Float) {
        if (pCount >= maxParticles) return
        var sx = ox; var sy = oy; var sz = oz
        var dx = 0f; var dy = 1f; var dz = 0f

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
                val r = Random.nextFloat() * em.radius * s
                sx += dx * r; sy += dy * r; sz += dz * r
            }
            FxSpawnShape.DISC -> {
                val th = Random.nextFloat() * 2f * PI.toFloat()
                val r = sqrt(Random.nextFloat()) * em.radius * s
                sx += cos(th) * r; sz += sin(th) * r
            }
            FxSpawnShape.RING -> {
                val th = Random.nextFloat() * 2f * PI.toFloat()
                val r = em.radius * s
                sx += cos(th) * r; sz += sin(th) * r
                dx = cos(th) * 0.4f; dy = 0.9f; dz = sin(th) * 0.4f
            }
            FxSpawnShape.CONE -> {
                val th = Random.nextFloat() * 2f * PI.toFloat()
                val r = Random.nextFloat() * em.radius * s
                sx += cos(th) * r; sz += sin(th) * r
                val sp = tan(Math.toRadians(em.coneAngle.toDouble())).toFloat() * Random.nextFloat()
                dx = cos(th) * sp; dy = 1f; dz = sin(th) * sp
                val len = sqrt(dx * dx + dy * dy + dz * dz).coerceAtLeast(1e-4f)
                dx /= len; dy /= len; dz /= len
            }
            FxSpawnShape.BOX -> {
                val h = em.radius * s
                sx += (Random.nextFloat() * 2f - 1f) * h
                sy += (Random.nextFloat() * 2f - 1f) * h
                sz += (Random.nextFloat() * 2f - 1f) * h
            }
        }

        val idx = pCount++
        val spd = (em.speedMin + (em.speedMax - em.speedMin) * Random.nextFloat()) * s
        val life = (em.lifetimeMin + (em.lifetimeMax - em.lifetimeMin) * Random.nextFloat()).coerceAtLeast(0.05f)
        px[idx] = sx; py[idx] = sy; pz[idx] = sz
        pvx[idx] = dx * spd; pvy[idx] = dy * spd; pvz[idx] = dz * spd
        pAge[idx] = 0f; pMaxAge[idx] = life
        pGrav[idx] = em.gravity; pDrag[idx] = em.drag; pNoise[idx] = em.noiseStrength
        pSize0[idx] = em.sizeStart * s; pSize1[idx] = em.sizeEnd * s
        pRot[idx] = Random.nextFloat() * 360f; pRotSpd[idx] = em.spinSpeed
        pR0[idx] = em.colorStart.r; pG0[idx] = em.colorStart.g; pB0[idx] = em.colorStart.b; pA0[idx] = em.colorStart.a
        pR1[idx] = em.colorEnd.r; pG1[idx] = em.colorEnd.g; pB1[idx] = em.colorEnd.b; pA1[idx] = em.colorEnd.a
        pTile[idx] = em.sprite.ordinal
        pVelAlign[idx] = em.velocityAligned
        pSeed[idx] = Random.nextFloat()
    }

    private fun copyParticle(src: Int, dst: Int) {
        px[dst] = px[src]; py[dst] = py[src]; pz[dst] = pz[src]
        pvx[dst] = pvx[src]; pvy[dst] = pvy[src]; pvz[dst] = pvz[src]
        pAge[dst] = pAge[src]; pMaxAge[dst] = pMaxAge[src]
        pGrav[dst] = pGrav[src]; pDrag[dst] = pDrag[src]; pNoise[dst] = pNoise[src]
        pSize0[dst] = pSize0[src]; pSize1[dst] = pSize1[src]
        pRot[dst] = pRot[src]; pRotSpd[dst] = pRotSpd[src]
        pR0[dst] = pR0[src]; pG0[dst] = pG0[src]; pB0[dst] = pB0[src]; pA0[dst] = pA0[src]
        pR1[dst] = pR1[src]; pG1[dst] = pG1[src]; pB1[dst] = pB1[src]; pA1[dst] = pA1[src]
        pTile[dst] = pTile[src]; pVelAlign[dst] = pVelAlign[src]; pSeed[dst] = pSeed[src]
    }

    private fun projectCircleBuf(vp: Matrix4f, x: Float, y: Float, z: Float, out: FloatArray): Boolean {
        val v = vp.transform(Vector4f(x, y, z, 1f))
        if (v.w <= 0.08f) return false
        out[0] = (v.x / v.w * 0.5f + 0.5f) * CIRCLE_W
        out[1] = (0.5f - v.y / v.w * 0.5f) * CIRCLE_H
        out[2] = 1f / v.w
        return true
    }

    private fun rasterizeGroundQuad(
        vpMat: Matrix4f,
        x0: Float, y0: Float, z0: Float,
        x1: Float, y1: Float, z1: Float,
        x2: Float, y2: Float, z2: Float,
        x3: Float, y3: Float, z3: Float,
        tile: SpriteTile, tr: Float, tg: Float, tb: Float, ta: Float, additive: Boolean
    ) {
        val p0 = FloatArray(3); val p1 = FloatArray(3); val p2 = FloatArray(3); val p3 = FloatArray(3)
        if (!projectCircleBuf(vpMat, x0, y0, z0, p0) || !projectCircleBuf(vpMat, x1, y1, z1, p1) ||
            !projectCircleBuf(vpMat, x2, y2, z2, p2) || !projectCircleBuf(vpMat, x3, y3, z3, p3)) return

        rasterizeTri(p0, p1, p2, tile.u0, tile.v0, tile.u0, tile.v1, tile.u1, tile.v1, tr, tg, tb, ta, additive)
        rasterizeTri(p0, p2, p3, tile.u0, tile.v0, tile.u1, tile.v1, tile.u1, tile.v0, tr, tg, tb, ta, additive)
    }

    private fun rasterizeTri(
        a: FloatArray, b: FloatArray, c: FloatArray,
        ua: Float, va: Float, ub: Float, vb: Float, uc: Float, vc: Float,
        tr: Float, tg: Float, tb: Float, ta: Float, additive: Boolean
    ) {
        val minX = max(0, floor(minOf(a[0], b[0], c[0])).toInt())
        val maxX = min(CIRCLE_W - 1, ceil(maxOf(a[0], b[0], c[0])).toInt())
        val minY = max(0, floor(minOf(a[1], b[1], c[1])).toInt())
        val maxY = min(CIRCLE_H - 1, ceil(maxOf(a[1], b[1], c[1])).toInt())
        if (minX > maxX || minY > maxY) return

        val area = (b[0] - a[0]) * (c[1] - a[1]) - (b[1] - a[1]) * (c[0] - a[0])
        if (abs(area) < 0.25f) return
        val invArea = 1f / area
        val atlas = ProceduralTextures.atlasPixels
        val atlasSize = ProceduralTextures.ATLAS_SIZE

        for (py in minY..maxY) {
            val cy = py + 0.5f
            for (px in minX..maxX) {
                val cx = px + 0.5f
                val w0 = ((b[0] - cx) * (c[1] - cy) - (b[1] - cy) * (c[0] - cx)) * invArea
                val w1 = ((c[0] - cx) * (a[1] - cy) - (c[1] - cy) * (a[0] - cx)) * invArea
                val w2 = 1f - w0 - w1
                if ((w0 < 0f || w1 < 0f || w2 < 0f) && (w0 > 0f || w1 > 0f || w2 > 0f)) continue

                val invW = w0 * a[2] + w1 * b[2] + w2 * c[2]
                if (invW <= 1e-6f) continue
                val u = ((w0 * ua * a[2] + w1 * ub * b[2] + w2 * uc * c[2]) / invW).coerceIn(0f, 0.999f)
                val v = ((w0 * va * a[2] + w1 * vb * b[2] + w2 * vc * c[2]) / invW).coerceIn(0f, 0.999f)

                val tx = (u * atlasSize).toInt().coerceIn(0, atlasSize - 1)
                val ty = (v * atlasSize).toInt().coerceIn(0, atlasSize - 1)
                val texel = atlas[ty * atlasSize + tx]
                val alpha = (((texel ushr 24) and 0xFF) / 255f) * ta
                if (alpha <= 0.01f) continue

                val sr = (((texel ushr 16) and 0xFF) * tr).toInt().coerceIn(0, 255)
                val sg = (((texel ushr 8) and 0xFF) * tg).toInt().coerceIn(0, 255)
                val sb = ((texel and 0xFF) * tb).toInt().coerceIn(0, 255)

                val idx = py * CIRCLE_W + px
                val dst = circleBuf[idx]
                val da = (dst ushr 24) and 0xFF
                val dr = (dst ushr 16) and 0xFF; val dg = (dst ushr 8) and 0xFF; val db = dst and 0xFF
                val na = (da + (alpha * 255).toInt()).coerceIn(0, 255)
                val nr: Int; val ng: Int; val nb: Int
                if (additive) {
                    nr = min(255, dr + (sr * alpha).toInt())
                    ng = min(255, dg + (sg * alpha).toInt())
                    nb = min(255, db + (sb * alpha).toInt())
                } else {
                    val inv = 1f - alpha
                    nr = (dr * inv + sr * alpha).toInt().coerceIn(0, 255)
                    ng = (dg * inv + sg * alpha).toInt().coerceIn(0, 255)
                    nb = (db * inv + sb * alpha).toInt().coerceIn(0, 255)
                }
                circleBuf[idx] = (na shl 24) or (nr shl 16) or (ng shl 8) or nb
            }
        }
    }
}