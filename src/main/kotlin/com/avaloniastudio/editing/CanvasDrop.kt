package com.avaloniastudio.editing

import com.avaloniastudio.preview.DesignTarget
import com.avaloniastudio.preview.GridCell
import java.awt.geom.Point2D
import java.awt.geom.Rectangle2D

internal data class CanvasDrop(
    val target: DesignTarget,
    val cell: GridCell? = null,
    val slot: StackInsertion? = null,
    val rejection: String? = null,
    val dock: String? = null, val zone: Rectangle2D.Double? = null, val before: DesignTarget? = slot?.before,
)

internal data class StackInsertion(val before: DesignTarget?, val line: Rectangle2D.Double)

internal fun gridFullMessage(name: String): String = "$name is full. Select the Grid and click a row or column bar to insert a track."

internal fun canvasDropAt(
    targets: List<DesignTarget>, point: Point2D.Double, preferred: DesignTarget? = null,
): CanvasDrop? {
    val hovered = targets.asReversed().asSequence()
        .filter { it.canDrop && it.bounds.contains(point) }
        .maxByOrNull { it.depth } ?: return null
    val target = preferred?.takeIf {
        it.canDrop && it.depth == hovered.depth && it.bounds.contains(point) && it in targets
    } ?: hovered
    return when (target.kind) {
        "StackPanel", "WrapPanel" -> CanvasDrop(target, slot = flowInsertion(target, targets, point))
        "DockPanel" -> dockDrop(target, targets, point)
        "Grid" -> {
            val grid = target.grid ?: return null
            val cell = grid.cellAt(point.x - target.bounds.x, point.y - target.bounds.y)
                ?: return CanvasDrop(target, rejection = "Select this Grid and click a track bar to insert a row or column here.")
            val rejection = when {
                !grid.isOccupied(cell) -> null
                grid.nextOpenCells.isEmpty() -> gridFullMessage(target.displayName())
                else -> "Row ${cell.row}, column ${cell.column} is occupied."
            }
            CanvasDrop(target, cell = cell, rejection = rejection)
        }
        else -> CanvasDrop(target)
    }
}

internal fun flowInsertion(
    parent: DesignTarget, targets: List<DesignTarget>, point: Point2D.Double,
): StackInsertion? {
    val children = targets.filter { it.parentStart == parent.start && it.directChild && !it.bounds.isEmpty }
        .sortedBy(DesignTarget::start)
    if (children.isEmpty()) return null
    val wrap = parent.kind == "WrapPanel"
    val horizontal = (parent.layoutValues["Orientation"] ?: if (wrap) "Horizontal" else "Vertical") == "Horizontal"
    fun crossMin(child: DesignTarget) = if (horizontal) child.bounds.minY else child.bounds.minX
    fun crossMax(child: DesignTarget) = if (horizontal) child.bounds.maxY else child.bounds.maxX
    val cross = if (horizontal) point.y else point.x
    val nearest = children.minBy { maxOf(crossMin(it) - cross, cross - crossMax(it), 0.0) }
    val siblings = if (wrap) children.filter { crossMin(it) < crossMax(nearest) && crossMax(it) > crossMin(nearest) } else children
    val position = if (horizontal) point.x else point.y
    val index = siblings.indexOfFirst { position < if (horizontal) it.bounds.centerX else it.bounds.centerY }
        .takeIf { it >= 0 } ?: siblings.size
    val before = siblings.getOrNull(index)
    val previous = siblings.getOrNull(index - 1)
    val leading = before?.bounds?.let { if (horizontal) it.minX else it.minY }
    val trailing = previous?.bounds?.let { if (horizontal) it.maxX else it.maxY }
    val edge = when {
        leading == null -> checkNotNull(trailing)
        trailing != null && trailing < leading -> (trailing + leading) / 2
        else -> leading
    }
    val bounds = if (wrap) siblings.map { it.bounds as Rectangle2D }.reduce { a, b -> a.createUnion(b) } else parent.bounds
    val line = if (horizontal) Rectangle2D.Double(edge.coerceIn(bounds.minX, bounds.maxX), bounds.y, 0.0, bounds.height)
        else Rectangle2D.Double(bounds.x, edge.coerceIn(bounds.minY, bounds.maxY), bounds.width, 0.0)
    return StackInsertion(before ?: children.getOrNull(children.indexOf(siblings.last()) + 1), line)
}

internal fun dockDrop(parent: DesignTarget, targets: List<DesignTarget>, point: Point2D.Double): CanvasDrop {
    val b = parent.bounds
    val x = (point.x - b.x) / b.width
    val y = (point.y - b.y) / b.height
    val edges = listOf("Left" to x, "Top" to y, "Right" to 1-x, "Bottom" to 1-y)
    val nearest = edges.minBy { it.second }
    val fill = parent.layoutValues["LastChildFill"] != "False"
    val side = if (nearest.second > 0.25 && fill) "Fill" else nearest.first
    val area = when (side) {
        "Left" -> Rectangle2D.Double(b.x,b.y,b.width/4,b.height)
        "Right" -> Rectangle2D.Double(b.maxX-b.width/4,b.y,b.width/4,b.height)
        "Top" -> Rectangle2D.Double(b.x,b.y,b.width,b.height/4)
        "Bottom" -> Rectangle2D.Double(b.x,b.maxY-b.height/4,b.width,b.height/4)
        else -> Rectangle2D.Double(b.x+b.width/4,b.y+b.height/4,b.width/2,b.height/2)
    }
    val before = if (side != "Fill" && fill) targets.lastOrNull { it.parentStart == parent.start && it.directChild } else null
    return CanvasDrop(parent,dock=side,zone=area,before=before)
}
