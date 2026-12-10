package com.avaloniastudio.preview

import com.google.gson.JsonObject
import java.math.BigDecimal
import kotlin.math.pow
import kotlin.math.roundToInt

data class TimelineProperty(
    val attribute: String, val owner: String, val type: String, val kind: String?,
    val initial: String?, val reason: String?,
) {
    val editable get() = reason == null && kind != null
    val discrete get() = kind == "boolean"
    val hint get() = when (kind) {
        "boolean" -> "True or False"
        "color" -> "#RRGGBB or #AARRGGBB"
        "edges" -> "1, 2, or 4 numbers separated by commas"
        "pair" -> "2 numbers separated by commas"
        "rect" -> "4 numbers separated by commas"
        "integer" -> "Whole number"
        else -> "Number"
    }

    fun normalize(raw: String): String? {
        val text = raw.trim()
        return when (kind) {
            "boolean" -> listOf("True", "False").firstOrNull { it.equals(text, true) }
            "color" -> text.takeIf { colorPattern.matches(it) }?.uppercase()
            "integer" -> text.toLongOrNull()?.takeIf { number ->
                when (type) {
                    "Byte" -> number in 0..255
                    "Int16" -> number in Short.MIN_VALUE..Short.MAX_VALUE
                    "UInt16" -> number in 0..65535
                    "UInt32" -> number in 0..UInt.MAX_VALUE.toLong()
                    else -> number in Int.MIN_VALUE..Int.MAX_VALUE
                } && (attribute !in positiveGridProperties || number >= 1) &&
                    (attribute !in gridIndexes || number >= 0)
            }?.toString()
            "number" -> text.toDoubleOrNull()?.takeIf { number ->
                number.isFinite() && (type != "Single" || number.toFloat().isFinite()) &&
                    if (attribute == "Opacity") number in 0.0..1.0
                    else attribute !in nonnegativeSizes || number >= 0
            }?.let(::format)
            "edges", "pair", "rect" -> components(text)?.joinToString(",") { format(it) }
            else -> null
        }
    }

    fun interpolate(from: String, to: String, fraction: Double): String {
        if (fraction <= 0) return from
        if (fraction >= 1) return to
        val first = normalize(from) ?: return from
        val second = normalize(to) ?: return from
        fun mix(a: Double, b: Double) = a * (1 - fraction) + b * fraction
        return when (kind) {
            "number" -> format(mix(first.toDouble(), second.toDouble()))
            "integer" -> mix(first.toDouble(), second.toDouble()).toLong().toString()
            "color" -> {
                val left = colorChannels(first)
                val right = colorChannels(second)
                left.zip(right).mapIndexed { index, (a, b) ->
                    if (index == 0) mix(a.toDouble(), b.toDouble()).roundToInt()
                    else {
                        fun linear(channel: Int): Double {
                            val unit = channel / 255.0
                            return if (unit <= 0.04045) unit / 12.92 else ((unit + 0.055) / 1.055).pow(2.4)
                        }
                        val channel = mix(linear(a), linear(b))
                        val srgb = if (channel <= 0.0031308) channel * 12.92 else 1.055 * channel.pow(1 / 2.4) - 0.055
                        (srgb * 255).roundToInt().coerceIn(0, 255)
                    }
                }.joinToString("", prefix = "#") { "%02X".format(it) }
            }
            "edges", "pair", "rect" -> components(first)!!.zip(components(second)!!)
                .joinToString(",") { (a, b) -> format(mix(a, b)) }
            else -> from
        }
    }

    private fun components(text: String): List<Double>? {
        val numbers = text.split(',').map { it.trim().toDoubleOrNull()?.takeIf(Double::isFinite) ?: return null }
        return when (kind) {
            "pair" -> numbers.takeIf { it.size == 2 && (type != "Size" || it.all { value -> value >= 0 }) }
            "rect" -> numbers.takeIf { it.size == 4 && it[2] >= 0 && it[3] >= 0 }
            "edges" -> when (numbers.size) {
                1 -> List(4) { numbers[0] }
                2 -> if (type == "Thickness") numbers + numbers else null
                4 -> numbers
                else -> null
            }
            else -> null
        }
    }

    override fun toString(): String = attribute

    companion object {
        private val colorPattern = Regex("#(?:[A-Fa-f0-9]{6}|[A-Fa-f0-9]{8})")
        private val positiveGridProperties = setOf("Grid.RowSpan", "Grid.ColumnSpan")
        private val gridIndexes = setOf("Grid.Row", "Grid.Column")
        private val nonnegativeSizes = setOf("Width", "Height", "MinWidth", "MinHeight", "MaxWidth", "MaxHeight")
        private fun format(value: Double): String = BigDecimal.valueOf(value).stripTrailingZeros().toPlainString()
        private fun colorChannels(text: String): List<Int> =
            (if (text.length == 7) "FF" + text.drop(1) else text.drop(1)).chunked(2).map { it.toInt(16) }

        fun read(json: JsonObject): TimelineProperty = with(json) {
            fun string(name: String) = get(name)?.takeUnless { it.isJsonNull }?.asString
            TimelineProperty(get("attribute").asString, get("owner").asString, get("type").asString,
                string("kind"), string("initial"), string("reason"))
        }
    }
}

data class AnimationKey(val time: Int, val value: String, val curve: AnimationCurve? = null)

data class AnimationCurve(val x1: Double, val y1: Double, val x2: Double, val y2: Double) {
    fun map(progress: Double): Double {
        if (progress <= 0.0 || progress >= 1.0) return progress.coerceIn(0.0, 1.0)
        var low = 0.0
        var high = 1.0
        repeat(24) {
            val mid = (low + high) * 0.5
            if (cubic(mid, x1, x2) < progress) low = mid else high = mid
        }
        return cubic((low + high) * 0.5, y1, y2)
    }

    private fun cubic(t: Double, a: Double, b: Double): Double {
        val u = 1 - t
        return 3 * u * u * t * a + 3 * u * t * t * b + t * t * t
    }
}

data class AnimationTrack(
    val property: String, val duration: Int, val curve: AnimationCurve?, val keys: List<AnimationKey>,
) {
    fun previewValue(time: Int, descriptor: TimelineProperty, holdKeyedValues: Boolean): String? {
        if (!holdKeyedValues) return sample(time, descriptor)
        return keys.lastOrNull { it.time <= time }?.value ?: keys.firstOrNull()?.value
    }

    fun sample(time: Int, descriptor: TimelineProperty): String? {
        val first = keys.firstOrNull() ?: return null
        val progress = (time.toDouble() / duration).coerceIn(0.0, 1.0)
        val eased = (curve?.map(progress) ?: progress) * duration
        if (eased <= first.time) return first.value
        val rightIndex = keys.indexOfFirst { it.time >= eased }
        if (rightIndex < 0) return keys.last().value
        val right = keys[rightIndex]
        val left = keys[rightIndex - 1]
        val fraction = (eased - left.time) / (right.time - left.time)
        return descriptor.interpolate(left.value, right.value, right.curve?.map(fraction) ?: fraction)
    }
}

data class TimelineData(
    val styles: ElementRange?, val style: ElementRange?, val editable: Boolean, val tracks: List<AnimationTrack>,
) {
    companion object {
        fun read(json: JsonObject): TimelineData = with(json) {
            TimelineData(objectOrNull("styles")?.let(ElementRange::read), objectOrNull("style")?.let(ElementRange::read),
                get("editable").asBoolean, getAsJsonArray("tracks").mapNotNull { element ->
                    val item = element.asJsonObject
                    val property = item.get("property").asString
                    val curve = item.get("curve")?.takeIf { it.isJsonArray }?.asJsonArray
                        ?.map { it.asDouble }?.takeIf { it.size == 4 }
                        ?.let { AnimationCurve(it[0], it[1], it[2], it[3]) }
                    AnimationTrack(property, item.get("duration").asInt, curve, item.getAsJsonArray("keys").map {
                        with(it.asJsonObject) { AnimationKey(get("time").asDouble.roundToInt(), get("value").asString,
                            get("curve")?.takeIf { it.isJsonArray }?.asJsonArray?.map { it.asDouble }
                                ?.takeIf { it.size == 4 }?.let { AnimationCurve(it[0], it[1], it[2], it[3]) }) }
                    })
                })
        }
    }
}

data class TimelineSample(val start: Int, val values: Map<String, String>)
