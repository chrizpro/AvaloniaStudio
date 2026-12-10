package com.avaloniastudio.preview

import com.google.gson.JsonObject
import java.awt.geom.Rectangle2D

data class TemplateHit(val start: Int, val bounds: Rectangle2D.Double) {
    companion object {
        fun read(json: JsonObject) = with(json) {
            TemplateHit(get("start").asInt, Rectangle2D.Double(get("x").asDouble, get("y").asDouble,
                get("width").asDouble, get("height").asDouble))
        }
    }
}

data class DesignTarget(
    val kind: String,
    val name: String,
    val start: Int,
    val end: Int,
    val empty: Boolean,
    val bounds: Rectangle2D.Double,
    val depth: Int,
    val canDrop: Boolean = true,
    val canDelete: Boolean = false,
    val parentStart: Int? = null,
    val instanceName: String? = null,
    val grid: GridLayout? = null,
    val position: GridPosition? = null,
    val directChild: Boolean = false,
    val codeBehind: String? = null,
    val events: List<DesignEvent> = emptyList(),
    val rootContentStart: Int? = null,
    val canChangeRootLayout: Boolean = false,
    val layoutProperties: List<ElementRange> = emptyList(),
    val brushes: List<DesignBrush> = emptyList(),
    val timeline: TimelineData? = null,
    val timelineProperties: List<TimelineProperty> = emptyList(),
    val parentKind: String? = null,
    val layoutValues: Map<String, String> = emptyMap(),
    val moveLayout: DesignMoveLayout? = null,
) {
    val isViewRoot: Boolean get() = parentStart == null && !canDelete && (kind == "Window" || kind == "UserControl")

    fun displayName(): String = instanceName?.takeIf { it.isNotBlank() }?.let { "$kind $it" } ?: kind

    companion object {
        fun read(json: JsonObject) = with(json) {
            DesignTarget(
                get("kind").asString, get("name").asString,
                get("start").asInt, get("end").asInt, get("empty").asBoolean,
                Rectangle2D.Double(get("x").asDouble, get("y").asDouble,
                    get("width").asDouble, get("height").asDouble),
                get("depth").asInt,
                get("canDrop")?.asBoolean ?: true,
                get("canDelete")?.asBoolean ?: false,
                get("parentStart")?.takeUnless { it.isJsonNull }?.asInt,
                get("instanceName")?.takeUnless { it.isJsonNull }?.asString,
                objectOrNull("grid")?.let(GridLayout::read),
                objectOrNull("position")?.let(GridPosition::read),
                get("directChild")?.asBoolean ?: false,
                get("codeBehind")?.takeUnless { it.isJsonNull }?.asString,
                getAsJsonArray("events")?.map {
                    val event = it.asJsonObject
                    DesignEvent(event.get("name").asString, event.get("parameters").asString,
                        event.get("csharpParameters").asString)
                }.orEmpty(),
                get("rootContentStart")?.takeUnless { it.isJsonNull }?.asInt,
                get("canChangeRootLayout")?.asBoolean ?: false,
                getAsJsonArray("layoutProperties")?.map { ElementRange.read(it.asJsonObject) }.orEmpty(),
                getAsJsonArray("brushes")?.map {
                    val brush = it.asJsonObject
                    DesignBrush(brush.get("name").asString, brush.get("owner").asString)
                }.orEmpty(),
                objectOrNull("timeline")?.let(TimelineData::read),
                getAsJsonArray("timelineProperties")?.map { TimelineProperty.read(it.asJsonObject) }.orEmpty(),
                get("parentKind")?.takeUnless { it.isJsonNull }?.asString,
                objectOrNull("layoutValues")?.entrySet()?.associate { it.key to it.value.asString }.orEmpty(),
                objectOrNull("moveLayout")?.let(DesignMoveLayout::read),
            )
        }
    }
}

data class DesignMoveLayout(val slot: Rectangle2D.Double, val scaleX: Double, val scaleY: Double) {
    companion object {
        fun read(json: JsonObject) = with(json) {
            DesignMoveLayout(Rectangle2D.Double(get("x").asDouble, get("y").asDouble,
                get("width").asDouble, get("height").asDouble), get("scaleX").asDouble, get("scaleY").asDouble)
        }
    }
}

data class DesignEvent(val name: String, val parameters: String, val csharpParameters: String)
data class DesignBrush(val name: String, val owner: String)

internal fun JsonObject.objectOrNull(name: String): JsonObject? =
    get(name)?.takeIf { it.isJsonObject }?.asJsonObject

data class ElementRange(val name: String, val start: Int, val end: Int, val empty: Boolean) {
    companion object {
        fun read(json: JsonObject) = with(json) {
            ElementRange(get("name").asString, get("start").asInt, get("end").asInt, get("empty").asBoolean)
        }
    }
}

data class DefinitionMarkup(val section: ElementRange, val tracks: List<ElementRange>, val editable: Boolean) {
    companion object {
        fun read(json: JsonObject) = with(json) {
            DefinitionMarkup(ElementRange.read(getAsJsonObject("section")),
                getAsJsonArray("tracks").map { ElementRange.read(it.asJsonObject) }, get("editable").asBoolean)
        }
    }
}

data class GridTrack(val start: Double, val end: Double)

data class GridAxis(val tracks: List<GridTrack>, val minimumCount: Int, val markup: DefinitionMarkup?) {
    companion object {
        fun read(json: JsonObject) = with(json) {
            GridAxis(getAsJsonArray("tracks").map {
                val track = it.asJsonObject
                GridTrack(track.get("start").asDouble, track.get("end").asDouble)
            }, get("minimumCount").asInt, objectOrNull("markup")?.let(DefinitionMarkup::read))
        }
    }
}

data class GridCell(val row: Int, val column: Int)

data class GridFootprint(val row: Int, val column: Int, val rowSpan: Int, val columnSpan: Int) {
    fun coversRow(index: Int): Boolean = index >= row && index - row < rowSpan

    companion object {
        fun read(json: JsonObject) = with(json) {
            GridFootprint(get("row").asInt, get("column").asInt,
                get("rowSpan").asInt, get("columnSpan").asInt)
        }
    }
}

data class GridLayout(
    val rows: GridAxis, val columns: GridAxis, val occupied: List<GridFootprint> = emptyList(),
) {
    private val columnCount get() = columns.tracks.size
    private val byColumn = occupied.sortedBy { it.column }
    val nextOpenCells: List<GridCell> by lazy(LazyThreadSafetyMode.NONE) {
        findOpenCells(0, rows.tracks.size.toLong() * columnCount)
    }

    fun isOccupied(cell: GridCell): Boolean =
        occupied.any { it.coversRow(cell.row) && cell.column >= it.column && cell.column - it.column < it.columnSpan }

    fun spanError(current: GridPosition, rowSpan: Int, columnSpan: Int): String? {
        if (rowSpan !in 1..(rows.tracks.size - current.row) || columnSpan !in 1..(columns.tracks.size - current.column))
            return "The span would extend past the Grid."
        if (rowSpan <= current.rowSpan && columnSpan <= current.columnSpan) return null
        val original = GridFootprint(current.row, current.column, current.rowSpan, current.columnSpan)
        val others = occupied.toMutableList().apply { remove(original) }
        return if (others.any { it.row < current.row + rowSpan && current.row < it.row + it.rowSpan &&
                it.column < current.column + columnSpan && current.column < it.column + it.columnSpan })
            "That span overlaps an occupied Grid cell." else null
    }

    fun suggestedCell(previous: GridPosition?, before: GridPosition?): GridCell? {
        if (before == null) return nextOpenCells.singleOrNull()
        fun offset(position: GridPosition): Long =
            position.row.coerceIn(rows.tracks.indices).toLong() * columnCount +
                position.column.coerceIn(columns.tracks.indices)
        val start = previous?.let { offset(it) + 1 } ?: 0
        return findOpenCells(start, offset(before)).singleOrNull() ?: nextOpenCells.singleOrNull()
    }

    // Only the first two free cells are needed to tell an obvious placement from an ambiguous one.
    private fun findOpenCells(start: Long, end: Long): List<GridCell> {
        if (start >= end) return emptyList()
        val open = ArrayList<GridCell>(2)
        for (row in (start / columnCount).toInt()..((end - 1) / columnCount).toInt()) {
            val rowOffset = row.toLong() * columnCount
            var column = (start - rowOffset).coerceAtLeast(0).toInt()
            val last = (end - rowOffset).coerceAtMost(columnCount.toLong()).toInt()
            for (footprint in byColumn) {
                if (!footprint.coversRow(row) || footprint.column + footprint.columnSpan <= column) continue
                while (column < minOf(footprint.column, last)) {
                    open.add(GridCell(row, column++))
                    if (open.size == 2) return open
                }
                column = maxOf(column, footprint.column + footprint.columnSpan)
                if (column >= last) break
            }
            while (column < last) {
                open.add(GridCell(row, column++))
                if (open.size == 2) return open
            }
        }
        return open
    }

    fun cellAt(x: Double, y: Double): GridCell? {
        val row = rows.tracks.indexOfFirst { y >= it.start && y < it.end }
        val column = columns.tracks.indexOfFirst { x >= it.start && x < it.end }
        return if (row >= 0 && column >= 0) GridCell(row, column) else null
    }

    companion object {
        fun read(json: JsonObject) = GridLayout(
            GridAxis.read(json.getAsJsonObject("rows")), GridAxis.read(json.getAsJsonObject("columns")),
            json.getAsJsonArray("occupied")?.map { GridFootprint.read(it.asJsonObject) }.orEmpty(),
        )
    }
}

data class GridPosition(val row: Int, val column: Int, val rowSpan: Int, val columnSpan: Int,
                        val rows: Int, val columns: Int) {
    companion object {
        fun read(json: JsonObject) = with(json) {
            GridPosition(get("row").asInt, get("column").asInt, get("rowSpan").asInt,
                get("columnSpan").asInt, get("rows").asInt, get("columns").asInt)
        }
    }
}
