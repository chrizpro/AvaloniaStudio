package com.avaloniastudio.editing

import com.avaloniastudio.preview.DesignTarget
import com.avaloniastudio.preview.GridCell
import com.avaloniastudio.preview.GridFootprint
import java.awt.geom.Point2D
import java.awt.geom.Rectangle2D
import kotlin.math.abs
import kotlin.math.round

internal sealed interface CanvasMove {
    data class Properties(
        val values: Map<String, String>, val outline: Rectangle2D.Double, val angle: Double = 0.0,
    ) : CanvasMove
    data class Reorder(val parent: DesignTarget, val before: DesignTarget?, val outline: Rectangle2D.Double,
        val cell: GridCell? = null, val placement: Map<String,String> = emptyMap()) : CanvasMove
    data class Blocked(val message: String) : CanvasMove
}

internal fun planCanvasMove(
    target: DesignTarget, targets: List<DesignTarget>, start: Point2D.Double, pointer: Point2D.Double, offset: Boolean = false,
): CanvasMove {
    val layout = target.moveLayout ?: return CanvasMove.Blocked("This control is positioned by its parent.")
    val parent = targets.firstOrNull { it.start == target.parentStart }
        ?: return CanvasMove.Blocked("This control is positioned by its parent.")
    val dx = pointer.x - start.x
    val dy = pointer.y - start.y
    if (offset && parent.kind != "Canvas") return moveByMargin(target, dx, dy)
    if (!offset && target.directChild && target.canDelete && (!parent.bounds.contains(pointer) || parent.kind == "DockPanel")) {
        val peers = targets.filterNot { it.start == target.start || it.start in (target.start + 1) until target.end }
        val drop = if (parent.kind == "DockPanel" && parent.bounds.contains(pointer)) dockDrop(parent, peers, pointer)
            else canvasDropAt(peers, pointer)
        if (drop != null && !drop.target.isViewRoot && (drop.target.start != parent.start || parent.kind == "DockPanel")) {
            drop.rejection?.let { return CanvasMove.Blocked(it) }
            val placement = when {
                drop.target.kind == "Canvas" -> mapOf(
                    "Canvas.Left" to format(pointer.x - drop.target.bounds.x),
                    "Canvas.Top" to format(pointer.y - drop.target.bounds.y))
                drop.dock != null && drop.dock != "Fill" -> mapOf("DockPanel.Dock" to drop.dock)
                else -> emptyMap()
            }
            return CanvasMove.Reorder(drop.target, drop.before, drop.slot?.line ?: drop.zone ?: drop.target.bounds, drop.cell, placement)
        }
    }
    val structural = CanvasMove.Blocked("Hold Alt and drag to adjust Margin.")
    return when (parent.kind) {
        "Canvas" -> moveWithinCanvas(target, dx, dy)
        "Grid" -> {
            val grid = parent.grid
            val position = target.position
            val from = grid?.cellAt(start.x - parent.bounds.x, start.y - parent.bounds.y)
            val to = grid?.cellAt(pointer.x - parent.bounds.x, pointer.y - parent.bounds.y)
            if (grid != null && position != null && from != null && to != null && from != to) {
                val cell = GridCell(position.row + to.row - from.row, position.column + to.column - from.column)
                moveToCell(target, parent, cell)
            } else if (layout.slot.contains(pointer)) structural
            else CanvasMove.Blocked("Drag to an available cell in the same Grid.")
        }
        "StackPanel" -> {
            val horizontal = parent.layoutValues["Orientation"] == "Horizontal"
            reorderStack(target, parent, targets, dx, dy, horizontal)
                ?: structural
        }
        "WrapPanel" -> {
            val peers = targets.filter { it.start != target.start }
            val slot = flowInsertion(parent, peers, pointer)
            if (slot != null && parent.bounds.contains(pointer) && target.directChild && target.canDelete)
                CanvasMove.Reorder(parent, slot.before, slot.line)
            else structural
        }
        else -> structural
    }
}

internal fun planMarginDrag(
    target: DesignTarget, start: Point2D.Double, pointer: Point2D.Double,
): CanvasMove {
    val layout = target.moveLayout ?: return CanvasMove.Blocked("This control is positioned by its parent.")
    val dx = pointer.x - start.x
    val dy = pointer.y - start.y
    if (target.parentKind != "Canvas") return moveByMargin(target, dx, dy)

    val edges = thicknessEdges(target.layoutValues["Margin"] ?: "0")
        ?.map(String::toDouble)?.toMutableList() ?: return noSpace()
    val slot = layout.slot
    val bounds = target.bounds
    val angle = canvasAngle(target)
    val visual = canvasOutline(bounds, angle, canvasAspect(target)).bounds2D
    val x = shiftWithinSlot(visual.x, visual.width, slot.x, slot.width, dx)
    val y = shiftWithinSlot(visual.y, visual.height, slot.y, slot.height, dy)
    if (abs(x / layout.scaleX) < 0.05 && abs(y / layout.scaleY) < 0.05) return noSpace()
    val fromRight = "Canvas.Left" !in target.layoutValues && "Canvas.Right" in target.layoutValues
    val fromBottom = "Canvas.Top" !in target.layoutValues && "Canvas.Bottom" in target.layoutValues
    if (fromRight) edges[2] -= x / layout.scaleX else edges[0] += x / layout.scaleX
    if (fromBottom) edges[3] -= y / layout.scaleY else edges[1] += y / layout.scaleY
    return CanvasMove.Properties(mapOf("Margin" to edges.joinToString(",", transform = ::format)),
        bounds.shift(x, y), angle)
}

private fun moveWithinCanvas(target: DesignTarget, dx: Double, dy: Double): CanvasMove {
    val layout = target.moveLayout ?: error("Expected Canvas layout.")
    val slot = layout.slot
    val bounds = target.bounds
    val angle = canvasAngle(target)
    val visual = canvasOutline(bounds, angle, layout.scaleX / layout.scaleY).bounds2D
    val x = shiftWithinSlot(visual.x, visual.width, slot.x, slot.width, dx)
    val y = shiftWithinSlot(visual.y, visual.height, slot.y, slot.height, dy)
    val values = buildMap {
        fun offset(leading: String, trailing: String, delta: Double) {
            if (abs(delta) < 0.05) return
            val leadingValue = target.layoutValues[leading]?.toDoubleOrNull()
            val trailingValue = target.layoutValues[trailing]?.toDoubleOrNull()
            if (leadingValue == null && trailingValue != null) put(trailing, format(trailingValue - delta))
            else put(leading, format((leadingValue ?: 0.0) + delta))
        }
        offset("Canvas.Left", "Canvas.Right", x / layout.scaleX)
        offset("Canvas.Top", "Canvas.Bottom", y / layout.scaleY)
    }
    return if (values.isEmpty()) noSpace() else CanvasMove.Properties(values, bounds.shift(x, y), angle)
}

private fun moveToCell(target: DesignTarget, parent: DesignTarget, cell: GridCell): CanvasMove {
    val grid = parent.grid ?: error("Expected Grid layout.")
    val current = target.position ?: error("Expected Grid position.")
    if (cell.row !in 0..(grid.rows.tracks.size - current.rowSpan) ||
        cell.column !in 0..(grid.columns.tracks.size - current.columnSpan)) {
        return CanvasMove.Blocked("The control's span does not fit in that cell.")
    }
    val footprint = GridFootprint(current.row, current.column, current.rowSpan, current.columnSpan)
    val others = grid.occupied.toMutableList().apply { remove(footprint) }
    if (others.any {
        it.row < cell.row + current.rowSpan && cell.row < it.row + it.rowSpan &&
            it.column < cell.column + current.columnSpan && cell.column < it.column + it.columnSpan
    }) return CanvasMove.Blocked("That Grid cell is occupied.")
    val left = grid.columns.tracks[cell.column].start
    val top = grid.rows.tracks[cell.row].start
    val right = grid.columns.tracks[cell.column + current.columnSpan - 1].end
    val bottom = grid.rows.tracks[cell.row + current.rowSpan - 1].end
    return CanvasMove.Properties(buildMap {
        if (cell.row != current.row) put("Grid.Row", cell.row.toString())
        if (cell.column != current.column) put("Grid.Column", cell.column.toString())
    }, Rectangle2D.Double(parent.bounds.x + left, parent.bounds.y + top, right - left, bottom - top))
}

private fun reorderStack(
    target: DesignTarget, parent: DesignTarget, targets: List<DesignTarget>, dx: Double, dy: Double, horizontal: Boolean,
): CanvasMove.Reorder? {
    if (!target.canDelete || !target.directChild || !parent.canDrop) return null
    val delta = if (horizontal) dx else dy
    if (delta == 0.0) return null
    val siblings = targets.filter { it.parentStart == parent.start && it.directChild && !it.bounds.isEmpty }
    val index = siblings.indexOf(target)
    if (index < 0 || siblings.size < 2) return null
    fun center(item: DesignTarget) = if (horizontal) item.bounds.centerX else item.bounds.centerY
    val peers = siblings.filter { it.start != target.start }
    val before = peers.firstOrNull { center(it) > center(target) + delta }
    if (before?.start == siblings.getOrNull(index + 1)?.start) return null
    val edge = (before ?: peers.last()).moveLayout?.slot ?: (before ?: peers.last()).bounds
    val thickness = 2.0
    val line = if (horizontal) Rectangle2D.Double(if (before != null) edge.x else edge.maxX, edge.y, thickness, edge.height)
        else Rectangle2D.Double(edge.x, if (before != null) edge.y else edge.maxY, edge.width, thickness)
    return CanvasMove.Reorder(parent, before, line)
}

private fun moveByMargin(target: DesignTarget, dx: Double, dy: Double): CanvasMove {
    val layout = target.moveLayout ?: error("Expected parent layout.")
    val edges = thicknessEdges(target.layoutValues["Margin"] ?: "0")?.map(String::toDouble)?.toMutableList()
        ?: return noSpace()
    val slot = layout.slot
    val bounds = target.bounds

    fun moveAxis(
        index: Int, scale: Double, position: Double, size: Double, origin: Double, extent: Double,
        delta: Double, alignment: String,
    ): Double {
        val leading = edges[index]
        val trailing = edges[index + 2]
        val room = (extent - size) / scale
        if (room <= 0.1 || (alignment == "Stretch" && room - leading - trailing <= 0.1)) return 0.0
        val shift = shiftWithinSlot(position, size, origin, extent, delta)
        if (abs(shift / scale) < 0.05) return 0.0
        val gap = ((position + shift - origin) / scale).coerceIn(0.0, room)
        val opposite = room - gap
        when (alignment) {
            "Left", "Top" -> {
                edges[index] = gap
                edges[index + 2] = trailing.coerceIn(0.0, opposite)
            }
            "Right", "Bottom" -> {
                edges[index] = leading.coerceIn(0.0, gap)
                edges[index + 2] = opposite
            }
            else -> {
                val difference = gap - opposite
                val anchor = if (shift > 0) trailing + difference else leading
                edges[index] = anchor.coerceIn(maxOf(0.0, difference), gap)
                edges[index + 2] = edges[index] - difference
            }
        }
        return shift
    }

    val x = moveAxis(0, layout.scaleX, bounds.x, bounds.width, slot.x, slot.width, dx,
        target.layoutValues["HorizontalAlignment"] ?: "Stretch")
    val y = moveAxis(1, layout.scaleY, bounds.y, bounds.height, slot.y, slot.height, dy,
        target.layoutValues["VerticalAlignment"] ?: "Stretch")
    return if (x == 0.0 && y == 0.0) noSpace()
    else CanvasMove.Properties(mapOf("Margin" to edges.joinToString(",", transform = ::format)), bounds.shift(x, y))
}

private fun shiftWithinSlot(position: Double, size: Double, origin: Double, extent: Double, delta: Double): Double {
    if (delta == 0.0 || extent <= size) return 0.0
    val min = minOf(0.0, origin - position)
    val max = maxOf(0.0, origin + extent - size - position)
    return delta.coerceIn(min, max)
}

private fun Rectangle2D.Double.shift(x: Double, y: Double) = Rectangle2D.Double(this.x + x, this.y + y, width, height)

private fun format(value: Double): String = (round(value * 10.0) / 10.0).toString().removeSuffix(".0")

private fun noSpace() = CanvasMove.Blocked("There is no room to move the control in that direction.")
