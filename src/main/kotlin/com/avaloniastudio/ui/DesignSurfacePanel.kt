package com.avaloniastudio.ui

import com.intellij.ui.JBColor
import com.intellij.ui.components.JBLabel
import com.intellij.util.ui.JBUI
import com.intellij.util.ui.UIUtil
import java.awt.BorderLayout
import java.awt.Graphics
import java.awt.Graphics2D
import java.awt.RenderingHints
import java.awt.event.ComponentAdapter
import java.awt.event.ComponentEvent
import java.awt.image.BufferedImage
import javax.swing.JComponent
import javax.swing.JPanel
import javax.swing.SwingConstants

/**
 * Design surface: a status bar on top, and a canvas that paints the latest
 * rendered frame centered at the current zoom.
 */
class DesignSurfacePanel : JPanel(BorderLayout()) {

    val canvas = CanvasComponent()

    private val statusLabel = JBLabel("Starting preview…", SwingConstants.CENTER).apply {
        foreground = JBColor.GRAY
        border = JBUI.Borders.empty(4)
    }

    var status: String = "Starting preview…"
        set(value) {
            field = value
            statusLabel.text = value.ifBlank { " " }
        }

    var frameScale: Double = 1.0

    var frame: BufferedImage? = null
        set(value) {
            field = value
            canvas.repaint()
        }

    var zoom: Double = 1.0
        set(value) {
            field = value.coerceIn(0.05, 8.0)
            canvas.repaint()
        }

    init {
        background = JBColor.PanelBackground
        add(statusLabel, BorderLayout.NORTH)
        add(canvas, BorderLayout.CENTER)
    }

    inner class CanvasComponent : JComponent() {

        var onResized: ((Int, Int) -> Unit)? = null

        init {
            isOpaque = true
            addComponentListener(object : ComponentAdapter() {
                override fun componentResized(e: ComponentEvent) {
                    onResized?.invoke(width, height)
                }
            })
        }

        /** Display scale of the monitor this canvas is on (1.0, 1.5, 2.0…). */
        fun displayScale(): Double =
            graphicsConfiguration?.defaultTransform?.scaleX ?: 1.0

        override fun paintComponent(g: Graphics) {
            val g2 = g as Graphics2D
            g2.color = UIUtil.getPanelBackground().darker().darker()
            g2.fillRect(0, 0, width, height)

            val img = frame ?: return

            // Frame pixels are at frameScale; logical size is pixels/scale.
            val logicalW = img.width / frameScale
            val logicalH = img.height / frameScale
            val drawW = (logicalW * zoom).toInt()
            val drawH = (logicalH * zoom).toInt()
            val x = (width - drawW) / 2
            val y = (height - drawH) / 2

            // Subtle shadow/backing under the surface.
            g2.color = JBColor(0x9AA0A6.toInt() and 0xffffff, 0x3C3F41)
            g2.fillRect(x - 1, y - 1, drawW + 2, drawH + 2)

            g2.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR)
            g2.drawImage(img, x, y, drawW, drawH, null)
        }
    }
}
