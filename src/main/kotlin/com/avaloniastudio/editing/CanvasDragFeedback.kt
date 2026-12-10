package com.avaloniastudio.editing

import com.avaloniastudio.preview.DesignTarget
import java.awt.geom.Line2D
import java.awt.geom.Rectangle2D
import java.util.Locale
import kotlin.math.abs

internal data class DragMeasurement(val line: Line2D.Double?, val label: String)
internal data class DragAlignment(val line: Line2D.Double, val snapped: Boolean)
internal data class GuidedCanvasMove(val move: CanvasMove, val alignments: List<DragAlignment> = emptyList())

internal fun dragMeasurements(target: DesignTarget, move: CanvasMove): List<DragMeasurement> {
    val plan = move as? CanvasMove.Properties ?: return emptyList()
    val layout = target.moveLayout ?: return emptyList()
    val slot = layout.slot
    val box = plan.outline
    val values = plan.values
    if ("RenderTransform" in values) return listOf(DragMeasurement(null, "${readout(plan.angle)}°"))
    if ("Width" in values || "Height" in values) {
        return listOf(DragMeasurement(null, "${readout(box.width / layout.scaleX)} × ${readout(box.height / layout.scaleY)}"))
    }
    if ("Grid.Row" in values || "Grid.Column" in values) {
        val oldPosition = target.position ?: return emptyList()
        val row = values["Grid.Row"]?.toIntOrNull() ?: oldPosition.row
        val column = values["Grid.Column"]?.toIntOrNull() ?: oldPosition.column
        return listOf(DragMeasurement(null, "Row ${row}, column ${column}"))
    }
    val margin = thicknessEdges(values["Margin"] ?: target.layoutValues["Margin"] ?: "0")?.map(String::toDouble)
        ?: return emptyList()
    if ("Margin" in values) {
        val right = if (target.parentKind == "Canvas")
            "Canvas.Left" !in target.layoutValues && "Canvas.Right" in target.layoutValues
        else target.layoutValues["HorizontalAlignment"] == "Right"
        val bottom = if (target.parentKind == "Canvas")
            "Canvas.Top" !in target.layoutValues && "Canvas.Bottom" in target.layoutValues
        else target.layoutValues["VerticalAlignment"] == "Bottom"
        return listOf(
            if (right) marginMeasurement(Line2D.Double(slot.maxX, box.centerY, box.maxX, box.centerY),
                (slot.maxX - box.maxX) / layout.scaleX, margin[2], "Right")
            else marginMeasurement(Line2D.Double(slot.x, box.centerY, box.x, box.centerY),
                (box.x - slot.x) / layout.scaleX, margin[0], "Left"),
            if (bottom) marginMeasurement(Line2D.Double(box.centerX, slot.maxY, box.centerX, box.maxY),
                (slot.maxY - box.maxY) / layout.scaleY, margin[3], "Bottom")
            else marginMeasurement(Line2D.Double(box.centerX, slot.y, box.centerX, box.y),
                (box.y - slot.y) / layout.scaleY, margin[1], "Top"),
        )
    }
    if (values.keys.none { it.startsWith("Canvas.") }) return emptyList()
    val effective = target.layoutValues + values
    val right = "Canvas.Left" !in effective && "Canvas.Right" in effective
    val bottom = "Canvas.Top" !in effective && "Canvas.Bottom" in effective
    val horizontal = if (right) "Canvas.Right" else "Canvas.Left"
    val vertical = if (bottom) "Canvas.Bottom" else "Canvas.Top"
    return listOf(
        DragMeasurement(
            Line2D.Double(if (right) slot.maxX else slot.minX, box.centerY,
                if (right) box.maxX + margin[2] * layout.scaleX else box.x - margin[0] * layout.scaleX, box.centerY),
            "$horizontal ${readout(effective[horizontal]?.toDoubleOrNull() ?: 0.0)}",
        ),
        DragMeasurement(
            Line2D.Double(box.centerX, if (bottom) slot.maxY else slot.minY, box.centerX,
                if (bottom) box.maxY + margin[3] * layout.scaleY else box.y - margin[1] * layout.scaleY),
            "$vertical ${readout(effective[vertical]?.toDoubleOrNull() ?: 0.0)}",
        ),
    )
}

private fun marginMeasurement(line: Line2D.Double, gap: Double, margin: Double, side: String): DragMeasurement {
    val value = "Margin.$side ${readout(margin)}"
    return DragMeasurement(line, if (abs(gap - margin) < 0.1) value else "$side gap ${readout(gap)} · $value")
}

private fun readout(value: Double): String = String.format(Locale.ROOT, "%.1f", value).removeSuffix(".0")

private data class AlignmentCandidate(
    val axis: Int, val edge: Int, val coordinate: Double, val delta: Double, val reference: Rectangle2D,
) {
    fun line(box: Rectangle2D) = if (axis == 0)
        Line2D.Double(coordinate, minOf(box.minY, reference.minY), coordinate, maxOf(box.maxY, reference.maxY))
        else Line2D.Double(minOf(box.minX, reference.minX), coordinate, maxOf(box.maxX, reference.maxX), coordinate)

    fun reached(box: Rectangle2D, scale: Double): Boolean =
        abs(edges(box, axis)[edge] - coordinate) * scale <= 0.75
}

internal fun guideCanvasMove(
    target: DesignTarget, targets: List<DesignTarget>, initial: CanvasMove,
    scaleX: Double, scaleY: Double, thresholdPixels: Double, snap: Boolean,
    replan: (Double, Double) -> CanvasMove,
): GuidedCanvasMove {
    val original = initial as? CanvasMove.Properties ?: return GuidedCanvasMove(initial)
    if (!original.isTranslation()) return GuidedCanvasMove(initial)
    val slot = target.moveLayout?.slot ?: return GuidedCanvasMove(initial)
    val references = listOf<Rectangle2D>(slot) + targets.asSequence()
        .filter { it.start != target.start && it.parentStart == target.parentStart && !it.bounds.isEmpty }
        .sortedBy(DesignTarget::start)
        .map { canvasOutline(it.bounds, canvasAngle(it), canvasAspect(it)).bounds2D }
        .toList()
    fun bounds(move: CanvasMove.Properties) = canvasOutline(move.outline, move.angle, canvasAspect(target)).bounds2D
    val box = bounds(original)
    val scales = listOf(scaleX, scaleY)
    val candidates = scales.mapIndexedNotNull { axis, scale ->
        nearestAlignment(box, references, axis, thresholdPixels / scale)
    }
    if (candidates.isEmpty()) return GuidedCanvasMove(original)
    if (!snap) return GuidedCanvasMove(original, candidates.map { DragAlignment(it.line(box), false) })

    // Try both axes first. A layout restriction can prevent one axis from snapping.
    val choices = listOf(candidates) + candidates.sortedBy { abs(it.delta) * scales[it.axis] }.map(::listOf)
    for (choice in choices.distinct()) {
        val dx = choice.firstOrNull { it.axis == 0 }?.delta ?: 0.0
        val dy = choice.firstOrNull { it.axis == 1 }?.delta ?: 0.0
        val adjusted = replan(dx, dy) as? CanvasMove.Properties ?: continue
        if (!adjusted.isTranslation()) continue
        val adjustedBox = bounds(adjusted)
        if (choice.all { it.reached(adjustedBox, scales[it.axis]) }) {
            return GuidedCanvasMove(adjusted, choice.map { DragAlignment(it.line(adjustedBox), true) })
        }
    }
    return GuidedCanvasMove(original, candidates.map { DragAlignment(it.line(box), false) })
}

private fun CanvasMove.Properties.isTranslation(): Boolean =
    "Margin" in values || values.keys.any { it.startsWith("Canvas.") }

private fun nearestAlignment(
    box: Rectangle2D, references: List<Rectangle2D>, axis: Int, limit: Double,
): AlignmentCandidate? {
    val edges = edges(box, axis)
    var nearest: AlignmentCandidate? = null
    var distance = limit
    for (reference in references) {
        val positions = edges(reference, axis)
        for ((edge, value) in edges.withIndex()) {
            for ((other, coordinate) in positions.withIndex()) {
                if ((edge == 1) != (other == 1)) continue
                val delta = coordinate - value
                val gap = abs(delta)
                if (gap <= limit && (nearest == null || gap < distance - 0.0001)) {
                    nearest = AlignmentCandidate(axis, edge, coordinate, delta, reference)
                    distance = gap
                }
            }
        }
    }
    return nearest
}

private fun edges(box: Rectangle2D, axis: Int): List<Double> =
    if (axis == 0) listOf(box.minX, box.centerX, box.maxX) else listOf(box.minY, box.centerY, box.maxY)
