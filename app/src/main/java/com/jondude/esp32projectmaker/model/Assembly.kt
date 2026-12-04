package com.jondude.esp32projectmaker.model

import kotlinx.serialization.Serializable

/**
 * One joint of an articulated assembly (project view).
 *
 * Drawing convention (side view, screen coordinates, y DOWN): 0° points right (+x), +90° points DOWN,
 * −90° points UP; positive angles rotate clockwise on screen.
 *
 * Semantics: [restDirectionDeg] is the ABSOLUTE drawn direction of this joint's segment when every servo sits at its
 * neutral angle. The live direction is
 * `restDirectionDeg + Σ (servoDeg − neutralServoDeg) × sign` summed over this joint and all its ancestors
 * (a joint flagged [yawAxis] contributes nothing — it spins about the vertical axis, so the side view does not rotate;
 * it is drawn as a top-view dial instead).
 * Positions: the root starts at the origin; a joint's tip = its start + direction × [linkLengthMm]; each child starts
 * at its parent's tip.
 */
@Serializable
data class JointSpec(
    val jointId: String,
    val name: String,
    /** Which bench the driver lives on. */
    val benchId: String = "main",
    /** Servo part instance whose bus angle drives this joint. */
    val servoInstanceId: String,
    /** Kinematic parent (null = root/base). */
    val parentJointId: String? = null,
    /** Length of the segment BEYOND this joint (to the child joint / tip), mm. */
    val linkLengthMm: Float = 0f,
    /** Servo angle that means "segment at rest direction". */
    val neutralServoDeg: Double = 90.0,
    /** Absolute drawn direction of this segment with all servos neutral, degrees (see class doc). */
    val restDirectionDeg: Double = 0.0,
    /** Servo rotation direction vs drawing rotation (+1 / −1). */
    val sign: Double = 1.0,
    /** Yaw joints render as a top-view dial, not a side-view segment. */
    val yawAxis: Boolean = false
)

@Serializable
data class AssemblySpec(
    val joints: List<JointSpec> = emptyList(),
    /** World height the side view frames, mm. */
    val viewScaleMm: Float = 260f
)

/** An STL file (in the app's model store) attached to a placed part, optionally riding a joint. */
@Serializable
data class ModelAttachment(
    val benchId: String = "main",
    val partInstanceId: String,
    /** STL file name inside the app's model store. */
    val fileName: String,
    val sha256: String = "",
    val offsetXmm: Float = 0f, val offsetYmm: Float = 0f, val offsetZmm: Float = 0f,
    val rotXDeg: Float = 0f, val rotYDeg: Float = 0f, val rotZDeg: Float = 0f,
    val scale: Float = 1f,
    /** Mesh rides this joint when set. */
    val jointId: String? = null
)
