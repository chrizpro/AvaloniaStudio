package com.avaloniastudio.editing

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.intellij.openapi.util.text.StringUtil
import kotlin.math.roundToInt

internal object FigmaToAxaml {
    data class Import(val markup: String, val notes: List<String>)
    const val MAX_BYTES = 1024 * 1024

    fun convert(json: String): Import {
        require(json.length <= MAX_BYTES) { "Use a Figma node response under 1 MB." }
        val input = JsonParser.parseString(json).asJsonObject
        val docs = input.obj("nodes")?.entrySet()?.mapNotNull { (_, value) ->
            value.takeIf { it.isJsonObject }?.asJsonObject?.obj("document")
        }
        val root = (if (docs == null) input.obj("document") ?: input else docs.singleOrNull())
            ?: error("Export a single frame using the Figma file nodes endpoint.")
        val notes = linkedSetOf<String>()
        var count = 0
        fun literal(text: String) = StringUtil.escapeXmlEntities(if (text.startsWith('{')) "{}$text" else text)
        fun color(value: JsonObject, opacity: Double = 1.0): String {
            val alpha = (value.number("a") ?: 1.0) * opacity
            fun channel(n: Double) = (n.coerceIn(0.0, 1.0) * 255).roundToInt()
            return "#%02X%02X%02X%02X".format(channel(alpha), channel(value.number("r") ?: 0.0),
                channel(value.number("g") ?: 0.0), channel(value.number("b") ?: 0.0))
        }
        fun layer(node: JsonObject, depth: Int): String {
            require(depth < 32 && ++count <= 500) { "Use a frame with at most 500 layers and 32 levels." }
            if (node.get("visible")?.asBoolean == false) return ""
            val name = node.string("name") ?: "Layer"
            val type = node.string("type").orEmpty()
            val mode = node.string("layoutMode")
            fun paint(key: String): String? {
                val entries = node.objects(key).filter { it.get("visible")?.asBoolean != false }
                if (entries.size > 1 || entries.any { it.string("type") != "SOLID" }) notes += "$name: used the first solid $key."
                return entries.firstOrNull { it.string("type") == "SOLID" }?.let {
                    it.obj("color")?.let { color(it, entries.first { it.string("type") == "SOLID" }.number("opacity") ?: 1.0) }
                }
            }
            val fill = paint("fills")
            val stroke = paint("strokes")
            val size = node.obj("absoluteBoundingBox")
            val widths = listOf("Width", "Height").joinToString("") { key ->
                size?.number(key.lowercase())?.takeIf { it > 0 }?.let { " $key=\"$it\"" }.orEmpty()
            }
            val effects = node.objects("effects").filter { it.get("visible")?.asBoolean != false }
            val shadow = effects.firstOrNull { it.string("type") == "DROP_SHADOW" }?.let { effect ->
                val offset = effect.obj("offset")
                effect.obj("color")?.let { " BoxShadow=\"${offset?.number("x") ?: 0.0} ${offset?.number("y") ?: 0.0} ${effect.number("radius") ?: 0.0} ${effect.number("spread") ?: 0.0} ${color(it)}\"" }
            }.orEmpty()
            if (effects.size > (if (shadow.isEmpty()) 0 else 1)) notes += "$name: skipped additional effects."
            if (type == "TEXT") {
                val text = literal(node.string("characters").orEmpty())
                val font = node.obj("style")?.number("fontSize")?.takeIf { it > 0 }?.let { " FontSize=\"$it\"" }.orEmpty()
                return "<TextBlock Text=\"$text\"$font${fill?.let { " Foreground=\"$it\"" }.orEmpty()} />"
            }
            val children = node.objects("children")
            if (children.isEmpty() && type in setOf("VECTOR", "BOOLEAN_OPERATION", "LINE", "ELLIPSE", "POLYGON", "STAR")) {
                val geometry = node.objects("fillGeometry").mapNotNull { shape ->
                    shape.string("path")?.takeIf { it.length <= 100_000 }
                        ?.let { (if (shape.string("windingRule") == "EVENODD") "F0 " else "F1 ") + it }
                }
                if (geometry.isEmpty()) {
                    notes += "$name: vector paths unavailable. Export with geometry=paths."
                    return ""
                }
                val weight = node.number("strokeWeight") ?: 1.0
                return "<Grid$widths>" + geometry.joinToString("") {
                    "<Path Data=\"${literal(it)}\" Stretch=\"None\"${fill?.let { " Fill=\"$it\"" }.orEmpty()}" +
                        "${stroke?.let { " Stroke=\"$it\" StrokeThickness=\"$weight\"" }.orEmpty()} />"
                } + "</Grid>"
            }
            if (children.isEmpty() && type !in setOf("RECTANGLE", "FRAME", "COMPONENT", "INSTANCE", "GROUP")) {
                notes += "$name: skipped unsupported layer type $type."
                return ""
            }
            val rendering = " " + listOfNotNull(fill?.let { "Background=\"$it\"" },
                stroke?.let { "BorderBrush=\"$it\" BorderThickness=\"${node.number("strokeWeight") ?: 1.0}\"" },
                node.number("cornerRadius")?.let { "CornerRadius=\"$it\"" }).joinToString(" ")
            if (children.isEmpty()) return "<Border$widths$rendering$shadow />"
            val stack = mode in setOf("HORIZONTAL", "VERTICAL")
            if (stack && (node.string("layoutWrap") == "WRAP" || node.string("primaryAxisAlignItems") == "SPACE_BETWEEN"))
                notes += "$name: simplified wrap or distributed spacing."
            if (!stack) notes += "$name: mapped layers to a Grid. Review positions and tracks."
            val panel = if (stack) "StackPanel" else "Grid"
            val options = if (stack) {
                " Orientation=\"${if (mode == "HORIZONTAL") "Horizontal" else "Vertical"}\" Spacing=\"${node.number("itemSpacing") ?: 0.0}\""
            } else {
                val rows = (node.number("gridRowCount") ?: 1.0).toInt().coerceIn(1, 100)
                val columns = (node.number("gridColumnCount") ?: 1.0).toInt().coerceIn(1, 100)
                " RowDefinitions=\"${List(rows) { "*" }.joinToString(",")}\" ColumnDefinitions=\"${List(columns) { "*" }.joinToString(",")}\""
            }
            val padding = listOf("Left", "Top", "Right", "Bottom").joinToString(",") { (node.number("padding$it") ?: 0.0).toString() }
            val body = children.joinToString("\n") { child ->
                val markup = layer(child, depth + 1)
                if (stack || markup.isEmpty()) markup else {
                    val row = (child.number("gridRowAnchorIndex") ?: 0.0).toInt().coerceIn(0, 99)
                    val column = (child.number("gridColumnAnchorIndex") ?: 0.0).toInt().coerceIn(0, 99)
                    "<Border Grid.Row=\"$row\" Grid.Column=\"$column\">$markup</Border>"
                }
            }
            return "<Border$rendering$shadow Padding=\"$padding\">\n<$panel$options>\n$body\n</$panel>\n</Border>"
        }
        val markup = layer(root, 0)
        require(markup.isNotBlank()) { "The selected node has no supported layers." }
        return Import(markup.replaceFirst(" ", " xmlns=\"https://github.com/avaloniaui\" "), notes.toList())
    }

    private fun JsonObject.obj(key: String) = get(key)?.takeIf { it.isJsonObject }?.asJsonObject
    private fun JsonObject.string(key: String) = get(key)?.takeIf { it.isJsonPrimitive }?.asString
    private fun JsonObject.number(key: String) =
        get(key)?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isNumber }?.asDouble?.takeIf { it.isFinite() }
    private fun JsonObject.objects(key: String) =
        get(key)?.takeIf { it.isJsonArray }?.asJsonArray?.mapNotNull { it.takeIf { it.isJsonObject }?.asJsonObject }.orEmpty()
}
