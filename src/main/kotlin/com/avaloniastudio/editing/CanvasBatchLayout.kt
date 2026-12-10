package com.avaloniastudio.editing

import com.avaloniastudio.preview.DesignTarget
import java.awt.geom.Point2D
import kotlin.math.abs

internal enum class CanvasLayoutCommand(val label: String) {
    LEFT("Align Left"), CENTER_X("Align Horizontal Centers"), RIGHT("Align Right"),
    TOP("Align Top"), CENTER_Y("Align Vertical Centers"), BOTTOM("Align Bottom"),
    WIDTH("Match Width"), HEIGHT("Match Height"),
    DISTRIBUTE_X("Distribute Horizontal Gaps"), DISTRIBUTE_Y("Distribute Vertical Gaps"),
}

internal fun planCanvasBatch(
    command: CanvasLayoutCommand, selected: List<DesignTarget>, targets: List<DesignTarget>,
    editable: Map<Int, Set<String>>,
): Map<DesignTarget, Map<String, String>>? {
    val first = selected.firstOrNull() ?: return null
    val parent = targets.firstOrNull { it.start == first.parentStart && it.kind == "Canvas" } ?: return null
    val isDistribution = command == CanvasLayoutCommand.DISTRIBUTE_X || command == CanvasLayoutCommand.DISTRIBUTE_Y
    if (selected.size < if (isDistribution) 3 else 2) return null
    if (selected.any { it.parentStart != parent.start || !it.directChild || it.moveLayout == null ||
            it.bounds.isEmpty || abs(canvasAngle(it)) > 0.001 }) return null
    val result = linkedMapOf<DesignTarget, Map<String, String>>()

    fun move(target: DesignTarget, dx: Double, dy: Double): Boolean {
        if (abs(dx) < 0.05 && abs(dy) < 0.05) return true
        val center = Point2D.Double(target.bounds.centerX, target.bounds.centerY)
        val plan = planCanvasMove(target, targets, center, Point2D.Double(center.x + dx, center.y + dy), offset = true)
            as? CanvasMove.Properties ?: return false
        if (!editable[target.start].orEmpty().containsAll(plan.values.keys) ||
            abs(plan.outline.x - target.bounds.x - dx) > 0.1 || abs(plan.outline.y - target.bounds.y - dy) > 0.1)
            return false
        result[target] = plan.values
        return true
    }

    when (command) {
        CanvasLayoutCommand.DISTRIBUTE_X, CanvasLayoutCommand.DISTRIBUTE_Y -> {
            val horizontal = command == CanvasLayoutCommand.DISTRIBUTE_X
            fun start(it: DesignTarget) = if (horizontal) it.bounds.x else it.bounds.y
            fun size(it: DesignTarget) = if (horizontal) it.bounds.width else it.bounds.height
            val ordered = selected.sortedWith(compareBy(::start, DesignTarget::start))
            val left = ordered.first()
            val right = ordered.last()
            val gap = (start(right) + size(right) - start(left) - ordered.sumOf(::size)) / (ordered.size - 1)
            if (gap < 0.0) return null
            var next = start(left) + size(left) + gap
            for (target in ordered.drop(1).dropLast(1)) {
                val delta = next - start(target)
                if (!move(target, if (horizontal) delta else 0.0, if (horizontal) 0.0 else delta)) return null
                next += size(target) + gap
            }
        }
        CanvasLayoutCommand.WIDTH, CanvasLayoutCommand.HEIGHT -> {
            val horizontal = command == CanvasLayoutCommand.WIDTH
            val size = if (horizontal) first.bounds.width else first.bounds.height
            for (target in selected.drop(1)) {
                val old = if (horizontal) target.bounds.width else target.bounds.height
                if (abs(size - old) < 0.05) continue
                val handles = availableCanvasHandles(target, targets, editable[target.start].orEmpty(), false)
                val axis = if (horizontal) handles.width else handles.height
                if (axis == null) return null
                val delta = (size - old) * if (axis.handleSide == 0.0) -1.0 else 1.0
                val plan = planHandleMove(target, targets, handles,
                    if (horizontal) CanvasHandle.WIDTH else CanvasHandle.HEIGHT, Point2D.Double(),
                    Point2D.Double(if (horizontal) delta else 0.0, if (horizontal) 0.0 else delta))
                    as? CanvasMove.Properties ?: return null
                if (abs((if (horizontal) plan.outline.width else plan.outline.height) - size) > 0.1) return null
                result[target] = plan.values
            }
        }
        else -> for (target in selected.drop(1)) {
            val bounds = target.bounds
            val reference = first.bounds
            val dx = when (command) {
                CanvasLayoutCommand.LEFT -> reference.x - bounds.x
                CanvasLayoutCommand.CENTER_X -> reference.centerX - bounds.centerX
                CanvasLayoutCommand.RIGHT -> reference.maxX - bounds.maxX
                else -> 0.0
            }
            val dy = when (command) {
                CanvasLayoutCommand.TOP -> reference.y - bounds.y
                CanvasLayoutCommand.CENTER_Y -> reference.centerY - bounds.centerY
                CanvasLayoutCommand.BOTTOM -> reference.maxY - bounds.maxY
                else -> 0.0
            }
            if (!move(target, dx, dy)) return null
        }
    }
    return result.takeIf { it.isNotEmpty() }
}
