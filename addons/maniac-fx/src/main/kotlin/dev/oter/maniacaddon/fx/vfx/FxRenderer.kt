package dev.oter.maniacaddon.fx.render

import com.mojang.blaze3d.systems.RenderSystem
import com.mojang.blaze3d.vertex.VertexConsumer
import dev.oter.maniacaddon.fx.opt.AdaptiveFpsGovernor
import dev.oter.maniacaddon.fx.opt.FxProfilerHud
import dev.oter.maniacaddon.fx.opt.VanillaOptimizer
import dev.oter.maniacaddon.fx.vfx.FxManager
import net.minecraft.client.Minecraft
import net.minecraft.client.renderer.LightTexture
import net.minecraft.client.renderer.RenderType
import net.minecraft.client.renderer.texture.OverlayTexture
import net.minecraft.world.phys.AABB
import net.neoforged.bus.api.SubscribeEvent
import net.neoforged.neoforge.client.event.ClientTickEvent
import net.neoforged.neoforge.client.event.RenderGuiEvent
import net.neoforged.neoforge.client.event.RenderLevelStageEvent
import net.neoforged.neoforge.client.event.ViewportEvent
import org.joml.Matrix4f
import org.joml.Vector3f
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

inline fun VertexConsumer.fxVertex(
    pose: Matrix4f,
    x: Float, y: Float, z: Float,
    u: Float, v: Float,
    r: Float, g: Float, b: Float, a: Float,
    premultiplyAlpha: Boolean
) {
    val cr = if (premultiplyAlpha) r * a else r
    val cg = if (premultiplyAlpha) g * a else g
    val cb = if (premultiplyAlpha) b * a else b
    addVertex(pose, x, y, z)
        .setColor(cr.coerceIn(0f, 1f), cg.coerceIn(0f, 1f), cb.coerceIn(0f, 1f), a.coerceIn(0f, 1f))
        .setUv(u, v)
        .setOverlay(OverlayTexture.NO_OVERLAY)
        .setLight(LightTexture.FULL_BRIGHT)
        .setNormal(0f, 1f, 0f)
}

object FxRenderer {
    val camRight = Vector3f(1f, 0f, 0f)
    val camUp = Vector3f(0f, 1f, 0f)
    private val camForward = Vector3f(0f, 0f, -1f)

    @SubscribeEvent
    fun onClientTick(event: ClientTickEvent.Post) {
        val mc = Minecraft.getInstance()
        if (mc.isPaused || mc.level == null) return
        FxManager.tick(0.05f)
        VanillaOptimizer.tick()
    }

    @SubscribeEvent
    fun onCameraAngles(event: ViewportEvent.ComputeCameraAngles) {
        val (yawOff, pitchOff) = FxManager.getShakeOffsetAngles()
        if (yawOff != 0f || pitchOff != 0f) {
            event.yaw = event.yaw + yawOff
            event.pitch = event.pitch + pitchOff
        }
    }

    @SubscribeEvent
    fun onRenderGui(event: RenderGuiEvent.Post) {
        AdaptiveFpsGovernor.recordFrame()
        FxManager.renderScreenImpulse(event.guiGraphics)
        FxProfilerHud.render(event.guiGraphics)
    }

    @SubscribeEvent
    fun onRenderLevel(event: RenderLevelStageEvent.AfterParticles) {
        if (FxManager.activeCount == 0 && ParticlePool.count == 0 && TrailPool.activeCount == 0) return

        val mc = Minecraft.getInstance()
        ProceduralTextures.init()

        val camState = event.levelRenderState.cameraRenderState
        val camPos = if (camState.initialized) camState.pos else mc.gameRenderer.mainCamera.position()
        val camRot = if (camState.initialized) camState.orientation else mc.gameRenderer.mainCamera.rotation()

        val camX = camPos.x
        val camY = camPos.y
        val camZ = camPos.z
        val partialTick = mc.deltaTracker.getGameTimeDeltaPartialTick(false)

        camRight.set(1f, 0f, 0f).rotate(camRot)
        camUp.set(0f, 1f, 0f).rotate(camRot)
        camForward.set(0f, 0f, -1f).rotate(camRot)

        // Автоопределение: применена ли modelViewMatrix уже на стеке RenderSystem в 1.21.10
        val currentMv = RenderSystem.getModelViewMatrix()
        val pose: Matrix4f = if (currentMv.equals(event.modelViewMatrix, 1e-4f)) {
            event.poseStack.last().pose()
        } else {
            event.modelViewMatrix
        }

        val bufferSource = mc.renderBuffers().bufferSource()

        // --- ПРОХОД 1: Обычный Alpha Blend (ядро портала, дым) ---
        val alphaRt = RenderType.entityTranslucent(ProceduralTextures.atlasLocation)
        val alphaVc = bufferSource.getBuffer(alphaRt)
        FxManager.forEachVisible(camX, camY, camZ, { box -> isInViewCone(box, camX, camY, camZ) }) { fx ->
            fx.emitAlphaGeometry(alphaVc, pose, camX, camY, camZ)
        }
        FxManager.forEachVisibleCustom(camX, camY, camZ, { box -> isInViewCone(box, camX, camY, camZ) }) { fx ->
            fx.emitGeometry(alphaVc, pose, camX, camY, camZ, additivePass = false)
        }
        emitPoolParticles(alphaVc, pose, camX, camY, camZ, partialTick, additivePass = false)
        TrailPool.emitAll(alphaVc, pose, camX, camY, camZ, isAdditivePass = false)
        bufferSource.endBatch(alphaRt)

        // --- ПРОХОД 2: Additive Glow (светящиеся круги, руны, вихрь, молнии, искры) ---
        val addRt = RenderType.eyes(ProceduralTextures.atlasLocation)
        val addVc = bufferSource.getBuffer(addRt)
        FxManager.forEachVisible(camX, camY, camZ, { box -> isInViewCone(box, camX, camY, camZ) }) { fx ->
            fx.emitAdditiveGeometry(addVc, pose, camX, camY, camZ)
        }
        FxManager.forEachVisibleCustom(camX, camY, camZ, { box -> isInViewCone(box, camX, camY, camZ) }) { fx ->
            fx.emitGeometry(addVc, pose, camX, camY, camZ, additivePass = true)
        }
        emitPoolParticles(addVc, pose, camX, camY, camZ, partialTick, additivePass = true)
        TrailPool.emitAll(addVc, pose, camX, camY, camZ, isAdditivePass = true)
        bufferSource.endBatch(addRt)
    }

    private fun isInViewCone(box: AABB, camX: Double, camY: Double, camZ: Double): Boolean {
        val cx = (box.minX + box.maxX) * 0.5 - camX
        val cy = (box.minY + box.maxY) * 0.5 - camY
        val cz = (box.minZ + box.maxZ) * 0.5 - camZ
        val radius = ((box.maxX - box.minX) * 0.5).coerceAtLeast(1.0)
        val distSq = cx * cx + cy * cy + cz * cz
        if (distSq <= radius * radius * 2.5) return true
        val invDist = 1.0 / sqrt(distSq)
        val dot = (cx * camForward.x + cy * camForward.y + cz * camForward.z) * invDist
        return dot > -0.35
    }

    private fun emitPoolParticles(
        vc: VertexConsumer,
        pose: Matrix4f,
        camX: Double, camY: Double, camZ: Double,
        partialTick: Float,
        additivePass: Boolean
    ) {
        val tiles = SpriteTile.entries
        val cnt = ParticlePool.count

        for (i in 0 until cnt) {
            val f = ParticlePool.flags[i]
            val isAdd = (f and ParticlePool.FLAG_ADDITIVE) != 0
            if (isAdd != additivePass) continue

            val t = (ParticlePool.age[i] / ParticlePool.maxAge[i]).coerceIn(0f, 1f)
            val halfSize = (ParticlePool.sizeStart[i] + (ParticlePool.sizeEnd[i] - ParticlePool.sizeStart[i]) * t) * 0.5f
            if (halfSize <= 0.001f) continue

            val wx = ((ParticlePool.prevPx[i] + (ParticlePool.px[i] - ParticlePool.prevPx[i]) * partialTick) - camX).toFloat()
            val wy = ((ParticlePool.prevPy[i] + (ParticlePool.py[i] - ParticlePool.prevPy[i]) * partialTick) - camY).toFloat()
            val wz = ((ParticlePool.prevPz[i] + (ParticlePool.pz[i] - ParticlePool.prevPz[i]) * partialTick) - camZ).toFloat()

            val lut = ParticlePool.lutId[i]
            val r: Float; val g: Float; val b: Float; val a: Float
            if (lut >= 0) {
                val c = LutRegistry.get(lut)
                r = c.red(t); g = c.green(t); b = c.blue(t); a = c.alpha(t)
            } else {
                r = ParticlePool.cr[i]; g = ParticlePool.cg[i]; b = ParticlePool.cb[i]
                a = ParticlePool.ca[i] * (1f - t * t)
            }
            if (a <= 0.01f) continue

            val tile = tiles[ParticlePool.tileId[i]]

            if ((f and ParticlePool.FLAG_VELOCITY_ALIGNED) != 0) {
                val vx = ParticlePool.vx[i]
                val vy = ParticlePool.vy[i]
                val vz = ParticlePool.vz[i]
                val spd = sqrt(vx * vx + vy * vy + vz * vz)
                if (spd > 0.05f) {
                    val stretch = (1.5f + spd * 0.25f).coerceAtMost(4.5f)
                    val dx = vx / spd; val dy = vy / spd; val dz = vz / spd
                    var sx = dy * (-wz) - dz * (-wy)
                    var sy = dz * (-wx) - dx * (-wz)
                    var sz = dx * (-wy) - dy * (-wx)
                    val sLen = sqrt(sx * sx + sy * sy + sz * sz).coerceAtLeast(1e-5f)
                    sx = sx / sLen * halfSize
                    sy = sy / sLen * halfSize
                    sz = sz / sLen * halfSize
                    val lx = dx * halfSize * stretch
                    val ly = dy * halfSize * stretch
                    val lz = dz * halfSize * stretch

                    vc.fxVertex(pose, wx - sx - lx, wy - sy - ly, wz - sz - lz, tile.u0, tile.v1, r, g, b, a, additivePass)
                    vc.fxVertex(pose, wx + sx - lx, wy + sy - ly, wz + sz - lz, tile.u1, tile.v1, r, g, b, a, additivePass)
                    vc.fxVertex(pose, wx + sx + lx, wy + sy + ly, wz + sz + lz, tile.u1, tile.v0, r, g, b, a, additivePass)
                    vc.fxVertex(pose, wx - sx + lx, wy - sy + ly, wz - sz + lz, tile.u0, tile.v0, r, g, b, a, additivePass)
                    continue
                }
            }

            val rad = Math.toRadians(ParticlePool.rot[i].toDouble()).toFloat()
            val c = cos(rad) * halfSize
            val s = sin(rad) * halfSize
            val rx = camRight.x * c + camUp.x * s
            val ry = camRight.y * c + camUp.y * s
            val rz = camRight.z * c + camUp.z * s
            val ux = -camRight.x * s + camUp.x * c
            val uy = -camRight.y * s + camUp.y * c
            val uz = -camRight.z * s + camUp.z * c

            vc.fxVertex(pose, wx - rx - ux, wy - ry - uy, wz - rz - uz, tile.u0, tile.v1, r, g, b, a, additivePass)
            vc.fxVertex(pose, wx + rx - ux, wy + ry - uy, wz + rz - uz, tile.u1, tile.v1, r, g, b, a, additivePass)
            vc.fxVertex(pose, wx + rx + ux, wy + ry + uy, wz + rz + uz, tile.u1, tile.v0, r, g, b, a, additivePass)
            vc.fxVertex(pose, wx - rx + ux, wy - ry + uy, wz - rz + uz, tile.u0, tile.v0, r, g, b, a, additivePass)
        }
    }
}