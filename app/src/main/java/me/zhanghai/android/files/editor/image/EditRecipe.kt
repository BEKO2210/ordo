/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.editor.image

import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.abs

data class EditRecipe(val operations: List<EditOperation>, val version: Int = CURRENT_VERSION) {
    init { require(version == CURRENT_VERSION) }

    fun toJson(): String {
        return operations.joinToString(prefix = "{\"version\":$version,\"operations\":[", postfix = "]}") {
            canonicalJson(it.toJsonObject())
        }
    }

    companion object {
        const val CURRENT_VERSION = 1

        fun parse(json: String): LoadedRecipe {
            val root = JSONObject(json)
            val version = root.getInt("version")
            require(version == CURRENT_VERSION) { "Unsupported edit recipe version: $version" }
            val operations = root.getJSONArray("operations")
            val parsed = ArrayList<EditOperation>(operations.length())
            val unknown = ArrayList<String>()
            for (index in 0 until operations.length()) {
                val objectValue = operations.getJSONObject(index)
                val operation = parseOperation(objectValue)
                parsed += operation
                if (operation is UnknownOperation) unknown += operation.operationType
            }
            requireSafeLimits(parsed)
            return LoadedRecipe(EditRecipe(parsed, version), unknown)
        }
    }
}

data class LoadedRecipe(val recipe: EditRecipe, val unknownOperationTypes: List<String>)

private fun EditOperation.toJsonObject(): JSONObject = when (this) {
    is CropOperation -> objectOf("type" to type, "left" to left, "top" to top, "right" to right, "bottom" to bottom)
    is RotateOperation -> objectOf("type" to type, "quarter_turns" to quarterTurns, "angle_degrees" to angleDegrees, "crop_to_fit" to cropToFit)
    is FlipOperation -> objectOf("type" to type, "horizontal" to horizontal, "vertical" to vertical)
    is ExposureOperation -> objectOf("type" to type, "ev" to ev)
    is ContrastOperation -> objectOf("type" to type, "factor" to factor)
    is WhiteBalanceOperation -> objectOf("type" to type, "temperature" to temperature, "tint" to tint)
    is LevelsOperation -> objectOf("type" to type, "black" to JSONArray(black), "white" to JSONArray(white), "gamma" to JSONArray(gamma))
    is CurvesOperation -> objectOf("type" to type, "master" to master.toJson(), "red" to red.toJson(), "green" to green.toJson(), "blue" to blue.toJson())
    is HslOperation -> objectOf("type" to type, "ranges" to JSONArray().also { array -> ranges.forEach { array.put(objectOf("hue" to it.hueDegrees, "saturation" to it.saturation, "lightness" to it.lightness)) } })
    is VibranceSaturationOperation -> objectOf("type" to type, "vibrance" to vibrance, "saturation" to saturation)
    is LutOperation -> objectOf("type" to type, "lut_id" to lutId, "strength" to strength)
    is UnknownOperation -> JSONObject(canonicalJson)
}

private fun parseOperation(value: JSONObject): EditOperation = when (val type = value.getString("type")) {
    "crop" -> CropOperation(value.float("left"), value.float("top"), value.float("right"), value.float("bottom"))
    "rotate" -> RotateOperation(value.optInt("quarter_turns"), value.optDouble("angle_degrees", 0.0).toFloat(), value.optBoolean("crop_to_fit", true))
    "flip" -> FlipOperation(value.optBoolean("horizontal"), value.optBoolean("vertical"))
    "exposure" -> ExposureOperation(value.float("ev"))
    "contrast" -> ContrastOperation(value.float("factor"))
    "white_balance" -> WhiteBalanceOperation(value.float("temperature"), value.float("tint"))
    "levels" -> LevelsOperation(value.getJSONArray("black").floats(), value.getJSONArray("white").floats(), value.getJSONArray("gamma").floats())
    "curves" -> CurvesOperation(value.getJSONArray("master").points(), value.getJSONArray("red").points(), value.getJSONArray("green").points(), value.getJSONArray("blue").points())
    "hsl" -> HslOperation(value.getJSONArray("ranges").let { array -> List(array.length()) { index -> array.getJSONObject(index).let { HslAdjustment(it.float("hue"), it.float("saturation"), it.float("lightness")) } } })
    "vibrance_saturation" -> VibranceSaturationOperation(value.float("vibrance"), value.float("saturation"))
    "lut" -> LutOperation(value.getString("lut_id"), value.float("strength"))
    else -> UnknownOperation(type, canonicalJson(value))
}

private fun objectOf(vararg entries: Pair<String, Any?>) = JSONObject().also { objectValue -> entries.forEach { objectValue.put(it.first, it.second) } }
private fun JSONObject.float(name: String) = getDouble(name).toFloat()
private fun JSONArray.floats() = List(length()) { getDouble(it).toFloat() }
private fun List<CurvePoint>.toJson() = JSONArray().also { array -> forEach { array.put(JSONArray().put(it.x).put(it.y)) } }
private fun JSONArray.points() = List(length()) { index -> getJSONArray(index).let { CurvePoint(it.getDouble(0).toFloat(), it.getDouble(1).toFloat()) } }

/** Canonicalizes unknown objects so their fields survive with deterministic ordering. */
private fun canonicalJson(value: Any?): String = when (value) {
    null, JSONObject.NULL -> "null"
    is JSONObject -> {
        val names = mutableListOf<String>()
        val keys = value.keys()
        while (keys.hasNext()) names += keys.next()
        names.sortWith(compareBy<String> { if (it == "type") 0 else 1 }.thenBy { it })
        names.joinToString(prefix = "{", postfix = "}") { JSONObject.quote(it) + ":" + canonicalJson(value.get(it)) }
    }
    is JSONArray -> (0 until value.length()).joinToString(prefix = "[", postfix = "]") { canonicalJson(value.get(it)) }
    is String -> JSONObject.quote(value)
    is Boolean, is Number -> value.toString()
    else -> JSONObject.quote(value.toString())
}

/**
 * A recipe file sits beside the picture and may come from anywhere: bound the work it can ask for, so a crafted file
 * cannot freeze or exhaust the app. Real edits stay far below these limits (the editor merges repeated adjustments).
 */
internal fun requireSafeLimits(operations: List<EditOperation>) {
    require(operations.size <= MAX_OPERATIONS) { "Edit recipe has too many operations: ${operations.size}" }
    val rotations = operations.filterIsInstance<RotateOperation>()
    rotations.forEach {
        require(it.angleDegrees.isFinite() && abs(it.angleDegrees) <= 360f) { "Rotation angle out of range" }
        require(it.quarterTurns in -8..8) { "Quarter turns out of range" }
    }
    require(rotations.count { abs(it.angleDegrees % 360f) > 0.000001f } <= MAX_FREE_ROTATIONS) { "Too many free rotations" }
    operations.filterIsInstance<CurvesOperation>().forEach { curves ->
        require(listOf(curves.master, curves.red, curves.green, curves.blue).all { it.size <= MAX_CURVE_POINTS }) {
            "Curve has too many points"
        }
    }
    require(operations.count { it is LutOperation } <= 1) { "Edit recipe has more than one LUT" }
}

internal const val MAX_OPERATIONS = 64
internal const val MAX_FREE_ROTATIONS = 2
internal const val MAX_CURVE_POINTS = 32
