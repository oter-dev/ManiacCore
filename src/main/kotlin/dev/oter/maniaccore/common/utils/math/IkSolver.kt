package dev.oter.maniaccore.common.utils.math

import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

object IkSolver {

    data class Solution(val joints: List<Vec3f>, val stretch: Float)
    data class TwoBoneOrientations(val upperWorldQuat: Quatf, val lowerHingeXRad: Float)

    private const val EPS = 1e-5f
    private const val FABRIK_ITERS = 14
    private const val FABRIK_TOL = 1e-4f

    fun solve(
        joints: List<Vec3f>,
        goal: Vec3f,
        bendToward: Vec3f? = null,
        bendAxis: Vec3f = Vec3f.X_AXIS,
        maxStretch: Float = 1f,
        restReach: Float = Float.POSITIVE_INFINITY
    ): Solution {
        if (joints.size < 2) return Solution(joints, 1f)

        val lengths = FloatArray(joints.size - 1) { joints[it].distance(joints[it + 1]) }
        val totalLen = lengths.sum()
        val reachLimit = min(totalLen, restReach)
        if (reachLimit < EPS) return Solution(joints, 1f)

        val root = joints.first()
        val distToGoal = root.distance(goal)

        val stretch = if (distToGoal > reachLimit) {
            (distToGoal / reachLimit).coerceAtMost(maxStretch.coerceAtLeast(1f))
        } else 1f

        for (i in lengths.indices) lengths[i] *= stretch

        val clampedGoal = if (distToGoal > reachLimit * stretch && distToGoal > EPS) {
            root + safeDir(root, goal) * (reachLimit * stretch)
        } else {
            goal
        }

        val solved = when (joints.size) {
            2 -> listOf(root, root + safeDir(root, clampedGoal) * lengths[0])
            3 -> solveTwoBone(joints[0], joints[1], joints[2], lengths[0], lengths[1], clampedGoal, bendToward, bendAxis)
            else -> solveFabrik(joints, lengths, clampedGoal, bendToward)
        }
        return Solution(solved, stretch)
    }

    fun solveTwoBone(
        root: Vec3f,
        midRest: Vec3f,
        endRest: Vec3f,
        upperLen: Float,
        lowerLen: Float,
        goal: Vec3f,
        pole: Vec3f?,
        bendAxis: Vec3f = Vec3f.X_AXIS
    ): List<Vec3f> {
        val mid = root + safeDir(root, midRest) * upperLen
        val end = mid + safeDir(midRest, endRest) * lowerLen
        val straightEnd = mid + safeDir(root, mid) * lowerLen

        val hinge = computeHingeAxis(root, mid, end, pole, bendAxis)
        val fromMid = end - mid
        val center = mid + hinge * (hinge dot fromMid)
        val radial = fromMid - hinge * (hinge dot fromMid)
        val radius = radial.length()

        val bentEnd = if (radius < EPS) {
            end
        } else {
            val u = radial / radius
            val v = hinge.cross(u)
            val toRoot = root - center
            val flat = toRoot - hinge * (hinge dot toRoot)
            val spread = flat.length()
            val base = (toRoot dot toRoot) + radius * radius
            val minReach = sqrt((base - 2f * radius * spread).coerceAtLeast(0f))
            val maxReach = sqrt(base + 2f * radius * spread)
            val targetDist = root.distance(goal).coerceIn(
                minReach + EPS,
                (maxReach - EPS).coerceAtLeast(minReach + EPS)
            )
            val facing = atan2(flat dot v, flat dot u)
            val opening = if (spread < EPS) 0f else acos(
                ((base - targetDist * targetDist) / (2f * radius * spread)).coerceIn(-1f, 1f)
            )
            val candA = center + (u * cos(facing + opening) + v * sin(facing + opening)) * radius
            val candB = center + (u * cos(facing - opening) + v * sin(facing - opening)) * radius
            if (pole != null) {
                val scoreA = (candA - straightEnd) dot (pole - mid)
                val scoreB = (candB - straightEnd) dot (pole - mid)
                if (scoreA <= scoreB) candA else candB
            } else {
                if (candA.distance(end) <= candB.distance(end)) candA else candB
            }
        }

        val swing = rotationBetween(bentEnd - root, goal - root)
        var placedMid = root + rotate(mid - root, swing)
        val placedEnd = root + safeDir(root, goal) * root.distance(bentEnd)

        if (pole != null) {
            val aimAxis = safeDir(root, goal)
            val currentPlane = projectPerp(rotate(hinge, swing), aimAxis)
            val desiredPlane = projectPerp((goal - root).cross(pole - root), aimAxis)
            if (currentPlane.length() > EPS && desiredPlane.length() > EPS) {
                val align = rotationBetween(currentPlane, desiredPlane)
                placedMid = root + rotate(placedMid - root, align)
            }
        }
        return listOf(root, placedMid, placedEnd)
    }

    fun bakeTwoBoneOrientations(
        root: Vec3f,
        mid: Vec3f,
        end: Vec3f,
        pole: Vec3f,
        isLeg: Boolean
    ): TwoBoneOrientations {
        val dirUpper = safeDir(root, mid)
        val dirLower = safeDir(mid, end)

        val rawHinge = if (isLeg) dirUpper.cross(dirLower) else dirLower.cross(dirUpper)
        val hingeAxis = if (rawHinge.sqrLength() > 1e-6f) {
            rawHinge.normed()
        } else {
            val span = end - root
            val toPole = pole - root
            val fallback = if (isLeg) toPole.cross(span) else span.cross(toPole)
            if (fallback.sqrLength() > 1e-6f) fallback.normed() else Vec3f.X_AXIS
        }

        val axisY = dirUpper
        val axisX = projectPerp(hingeAxis, axisY).let {
            if (it.sqrLength() > 1e-6f) it.normed() else Vec3f.X_AXIS
        }
        val axisZ = axisX.cross(axisY).normed()

        val upperWorld = Quatf.fromBasis(axisX, axisY, axisZ)
        val bendMagnitude = acos((dirUpper dot dirLower).coerceIn(-1f, 1f))
        val signedBend = if (isLeg) bendMagnitude else -bendMagnitude
        return TwoBoneOrientations(upperWorld, signedBend)
    }

    private fun solveFabrik(joints: List<Vec3f>, lengths: FloatArray, goal: Vec3f, pole: Vec3f?): List<Vec3f> {
        val pts = Array(joints.size) { MutableVec3f(joints[it]) }
        val root = Vec3f(joints.first())
        val last = pts.lastIndex

        if (root.distance(goal) >= lengths.sum()) {
            val along = safeDir(root, goal)
            for (i in 1..last) pts[i].set(pts[i - 1] + along * lengths[i - 1])
            return pts.toList()
        }

        repeat(FABRIK_ITERS) {
            pts[last].set(goal)
            for (i in last - 1 downTo 0) {
                pts[i].set(pts[i + 1] + safeDir(pts[i + 1], pts[i]) * lengths[i])
            }
            pts[0].set(root)
            for (i in 1..last) {
                pts[i].set(pts[i - 1] + safeDir(pts[i - 1], pts[i]) * lengths[i - 1])
            }
            if (pts[last].distance(goal) < FABRIK_TOL) return@repeat
        }

        if (pole != null) {
            for (i in 1 until last) {
                val axis = pts[i + 1] - pts[i - 1]
                if (axis.length() < EPS) continue
                val cur = projectPerp(pts[i] - pts[i - 1], axis)
                val want = projectPerp(pole - pts[i - 1], axis)
                if (cur.length() > EPS && want.length() > EPS) {
                    val turn = rotationBetween(cur, want)
                    pts[i].set(pts[i - 1] + rotate(pts[i] - pts[i - 1], turn))
                }
            }
        }
        return pts.toList()
    }

    private fun computeHingeAxis(root: Vec3f, mid: Vec3f, end: Vec3f, pole: Vec3f?, bendAxis: Vec3f): Vec3f {
        val reach = end - root
        if (pole != null) {
            val c = reach.cross(pole - root)
            if (c.length() > EPS) return c.normed()
        }
        val selfBend = (mid - root).cross(end - mid)
        if (selfBend.length() > EPS) return selfBend.normed()
        if (bendAxis.length() > EPS) return bendAxis.normed()
        return perpendicular(safeDir(root, end))
    }

    fun rotationBetween(from: Vec3f, to: Vec3f): Quatf {
        if (from.length() < EPS || to.length() < EPS) return Quatf.IDENTITY
        val s = from.normed()
        val e = to.normed()
        val cosAngle = s dot e
        if (cosAngle > 1f - EPS) return Quatf.IDENTITY
        if (cosAngle < -1f + EPS) {
            val ortho = perpendicular(s)
            return Quatf(ortho.x, ortho.y, ortho.z, 0f).normalized()
        }
        val axis = s.cross(e)
        return Quatf(axis.x, axis.y, axis.z, 1f + cosAngle).normalized()
    }

    fun rotate(v: Vec3f, q: Quatf): Vec3f = q.rotateVec(v)

    private fun safeDir(from: Vec3f, to: Vec3f): Vec3f {
        val d = to - from
        return if (d.length() < EPS) Vec3f.Y_AXIS else d.normed()
    }

    private fun projectPerp(v: Vec3f, axis: Vec3f): Vec3f {
        val unit = axis.normed()
        return v - unit * (v dot unit)
    }

    private fun perpendicular(axis: Vec3f): Vec3f {
        val other = if (abs(axis.x) < 0.9f) Vec3f.X_AXIS else Vec3f.Y_AXIS
        return axis.cross(other).normed()
    }
}