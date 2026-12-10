package com.avaloniastudio.editing

import com.avaloniastudio.preview.DesignTarget
import com.avaloniastudio.preview.ElementRange
import com.intellij.openapi.util.text.StringUtil

internal enum class PropertyFormat(val choices: List<String> = emptyList()) {
    TEXT, NAME, SIZE, NUMBER, NONNEGATIVE, UNIT_INTERVAL, BOOLEAN, INTEGER, BRUSH, THICKNESS, PADDING, CANVAS_OFFSET,
    HORIZONTAL(listOf("Stretch", "Left", "Center", "Right")),
    VERTICAL(listOf("Stretch", "Top", "Center", "Bottom")),
    ORIENTATION(listOf("Vertical", "Horizontal"));

    fun accepts(value: String): Boolean = when (this) {
        TEXT -> true
        NAME -> value.isEmpty() || Regex("""[\p{L}_][\p{L}\p{N}_]*""").matches(value)
        SIZE -> value.equals("Auto", ignoreCase = true) || value.toDoubleOrNull()?.let { it.isFinite() && it >= 0 } == true
        NUMBER -> value.toDoubleOrNull()?.isFinite() == true
        NONNEGATIVE -> value.toDoubleOrNull()?.let { it.isFinite() && it >= 0 } == true
        UNIT_INTERVAL -> value.toDoubleOrNull()?.let { it in 0.0..1.0 } == true
        BOOLEAN -> value == "True" || value == "False"
        INTEGER -> value.toIntOrNull() != null
        THICKNESS -> thicknessEdges(value) != null
        PADDING -> thicknessEdges(value)?.all { it.toDouble() >= 0 } == true
        CANVAS_OFFSET -> value == "Auto" || NUMBER.accepts(value)
        HORIZONTAL, VERTICAL, ORIENTATION -> value in choices
        BRUSH -> Regex("""(?i)(#[0-9a-f]{3,4}|#[0-9a-f]{6}|#[0-9a-f]{8}|[a-z]+)""").matches(value)
    }
}

internal fun thicknessEdges(value: String): List<String>? {
    val parts = value.trim().split(Regex("""(?:\s*,\s*|\s+)"""))
    if (parts.any { it.toDoubleOrNull()?.isFinite() != true }) return null
    return when (parts.size) {
        1 -> List(4) { parts[0] }
        2 -> parts + parts
        4 -> parts
        else -> null
    }
}

internal enum class PropertyGroup(val owner: String? = null) {
    IDENTITY("Identity"),
    LAYOUT("Layoutable"),
    BEHAVIOR("InputElement"),
    APPEARANCE,
    GRID_PLACEMENT("Grid"),
    CANVAS_PLACEMENT("Canvas"),
    CONTENT("ContentControl"),
    RANGE("RangeBase"),
    TOGGLE("ToggleButton"),
    GRID_SIZE("Grid"),
    COMPONENT;
}

internal data class DesignProperty(
    val name: String,
    val value: String,
    val format: PropertyFormat,
    val editable: Boolean,
    val group: PropertyGroup,
    val limits: IntRange? = null,
    val declaredBy: String? = group.owner,
    val bindable: Boolean = true,
    val locallySet: Boolean = false,
    val choices: List<String> = format.choices,
    val extended: Boolean = false,
) {
    fun accepts(input: String): Boolean =
        (if (choices.isEmpty()) format.accepts(input) else input in choices) && (limits == null || input.toIntOrNull()?.let { it in limits } == true)
}

internal class AxamlStartTag private constructor(
    val end: Int,
    private val attributeInsertionPoint: Int,
    private val attributes: Map<String, MatchGroup>,
    private val attributeRanges: Map<String, IntRange>,
    private val prefix: String,
) {
    fun properties(source: String, target: DesignTarget): List<DesignProperty> = buildList {
        val body = if (target.empty || target.end < end) "" else source.substring(end, target.end)
        fun addProperty(
            name: String, format: PropertyFormat = PropertyFormat.TEXT, default: String = "",
            group: PropertyGroup = PropertyGroup.COMPONENT, limits: IntRange? = null,
            owner: String = group.owner ?: target.kind,
        ) {
            val attribute = attribute(name)
            if (attribute == null && Regex("""\.${Regex.escape(name)}[\s/>]""").containsMatchIn(body)) return
            if (attribute == null && name in INLINE_CONTENT && body.isNotBlank()) return
            val value = attribute?.let { StringUtil.unescapeXmlEntities(it.value) } ?: default
            add(DesignProperty(name, value, format, !value.trimStart().startsWith("{"), group, limits, owner,
                locallySet = attribute != null))
        }

        val nameAttribute = instanceNameAttribute(target.instanceName)
        add(DesignProperty("Name", value(nameAttribute).orEmpty(), PropertyFormat.NAME, true, PropertyGroup.IDENTITY,
            bindable = false, locallySet = value(nameAttribute) != null))
        addProperty("Width", PropertyFormat.SIZE, "Auto", PropertyGroup.LAYOUT)
        addProperty("Height", PropertyFormat.SIZE, "Auto", PropertyGroup.LAYOUT)
        if (target.parentKind != "Canvas") {
            addProperty("HorizontalAlignment", PropertyFormat.HORIZONTAL,
                target.layoutValues["HorizontalAlignment"] ?: "Stretch", PropertyGroup.LAYOUT)
            addProperty("VerticalAlignment", PropertyFormat.VERTICAL,
                target.layoutValues["VerticalAlignment"] ?: "Stretch", PropertyGroup.LAYOUT)
        }
        addProperty("Margin", PropertyFormat.THICKNESS, target.layoutValues["Margin"] ?: "0", PropertyGroup.LAYOUT)
        target.layoutValues["Padding"]?.let { addProperty("Padding", PropertyFormat.PADDING, it, PropertyGroup.LAYOUT) }
        target.grid?.let { grid ->
            addProperty("RowSpacing", PropertyFormat.NONNEGATIVE, "0", PropertyGroup.GRID_SIZE)
            addProperty("ColumnSpacing", PropertyFormat.NONNEGATIVE, "0", PropertyGroup.GRID_SIZE)
            for ((name, axis, attribute) in listOf(
                Triple("Rows", grid.rows, "RowDefinitions"),
                Triple("Columns", grid.columns, "ColumnDefinitions"),
            )) {
                val editable = axis.markup?.editable ?: !(this@AxamlStartTag.attribute(attribute)
                    ?.value?.trimStart()?.startsWith("{") ?: false)
                add(DesignProperty(name, axis.tracks.size.toString(), PropertyFormat.INTEGER, editable,
                    PropertyGroup.GRID_SIZE, axis.minimumCount..maxOf(axis.tracks.size, MAX_TRACKS), bindable = false))
            }
        }
        target.position?.let { pos ->
            addProperty("Grid.Row", PropertyFormat.INTEGER, pos.row.toString(), PropertyGroup.GRID_PLACEMENT,
                0..(pos.rows - pos.rowSpan))
            addProperty("Grid.Column", PropertyFormat.INTEGER, pos.column.toString(), PropertyGroup.GRID_PLACEMENT,
                0..(pos.columns - pos.columnSpan))
            addProperty("Grid.RowSpan", PropertyFormat.INTEGER, pos.rowSpan.toString(), PropertyGroup.GRID_PLACEMENT,
                1..(pos.rows - pos.row))
            addProperty("Grid.ColumnSpan", PropertyFormat.INTEGER, pos.columnSpan.toString(), PropertyGroup.GRID_PLACEMENT,
                1..(pos.columns - pos.column))
        }
        if (target.parentKind == "Canvas" || attribute("Canvas.Left") != null || attribute("Canvas.Top") != null) {
            for (edge in listOf("Left", "Top", "Right", "Bottom")) {
                addProperty("Canvas.$edge", PropertyFormat.CANVAS_OFFSET,
                    target.layoutValues["Canvas.$edge"] ?: "Auto", PropertyGroup.CANVAS_PLACEMENT)
            }
        }
        addProperty("IsEnabled", PropertyFormat.BOOLEAN, "True", PropertyGroup.BEHAVIOR)
        addProperty("Opacity", PropertyFormat.UNIT_INTERVAL, "1", PropertyGroup.APPEARANCE, owner = "Visual")
        for (brush in target.brushes) {
            addProperty(brush.name, PropertyFormat.BRUSH, group = PropertyGroup.APPEARANCE, owner = brush.owner)
        }
        if (target.brushes.any { it.name == "Stroke" }) {
            addProperty("StrokeThickness", PropertyFormat.NONNEGATIVE, "1", PropertyGroup.APPEARANCE, owner = "Shape")
        }

        when (target.kind) {
            "Button", "CheckBox", "RadioButton", "ToggleButton", "ContentControl", "ScrollViewer" ->
                addProperty("Content", group = PropertyGroup.CONTENT)
            "TextBox" -> {
                addProperty("Text")
                addProperty("Watermark")
            }
            "TextBlock" -> addProperty("Text")
            "Slider", "ProgressBar" -> {
                addProperty("Value", PropertyFormat.NUMBER, "0", PropertyGroup.RANGE)
                addProperty("Minimum", PropertyFormat.NUMBER, "0", PropertyGroup.RANGE)
                addProperty("Maximum", PropertyFormat.NUMBER, "100", PropertyGroup.RANGE)
            }
            "ComboBox", "ListBox", "TabControl" ->
                addProperty("SelectedIndex", PropertyFormat.INTEGER, "-1", owner = "SelectingItemsControl")
            "TabItem", "MenuItem" -> addProperty("Header")
            "Expander" -> addProperty("IsExpanded", PropertyFormat.BOOLEAN, "False")
            "ToggleSwitch" -> addProperty("IsChecked", PropertyFormat.BOOLEAN, "False", PropertyGroup.TOGGLE)
            "Label" -> addProperty("Content", group = PropertyGroup.CONTENT)
            "Window" -> addProperty("Title")
            "StackPanel", "WrapPanel" -> {
                addProperty("Orientation", PropertyFormat.ORIENTATION,
                    target.layoutValues["Orientation"] ?: if (target.kind == "StackPanel") "Vertical" else "Horizontal")
                for (key in if (target.kind == "StackPanel") listOf("Spacing") else listOf("ItemSpacing", "LineSpacing"))
                    addProperty(key, PropertyFormat.NUMBER, target.layoutValues[key] ?: "0")
            }
        }
        if (target.kind in CHECKABLE) addProperty("IsChecked", PropertyFormat.BOOLEAN, "False", PropertyGroup.TOGGLE)
    }

    fun deletion(source: String, target: DesignTarget): AxamlInsertion? {
        if (!target.canDelete) return null
        return deletion(source, ElementRange(target.name, target.start, target.end, target.empty))
    }

    fun elementEnd(source: String, target: ElementRange): Int? {
        if (target.empty) return end
        if (target.end < end) return null
        val closing = Regex("""</${Regex.escape(target.name)}\s*>""").matchAt(source, target.end) ?: return null
        return closing.range.last + 1
    }

    fun deletion(source: String, target: ElementRange): AxamlInsertion? {
        val elementEnd = elementEnd(source, target) ?: return null
        val lineStart = source.lastIndexOf('\n', target.start - 1) + 1
        val newline = source.indexOf('\n', elementEnd)
        val lineEnd = if (newline < 0) source.length else newline
        val takesWholeLine = source.substring(lineStart, target.start).isBlank() &&
            source.substring(elementEnd, lineEnd).isBlank()
        return if (takesWholeLine) {
            AxamlInsertion(lineStart, if (newline < 0) lineEnd else newline + 1, "")
        } else {
            AxamlInsertion(target.start, elementEnd, "")
        }
    }

    fun edit(name: String, value: String): AxamlInsertion {
        val encoded = StringUtil.escapeXmlEntities(value).replace("\n", "&#10;").replace("\r", "&#13;")
        val existing = attribute(name)
        return if (existing != null) {
            AxamlInsertion(existing.range.first, existing.range.last + 1, encoded)
        } else {
            val qualified = if ('.' in name) "$prefix$name" else name
            AxamlInsertion(attributeInsertionPoint, attributeInsertionPoint, " $qualified=\"$encoded\"")
        }
    }

    fun attributeNames(): Set<String> = attributes.keys

    fun canEditCanvasRotation(source: String, target: DesignTarget): Boolean {
        val angle = target.layoutValues["CanvasRotation"]?.toDoubleOrNull() ?: return false
        if (target.timeline?.tracks?.any { it.property == "RenderTransform" } == true) return false
        val body = if (target.empty || target.end < end) "" else source.substring(end, target.end)
        if (Regex("""\.RenderTransform[\s/>]""").containsMatchIn(body)) return false
        val transform = value("RenderTransform") ?: return kotlin.math.abs(angle) < 0.00001
        return Regex("""rotate\([+-]?(?:\d+(?:\.\d*)?|\.\d+)deg\)""").matches(transform.trim())
    }

    fun value(name: String): String? = attribute(name)?.value?.let(StringUtil::unescapeXmlEntities)

    fun instanceNameAttribute(instanceName: String?): String = when {
        "Name" in attributes -> "Name"
        instanceName != null -> attributes.keys.firstOrNull {
            it.endsWith(":Name") && value(it) == instanceName
        } ?: "Name"
        else -> "Name"
    }

    fun removeAttribute(name: String): AxamlInsertion? =
        (attributeRanges[name] ?: attributeRanges.entries.firstOrNull {
            '.' in name && it.key.substringAfter(':') == name
        }?.value)?.let { AxamlInsertion(it.first, it.last + 1, "") }

    fun addAttributes(markup: String): AxamlInsertion =
        AxamlInsertion(attributeInsertionPoint, attributeInsertionPoint, markup)

    fun gridTracks(source: String, target: DesignTarget, rows: Boolean): List<GridTrackValue>? {
        val grid = target.grid ?: return null
        val axis = if (rows) grid.rows else grid.columns
        val field = if (rows) "Height" else "Width"
        axis.markup?.let { markup ->
            if (!markup.editable || (markup.tracks.isNotEmpty() && markup.tracks.size != axis.tracks.size)) return null
            return axis.tracks.indices.map { index ->
                val range = markup.tracks.getOrNull(index)
                val tag = range?.let { read(source, it.start, it.name) ?: return null }
                val value = tag?.value(field) ?: "*"
                GridTrackValue(value, range == null || (tag != null && !value.trimStart().startsWith("{") &&
                    (range.empty || !source.substring(tag.end, range.end).contains(".$field"))))
            }
        }
        val definition = value(if (rows) "RowDefinitions" else "ColumnDefinitions").orEmpty()
        if (definition.trimStart().startsWith("{")) return List(axis.tracks.size) { GridTrackValue(definition, false) }
        val parts = definition.trim().split(Regex("""[\s,]+""")).filter(String::isNotEmpty)
        if (parts.isNotEmpty() && parts.size != axis.tracks.size) return null
        return List(axis.tracks.size) { index -> GridTrackValue(parts.getOrElse(index) { "*" }, true) }
    }

    fun editGridTracks(source: String, target: DesignTarget, rows: Boolean, values: List<String>): List<AxamlInsertion>? {
        val existing = gridTracks(source, target, rows) ?: return null
        if (values.size != existing.size) return null
        val changed = values.indices.filter { values[it] != existing[it].value }
        if (changed.isEmpty()) return emptyList()
        if (changed.any { !existing[it].editable || !validGridTrack(values[it]) }) return null
        val grid = target.grid ?: return null
        val axis = if (rows) grid.rows else grid.columns
        val markup = axis.markup
        return if (markup == null) {
            listOf(edit(if (rows) "RowDefinitions" else "ColumnDefinitions", values.joinToString(",")))
        } else if (markup.tracks.isEmpty()) {
            val kind = if (rows) "RowDefinition Height" else "ColumnDefinition Width"
            AxamlInsertion.create(source, markup.section, values.map { "<$prefix$kind=\"$it\" />" })?.let(::listOf)
        } else changed.map { index ->
            val range = markup.tracks.getOrNull(index) ?: return null
            val tag = read(source, range.start, range.name) ?: return null
            tag.edit(if (rows) "Height" else "Width", values[index])
        }
    }

    fun resizeGrid(source: String, target: DesignTarget, name: String, count: Int): List<AxamlInsertion>? {
        val grid = target.grid ?: return null
        val rows = name == "Rows"
        val axis = if (rows) grid.rows else grid.columns
        if (count !in axis.minimumCount..maxOf(axis.tracks.size, MAX_TRACKS)) return null
        val markup = axis.markup
        if (markup != null) {
            if (!markup.editable) return null
            if (count < markup.tracks.size) {
                return markup.tracks.drop(count).map { track ->
                    val tag = read(source, track.start, track.name) ?: return null
                    tag.deletion(source, track) ?: return null
                }
            }
            val localName = if (rows) "RowDefinition Height" else "ColumnDefinition Width"
            val children = List(count - markup.tracks.size) { "<$prefix$localName=\"*\" />" }
            return AxamlInsertion.create(source, markup.section, children)?.let(::listOf)
        }
        val attributeName = if (rows) "RowDefinitions" else "ColumnDefinitions"
        val definition = attribute(attributeName)?.value?.let(StringUtil::unescapeXmlEntities).orEmpty()
        val current = when {
            ',' in definition -> definition.split(',').map(String::trim)
            axis.tracks.size == 1 -> listOf(definition.trim())
            else -> definition.trim().split(TRACK_SEPARATOR)
        }.filter(String::isNotBlank)
        val value = List(count) { current.getOrNull(it) ?: "*" }.joinToString(",")
        return listOf(edit(attributeName, value))
    }

    private fun attribute(name: String): MatchGroup? = attributes[name] ?: attributes["$prefix$name"]

    companion object {
        private const val MAX_TRACKS = 10_000
        private val TRACK_SEPARATOR = Regex("""\s+""")
        private val INLINE_CONTENT = setOf("Content", "Text")
        private val CHECKABLE = setOf("CheckBox", "RadioButton", "ToggleButton")
        private val ATTRIBUTE = Regex("""\s+([^\s=<>/]+)\s*=\s*(?:"([^"]*)"|'([^']*)')""")
        private val TAG_END = Regex("""\s*/?>""")

        fun read(source: String, start: Int, name: String): AxamlStartTag? {
            if (!source.startsWith("<$name", start)) return null
            var offset = start + name.length + 1
            val attributes = mutableMapOf<String, MatchGroup>()
            val attributeRanges = mutableMapOf<String, IntRange>()
            while (offset < source.length) {
                val end = TAG_END.matchAt(source, offset)
                if (end != null) {
                    val prefix = name.substringBefore(':', "").let { if (it.isEmpty()) "" else "$it:" }
                    return AxamlStartTag(end.range.last + 1, offset, attributes, attributeRanges, prefix)
                }
                val attribute = ATTRIBUTE.matchAt(source, offset) ?: return null
                attributes[attribute.groupValues[1]] = attribute.groups[2] ?: attribute.groups[3] ?: return null
                attributeRanges[attribute.groupValues[1]] = attribute.range
                offset = attribute.range.last + 1
            }
            return null
        }
    }
}

internal data class GridTrackValue(val value: String, val editable: Boolean)

internal fun validGridTrack(value: String): Boolean {
    if (value.equals("Auto", ignoreCase = true) || value == "*") return true
    val number = value.removeSuffix("*")
    return gridTrackNumber.matches(number) && number.toDoubleOrNull()?.let { it.isFinite() && it >= 0 } == true
}

private val gridTrackNumber = Regex("""[+\-]?(?:\d+(?:\.\d*)?|\.\d+)(?:[eE][+\-]?\d+)?""")
