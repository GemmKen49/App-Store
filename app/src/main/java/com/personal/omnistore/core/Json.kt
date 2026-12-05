package com.personal.omnistore.core

import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonObject

internal fun JsonObject.string(name: String): String? =
    get(name)?.takeIf { it.isJsonPrimitive }?.asString

internal fun JsonObject.long(name: String): Long? =
    get(name)?.takeIf { it.isJsonPrimitive }?.asLong

internal fun JsonObject.flag(name: String): Boolean =
    get(name)?.takeIf { it.isJsonPrimitive }?.asBoolean ?: false

internal fun JsonObject.obj(name: String): JsonObject? =
    get(name)?.takeIf(JsonElement::isJsonObject)?.asJsonObject

internal fun JsonObject.array(name: String): JsonArray? =
    get(name)?.takeIf(JsonElement::isJsonArray)?.asJsonArray
