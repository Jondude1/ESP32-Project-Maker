package com.jondude.esp32projectmaker.ui

import com.jondude.esp32projectmaker.model.AssemblySpec
import com.jondude.esp32projectmaker.model.JointSpec
import kotlin.math.cos
import kotlin.math.sin

/** Solved pose of one joint's segment. Coordinates are side-view mm, y DOWN, root at the origin. */
data class JointPose(
    val jointId: String,
    /** Segment START (the joint pivot). */
    val xMm: Float,
    val yMm: Float,
    /** Drawn direction of the segment, degrees (0 = +x, +90 = down). */
    val directionDeg: Double,
    /** Live servo angle, or null when the bus has no signal for the servo (pose uses neutral). */
    val servoDeg: Double?,
    /** Segment END. */
    val tipXMm: Float = xMm,
    val tipYMm: Float = yMm
)

private fun delta(j: JointSpec, angles: Map<String, Double>): Double =
    if (j.yawAxis) 0.0 else ((angles[j.servoInstanceId] ?: j.neutralServoDeg) - j.neutralServoDeg) * j.sign

/** Forward kinematics for [spec] (semantics: see [JointSpec]). Output order follows [AssemblySpec.joints]. */
fun computeArmPoses(spec: AssemblySpec, servoAngles: Map<String, Double>): List<JointPose> {
    val byId = spec.joints.associateBy { it.jointId }
    val cache = HashMap<String, JointPose>()
    fun solve(j: JointSpec, depth: Int = 0): JointPose {
        cache[j.jointId]?.let { return it }
        val parent = j.parentJointId?.let { byId[it] }?.takeIf { depth < spec.joints.size }
        val pp = parent?.let { solve(it, depth + 1) }
        // Ancestor chain deltas = parent's direction minus parent's rest direction.
        val inherited = if (parent != null && pp != null) pp.directionDeg - parent.restDirectionDeg else 0.0
        val dir = j.restDirectionDeg + inherited + delta(j, servoAngles)
        val sx = pp?.tipXMm ?: 0f
        val sy = pp?.tipYMm ?: 0f
        val rad = Math.toRadians(dir)
        val pose = JointPose(
            jointId = j.jointId, xMm = sx, yMm = sy, directionDeg = dir,
            servoDeg = servoAngles[j.servoInstanceId],
            tipXMm = sx + (cos(rad) * j.linkLengthMm).toFloat(),
            tipYMm = sy + (sin(rad) * j.linkLengthMm).toFloat()
        )
        cache[j.jointId] = pose
        return pose
    }
    return spec.joints.map { solve(it) }
}

/** Heading of the first yawAxis joint in degrees (servo − neutral) × sign, or null when there is none. */
fun yawDialDeg(spec: AssemblySpec, servoAngles: Map<String, Double>): Double? {
    val j = spec.joints.firstOrNull { it.yawAxis } ?: return null
    return ((servoAngles[j.servoInstanceId] ?: j.neutralServoDeg) - j.neutralServoDeg) * j.sign
}

/**
 * Flat-shaded side-view projection of [mesh] under [att]'s transform (scale, then rotX/rotY/rotZ degrees, then offset).
 * Model space is SolidCraft's: X forward, Z up, Y across. Side view maps X → screen x (mm), Z → screen y UP
 * (so returned y is negated to match the y-DOWN convention); Y is depth. Output: 7 floats per triangle
 * (x0,y0,x1,y1,x2,y2,depth), painter-sorted far → near, at most [maxTriangles] triangles (stride-decimated).
 */
fun projectMeshSideView(
    mesh: com.jondude.esp32projectmaker.data.StlMesh,
    att: com.jondude.esp32projectmaker.model.ModelAttachment,
    maxTriangles: Int = 20_000
): FloatArray {
    val step = maxOf(1, (mesh.triangleCount + maxTriangles - 1) / maxTriangles)
    val rx = Math.toRadians(att.rotXDeg.toDouble()); val ry = Math.toRadians(att.rotYDeg.toDouble()); val rz = Math.toRadians(att.rotZDeg.toDouble())
    val cx = cos(rx).toFloat(); val sx = sin(rx).toFloat()
    val cy = cos(ry).toFloat(); val sy = sin(ry).toFloat()
    val cz = cos(rz).toFloat(); val sz = sin(rz).toFloat()
    val count = (mesh.triangleCount + step - 1) / step
    val out = FloatArray(count * 7)
    val order = ArrayList<Int>(count)
    var o = 0
    var t = 0
    while (t < mesh.triangleCount) {
        var depth = 0f
        for (v in 0 until 3) {
            var x = mesh.triangles[t * 9 + v * 3] * att.scale
            var y = mesh.triangles[t * 9 + v * 3 + 1] * att.scale
            var z = mesh.triangles[t * 9 + v * 3 + 2] * att.scale
            val y1 = y * cx - z * sx; val z1 = y * sx + z * cx; y = y1; z = z1          // about X
            val x2 = x * cy + z * sy; val z2 = -x * sy + z * cy; x = x2; z = z2         // about Y
            val x3 = x * cz - y * sz; val y3 = x * sz + y * cz; x = x3; y = y3          // about Z
            out[o * 7 + v * 2] = x + att.offsetXmm
            out[o * 7 + v * 2 + 1] = -(z + att.offsetZmm)
            depth += (y + att.offsetYmm) / 3f
        }
        out[o * 7 + 6] = depth
        order.add(o)
        o++; t += step
    }
    // Far (large Y) first so nearer triangles paint over them.
    order.sortByDescending { out[it * 7 + 6] }
    val sorted = FloatArray(count * 7)
    for ((i, src) in order.withIndex()) System.arraycopy(out, src * 7, sorted, i * 7, 7)
    return sorted
}
