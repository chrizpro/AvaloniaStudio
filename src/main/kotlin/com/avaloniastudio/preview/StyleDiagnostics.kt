package com.avaloniastudio.preview

import com.google.gson.JsonObject

internal data class StyleCandidate(val source: String, val priority: String, val value: String, val wins: Boolean) {
    companion object {
        fun read(json: JsonObject) = with(json) {
            StyleCandidate(get("source").asString, get("priority").asString, get("value").asString, get("wins").asBoolean)
        }
    }
}

internal data class InspectorProperty(
    val name: String, val owner: String, val type: String, val value: String, val editor: String?, val choices: List<String>,
) {
    companion object {
        fun read(json: JsonObject) = with(json) {
            InspectorProperty(get("name").asString, get("owner").asString, get("type").asString, get("value").asString,
                get("editor")?.takeUnless { it.isJsonNull }?.asString, getAsJsonArray("choices").map { it.asString })
        }
    }
}
