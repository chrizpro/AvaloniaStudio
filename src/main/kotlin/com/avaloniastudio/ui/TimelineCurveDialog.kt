package com.avaloniastudio.ui

import com.avaloniastudio.preview.AnimationCurve
import com.intellij.openapi.project.Project
import com.intellij.openapi.ui.ComboBox
import com.intellij.openapi.ui.DialogWrapper
import com.intellij.openapi.ui.ValidationInfo
import com.intellij.ui.JBColor
import com.intellij.ui.components.JBTextField
import com.intellij.util.ui.FormBuilder
import com.intellij.util.ui.JBUI
import java.awt.Dimension
import java.awt.Graphics
import java.awt.Graphics2D
import java.awt.RenderingHints
import java.awt.geom.Path2D
import java.awt.event.MouseAdapter
import java.awt.event.MouseEvent
import javax.swing.JPanel
import javax.swing.JComponent
import javax.swing.event.DocumentEvent
import javax.swing.event.DocumentListener

internal class TimelineCurveDialog(project: Project, initial: AnimationCurve?) : DialogWrapper(project) {
    data class Selection(val curve: AnimationCurve?)

    private val presets = linkedMapOf(
        "Linear" to AnimationCurve(0.0, 0.0, 1.0, 1.0),
        "Ease In" to AnimationCurve(0.42, 0.0, 1.0, 1.0),
        "Ease Out" to AnimationCurve(0.0, 0.0, 0.58, 1.0),
        "Ease In-Out" to AnimationCurve(0.42, 0.0, 0.58, 1.0),
    )
    private val preset = ComboBox((presets.keys + "Custom").toTypedArray())
    private val fields = List(4) { JBTextField(6) }
    private var loading = false
    private val graph = object : JComponent() {
        private val inset get() = JBUI.scale(18)
        private val plotWidth get() = (width - 2 * inset - 1).coerceAtLeast(1)
        private val plotHeight get() = (height - 2 * inset - 1).coerceAtLeast(1)
        private fun x(value: Double) = inset + plotWidth * value
        private fun y(value: Double) = inset + plotHeight * (1 - value)
        override fun getPreferredSize() = Dimension(JBUI.scale(380), JBUI.scale(218))

        init {
            toolTipText = "Drag either control point or edit the coordinates below."
            val mouse = object : MouseAdapter() {
                private var point = -1
                override fun mousePressed(event: MouseEvent) {
                    val curve = readCurve() ?: return
                    val first = event.point.distance(x(curve.x1), y(curve.y1))
                    val second = event.point.distance(x(curve.x2), y(curve.y2))
                    if (minOf(first, second) <= JBUI.scale(14)) point = if (first <= second) 0 else 1
                }
                override fun mouseDragged(event: MouseEvent) {
                    val curve = readCurve() ?: return
                    if (point < 0) return
                    fun limit(value: Double) = kotlin.math.round(value.coerceIn(0.0, 1.0) * 1000) / 1000
                    val x = limit((event.x - inset).toDouble() / plotWidth)
                    val y = limit(1 - (event.y - inset).toDouble() / plotHeight)
                    updateFields(if (point == 0) curve.copy(x1 = x, y1 = y) else curve.copy(x2 = x, y2 = y))
                    preset.selectedItem = "Custom"
                }
                override fun mouseReleased(event: MouseEvent) { point = -1 }
            }
            addMouseListener(mouse)
            addMouseMotionListener(mouse)
        }

        override fun paintComponent(graphics: Graphics) {
            val g = graphics.create() as Graphics2D
            try {
                g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
                g.color = JBColor(0xFAFBFD, 0x252830)
                g.fillRect(0, 0, width, height)
                g.color = JBColor(0xE0E5ED, 0x3B414D)
                for (index in 1..3) {
                    val at = index / 4.0
                    g.draw(java.awt.geom.Line2D.Double(x(at), y(0.0), x(at), y(1.0)))
                    g.draw(java.awt.geom.Line2D.Double(x(0.0), y(at), x(1.0), y(at)))
                }
                g.color = JBColor(0xABB4C3, 0x667080)
                g.drawRect(inset, inset, plotWidth, plotHeight)
                g.draw(java.awt.geom.Line2D.Double(x(0.0), y(0.0), x(1.0), y(1.0)))
                val curve = readCurve() ?: return
                g.color = JBColor(0x697D9B, 0x8A9FBC)
                g.draw(java.awt.geom.Line2D.Double(x(0.0), y(0.0), x(curve.x1), y(curve.y1)))
                g.draw(java.awt.geom.Line2D.Double(x(1.0), y(1.0), x(curve.x2), y(curve.y2)))
                val shape = Path2D.Double().apply {
                    moveTo(x(0.0), y(0.0))
                    curveTo(x(curve.x1), y(curve.y1), x(curve.x2), y(curve.y2), x(1.0), y(1.0))
                }
                g.color = JBColor(0x2764D6, 0x6296FF)
                g.stroke = java.awt.BasicStroke(JBUI.scale(2.5f))
                g.draw(shape)
                val radius = JBUI.scale(5)
                for ((x, y) in listOf(x(curve.x1) to y(curve.y1), x(curve.x2) to y(curve.y2))) {
                    g.fill(java.awt.geom.Ellipse2D.Double(x - radius, y - radius, 2.0 * radius, 2.0 * radius))
                }
            } finally {
                g.dispose()
            }
        }
    }

    init {
        title = "Timeline Easing Curve"
        val starting = initial ?: presets.getValue("Linear")
        preset.selectedItem = presets.entries.firstOrNull { it.value == starting }?.key ?: "Custom"
        updateFields(starting)
        preset.addActionListener {
            if (!loading) presets[preset.selectedItem]?.let(::updateFields)
        }
        fields.forEach { field ->
            field.document.addDocumentListener(object : DocumentListener {
                override fun insertUpdate(event: DocumentEvent) = changed()
                override fun removeUpdate(event: DocumentEvent) = changed()
                override fun changedUpdate(event: DocumentEvent) = changed()
                private fun changed() {
                    if (!loading) {
                        loading = true
                        preset.selectedItem = "Custom"
                        loading = false
                    }
                    graph.repaint()
                }
            })
        }
        init()
    }

    override fun createCenterPanel(): JComponent {
        val preview = JPanel(java.awt.BorderLayout()).apply {
            border = JBUI.Borders.customLine(JBColor.border())
            add(graph)
        }
        val form = FormBuilder.createFormBuilder().addLabeledComponent("Preset", preset).addComponent(preview)
        fields.zip(listOf("X1", "Y1", "X2", "Y2")).forEach { (field, label) ->
            form.addLabeledComponent(label, field)
        }
        return form.panel
    }

    override fun doValidate(): ValidationInfo? =
        if (readCurve() == null) ValidationInfo("Enter four control-point values between 0 and 1.") else null

    fun choose(): Selection? = if (showAndGet()) {
        Selection(readCurve()?.takeUnless { it == presets.getValue("Linear") })
    } else null

    private fun updateFields(curve: AnimationCurve) {
        loading = true
        listOf(curve.x1, curve.y1, curve.x2, curve.y2).zip(fields).forEach { (number, field) ->
            field.text = number.toString()
        }
        loading = false
        graph.repaint()
    }

    private fun readCurve(): AnimationCurve? {
        val numbers = fields.map { it.text.trim().toDoubleOrNull()?.takeIf { value -> value in 0.0..1.0 } ?: return null }
        return AnimationCurve(numbers[0], numbers[1], numbers[2], numbers[3])
    }
}
