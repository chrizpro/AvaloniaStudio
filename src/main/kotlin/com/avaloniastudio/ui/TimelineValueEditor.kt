package com.avaloniastudio.ui

import com.avaloniastudio.preview.TimelineProperty
import com.intellij.openapi.project.Project
import com.intellij.ui.ColorChooserService
import com.intellij.ui.components.JBLabel
import com.intellij.ui.components.JBTextField
import com.intellij.util.ui.JBUI
import java.awt.CardLayout
import java.awt.Color
import java.awt.FlowLayout
import java.awt.event.FocusAdapter
import java.awt.event.FocusEvent
import javax.swing.JButton
import javax.swing.JComboBox
import javax.swing.JPanel
import javax.swing.SwingUtilities

internal class TimelineValueEditor(
    project: Project,
    private val onApply: (saveKeyframe: Boolean) -> Unit,
) : JPanel(CardLayout()) {
    private val scalar = JBTextField(13)
    private val color = JBTextField(11)
    private val boolean = JComboBox(arrayOf("", "True", "False"))
    private val componentLabels = List(4) { JBLabel() }
    private val components = List(4) { JBTextField(5) }
    private var property: TimelineProperty? = null
    private var syncing = false
    private var displayedValue = ""
    private val swatch = JButton().apply {
        preferredSize = JBUI.size(26, 24)
        toolTipText = "Choose color"
        accessibleContext.accessibleName = toolTipText
        addActionListener {
            val picked = ColorChooserService.getInstance().showDialog(this, "Choose ${property?.attribute ?: "color"}",
                parseColor(color.text), true) ?: return@addActionListener
            color.text = "#%08X".format(picked.rgb)
            updateSwatch()
            apply(false)
        }
    }

    val text: String
        get() = when (property?.kind) {
            "color" -> color.text
            "boolean" -> (boolean.selectedItem as? String).orEmpty()
            "pair", "edges", "rect" -> components.filter { it.isVisible }.joinToString(",") { it.text }
            else -> scalar.text
        }

    init {
        add(scalar, "scalar")
        add(JPanel(FlowLayout(FlowLayout.LEFT, JBUI.scale(4), 0)).apply {
            add(color)
            add(swatch)
        }, "color")
        add(boolean, "boolean")
        add(JPanel(FlowLayout(FlowLayout.LEFT, JBUI.scale(4), 0)).apply {
            components.forEachIndexed { index, field ->
                val label = componentLabels[index]
                label.labelFor = field
                add(label)
                add(field)
            }
        }, "components")
        for (field in listOf(scalar, color) + components) {
            field.inputMap.put(javax.swing.KeyStroke.getKeyStroke(java.awt.event.KeyEvent.VK_ENTER, 0), "applyTimelineValue")
            field.actionMap.put("applyTimelineValue", object : javax.swing.AbstractAction() {
                override fun actionPerformed(event: java.awt.event.ActionEvent) = apply(true)
            })
            field.addFocusListener(object : FocusAdapter() {
                override fun focusLost(event: FocusEvent) {
                    if (event.isTemporary || syncing) return
                    val next = event.oppositeComponent
                    if (next != null && SwingUtilities.isDescendingFrom(next, this@TimelineValueEditor)) return
                    apply(false)
                }
            })
        }
        boolean.addActionListener { apply(false) }
    }

    fun present(descriptor: TimelineProperty?, raw: String) {
        syncing = true
        try {
            property = descriptor
            scalar.text = raw
            scalar.toolTipText = descriptor?.hint
            scalar.emptyText.text = descriptor?.hint.orEmpty()
            color.text = raw
            boolean.selectedItem = raw.takeIf { it == "True" || it == "False" }.orEmpty()
            val labels = when (descriptor?.type) {
                "Thickness" -> listOf("Left", "Top", "Right", "Bottom")
                "CornerRadius" -> listOf("Top left", "Top right", "Bottom right", "Bottom left")
                "Size" -> listOf("Width", "Height")
                "Rect" -> listOf("X", "Y", "Width", "Height")
                else -> listOf("X", "Y")
            }
            val numbers = descriptor?.normalize(raw)?.split(',').orEmpty()
            for ((index, field) in components.withIndex()) {
                val label = labels.getOrNull(index)
                field.isVisible = label != null
                componentLabels[index].isVisible = label != null
                componentLabels[index].text = label
                field.text = numbers.getOrNull(index).orEmpty()
            }
            (layout as CardLayout).show(this, when (descriptor?.kind) {
                "boolean", "color" -> descriptor.kind
                "pair", "edges", "rect" -> "components"
                else -> "scalar"
            })
            displayedValue = text
            updateSwatch()
        } finally {
            syncing = false
        }
    }

    override fun getPreferredSize(): java.awt.Dimension =
        getComponents().firstOrNull { it.isVisible }?.preferredSize ?: super.getPreferredSize()

    fun enableInput(enabled: Boolean) {
        (listOf(scalar, color, boolean, swatch) + components).forEach { it.isEnabled = enabled }
    }

    fun focusInput() {
        when (property?.kind) {
            "boolean" -> boolean.requestFocusInWindow()
            else -> (when (property?.kind) {
                "color" -> color
                "pair", "edges", "rect" -> components.first()
                else -> scalar
            }).apply {
                requestFocusInWindow()
                selectAll()
            }
        }
    }

    private fun apply(save: Boolean) {
        if (syncing || (!save && text == displayedValue)) return
        displayedValue = text
        if (property?.kind == "color") updateSwatch()
        onApply(save)
    }

    private fun updateSwatch() {
        val chosen = parseColor(color.text)
        swatch.icon = chosen?.let { com.intellij.util.ui.ColorIcon(JBUI.scale(14), it) }
        swatch.text = if (chosen == null) "…" else null
    }

    private fun parseColor(raw: String): Color? {
        val hex = raw.trim().removePrefix("#")
        if (hex.length !in listOf(6, 8)) return null
        val rgb = hex.toLongOrNull(16)?.toInt() ?: return null
        return Color(if (hex.length == 6) rgb or 0xFF000000.toInt() else rgb, true)
    }
}
