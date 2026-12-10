package com.avaloniastudio.editing

import com.avaloniastudio.preview.DesignTarget
import java.awt.Shape
import java.awt.geom.AffineTransform
import java.awt.geom.Point2D
import java.awt.geom.Rectangle2D
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.round

internal enum class CanvasHandle(val label: String) {
    MOVE("Move"), ROTATE("Rotate"), WIDTH("Resize width"), HEIGHT("Resize height"), CORNER("Resize width and height"),
}

internal data class CanvasHandles(
    val move: Boolean = false, val rotate: Boolean = false, val width: ResizeAxis? = null, val height: ResizeAxis? = null,
)

internal data class ResizeAxis(val size: Double, val minimum: Double, val maximum: Double, val scale: Double, val anchor: Double) {
    val handleSide: Double get() = if (anchor == 1.0) 0.0 else 1.0

    fun resize(delta: Double): Double {
        val direction = if (anchor == 1.0) -1.0 else 1.0
        val factor = if (anchor == 0.5) 2 else 1
        return (size + direction * factor * delta / scale).coerceIn(minimum, maximum)
    }
}

internal fun canvasAngle(target: DesignTarget): Double = target.layoutValues["CanvasRotation"]?.toDoubleOrNull() ?: 0.0
internal fun canvasAspect(target: DesignTarget): Double = target.moveLayout?.let { it.scaleX / it.scaleY } ?: 1.0

internal fun canvasOutline(bounds: Rectangle2D.Double, degrees: Double, aspect: Double = 1.0): Shape {
    if (abs(degrees) < 0.00001) return bounds
    return rotation(bounds, degrees, aspect).createTransformedShape(bounds)
}

internal fun controlContains(target: DesignTarget, point: Point2D.Double): Boolean =
    canvasOutline(target.bounds, canvasAngle(target), canvasAspect(target)).contains(point)

internal fun rotation(bounds: Rectangle2D.Double, degrees: Double, aspect: Double = 1.0): AffineTransform =
    AffineTransform().apply {
        translate(bounds.centerX, bounds.centerY)
        scale(aspect, 1.0)
        rotate(Math.toRadians(degrees))
        scale(1.0 / aspect, 1.0)
        translate(-bounds.centerX, -bounds.centerY)
    }

internal fun availableCanvasHandles(
    target: DesignTarget, targets: List<DesignTarget>, editable: Set<String>, canEditRotation: Boolean,
): CanvasHandles {
    val layout = target.moveLayout ?: return CanvasHandles()
    if (target.bounds.isEmpty || target.kind == "GridSplitter") return CanvasHandles()
    val parent = targets.firstOrNull { it.start == target.parentStart } ?: return CanvasHandles()
    val origin = Point2D.Double(target.bounds.centerX, target.bounds.centerY)
    val shift = minOf(1.0, target.bounds.width / 4, target.bounds.height / 4)
    val probes = listOf(Point2D.Double(origin.x - shift, origin.y), Point2D.Double(origin.x + shift, origin.y),
        Point2D.Double(origin.x, origin.y - shift), Point2D.Double(origin.x, origin.y + shift))
    val canShift = probes.any { pointer ->
        val plan = planCanvasMove(target, targets, origin, pointer, offset = true)
        plan is CanvasMove.Properties && plan.values.keys.all { it in editable }
    }
    val canChangeOrder = parent.kind in setOf("StackPanel", "WrapPanel") && target.canDelete && target.directChild && parent.canDrop &&
        targets.any { it.start != target.start && it.parentStart == parent.start && it.directChild && !it.bounds.isEmpty }
    val canChangeCell = parent.kind == "Grid" && target.position != null && parent.grid?.nextOpenCells?.isNotEmpty() == true &&
        ("Grid.Row" in editable || "Grid.Column" in editable)
    val angle = canvasAngle(target)
    val canRotate = canEditRotation && "CanvasRotation" in target.layoutValues &&
        listOf(-15.0, 15.0, -90.0, 90.0).any {
            fits(layout.slot, canvasOutline(target.bounds, angle + it, canvasAspect(target)).bounds2D)
        }
    return CanvasHandles(canShift || canChangeOrder || canChangeCell, canRotate,
        resizeAxis(target, parent, true).takeIf { "Width" in editable },
        resizeAxis(target, parent, false).takeIf { "Height" in editable })
}

private fun resizeAxis(target: DesignTarget, parent: DesignTarget, horizontal: Boolean): ResizeAxis? {
    val layout = target.moveLayout ?: return null
    if (parent.kind == "StackPanel" && (parent.layoutValues["Orientation"] == "Horizontal") == horizontal) return null
    val property = if (horizontal) "Width" else "Height"
    val alignment = target.layoutValues[if (horizontal) "HorizontalAlignment" else "VerticalAlignment"] ?: "Stretch"
    val bounds = target.bounds
    val slot = layout.slot
    val scale = if (horizontal) layout.scaleX else layout.scaleY
    val position = if (horizontal) bounds.x else bounds.y
    val origin = if (horizontal) slot.x else slot.y
    val extent = (if (horizontal) slot.width else slot.height) / scale
    val size = (if (horizontal) bounds.width else bounds.height) / scale
    val margins = thicknessEdges(target.layoutValues["Margin"] ?: "0")?.map(String::toDouble) ?: return null
    val leading = margins[if (horizontal) 0 else 1]
    val trailing = margins[if (horizontal) 2 else 3]
    if (parent.kind != "Canvas" && alignment == "Stretch" && property !in target.layoutValues &&
        extent - size - leading - trailing <= 0.1) return null
    val anchor = if (parent.kind == "Canvas") {
        val near = if (horizontal) "Canvas.Left" else "Canvas.Top"
        val far = if (horizontal) "Canvas.Right" else "Canvas.Bottom"
        if (near !in target.layoutValues && far in target.layoutValues) 1.0 else 0.0
    } else when (alignment) {
        "Left", "Top" -> 0.0
        "Right", "Bottom" -> 1.0
        else -> 0.5
    }
    val start = (position - origin) / scale
    val available = if (parent.kind != "Canvas") extent - leading - trailing
        else if (anchor == 1.0) start + size - leading else extent - start - trailing
    val minimum = maxOf(1.0, target.layoutValues["Min$property"]?.toDoubleOrNull() ?: 0.0)
    val maximum = minOf(available, target.layoutValues["Max$property"]?.toDoubleOrNull() ?: Double.POSITIVE_INFINITY)
    if (maximum <= minimum + 0.1 || size !in (minimum - 0.1)..(maximum + 0.1)) return null
    return ResizeAxis(size, minimum, maximum, scale, anchor)
}

internal fun planHandleMove(
    target: DesignTarget, targets: List<DesignTarget>, handles: CanvasHandles, handle: CanvasHandle,
    start: Point2D.Double, pointer: Point2D.Double, offset: Boolean = false,
): CanvasMove {
    val bounds = target.bounds
    val layout = target.moveLayout ?: return CanvasMove.Blocked("This control has no editable layout slot.")
    val angle = canvasAngle(target)
    val aspect = canvasAspect(target)
    val dx = pointer.x - start.x
    val dy = pointer.y - start.y
    return when (handle) {
        CanvasHandle.MOVE -> planCanvasMove(target, targets, Point2D.Double(bounds.centerX, bounds.centerY),
            Point2D.Double(bounds.centerX + dx, bounds.centerY + dy), offset)
        CanvasHandle.ROTATE -> {
            fun pointerAngle(point: Point2D.Double) =
                atan2(point.y - bounds.centerY, (point.x - bounds.centerX) / aspect)
            val degrees = normalizedDegrees(angle + Math.toDegrees(pointerAngle(pointer) - pointerAngle(start)))
            if (!fits(layout.slot, canvasOutline(bounds, degrees, aspect).bounds2D))
                CanvasMove.Blocked("The rotated control would extend past its Canvas.")
            else CanvasMove.Properties(mapOf("RenderTransform" to "rotate(${number(degrees)}deg)"), bounds, degrees)
        }
        CanvasHandle.WIDTH, CanvasHandle.HEIGHT, CanvasHandle.CORNER -> {
            val axisX = handles.width.takeIf { handle != CanvasHandle.HEIGHT }
            val axisY = handles.height.takeIf { handle != CanvasHandle.WIDTH }
            val direction = rotation(bounds, -angle, aspect)
                .deltaTransform(Point2D.Double(dx, dy), null)
            val desiredW = axisX?.resize(direction.x)
            val desiredH = axisY?.resize(direction.y)
            fun outline(fraction: Double): Rectangle2D.Double {
                val dw = if (axisX != null && desiredW != null) (desiredW - axisX.size) * axisX.scale * fraction else 0.0
                val dh = if (axisY != null && desiredH != null) (desiredH - axisY.size) * axisY.scale * fraction else 0.0
                return Rectangle2D.Double(bounds.x - dw * (axisX?.anchor ?: 0.0), bounds.y - dh * (axisY?.anchor ?: 0.0),
                    bounds.width + dw, bounds.height + dh)
            }
            var fraction = 1.0
            if (angle != 0.0 && !fits(layout.slot, canvasOutline(outline(fraction), angle, aspect).bounds2D)) {
                var lower = 0.0
                var upper = 1.0
                repeat(12) {
                    val mid = (lower + upper) / 2
                    if (fits(layout.slot, canvasOutline(outline(mid), angle, aspect).bounds2D)) lower = mid else upper = mid
                }
                fraction = lower
            }
            val preview = outline(fraction)
            val values = buildMap {
                if (axisX != null && abs(preview.width - bounds.width) >= 0.05) put("Width", number(preview.width / axisX.scale))
                if (axisY != null && abs(preview.height - bounds.height) >= 0.05) put("Height", number(preview.height / axisY.scale))
            }
            if (values.isEmpty()) CanvasMove.Blocked("The control has reached its size limits.")
            else CanvasMove.Properties(values, preview, angle)
        }
    }
}

private fun fits(slot: Rectangle2D, shape: Rectangle2D): Boolean =
    shape.minX >= slot.minX - 0.05 && shape.minY >= slot.minY - 0.05 &&
        shape.maxX <= slot.maxX + 0.05 && shape.maxY <= slot.maxY + 0.05

private fun normalizedDegrees(value: Double): Double = (value + 540.0) % 360.0 - 180.0

private fun number(value: Double): String = (round(value * 10.0) / 10.0).toString().removeSuffix(".0")
