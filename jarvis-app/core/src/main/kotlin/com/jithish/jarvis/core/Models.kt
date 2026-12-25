package com.jithish.jarvis.core

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** One tool call the model asked for. [arguments] is the raw JSON text the model wrote. */
data class ToolCall(val id: String, val name: String, val arguments: String) {
    /** The arguments as a JSON object, or an empty object when the model wrote something unreadable. */
    fun args(): JsonObject = runCatching { JarvisJson.parseToJsonElement(arguments) as JsonObject }
        .getOrDefault(JsonObject(emptyMap()))

    fun str(key: String): String? = (args()[key] as? JsonPrimitive)?.takeIf { it.isString || it.content != "null" }?.content
    fun int(key: String): Int? = (args()[key] as? JsonPrimitive)?.content?.toDoubleOrNull()?.toInt()
    fun bool(key: String): Boolean? = (args()[key] as? JsonPrimitive)?.content?.toBooleanStrictOrNull()
}

/** One message in the conversation, in the OpenAI chat format that every provider here accepts. */
data class Msg(
    val role: String,
    val content: String? = null,
    val toolCalls: List<ToolCall> = emptyList(),
    val toolCallId: String? = null,
    /** Pictures sent with a user message, as data: URIs (JPEG). Only vision models read them. */
    val images: List<String> = emptyList(),
) {
    fun toJson(): JsonObject = buildJsonObject {
        put("role", role)
        if (images.isNotEmpty()) {
            put("content", buildJsonArray {
                if (!content.isNullOrBlank()) add(buildJsonObject { put("type", "text"); put("text", content) })
                images.forEach { uri ->
                    add(buildJsonObject {
                        put("type", "image_url")
                        put("image_url", buildJsonObject { put("url", uri) })
                    })
                }
            })
        } else if (content != null) put("content", content) else if (role == "assistant") put("content", "")
        if (toolCalls.isNotEmpty()) put("tool_calls", buildJsonArray {
            toolCalls.forEach { c ->
                add(buildJsonObject {
                    put("id", c.id)
                    put("type", "function")
                    put("function", buildJsonObject {
                        put("name", c.name)
                        put("arguments", c.arguments.ifBlank { "{}" })
                    })
                })
            }
        })
        if (toolCallId != null) put("tool_call_id", toolCallId)
    }

    companion object {
        fun system(text: String) = Msg("system", text)
        fun user(text: String) = Msg("user", text)
        fun assistant(text: String) = Msg("assistant", text)
    }
}

val JarvisJson = Json { ignoreUnknownKeys = true; isLenient = true; explicitNulls = false }

internal fun JsonArray.objects(): List<JsonObject> = mapNotNull { it as? JsonObject }
