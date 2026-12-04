package com.jondude.esp32projectmaker.ui

import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jondude.esp32projectmaker.model.AssemblySpec
import com.jondude.esp32projectmaker.model.effectiveBenches
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * The rendered, living project: side-view arm schematic whose joints follow the bus's servo angles (no angle = grey
 * neutral pose), a top-view yaw dial, sensor overlay chips, and attached STL models (see docs/JOINT-METADATA.md).
 */
@Composable
fun ProjectView(vm: AppViewModel, modifier: Modifier = Modifier) {
    val full by vm.fullProject.collectAsState()
    val activeBench by vm.activeBenchId.collectAsState()
    val angles by vm.servoAngles.collectAsState()
    val env by vm.busEnvironment.collectAsState()
    val neoColors by vm.neoPixelColors.collectAsState()
    val spec = full.assembly
    val context = LocalContext.current
    var status by remember { mutableStateOf<Pair<Boolean, String>?>(null) }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isEmpty()) return@rememberLauncherForActivityResult
        fun nameOf(u: android.net.Uri): String = context.contentResolver.query(u, null, null, null, null)?.use { c ->
            val i = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            if (i >= 0 && c.moveToFirst()) c.getString(i) else null
        } ?: (u.lastPathSegment ?: "model")
        val named = uris.map { it to nameOf(it) }
        val stl = named.firstOrNull { it.second.endsWith(".stl", ignoreCase = true) }
        val json = named.firstOrNull { it.second.endsWith(".json", ignoreCase = true) }
        if (stl == null) {
            status = false to "Pick an .stl file (and optionally its joint-metadata .json)."
            return@rememberLauncherForActivityResult
        }
        try {
            val bytes = context.contentResolver.openInputStream(stl.first)!!.use { it.readBytes() }
            val metaText = json?.let { j -> context.contentResolver.openInputStream(j.first)?.bufferedReader()?.use { it.readText() } }
            val err = vm.attachModel(stl.second, bytes, metaText)
            status = if (err == null) true to "Attached ${stl.second}." else false to err
        } catch (e: Throwable) {
            status = false to "Could not read the file: ${e.message ?: e}"
        }
    }

    val attachments = full.modelAttachments
    val visible = attachments.filter { it.benchId == activeBench }
    val backdrop = remember(visible, full.id) {
        visible.filter { it.jointId == null }.mapNotNull { a -> vm.attachmentMesh(a)?.let { projectMeshSideView(it, a) } }
    }
    val liveEyeRgb = remember(neoColors) {
        val strip = neoColors["eye"] ?: neoColors.values.firstOrNull { it.isNotEmpty() }
        strip?.firstOrNull { (it and 0x00FFFFFF) != 0 }
    }

    Column(
        modifier = modifier
            .background(MaterialTheme.colorScheme.background)
            .verticalScroll(rememberScrollState())
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        if (spec == null) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(12.dp))
                    .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(12.dp))
                    .padding(16.dp)
            ) {
                Text(
                    "This project has no assembly yet. Attach a model with a joint-metadata file to create one.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        } else {
            val benchName = full.effectiveBenches().firstOrNull { it.benchId == spec.joints.firstOrNull()?.benchId }?.name
            val onServoBench = spec.joints.firstOrNull()?.benchId == activeBench
            if (!onServoBench) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(Color(0xFFFFF3DC), RoundedCornerShape(10.dp))
                        .border(1.dp, Color(0xFFE0C088), RoundedCornerShape(10.dp))
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Box(Modifier.size(8.dp).background(Color(0xFF9C5700), CircleShape))
                    Text(
                        "The arm's servos live on the \"${benchName ?: "other"}\" board — switch to it to see live angles.",
                        style = MaterialTheme.typography.bodySmall,
                        color = Color(0xFF6B3E00)
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.Top
            ) {
                ArmSideView(
                    spec = spec,
                    angles = angles,
                    backdrop = backdrop,
                    eyeRgb = liveEyeRgb,
                    modifier = Modifier
                        .weight(1f)
                        .height(312.dp)
                )
                if (spec.joints.any { it.yawAxis }) {
                    YawDial(
                        spec = spec,
                        angles = angles,
                        modifier = Modifier.width(126.dp)
                    )
                }
            }

            // Live sensor overlays in the warm workbench instrument language.
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    "SENSORS",
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 0.8.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    SensorOverlayChip(
                        label = "Presence",
                        value = if (env.presence) "Detected" else "Clear",
                        active = env.presence,
                        dotColor = if (env.presence) Color(0xFF2E7D32) else MaterialTheme.colorScheme.outline
                    )
                    val closeRange = env.presence && env.distanceCm < 60.0
                    SensorOverlayChip(
                        label = "Distance",
                        value = "${"%.0f".format(env.distanceCm)} cm",
                        active = closeRange,
                        dotColor = if (closeRange) Color(0xFF9C5700) else MaterialTheme.colorScheme.primary
                    )
                    val hasGesture = env.gesture != "none"
                    SensorOverlayChip(
                        label = "Gesture",
                        value = env.gesture,
                        active = hasGesture,
                        dotColor = if (hasGesture) Color(0xFF7B1FA2) else MaterialTheme.colorScheme.outline
                    )
                    val loud = env.soundLevelPct >= 50
                    SensorOverlayChip(
                        label = "Sound",
                        value = "${env.soundLevelPct}%",
                        active = loud,
                        dotColor = if (loud) Color(0xFF00696D) else MaterialTheme.colorScheme.outline
                    )
                    if (liveEyeRgb != null) {
                        val (eyeTint, _) = displayEyeColor(liveEyeRgb)
                        SensorOverlayChip(
                            label = "Eye ring",
                            value = "#%06X".format(liveEyeRgb and 0xFFFFFF),
                            active = true,
                            dotColor = eyeTint
                        )
                    }
                }
            }

            // Instrument-style joint angle readouts.
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    "JOINTS",
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 0.8.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    for (j in spec.joints) {
                        val angle = angles[j.servoInstanceId]
                        JointInstrumentLabel(
                            name = j.name,
                            angleDeg = angle,
                            isYaw = j.yawAxis
                        )
                    }
                }
            }
        }

        // Attached models card
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.surface, RoundedCornerShape(12.dp))
                .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(12.dp))
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "Attached models",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
                if (visible.isNotEmpty()) {
                    Text(
                        "${visible.size} loaded",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }
            if (visible.isEmpty()) {
                Text(
                    "None on this board. Attach a SolidCraft STL (and optional joint-metadata JSON) as a backdrop.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                for (a in visible) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(8.dp))
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                a.fileName,
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.Medium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                "${a.jointId?.let { "joint $it" } ?: "static backdrop"} · part ${a.partInstanceId}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
            Spacer(Modifier.height(2.dp))
            OutlinedButton(onClick = { picker.launch(arrayOf("*/*")) }) {
                Text("Attach model…")
            }
            status?.let { (ok, msg) ->
                Text(
                    msg,
                    color = if (ok) Color(0xFF2E7D32) else MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall
                )
            }
        }
    }
}

@Composable
private fun SensorOverlayChip(
    label: String,
    value: String,
    active: Boolean,
    dotColor: Color
) {
    val bg = if (active) MaterialTheme.colorScheme.primary.copy(alpha = 0.11f) else MaterialTheme.colorScheme.surface
    val borderColor = if (active) MaterialTheme.colorScheme.primary.copy(alpha = 0.45f) else MaterialTheme.colorScheme.outline
    Row(
        modifier = Modifier
            .background(bg, RoundedCornerShape(9.dp))
            .border(1.dp, borderColor, RoundedCornerShape(9.dp))
            .padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Box(
            modifier = Modifier
                .size(8.dp)
                .background(dotColor, CircleShape)
        )
        Text(
            label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            value,
            style = MaterialTheme.typography.bodySmall,
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface
        )
    }
}

@Composable
private fun JointInstrumentLabel(
    name: String,
    angleDeg: Double?,
    isYaw: Boolean
) {
    val isLive = angleDeg != null
    val bg = if (isLive) MaterialTheme.colorScheme.surface else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f)
    val borderColor = if (isLive) MaterialTheme.colorScheme.primary.copy(alpha = 0.4f) else MaterialTheme.colorScheme.outline
    Column(
        modifier = Modifier
            .background(bg, RoundedCornerShape(9.dp))
            .border(1.dp, borderColor, RoundedCornerShape(9.dp))
            .padding(horizontal = 10.dp, vertical = 6.dp),
        horizontalAlignment = Alignment.Start
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(6.dp)
                    .background(
                        if (isLive) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                        CircleShape
                    )
            )
            Text(
                name.uppercase(),
                fontSize = 9.5.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 0.5.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(Modifier.height(2.dp))
        Text(
            text = angleDeg?.let {
                if (isYaw) "${"%.0f".format(it)}°" else "${"%.0f".format(it)}°"
            } ?: "—",
            fontFamily = FontFamily.Monospace,
            fontSize = 14.sp,
            fontWeight = FontWeight.Bold,
            color = if (isLive) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

private fun displayEyeColor(rgb: Int): Pair<Color, Float> {
    val r = ((rgb ushr 16) and 0xFF).toFloat()
    val g = ((rgb ushr 8) and 0xFF).toFloat()
    val b = (rgb and 0xFF).toFloat()
    val maxC = maxOf(r, g, b).coerceAtLeast(1f)
    val targetPeak = (200f + (maxC / 64f).coerceIn(0f, 1f) * 55f).coerceAtMost(255f)
    val gain = (targetPeak / maxC).coerceAtLeast(1f)
    val cr = (r * gain / 255f).coerceIn(0f, 1f)
    val cg = (g * gain / 255f).coerceIn(0f, 1f)
    val cb = (b * gain / 255f).coerceIn(0f, 1f)
    val strength = 0.45f + (maxC / 64f).coerceIn(0f, 1f) * 0.55f
    return Color(cr, cg, cb, 1f) to strength
}

@Composable
private fun ArmSideView(
    spec: AssemblySpec,
    angles: Map<String, Double>,
    backdrop: List<FloatArray>,
    eyeRgb: Int?,
    modifier: Modifier
) {
    val poses = remember(spec, angles) { computeArmPoses(spec, angles) }
    val byId = poses.associateBy { it.jointId }
    val anyLive = remember(poses) { poses.any { it.servoDeg != null } }
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(12.dp)

    // Warm workbench palette for the technical arm rendering
    val matTop = Color(0xFFEBE4D4)
    val matBottom = Color(0xFFDCD3BF)
    val floorColor = Color(0xFFCBBFA9)
    val gridMinor = Color(0x12000000)
    val gridMajor = Color(0x20000000)
    val liveFill = Color(0xFF00696D)
    val liveDark = Color(0xFF00494C)
    val liveHighlight = Color(0xFF3A969A)
    val idleFill = Color(0xFF9C9486)
    val idleDark = Color(0xFF6B6459)
    val idleHighlight = Color(0xFFB8B0A2)
    val metalRim = Color(0xFFCFD6DC)
    val metalDark = Color(0xFF3A4149)
    val baseFill = Color(0xFF3E3A34)
    val baseTop = Color(0xFF59534A)

    Box(
        modifier = modifier
            .clip(shape)
            .border(1.dp, colors.outline, shape)
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val scale = size.height / spec.viewScaleMm
            // World origin (base pivot) sits low and left of centre so the forward-leaning arm fits.
            val ox = size.width * 0.34f
            val oy = size.height * 0.78f
            fun pt(x: Float, y: Float) = Offset(ox + x * scale, oy + y * scale)

            // 1. Warm drafting mat backdrop + subtle vertical gradient
            drawRect(
                brush = Brush.verticalGradient(listOf(matTop, matBottom)),
                size = size
            )

            // Subtle 25 mm / 50 mm side-elevation drafting grid
            val stepMm = 25f
            val stepPx = stepMm * scale
            if (stepPx >= 6f) {
                var gx = ox
                var idx = 0
                while (gx <= size.width) {
                    drawLine(if (idx % 2 == 0) gridMajor else gridMinor, Offset(gx, 0f), Offset(gx, oy + 14f * scale), 1f)
                    gx += stepPx; idx++
                }
                gx = ox - stepPx; idx = 1
                while (gx >= 0f) {
                    drawLine(if (idx % 2 == 0) gridMajor else gridMinor, Offset(gx, 0f), Offset(gx, oy + 14f * scale), 1f)
                    gx -= stepPx; idx++
                }
                var gy = oy + 14f * scale
                idx = 0
                while (gy >= 0f) {
                    drawLine(if (idx % 2 == 0) gridMajor else gridMinor, Offset(0f, gy), Offset(size.width, gy), 1f)
                    gy -= stepPx; idx++
                }
            }

            // 2. Ground bench plane below baseline
            val groundY = oy + 14f * scale
            drawRect(floorColor, topLeft = Offset(0f, groundY), size = Size(size.width, (size.height - groundY).coerceAtLeast(0f)))
            drawLine(Color(0xFF8C8170), Offset(0f, groundY), Offset(size.width, groundY), strokeWidth = 2f)

            // 3. Flat, calm attached-model backdrop meshes with subtle depth shading
            for (tris in backdrop) {
                var minD = Float.POSITIVE_INFINITY
                var maxD = Float.NEGATIVE_INFINITY
                var k = 0
                while (k + 6 < tris.size) {
                    val d = tris[k + 6]
                    if (d < minD) minD = d
                    if (d > maxD) maxD = d
                    k += 7
                }
                val span = (maxD - minD).coerceAtLeast(0.001f)
                var i = 0
                while (i + 6 < tris.size) {
                    val p0 = pt(tris[i], tris[i + 1])
                    val p1 = pt(tris[i + 2], tris[i + 3])
                    val p2 = pt(tris[i + 4], tris[i + 5])
                    val normDepth = ((tris[i + 6] - minD) / span).coerceIn(0f, 1f)
                    // Nearer faces (smaller depth) slightly crisper, far faces softer — calm warm slate tint.
                    val shade = 0.14f + (1f - normDepth) * 0.14f
                    val path = Path().apply {
                        moveTo(p0.x, p0.y); lineTo(p1.x, p1.y); lineTo(p2.x, p2.y); close()
                    }
                    drawPath(path, Color(0xFF6B6257).copy(alpha = shade))
                    drawPath(path, Color(0xFF544C42).copy(alpha = shade * 0.35f), style = Stroke(0.75f))
                    i += 7
                }
            }

            // 4. Soft ground contact shadows under the base and projected under the reaching arm
            val segmentJoints = spec.joints.filter { !it.yawAxis && it.linkLengthMm > 0f }
            val lastPose = segmentJoints.lastOrNull()?.let { byId[it.jointId] }
            // Pedestal contact shadow
            drawOval(
                brush = Brush.radialGradient(
                    colors = listOf(Color(0x3D2B2620), Color(0x162B2620), Color.Transparent),
                    center = Offset(ox, groundY + 3f * scale),
                    radius = 52f * scale
                ),
                topLeft = Offset(ox - 52f * scale, groundY - 4f * scale),
                size = Size(104f * scale, 16f * scale)
            )
            // Projected arm-reach shadow on the bench surface
            if (lastPose != null) {
                val headScreen = pt(lastPose.tipXMm, lastPose.tipYMm)
                val heightAbove = (groundY - headScreen.y).coerceAtLeast(10f)
                val reachShadowW = (34f * scale + heightAbove * 0.22f).coerceAtMost(size.width * 0.45f)
                val shadowCx = (ox + headScreen.x * 1.15f) / 2.15f + 10f * scale
                drawOval(
                    brush = Brush.radialGradient(
                        colors = listOf(Color(0x262B2620), Color.Transparent),
                        center = Offset(shadowCx, groundY + 4f * scale),
                        radius = reachShadowW
                    ),
                    topLeft = Offset(shadowCx - reachShadowW, groundY - 2f * scale),
                    size = Size(reachShadowW * 2f, 14f * scale)
                )
            }

            // 5. Base pedestal block + turntable bearing collar + mounting bolts
            val basePlateW = 78f * scale
            val basePlateH = 11f * scale
            drawRoundRect(
                color = baseFill,
                topLeft = Offset(ox - basePlateW / 2f, groundY - basePlateH),
                size = Size(basePlateW, basePlateH),
                cornerRadius = CornerRadius(4f * scale)
            )
            drawRoundRect(
                color = baseTop,
                topLeft = Offset(ox - basePlateW / 2f + 2f * scale, groundY - basePlateH + 1.5f * scale),
                size = Size(basePlateW - 4f * scale, 3f * scale),
                cornerRadius = CornerRadius(2f * scale)
            )
            // Base mounting flange bolts
            for (bx in listOf(-30f, 30f)) {
                val boltC = Offset(ox + bx * scale, groundY - basePlateH * 0.55f)
                drawCircle(metalRim, 2.6f * scale, boltC)
                drawCircle(metalDark, 1.2f * scale, boltC)
            }
            // Yaw turntable bearing ring
            val collarW = 46f * scale
            val collarH = 7f * scale
            drawRoundRect(
                color = Color(0xFF282521),
                topLeft = Offset(ox - collarW / 2f, groundY - basePlateH - collarH + 1f),
                size = Size(collarW, collarH),
                cornerRadius = CornerRadius(2.5f * scale)
            )
            val baseLive = spec.joints.firstOrNull { it.yawAxis }?.let { angles.containsKey(it.servoInstanceId) } == true
            drawLine(
                color = if (baseLive) liveHighlight else Color(0xFF7B7469),
                start = Offset(ox - collarW * 0.38f, groundY - basePlateH - collarH * 0.45f),
                end = Offset(ox + collarW * 0.38f, groundY - basePlateH - collarH * 0.45f),
                strokeWidth = 2f * scale,
                cap = StrokeCap.Round
            )
            // Shoulder clevis / servo yoke rising to origin (0, 0)
            val yokeW = 28f * scale
            drawRoundRect(
                color = Color(0xFF33302B),
                topLeft = Offset(ox - yokeW / 2f, oy - 6f * scale),
                size = Size(yokeW, (groundY - basePlateH - collarH) - (oy - 6f * scale) + 2f),
                cornerRadius = CornerRadius(5f * scale)
            )

            // 6. Tapered arm links with soft drop shadows, bevel highlights & lightening slots
            segmentJoints.forEachIndexed { idx, j ->
                val p = byId[j.jointId] ?: return@forEachIndexed
                val isLive = p.servoDeg != null
                val start = pt(p.xMm, p.yMm)
                val end = pt(p.tipXMm, p.tipYMm)
                val rStart = when (idx) {
                    0 -> 10.5f * scale
                    1 -> 8.5f * scale
                    else -> 6.8f * scale
                }
                val rEnd = when (idx) {
                    0 -> 8.2f * scale
                    1 -> 6.6f * scale
                    else -> 5.6f * scale
                }
                drawTaperedLink(
                    start = start,
                    end = end,
                    rStart = rStart,
                    rEnd = rEnd,
                    fill = if (isLive) liveFill else idleFill,
                    stroke = if (isLive) liveDark else idleDark,
                    highlight = if (isLive) liveHighlight else idleHighlight,
                    slotColor = if (isLive) Color(0x4500282A) else Color(0x383A352E)
                )
            }

            // 7. Joint hardware: dark housing collar, silver servo horn disc, radial mounting bolts, center axle
            segmentJoints.forEachIndexed { idx, j ->
                val p = byId[j.jointId] ?: return@forEachIndexed
                val isLive = p.servoDeg != null
                val center = pt(p.xMm, p.yMm)
                val outerR = when (idx) {
                    0 -> 11.5f * scale
                    1 -> 9.2f * scale
                    else -> 7.4f * scale
                }
                drawJointHardware(
                    center = center,
                    outerR = outerR,
                    angleDeg = p.directionDeg,
                    accentColor = if (isLive) liveFill else idleDark,
                    hornColor = metalRim,
                    boltDark = metalDark
                )
            }

            // 8. Sensor head at tip of last link: sculpted housing + ToF/gesture visor + live 12-LED eye ring + roll tick
            if (lastPose != null) {
                val rollJoint = spec.joints.firstOrNull {
                    it.linkLengthMm <= 0f && !it.yawAxis && it.parentJointId == lastPose.jointId
                }
                val headCenter = pt(lastPose.tipXMm, lastPose.tipYMm)
                val rollDeg = rollJoint?.let {
                    ((angles[it.servoInstanceId] ?: it.neutralServoDeg) - it.neutralServoDeg) * it.sign
                } ?: 0.0
                val headLive = lastPose.servoDeg != null || (rollJoint != null && angles.containsKey(rollJoint.servoInstanceId))
                drawSensorHead(
                    center = headCenter,
                    directionDeg = lastPose.directionDeg,
                    rollDeg = rollDeg,
                    scale = scale,
                    isLive = headLive,
                    eyeRgb = eyeRgb,
                    bodyColor = if (headLive) Color(0xFF283036) else Color(0xFF666057),
                    accentColor = if (headLive) liveFill else idleDark
                )
            }
        }

        // Top-left live/idle status pill
        Row(
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(8.dp)
                .background(colors.surface.copy(alpha = 0.88f), RoundedCornerShape(8.dp))
                .border(1.dp, colors.outline, RoundedCornerShape(8.dp))
                .padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(7.dp)
                    .background(if (anyLive) Color(0xFF2E7D32) else colors.outline, CircleShape)
            )
            Text(
                text = if (anyLive) "LIVE POSE" else "NEUTRAL (IDLE)",
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 0.5.sp,
                color = if (anyLive) colors.primary else colors.onSurfaceVariant
            )
        }
    }
}

private fun DrawScope.drawTaperedLink(
    start: Offset,
    end: Offset,
    rStart: Float,
    rEnd: Float,
    fill: Color,
    stroke: Color,
    highlight: Color,
    slotColor: Color
) {
    val dx = end.x - start.x
    val dy = end.y - start.y
    val len = sqrt(dx * dx + dy * dy)
    if (len < 1f) return
    val ux = dx / len
    val uy = dy / len
    val nx = -uy
    val ny = ux

    fun taperedPath(shiftX: Float, shiftY: Float): Path {
        val sx = start.x + shiftX; val sy = start.y + shiftY
        val ex = end.x + shiftX; val ey = end.y + shiftY
        return Path().apply {
            moveTo(sx + nx * rStart, sy + ny * rStart)
            lineTo(ex + nx * rEnd, ey + ny * rEnd)
            lineTo(ex - nx * rEnd, ey - ny * rEnd)
            lineTo(sx - nx * rStart, sy - ny * rStart)
            close()
        }
    }

    // Soft link drop shadow
    drawPath(taperedPath(2.5f, 3.5f), Color(0x2A000000))
    drawCircle(Color(0x2A000000), rStart, Offset(start.x + 2.5f, start.y + 3.5f))
    drawCircle(Color(0x2A000000), rEnd, Offset(end.x + 2.5f, end.y + 3.5f))

    // Link body + end bosses
    val body = taperedPath(0f, 0f)
    drawPath(body, fill)
    drawCircle(fill, rStart, start)
    drawCircle(fill, rEnd, end)
    drawPath(body, stroke, style = Stroke(width = 1.6f, join = StrokeJoin.Round))

    // Subtle upper-edge bevel highlight along the link
    val hiStart = Offset(start.x + ux * rStart * 0.9f - nx * rStart * 0.45f, start.y + uy * rStart * 0.9f - ny * rStart * 0.45f)
    val hiEnd = Offset(end.x - ux * rEnd * 0.9f - nx * rEnd * 0.45f, end.y - uy * rEnd * 0.9f - ny * rEnd * 0.45f)
    drawLine(highlight.copy(alpha = 0.65f), hiStart, hiEnd, strokeWidth = (rEnd * 0.28f).coerceAtLeast(1.5f), cap = StrokeCap.Round)

    // Recessed center lightening slot (machined arm-beam aesthetic)
    if (len > (rStart + rEnd) * 1.8f) {
        val slotStart = Offset(start.x + ux * (rStart * 1.45f), start.y + uy * (rStart * 1.45f))
        val slotEnd = Offset(end.x - ux * (rEnd * 1.45f), end.y - uy * (rEnd * 1.45f))
        drawLine(slotColor, slotStart, slotEnd, strokeWidth = (rEnd * 0.42f).coerceAtLeast(2.2f), cap = StrokeCap.Round)
    }
}

private fun DrawScope.drawJointHardware(
    center: Offset,
    outerR: Float,
    angleDeg: Double,
    accentColor: Color,
    hornColor: Color,
    boltDark: Color
) {
    // Outer servo housing collar
    drawCircle(Color(0xFF2B2F34), outerR, center)
    drawCircle(accentColor, outerR, center, style = Stroke(width = (outerR * 0.20f).coerceAtLeast(1.6f)))
    // Brushed aluminum servo horn flange
    val hornR = outerR * 0.72f
    drawCircle(hornColor, hornR, center)
    drawCircle(Color(0xFF8C97A3), hornR, center, style = Stroke(width = 1f))
    // 4 radial servo horn mounting screws rotating with the link
    val boltOrbit = hornR * 0.62f
    val boltR = (outerR * 0.11f).coerceAtLeast(1.1f)
    val baseRad = Math.toRadians(angleDeg)
    for (k in 0 until 4) {
        val a = baseRad + k * (PI / 2.0)
        val bx = center.x + (cos(a) * boltOrbit).toFloat()
        val by = center.y + (sin(a) * boltOrbit).toFloat()
        drawCircle(boltDark, boltR, Offset(bx, by))
    }
    // Center spline axle bolt + specular dot
    val axleR = outerR * 0.28f
    drawCircle(boltDark, axleR, center)
    drawCircle(Color(0xFFEAEFF2), axleR * 0.55f, center)
    drawCircle(Color.White, axleR * 0.25f, Offset(center.x - axleR * 0.2f, center.y - axleR * 0.2f))
}

private fun DrawScope.drawSensorHead(
    center: Offset,
    directionDeg: Double,
    rollDeg: Double,
    scale: Float,
    isLive: Boolean,
    eyeRgb: Int?,
    bodyColor: Color,
    accentColor: Color
) {
    val podW = 30f * scale
    val podH = 22f * scale
    val eyeR = 8.4f * scale

    // Draw the sculpted head pod rotated along the wrist direction
    withTransform({
        rotate(degrees = directionDeg.toFloat(), pivot = center)
    }) {
        // Soft shadow
        drawRoundRect(
            color = Color(0x2C000000),
            topLeft = Offset(center.x - podW * 0.30f + 2f, center.y - podH * 0.50f + 3f),
            size = Size(podW, podH),
            cornerRadius = CornerRadius(6f * scale)
        )
        // Main head casing
        drawRoundRect(
            color = bodyColor,
            topLeft = Offset(center.x - podW * 0.30f, center.y - podH * 0.50f),
            size = Size(podW, podH),
            cornerRadius = CornerRadius(6f * scale)
        )
        drawRoundRect(
            color = accentColor,
            topLeft = Offset(center.x - podW * 0.30f, center.y - podH * 0.50f),
            size = Size(podW, podH),
            cornerRadius = CornerRadius(6f * scale),
            style = Stroke(width = 1.6f)
        )
        // Front optical visor bar (VL53L5CX + APDS-9960 window cue)
        drawRoundRect(
            color = Color(0xFF0E1318),
            topLeft = Offset(center.x + podW * 0.52f, center.y - podH * 0.36f),
            size = Size(podW * 0.16f, podH * 0.72f),
            cornerRadius = CornerRadius(2.5f * scale)
        )
        drawCircle(
            color = if (isLive) Color(0xFF4FC3F7) else Color(0xFF607D8B),
            radius = 1.8f * scale,
            center = Offset(center.x + podW * 0.60f, center.y - podH * 0.14f)
        )
        drawCircle(
            color = if (isLive) Color(0xFF9575CD) else Color(0xFF607D8B),
            radius = 1.6f * scale,
            center = Offset(center.x + podW * 0.60f, center.y + podH * 0.14f)
        )
    }

    // 12-LED Eye Ring + ambient live glow centered on the head
    val eyePair = eyeRgb?.let { displayEyeColor(it) }
    val ringCenter = Offset(
        center.x + (cos(Math.toRadians(directionDeg)) * 4f * scale).toFloat(),
        center.y + (sin(Math.toRadians(directionDeg)) * 4f * scale).toFloat()
    )

    if (eyePair != null) {
        val (glowColor, strength) = eyePair
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(
                    glowColor.copy(alpha = 0.42f * strength),
                    glowColor.copy(alpha = 0.14f * strength),
                    Color.Transparent
                ),
                center = ringCenter,
                radius = eyeR * 2.15f
            ),
            radius = eyeR * 2.15f,
            center = ringCenter
        )
    }

    // Dark eye ring housing
    drawCircle(Color(0xFF15191E), eyeR, ringCenter)
    drawCircle(Color(0xFF546E7A), eyeR, ringCenter, style = Stroke(width = 1.2f))

    // 12 NeoPixel LEDs around the ring perimeter
    val ledOrbit = eyeR * 0.70f
    val ledDotR = (eyeR * 0.17f).coerceAtLeast(1.3f)
    val ledColor = eyePair?.first ?: Color(0xFF4B5560)
    for (k in 0 until 12) {
        val a = Math.toRadians(k * 30.0 - 90.0)
        val lx = ringCenter.x + (cos(a) * ledOrbit).toFloat()
        val ly = ringCenter.y + (sin(a) * ledOrbit).toFloat()
        drawCircle(ledColor, ledDotR, Offset(lx, ly))
    }

    // Inner camera lens + roll tick
    drawCircle(Color(0xFF0A0D10), eyeR * 0.44f, ringCenter)
    val rollRad = Math.toRadians(rollDeg - 90.0)
    drawLine(
        color = Color(0xFFF5EFE4),
        start = ringCenter,
        end = Offset(
            ringCenter.x + (cos(rollRad) * eyeR * 0.42f).toFloat(),
            ringCenter.y + (sin(rollRad) * eyeR * 0.42f).toFloat()
        ),
        strokeWidth = (2.2f * scale).coerceAtLeast(2f),
        cap = StrokeCap.Round
    )
    drawCircle(Color(0xFF90CAF9).copy(alpha = 0.55f), eyeR * 0.14f, Offset(ringCenter.x - eyeR * 0.12f, ringCenter.y - eyeR * 0.12f))
}

@Composable
private fun YawDial(spec: AssemblySpec, angles: Map<String, Double>, modifier: Modifier) {
    val deg = yawDialDeg(spec, angles) ?: 0.0
    val colors = MaterialTheme.colorScheme
    val live = angles.containsKey(spec.joints.first { it.yawAxis }.servoInstanceId)
    val shape = RoundedCornerShape(12.dp)

    Column(
        modifier = modifier
            .background(colors.surface, shape)
            .border(1.dp, colors.outline, shape)
            .padding(10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Text(
            "BASE YAW",
            fontSize = 10.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 0.7.sp,
            color = colors.onSurfaceVariant
        )
        Canvas(modifier = Modifier.size(96.dp)) {
            val c = Offset(size.width / 2f, size.height / 2f)
            val r = size.minDimension / 2f - 4f

            // Dial face
            drawCircle(Color(0xFFF3EDE0), r, c)
            drawCircle(colors.outline, r, c, style = Stroke(2f))

            // Forward sweep reference arc (-90°..+90° relative to straight up)
            drawArc(
                color = if (live) colors.primary.copy(alpha = 0.14f) else colors.outline.copy(alpha = 0.22f),
                startAngle = -180f,
                sweepAngle = 180f,
                useCenter = true,
                topLeft = Offset(c.x - r * 0.82f, c.y - r * 0.82f),
                size = Size(r * 1.64f, r * 1.64f)
            )

            // Compass ticks every 15°, stronger every 45°
            for (t in 0 until 24) {
                val a = Math.toRadians(t * 15.0 - 90.0)
                val major = t % 3 == 0
                val inner = r * if (major) 0.78f else 0.87f
                drawLine(
                    color = if (major) colors.onSurfaceVariant else colors.outline,
                    start = Offset(c.x + (cos(a) * inner).toFloat(), c.y + (sin(a) * inner).toFloat()),
                    end = Offset(c.x + (cos(a) * (r - 2f)).toFloat(), c.y + (sin(a) * (r - 2f)).toFloat()),
                    strokeWidth = if (major) 1.8f else 1f,
                    cap = StrokeCap.Round
                )
            }

            // Heading pointer wedge (0° = straight ahead / screen up, positive = clockwise)
            val a = Math.toRadians(deg - 90.0)
            val pointerColor = if (live) colors.primary else colors.onSurfaceVariant.copy(alpha = 0.55f)
            val tip = Offset(c.x + (cos(a) * r * 0.76f).toFloat(), c.y + (sin(a) * r * 0.76f).toFloat())
            val leftRad = a - 2.35
            val rightRad = a + 2.35
            val tailR = r * 0.24f
            val wedge = Path().apply {
                moveTo(tip.x, tip.y)
                lineTo(c.x + (cos(leftRad) * tailR).toFloat(), c.y + (sin(leftRad) * tailR).toFloat())
                lineTo(c.x + (cos(rightRad) * tailR).toFloat(), c.y + (sin(rightRad) * tailR).toFloat())
                close()
            }
            drawPath(wedge, pointerColor)
            drawCircle(colors.surface, r * 0.14f, c)
            drawCircle(pointerColor, r * 0.14f, c, style = Stroke(2f))
        }
        Row(
            modifier = Modifier
                .background(
                    if (live) colors.primary.copy(alpha = 0.12f) else colors.surfaceVariant,
                    RoundedCornerShape(6.dp)
                )
                .padding(horizontal = 8.dp, vertical = 3.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            val signPrefix = if (deg > 0.4) "+" else ""
            Text(
                "$signPrefix${"%.0f".format(deg)}°",
                fontFamily = FontFamily.Monospace,
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
                color = if (live) colors.primary else colors.onSurfaceVariant
            )
        }
    }
}
