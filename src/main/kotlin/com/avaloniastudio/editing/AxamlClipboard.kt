package com.avaloniastudio.editing

import com.avaloniastudio.preview.DesignTarget
import com.avaloniastudio.preview.ElementRange
import com.avaloniastudio.preview.GridCell

/** Copy and paste of AXAML elements between the designer and the system clipboard. */
internal object AxamlClipboard {
    private val NAME_ATTRIBUTE = Regex("""(?<=\s)((?:[A-Za-z_][\w.-]*:)?Name)(\s*=\s*)(["'])([^"']*)\3""")

    /** Markup for the outermost selected elements, with their shared indentation removed. */
    fun copy(source: String, selected: List<DesignTarget>): String? {
        val outermost = selected.filter { item -> selected.none { it.start < item.start && item.start < it.end } }
            .sortedBy { it.start }
        if (outermost.isEmpty()) return null
        return outermost.map { target ->
            val tag = AxamlStartTag.read(source, target.start, target.name) ?: return null
            val end = tag.elementEnd(source, ElementRange(target.name, target.start, target.end, target.empty)) ?: return null
            dedent(source.substring(target.start, end), AxamlInsertion.indentation(source, target.start))
        }.joinToString("\n")
    }

    /** Splits clipboard text into top-level elements, or null when it is not a sequence of elements. */
    fun elements(text: String): List<String>? {
        val source = text.trim().removePrefix("﻿")
        if (!source.startsWith('<')) return null
        val result = mutableListOf<String>()
        var depth = 0
        var elementStart = -1
        var index = 0
        while (index < source.length) {
            val char = source[index]
            if (char != '<') {
                if (depth == 0 && !char.isWhitespace()) return null
                index++
                continue
            }
            when {
                source.startsWith("<!--", index) -> {
                    index = source.indexOf("-->", index).takeIf { it >= 0 }?.plus(3) ?: return null
                    continue
                }
                source.startsWith("<![CDATA[", index) -> {
                    if (depth == 0) return null
                    index = source.indexOf("]]>", index).takeIf { it >= 0 }?.plus(3) ?: return null
                    continue
                }
                source.startsWith("<?", index) || source.startsWith("<!", index) -> return null
            }
            val close = tagEnd(source, index) ?: return null
            when {
                source[index + 1] == '/' -> {
                    depth--
                    if (depth < 0) return null
                    if (depth == 0) result += source.substring(elementStart, close + 1)
                }
                source[close - 1] == '/' -> if (depth == 0) result += source.substring(index, close + 1)
                else -> {
                    if (depth == 0) elementStart = index
                    depth++
                }
            }
            index = close + 1
        }
        return result.takeIf { depth == 0 && it.isNotEmpty() && it.all { element -> elementName(element).isNotEmpty() } }
    }

    fun elementName(markup: String): String = markup.drop(1).takeWhile { !it.isWhitespace() && it != '/' && it != '>' }

    /** Gives every Name in the markup a value that is not in [used], and records the new names. */
    fun uniqueNames(markup: String, used: MutableSet<String>): String = NAME_ATTRIBUTE.replace(markup) { match ->
        val name = match.groupValues[4]
        if (name.isEmpty()) return@replace match.value
        val unique = if (name !in used) name else {
            val stem = name.trimEnd { it.isDigit() }.ifEmpty { name }
            generateSequence(2) { it + 1 }.map { "$stem$it" }.first { it !in used }
        }
        used += unique
        match.groupValues[1] + match.groupValues[2] + match.groupValues[3] + unique + match.groupValues[3]
    }

    fun namesIn(source: String): Set<String> = NAME_ATTRIBUTE.findAll(source).map { it.groupValues[4] }.toSet()

    /**
     * Adjusts attached layout properties on the top-level element for its new parent. Returns null when a Grid
     * parent has no free cell for it. [taken] tracks cells claimed by earlier elements of the same paste.
     */
    fun place(markup: String, parent: DesignTarget, siblings: List<DesignTarget>, taken: MutableSet<GridCell>): String? {
        val name = elementName(markup)
        val tag = AxamlStartTag.read(markup, 0, name) ?: return markup
        val edits = mutableListOf<AxamlInsertion>()
        fun remove(vararg names: String) = names.forEach { attribute -> tag.removeAttribute(attribute)?.let(edits::add) }
        if (parent.kind != "Canvas") remove("Canvas.Left", "Canvas.Top", "Canvas.Right", "Canvas.Bottom")
        if (parent.kind != "DockPanel") remove("DockPanel.Dock")
        val grid = parent.grid
        if (parent.kind != "Grid" || grid == null) {
            remove("Grid.Row", "Grid.Column", "Grid.RowSpan", "Grid.ColumnSpan")
        } else {
            fun number(attribute: String, default: Int) = tag.value(attribute)?.trim()?.toIntOrNull() ?: default
            val row = number("Grid.Row", 0)
            val column = number("Grid.Column", 0)
            val rowSpan = number("Grid.RowSpan", 1).coerceAtLeast(1)
            val columnSpan = number("Grid.ColumnSpan", 1).coerceAtLeast(1)
            val cells = (row until row + rowSpan).flatMap { r -> (column until column + columnSpan).map { GridCell(r, it) } }
            val fits = row + rowSpan <= grid.rows.tracks.size && column + columnSpan <= grid.columns.tracks.size &&
                cells.none { grid.isOccupied(it) || it in taken }
            if (fits) taken += cells else {
                val open = grid.nextOpenCells.firstOrNull { it !in taken } ?: return null
                taken += open
                remove("Grid.RowSpan", "Grid.ColumnSpan")
                edits += tag.edit("Grid.Row", open.row.toString())
                edits += tag.edit("Grid.Column", open.column.toString())
            }
        }
        if (parent.kind == "Canvas") {
            val left = tag.value("Canvas.Left")?.toDoubleOrNull()
            val top = tag.value("Canvas.Top")?.toDoubleOrNull()
            val overlaps = siblings.any { sibling ->
                sibling.parentStart == parent.start &&
                    sibling.layoutValues["Canvas.Left"]?.toDoubleOrNull() == left &&
                    sibling.layoutValues["Canvas.Top"]?.toDoubleOrNull() == top
            }
            if (overlaps && left != null && top != null) {
                edits += tag.edit("Canvas.Left", number(left + PASTE_OFFSET))
                edits += tag.edit("Canvas.Top", number(top + PASTE_OFFSET))
            }
        }
        return edits.sortedWith(compareByDescending<AxamlInsertion> { it.start }.thenByDescending { it.end })
            .fold(markup) { text, edit -> text.substring(0, edit.start) + edit.text + text.substring(edit.end) }
    }

    /** Prefixes every line after the first with [indent]; the insertion indents the first line. */
    fun indentTail(markup: String, indent: String): String =
        markup.lines().mapIndexed { index, line -> if (index == 0 || line.isBlank()) line else indent + line }
            .joinToString("\n")

    private fun dedent(markup: String, indent: String): String =
        markup.lines().mapIndexed { index, line ->
            if (index > 0 && indent.isNotEmpty() && line.startsWith(indent)) line.substring(indent.length) else line
        }.joinToString("\n")

    private fun tagEnd(source: String, start: Int): Int? {
        var quote: Char? = null
        for (index in start + 1 until source.length) {
            val char = source[index]
            if (quote != null) {
                if (char == quote) quote = null
            } else when (char) {
                '"', '\'' -> quote = char
                '<' -> return null
                '>' -> return index
            }
        }
        return null
    }

    private fun number(value: Double): String = value.toString().removeSuffix(".0")

    private const val PASTE_OFFSET = 16.0
}
