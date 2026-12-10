package com.avaloniastudio.ui

import com.avaloniastudio.editing.DragAlignment
import com.avaloniastudio.editing.DragMeasurement
import com.intellij.ui.JBColor
import com.intellij.util.ui.JBUI
import com.intellij.util.ui.UIUtil
import java.awt.Color
import java.awt.BasicStroke
import java.awt.Graphics2D
import java.awt.Point
import java.awt.Rectangle
import java.awt.RenderingHints
import java.awt.geom.AffineTransform
import java.awt.geom.Point2D
import kotlin.math.ceil
import kotlin.math.roundToInt

/** Canvas-only guides in the preview's logical coordinates. */
internal class CanvasGuides {
    var rulers = true
    var dotGrid = false
    var crosshair = false
    var dragMeasurements = true
    var alignmentGuides = true

    val rulerWidth: Int get() = JBUI.scale(48)
    val rulerHeight: Int get() = JBUI.scale(22)

    fun paintDrag(
        graphics: Graphics2D, frame: Rectangle, transform: AffineTransform, pointer: Point?,
        measurements: List<DragMeasurement>, alignments: List<DragAlignment>,
    ) {
        if (measurements.isEmpty() && alignments.isEmpty()) return
        val g = graphics.create() as Graphics2D
        try {
            g.clip(frame)
            val area = g.clipBounds
            if (area.isEmpty) return
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
            for ((line, snapped) in alignments) {
                g.color = if (snapped) JBColor(0x147464, 0x60D4B7) else JBColor(0x8656A4, 0xCD9EF0)
                g.stroke = if (snapped) BasicStroke(2f)
                    else BasicStroke(1f, BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER, 1f, floatArrayOf(4f, 3f), 0f)
                g.draw(transform.createTransformedShape(line))
            }
            val boxes = mutableListOf<Rectangle>()
            g.stroke = BasicStroke(1f)
            g.font = UIUtil.getLabelFont()
            val metrics = g.fontMetrics
            val pad = JBUI.scale(4)
            for ((line, label) in measurements) {
                val first = line?.let { transform.transform(it.p1, null) }
                val last = line?.let { transform.transform(it.p2, null) }
                val color = JBColor(0x275C93, 0x89BDF6)
                g.color = color
                if (line != null && first != null && last != null) {
                    g.draw(transform.createTransformedShape(line))
                    val tick = JBUI.scale(3)
                    for (end in listOf(first, last)) {
                        val x = end.x.roundToInt()
                        val y = end.y.roundToInt()
                        if (line.y1 == line.y2) g.drawLine(x, y - tick, x, y + tick)
                        else g.drawLine(x - tick, y, x + tick, y)
                    }
                }
                val anchor = if (first != null && last != null)
                    Point2D.Double((first.x + last.x) / 2, (first.y + last.y) / 2)
                    else pointer?.let { Point2D.Double(it.x + JBUI.scale(14).toDouble(), it.y + JBUI.scale(14).toDouble()) }
                        ?: continue
                val width = metrics.stringWidth(label) + pad * 2
                val height = metrics.height + pad * 2
                val top = (anchor.y.roundToInt() - height - pad).coerceIn(area.y, maxOf(area.y, area.y + area.height - height))
                val left = (anchor.x.roundToInt() - width / 2).coerceIn(area.x, maxOf(area.x, area.x + area.width - width))
                val box = Rectangle(left, top, width, height)
                if (boxes.any(box::intersects)) box.y = (box.y + height + pad).coerceAtMost(maxOf(area.y, area.y + area.height - height))
                boxes.add(box)
                g.color = JBColor.PanelBackground
                g.fillRoundRect(box.x, box.y, width, height, pad, pad)
                g.color = color
                g.drawRoundRect(box.x, box.y, width, height, pad, pad)
                g.color = JBColor.foreground()
                g.drawString(label, box.x + pad, box.y + pad + metrics.ascent)
            }
        } finally {
            g.dispose()
        }
    }

    fun paintRulers(g: Graphics2D, viewport: Rectangle, frame: Rectangle, scaleX: Double, scaleY: Double) {
        val ruler = g.create() as Graphics2D
        try {
            ruler.color = JBColor.PanelBackground
            ruler.fillRect(0, 0, viewport.x + viewport.width, viewport.y)
            ruler.fillRect(0, viewport.y, viewport.x, viewport.height)
            ruler.color = JBColor.border()
            ruler.drawLine(0, viewport.y - 1, viewport.x + viewport.width, viewport.y - 1)
            ruler.drawLine(viewport.x - 1, 0, viewport.x - 1, viewport.y + viewport.height)
            ruler.font = UIUtil.getLabelFont().deriveFont(JBUI.scale(10f))
            ruler.color = JBColor.foreground()
            paintAxis(ruler, viewport.x, viewport.width, frame.x, frame.width, scaleX, viewport.y, true)
            paintAxis(ruler, viewport.y, viewport.height, frame.y, frame.height, scaleY, viewport.x, false)
        } finally {
            ruler.dispose()
        }
    }

    private fun paintAxis(
        g: Graphics2D,
        viewportStart: Int,
        viewportLength: Int,
        origin: Int,
        length: Int,
        scale: Double,
        edge: Int,
        horizontal: Boolean,
    ) {
        val first = maxOf(viewportStart, origin)
        val last = minOf(viewportStart + viewportLength - 1, origin + length)
        val minLabelGap = JBUI.scale(54) / scale
        var decade = 10L
        while (decade * 5 < minLabelGap) decade *= 10
        val major = when {
            decade >= minLabelGap -> decade
            decade * 2 >= minLabelGap -> decade * 2
            else -> decade * 5
        }
        val minor = major / if (major == decade * 2) 4 else 5
        var value = ceil((first - origin) / scale / minor).toLong() * minor
        val metrics = g.fontMetrics
        while (true) {
            val position = origin + (value * scale).roundToInt()
            if (position > last) break
            val labeled = value % major == 0L
            val tick = JBUI.scale(if (labeled) 7 else 4)
            if (horizontal) {
                g.drawLine(position, edge - tick, position, edge - 1)
                val x = position + JBUI.scale(2)
                val label = value.toString()
                if (labeled && x + metrics.stringWidth(label) <= viewportStart + viewportLength) {
                    g.drawString(label, x, edge - tick - JBUI.scale(1))
                }
            } else {
                g.drawLine(edge - tick, position, edge - 1, position)
                val baseline = position + metrics.ascent / 2
                val label = value.toString()
                val x = edge - tick - JBUI.scale(3) - metrics.stringWidth(label)
                if (labeled && x >= 0 && baseline + metrics.descent <= viewportStart + viewportLength) {
                    g.drawString(label, x, baseline)
                }
            }
            value += minor
        }
    }

    fun paintOverlay(g: Graphics2D, frame: Rectangle, scaleX: Double, scaleY: Double, pointer: Point?) {
        if (!dotGrid && !crosshair) return
        val overlay = g.create() as Graphics2D
        try {
            overlay.clip(frame)
            val visible = overlay.clipBounds
            if (visible.isEmpty) return
            if (dotGrid) paintDots(overlay, visible, frame, scaleX, scaleY)
            if (crosshair && pointer != null && visible.contains(pointer)) {
                overlay.color = Color(255, 255, 255, 180)
                overlay.drawLine(visible.x, pointer.y + 1, visible.x + visible.width, pointer.y + 1)
                overlay.drawLine(pointer.x + 1, visible.y, pointer.x + 1, visible.y + visible.height)
                overlay.color = Color(0, 0, 0, 155)
                overlay.drawLine(visible.x, pointer.y, visible.x + visible.width, pointer.y)
                overlay.drawLine(pointer.x, visible.y, pointer.x, visible.y + visible.height)
            }
        } finally {
            overlay.dispose()
        }
    }

    private fun paintDots(g: Graphics2D, visible: Rectangle, frame: Rectangle, scaleX: Double, scaleY: Double) {
        var spacing = 16.0
        while (spacing * minOf(scaleX, scaleY) < JBUI.scale(8)) spacing *= 2
        val stepX = spacing * scaleX
        val stepY = spacing * scaleY
        val firstColumn = ceil((visible.x - frame.x) / stepX).toInt()
        val firstRow = ceil((visible.y - frame.y) / stepY).toInt()
        val shade = Color(0, 0, 0, 110)
        val shine = Color(255, 255, 255, 180)
        val size = JBUI.scale(2)
        var row = firstRow
        while (true) {
            val y = frame.y + (row * stepY).roundToInt()
            if (y >= visible.y + visible.height) break
            var column = firstColumn
            while (true) {
                val x = frame.x + (column * stepX).roundToInt()
                if (x >= visible.x + visible.width) break
                g.color = shade
                g.fillRect(x, y, size, size)
                g.color = shine
                g.fillRect(x, y, 1, 1)
                column++
            }
            row++
        }
    }
}
