package de.laicai.connect

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

// Banks leave fields out or send null, so nothing here assumes that a field is there.

internal val JsonElement.plain: String? get() = (this as? JsonPrimitive)?.takeIf { it !is JsonNull }?.content
internal fun JsonObject.text(name: String): String? = this[name]?.plain
internal fun JsonObject.obj(name: String): JsonObject? = this[name] as? JsonObject
internal fun JsonObject.list(name: String): List<JsonElement> = (this[name] as? JsonArray).orEmpty()
