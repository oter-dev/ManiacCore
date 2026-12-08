package dev.oter.maniaccore.kinematics

import dev.oter.maniaccore.animation.MutableThirdPersonPoseSnapshot
import kotlin.math.sqrt

enum class KinJoint(val parent: KinJoint?) {
    PELVIS(null),
    LUMBAR_SPINE(PELVIS),
    CHEST(LUMBAR_SPINE),
    NECK(CHEST),
    HEAD(NECK),

    RIGHT_CLAVICLE(CHEST),
    RIGHT_UPPER_ARM(RIGHT_CLAVICLE),
    RIGHT_FOREARM(RIGHT_UPPER_ARM),

    LEFT_CLAVICLE(CHEST),
    LEFT_UPPER_ARM(LEFT_CLAVICLE),
    LEFT_FOREARM(LEFT_UPPER_ARM),

    RIGHT_THIGH(PELVIS),
    RIGHT_SHIN(RIGHT_THIGH),

    LEFT_THIGH(PELVIS),
    LEFT_SHIN(LEFT_THIGH)
}

/**
 * Единый SoA-буфер скелета (0 аллокаций на кадр).
 * Вычисляет и локальные, и мировые трансформации суставов за 1 проход.
 */
class SkeletonPoseBuffer {

    companion object {
        val JOINT_COUNT = KinJoint.entries.size
    }

    // Локальные кватернионы [x, y, z, w] * 15
    val localQuat = FloatArray(JOINT_COUNT * 4)
    // Мировые кватернионы (в пространстве модели) [x, y, z, w] * 15
    val worldQuat = FloatArray(JOINT_COUNT * 4)
    // Мировые позиции пивотов суставов (в пикселях модели) [x, y, z] * 15
    val worldPosPx = FloatArray(JOINT_COUNT * 3)

    // Локальные смещения суставов от родителя (базовые пивоты)
    private val localOffsetPx = FloatArray(JOINT_COUNT * 3)
    private val scratchVec = FloatArray(3)
    private val scratchEuler = FloatArray(3)
    private val scratchQuat = FloatArray(4)

    val ikSolver = ZeroAllocTwoBoneIk()

    init {
        resetPose(waistX = 0f, waistY = 12f, waistZ = 0f)
    }

    fun resetPose(waistX: Float = 0f, waistY: Float = 12f, waistZ: Float = 0f) {
        for (i in 0 until JOINT_COUNT) {
            val q = i * 4
            localQuat[q] = 0f; localQuat[q + 1] = 0f; localQuat[q + 2] = 0f; localQuat[q + 3] = 1f
            worldQuat[q] = 0f; worldQuat[q + 1] = 0f; worldQuat[q + 2] = 0f; worldQuat[q + 3] = 1f
        }
        setOffset(KinJoint.PELVIS, waistX, waistY, waistZ)
        setOffset(KinJoint.LUMBAR_SPINE, 0f, 0f, 0f)
        setOffset(KinJoint.CHEST, 0f, -6f, 0f)
        setOffset(KinJoint.NECK, 0f, -6f, 0f)
        setOffset(KinJoint.HEAD, 0f, 0f, 0f)

        setOffset(KinJoint.RIGHT_CLAVICLE, -2f, -4f, 0f)
        setOffset(KinJoint.RIGHT_UPPER_ARM, -3f, 0f, 0f)
        setOffset(KinJoint.RIGHT_FOREARM, 0f, 4f, -0.5f)

        setOffset(KinJoint.LEFT_CLAVICLE, 2f, -4f, 0f)
        setOffset(KinJoint.LEFT_UPPER_ARM, 3f, 0f, 0f)
        setOffset(KinJoint.LEFT_FOREARM, 0f, 4f, -0.5f)

        setOffset(KinJoint.RIGHT_THIGH, -1.9f, 0f, 0f)
        setOffset(KinJoint.RIGHT_SHIN, 0f, 6f, 0.5f)

        setOffset(KinJoint.LEFT_THIGH, 1.9f, 0f, 0f)
        setOffset(KinJoint.LEFT_SHIN, 0f, 6f, 0.5f)
    }

    fun setOffset(joint: KinJoint, x: Float, y: Float, z: Float) {
        val p = joint.ordinal * 3
        localOffsetPx[p] = x; localOffsetPx[p + 1] = y; localOffsetPx[p + 2] = z
    }

    fun setLocalEulerDeg(joint: KinJoint, rxDeg: Float, ryDeg: Float, rzDeg: Float) {
        FlatMath.setQuatFromEulerYXZDeg(localQuat, joint.ordinal * 4, rxDeg, ryDeg, rzDeg)
    }

    fun setLocalHingeXRad(joint: KinJoint, angleRad: Float) {
        FlatMath.setQuatFromAxisAngleX(localQuat, joint.ordinal * 4, angleRad)
    }

    /** Устанавливает сустав так, чтобы его мировой кватернион совпал с целевым (удобно после IK). */
    fun setLocalFromWorldQuat(joint: KinJoint, targetWorldQ: FloatArray, targetOff: Int, alpha: Float = 1f) {
        val parent = joint.parent
        val qOff = joint.ordinal * 4
        if (parent == null) {
            if (alpha >= 1f) {
                System.arraycopy(targetWorldQ, targetOff, localQuat, qOff, 4)
            } else {
                FlatMath.slerpQuatInPlace(localQuat, qOff, targetWorldQ, targetOff, alpha)
            }
            return
        }
        FlatMath.mulConjLeft(worldQuat, parent.ordinal * 4, targetWorldQ, targetOff, scratchQuat, 0)
        FlatMath.slerpQuatInPlace(localQuat, qOff, scratchQuat, 0, alpha)
    }

    fun computeWorldTransforms() {
        for (j in KinJoint.entries) {
            val idx = j.ordinal
            val qOff = idx * 4
            val pOff = idx * 3
            val parent = j.parent

            if (parent == null) {
                System.arraycopy(localQuat, qOff, worldQuat, qOff, 4)
                worldPosPx[pOff] = localOffsetPx[pOff]
                worldPosPx[pOff + 1] = localOffsetPx[pOff + 1]
                worldPosPx[pOff + 2] = localOffsetPx[pOff + 2]
            } else {
                val pIdx = parent.ordinal
                val pqOff = pIdx * 4
                val ppOff = pIdx * 3
                FlatMath.mulQuat(worldQuat, pqOff, localQuat, qOff, worldQuat, qOff)
                FlatMath.rotateVec(
                    worldQuat, pqOff,
                    localOffsetPx[pOff], localOffsetPx[pOff + 1], localOffsetPx[pOff + 2],
                    scratchVec, 0
                )
                worldPosPx[pOff] = worldPosPx[ppOff] + scratchVec[0]
                worldPosPx[pOff + 1] = worldPosPx[ppOff + 1] + scratchVec[1]
                worldPosPx[pOff + 2] = worldPosPx[ppOff + 2] + scratchVec[2]
            }
        }
    }

    /**
     * Записывает позу в переиспользуемый MutableThirdPersonPoseSnapshot.
     * Торс ориентируется по прямой от таза (PELVIS) к основанию шеи (NECK) с подгонкой длины хорды
     * по Y, чтобы при сильном сгибании спины не было расслоения у шеи и таза.
     */
    fun exportToSnapshot(
        out: MutableThirdPersonPoseSnapshot,
        torsoScaleX: Float = 1f,
        torsoScaleY: Float = 1f,
        torsoScaleZ: Float = 1f
    ) {
        val pelP = KinJoint.PELVIS.ordinal * 3
        val neckP = KinJoint.NECK.ordinal * 3
        val dxB = worldPosPx[neckP] - worldPosPx[pelP]
        val dyB = worldPosPx[neckP + 1] - worldPosPx[pelP + 1]
        val dzB = worldPosPx[neckP + 2] - worldPosPx[pelP + 2]
        val chordLen = sqrt(dxB * dxB + dyB * dyB + dzB * dzB).coerceIn(10.5f, 12.4f)
        val seamScaleY = torsoScaleY * (chordLen / 12.0f)

        System.arraycopy(worldQuat, KinJoint.LUMBAR_SPINE.ordinal * 4, scratchQuat, 0, 4)
        FlatMath.slerpQuatInPlace(scratchQuat, 0, worldQuat, KinJoint.CHEST.ordinal * 4, 0.5f)
        FlatMath.quatToEulerZYXRad(scratchQuat, 0, scratchEuler, 0)
        out.body.set(
            worldPosPx[neckP], worldPosPx[neckP + 1], worldPosPx[neckP + 2],
            scratchEuler[0], scratchEuler[1], scratchEuler[2],
            torsoScaleX, seamScaleY, torsoScaleZ
        )

        exportWorldPart(KinJoint.HEAD, out.head)
        exportWorldPart(KinJoint.RIGHT_UPPER_ARM, out.rightUpperArm)
        exportLocalPart(KinJoint.RIGHT_FOREARM, out.rightForearm)
        exportWorldPart(KinJoint.LEFT_UPPER_ARM, out.leftUpperArm)
        exportLocalPart(KinJoint.LEFT_FOREARM, out.leftForearm)
        exportWorldPart(KinJoint.RIGHT_THIGH, out.rightThigh)
        exportLocalPart(KinJoint.RIGHT_SHIN, out.rightShin)
        exportWorldPart(KinJoint.LEFT_THIGH, out.leftThigh)
        exportLocalPart(KinJoint.LEFT_SHIN, out.leftShin)
    }

    private fun exportWorldPart(joint: KinJoint, target: MutableThirdPersonPoseSnapshot.MutablePart) {
        val p = joint.ordinal * 3
        FlatMath.quatToEulerZYXRad(worldQuat, joint.ordinal * 4, scratchEuler, 0)
        target.set(
            worldPosPx[p], worldPosPx[p + 1], worldPosPx[p + 2],
            scratchEuler[0], scratchEuler[1], scratchEuler[2],
            1f, 1f, 1f
        )
    }

    private fun exportLocalPart(joint: KinJoint, target: MutableThirdPersonPoseSnapshot.MutablePart) {
        val p = joint.ordinal * 3
        FlatMath.quatToEulerZYXRad(localQuat, joint.ordinal * 4, scratchEuler, 0)
        target.set(
            localOffsetPx[p], localOffsetPx[p + 1], localOffsetPx[p + 2],
            scratchEuler[0], scratchEuler[1], scratchEuler[2],
            1f, 1f, 1f
        )
    }
}

/**
 * Мировой якорь стопы для истинного Foot Locking (0 скольжения в фазе опоры).
 */
class WorldFootAnchor {
    var locked: Boolean = false; private set
    var lockWeight: Float = 0f; private set
    var anchorX: Double = 0.0
    var anchorY: Double = 0.0
    var anchorZ: Double = 0.0

    fun update(desiredWeight: Float, contactX: Double, contactY: Double, contactZ: Double, dt: Float) {
        val w = desiredWeight.coerceIn(0f, 1f)
        if (!locked && w > 0.35f) {
            locked = true
            anchorX = contactX
            anchorY = contactY
            anchorZ = contactZ
        } else if (locked) {
            if (w < 0.12f) {
                locked = false
            } else {
                anchorY = MotionCurves.damp(anchorY.toFloat(), contactY.toFloat(), 24f, dt).toDouble()
            }
        }
        lockWeight = MotionCurves.damp(lockWeight, if (locked) w else 0f, 28f, dt)
    }

    fun clampReachXZ(hipX: Double, hipZ: Double, maxReachBlocks: Double) {
        if (!locked) return
        val dx = anchorX - hipX
        val dz = anchorZ - hipZ
        val sq = dx * dx + dz * dz
        val maxSq = maxReachBlocks * maxReachBlocks
        if (sq > maxSq && sq > 1e-8) {
            val s = maxReachBlocks / sqrt(sq)
            anchorX = hipX + dx * s
            anchorZ = hipZ + dz * s
        }
    }
}

/**
 * Лёгкий Verlet-решатель цепей (плащи, волосы, ремни, подвесы) с выталкиванием из сферических коллайдеров тела.
 */
class VerletChain(val nodeCount: Int, val segmentLenPx: Float) {
    val px = FloatArray(nodeCount)
    val py = FloatArray(nodeCount)
    val pz = FloatArray(nodeCount)
    private val prevX = FloatArray(nodeCount)
    private val prevY = FloatArray(nodeCount)
    private val prevZ = FloatArray(nodeCount)

    fun resetAt(rootX: Float, rootY: Float, rootZ: Float) {
        for (i in 0 until nodeCount) {
            px[i] = rootX; py[i] = rootY + i * segmentLenPx; pz[i] = rootZ
            prevX[i] = px[i]; prevY[i] = py[i]; prevZ[i] = pz[i]
        }
    }

    fun step(
        rootX: Float, rootY: Float, rootZ: Float,
        velLocalX: Float, velLocalY: Float, velLocalZ: Float,
        dt: Float,
        bodySphereX: Float, bodySphereY: Float, bodySphereZ: Float, bodyRadiusPx: Float
    ) {
        val clampedDt = dt.coerceIn(0.001f, 0.035f)
        val dtSq = clampedDt * clampedDt
        val damping = 0.94f

        px[0] = rootX; py[0] = rootY; pz[0] = rootZ
        for (i in 1 until nodeCount) {
            val vx = (px[i] - prevX[i]) * damping - velLocalX * clampedDt * 0.45f
            val vy = (py[i] - prevY[i]) * damping - velLocalY * clampedDt * 0.45f
            val vz = (pz[i] - prevZ[i]) * damping - velLocalZ * clampedDt * 0.45f
            prevX[i] = px[i]; prevY[i] = py[i]; prevZ[i] = pz[i]
            // Гравитация вниз (+Y в пространстве модели)
            px[i] += vx
            py[i] += vy + 180f * dtSq
            pz[i] += vz
        }

        // Ограничение длины сегментов + коллизия с телом (3 итерации без аллокаций)
        val rSq = bodyRadiusPx * bodyRadiusPx
        repeat(3) {
            px[0] = rootX; py[0] = rootY; pz[0] = rootZ
            for (i in 0 until nodeCount - 1) {
                val dx = px[i + 1] - px[i]
                val dy = py[i + 1] - py[i]
                val dz = pz[i + 1] - pz[i]
                val dist = sqrt(dx * dx + dy * dy + dz * dz).coerceAtLeast(1e-5f)
                val diff = (dist - segmentLenPx) / dist
                if (i == 0) {
                    px[i + 1] -= dx * diff; py[i + 1] -= dy * diff; pz[i + 1] -= dz * diff
                } else {
                    val h = diff * 0.5f
                    px[i] += dx * h; py[i] += dy * h; pz[i] += dz * h
                    px[i + 1] -= dx * h; py[i + 1] -= dy * h; pz[i + 1] -= dz * h
                }
            }
            for (i in 1 until nodeCount) {
                val cx = px[i] - bodySphereX
                val cy = py[i] - bodySphereY
                val cz = pz[i] - bodySphereZ
                val dSq = cx * cx + cy * cy + cz * cz
                if (dSq < rSq && dSq > 1e-6f) {
                    val push = bodyRadiusPx / sqrt(dSq)
                    px[i] = bodySphereX + cx * push
                    py[i] = bodySphereY + cy * push
                    pz[i] = bodySphereZ + cz * push
                }
            }
        }
    }
}