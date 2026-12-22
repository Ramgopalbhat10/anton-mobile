package `in`.mrgb.anton.data.api

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** A connector call that waits for your Run (GET /api/sessions/:id/tool-approvals). */
@Serializable
data class ToolApprovalDto(
    val id: String,
    val tool: String = "",
    val connector: String = "",
    val args: JsonObject = JsonObject(emptyMap()),
    /** pending, running, done, declined or failed. */
    val state: String = "",
    val result: String? = null,
    val error: String? = null,
) {
    private val toolkit: String? get() = connector.removePrefix("composio:").takeIf { it != connector }
    val service: String get() = toolkit?.replaceFirstChar { it.uppercase() } ?: connector
    /** `composio__databricks__submit_run` reads as `submit_run`. */
    val action: String get() = toolkit?.let { tool.removePrefix("composio__${it}__") }?.ifBlank { null } ?: tool
    val argsText: String get() = args.entries.joinToString("\n") { (key, value) -> "$key: ${value.shown()}" }.ifBlank { "(no arguments)" }

    private fun JsonElement.shown() = if (this is JsonPrimitive) content else toString()
}

/** An email that waits for your Send (GET /api/sessions/:id/mail). */
@Serializable
data class MailApprovalDto(
    val id: String,
    val subject: String = "",
    val to: List<String> = emptyList(),
    val cc: List<String> = emptyList(),
    val bcc: List<String> = emptyList(),
    val body: String = "",
    /** pending, sending, sent, declined or changed. */
    val state: String = "",
)

@Serializable
data class ToolApprovalsResponse(val approvals: List<ToolApprovalDto> = emptyList())

@Serializable
data class MailApprovalsResponse(val approvals: List<MailApprovalDto> = emptyList())

/** The approval a tool's output asks for, such as `tool_ab12` or `mail_ab12`; null when it asks for none. */
fun approvalIdOf(output: JsonElement?): String? =
    Regex("\\[approval:((?:tool|mail)_[\\w-]+)]").find(output.outputText())?.groupValues?.get(1)
