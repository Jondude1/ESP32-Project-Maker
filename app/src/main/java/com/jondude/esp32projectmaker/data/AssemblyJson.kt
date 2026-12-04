package com.jondude.esp32projectmaker.data

import com.jondude.esp32projectmaker.model.AssemblySpec
import com.jondude.esp32projectmaker.model.ModelAttachment
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** The standalone joint-metadata document a SolidCraft job drops next to its STLs (see docs/JOINT-METADATA.md). */
@Serializable
data class JointMetadata(
    val format: String = AssemblyJson.FORMAT,
    val version: Int = AssemblyJson.VERSION,
    val assembly: AssemblySpec,
    val attachments: List<ModelAttachment> = emptyList()
)

class AssemblyJsonException(message: String) : Exception(message)

object AssemblyJson {
    const val FORMAT = "esp32-project-maker/joint-metadata"
    const val VERSION = 1

    private val json = Json { prettyPrint = true; ignoreUnknownKeys = true; encodeDefaults = true }

    fun encode(assembly: AssemblySpec, attachments: List<ModelAttachment> = emptyList()): String =
        json.encodeToString(JointMetadata.serializer(), JointMetadata(FORMAT, VERSION, assembly, attachments))

    /** Decodes and validates; throws [AssemblyJsonException] with a plain message on any problem. */
    fun decode(text: String): JointMetadata {
        val doc = try {
            json.decodeFromString(JointMetadata.serializer(), text)
        } catch (e: Exception) {
            throw AssemblyJsonException("That is not a joint-metadata file: ${e.message?.lineSequence()?.firstOrNull() ?: e}")
        }
        if (doc.format != FORMAT) throw AssemblyJsonException("Unknown format '${doc.format}' (expected '$FORMAT').")
        if (doc.version != VERSION) throw AssemblyJsonException("Unsupported joint-metadata version ${doc.version} (this app reads version $VERSION).")
        val ids = doc.assembly.joints.map { it.jointId }
        if (ids.size != ids.toSet().size) throw AssemblyJsonException("Duplicate jointId in the assembly.")
        for (j in doc.assembly.joints) {
            if (j.parentJointId != null && j.parentJointId !in ids) {
                throw AssemblyJsonException("Joint '${j.jointId}' has parent '${j.parentJointId}', which is not in the assembly.")
            }
        }
        for (a in doc.attachments) {
            if (a.jointId != null && a.jointId !in ids) {
                throw AssemblyJsonException("Attachment '${a.fileName}' references joint '${a.jointId}', which is not in the assembly.")
            }
        }
        return doc
    }
}
