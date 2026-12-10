package com.avaloniastudio.editing

import com.avaloniastudio.preview.DesignTarget

internal fun insertGridTrack(source: String, grid: DesignTarget, targets: List<DesignTarget>, rows: Boolean,
                             index: Int, split: Boolean): List<AxamlInsertion>? {
    val tag = AxamlStartTag.read(source, grid.start, grid.name) ?: return null
    val layout = grid.grid ?: return null
    val axis = if (rows) layout.rows else layout.columns
    val tracks = tag.gridTracks(source, grid, rows) ?: return null
    if (index !in 0..tracks.size || tracks.size >= 10000 || tracks.any { !it.editable }) return null
    val values = tracks.map { it.value }.toMutableList()
    var size = "*"
    val edits = mutableListOf<AxamlInsertion>()
    if (split) {
        val old = values.getOrNull(index - 1) ?: return null
        size = when {
            old.equals("Auto", true) -> "Auto"
            old.endsWith("*") -> ((old.dropLast(1).ifEmpty { "1" }.toDoubleOrNull() ?: return null) / 2).toString() + "*"
            else -> ((old.toDoubleOrNull() ?: return null) / 2).toString()
        }
        values[index - 1] = size
    }
    val markup = axis.markup
    val definition = if (rows) "RowDefinitions" else "ColumnDefinitions"
    if (markup == null) {
        values.add(index, size)
        edits += tag.edit(definition, values.joinToString(","))
    } else {
        val key = if (rows) "Height" else "Width"
        val type = if (rows) "RowDefinition" else "ColumnDefinition"
        val prefix = grid.name.substringBefore(':', "").let { if (it.isEmpty()) "" else "$it:" }
        val child = "<$prefix$type $key=\"$size\" />"
        val next = markup.tracks.getOrNull(index)
        if (next != null) {
            val indent = AxamlInsertion.indentation(source, next.start)
            edits += AxamlInsertion(next.start, next.start, "$child\n$indent")
        } else {
            edits += AxamlInsertion.create(source, markup.section,
                if (markup.tracks.isEmpty()) values.map { "<$prefix$type $key=\"$it\" />" }.toMutableList().apply { add(index, child) }
                else listOf(child)) ?: return null
        }
        if (split && markup.tracks.isNotEmpty()) {
            val old = markup.tracks[index - 1]
            edits += AxamlStartTag.read(source, old.start, old.name)?.edit(key, size) ?: return null
        }
    }
    val children = targets.filter { it.parentStart == grid.start }
    if (children.size != layout.occupied.size) return null
    for (child in children) {
        val pos = child.position ?: return null
        val childTag = AxamlStartTag.read(source, child.start, child.name) ?: return null
        val key = if (rows) "Grid.Row" else "Grid.Column"
        val fields = childTag.properties(source, child).associateBy { it.name }
        if (fields[key]?.editable != true || fields[key + "Span"]?.editable != true) return null
        val start = if (rows) pos.row else pos.column
        val span = if (rows) pos.rowSpan else pos.columnSpan
        if (start >= index) edits += childTag.edit(key, (start + 1).toString())
        else if (start + span > index) edits += childTag.edit(key + "Span", (span + 1).toString())
    }
    return edits
}
