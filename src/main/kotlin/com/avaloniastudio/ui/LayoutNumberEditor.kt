package com.avaloniastudio.ui

import com.intellij.openapi.ui.popup.JBPopupFactory
import com.intellij.openapi.ui.popup.JBPopupListener
import com.intellij.openapi.ui.popup.LightweightWindowEvent
import com.intellij.ui.components.JBLabel
import com.intellij.util.ui.JBUI
import com.intellij.util.ui.FormBuilder
import java.awt.BorderLayout
import java.awt.Component
import java.awt.event.FocusAdapter
import java.awt.event.FocusEvent
import java.math.BigDecimal
import java.text.DecimalFormatSymbols
import java.util.Locale
import javax.swing.JComponent
import javax.swing.JFormattedTextField
import javax.swing.JPanel
import javax.swing.JSpinner
import javax.swing.SpinnerNumberModel
import javax.swing.SwingUtilities

internal fun layoutSpinner(label: String, value: String, limits: IntRange? = null): JSpinner {
    val model = if (limits != null) {
        SpinnerNumberModel(value.toInt().coerceIn(limits), limits.first, limits.last, 1)
    } else {
        SpinnerNumberModel(value.toDouble().coerceAtLeast(0.0), 0.0, Double.MAX_VALUE, 1.0)
    }
    return JSpinner(model).apply {
        editor = JSpinner.NumberEditor(this, if (limits == null) "0.##########" else "0").apply {
            format.decimalFormatSymbols = DecimalFormatSymbols.getInstance(Locale.ROOT)
            textField.value = model.value
            textField.columns = if (limits == null) 5 else 4
            textField.focusLostBehavior = JFormattedTextField.PERSIST
            textField.accessibleContext.accessibleName = label
        }
        accessibleContext.accessibleName = label
    }
}

internal val JSpinner.numberField: JFormattedTextField get() = (editor as JSpinner.NumberEditor).textField

internal fun JSpinner.layoutNumber(): String? {
    val model = model as SpinnerNumberModel
    val value = numberField.text.trim()
    val number = if (model.value is Int) value.toIntOrNull()?.toDouble() else value.toDoubleOrNull()
    return number?.takeIf {
        it.isFinite() && it >= (model.minimum as Number).toDouble() && it <= (model.maximum as Number).toDouble()
    }?.let { BigDecimal.valueOf(it).stripTrailingZeros().toPlainString() }
}

internal fun JSpinner.onNumberCommit(group: Component, apply: () -> Unit) {
    numberField.addActionListener { apply() }
    numberField.addFocusListener(object : FocusAdapter() {
        override fun focusLost(event: FocusEvent) {
            if (!event.isTemporary && event.oppositeComponent?.let { SwingUtilities.isDescendingFrom(it, group) } != true)
                apply()
        }
    })
}

internal fun showLayoutNumberEditor(
    anchor: JComponent,
    title: String,
    fields: List<Pair<String, JSpinner>>,
    validateValues: (List<String>) -> String? = { null },
    preview: (List<String>) -> Unit,
    closed: (List<String>?) -> Unit,
) {
    val message = JBLabel()
    val form = FormBuilder.createFormBuilder().apply {
        for ((label, spinner) in fields) addLabeledComponent(label, spinner)
    }.panel
    val content = JPanel(BorderLayout(0, JBUI.scale(6))).apply {
        border = JBUI.Borders.empty(8)
        add(form, BorderLayout.CENTER)
        add(message, BorderLayout.SOUTH)
    }
    val focus = fields.firstOrNull { it.second.isEnabled }?.second?.numberField ?: return
    val popup = JBPopupFactory.getInstance().createComponentPopupBuilder(content, focus)
        .setTitle(title).setRequestFocus(true).setMovable(true)
        .setCancelOnClickOutside(true).setCancelKeyEnabled(false).createPopup()
    var lastValid = fields.map { it.second.layoutNumber().orEmpty() }
    var canceled = false
    var open = true

    fun update(showPreview: Boolean = true): Boolean {
        val values = fields.mapNotNull { it.second.layoutNumber() }
        val error = if (values.size != fields.size) "Enter a valid number for each field." else validateValues(values)
        message.text = error ?: "Enter or click outside to finish. Esc cancels."
        if (error == null && values != lastValid) {
            lastValid = values
            if (showPreview) preview(values)
        }
        return error == null
    }

    val escape = javax.swing.KeyStroke.getKeyStroke(java.awt.event.KeyEvent.VK_ESCAPE, 0)
    fun cancel() {
        canceled = true
        popup.cancel()
    }
    for ((_, spinner) in fields) {
        spinner.numberField.document.addDocumentListener(object : com.intellij.ui.DocumentAdapter() {
            override fun textChanged(event: javax.swing.event.DocumentEvent) {
                SwingUtilities.invokeLater { if (open) update() }
            }
        })
        spinner.numberField.addActionListener { if (update()) popup.closeOk(null) }
        spinner.numberField.registerKeyboardAction({ cancel() }, escape, JComponent.WHEN_FOCUSED)
    }
    content.registerKeyboardAction(
        { cancel() }, escape,
        JComponent.WHEN_ANCESTOR_OF_FOCUSED_COMPONENT,
    )
    popup.addListener(object : JBPopupListener {
        override fun onClosed(event: LightweightWindowEvent) {
            open = false
            if (!canceled) update(showPreview = false)
            closed(lastValid.takeUnless { canceled })
        }
    })
    update()
    popup.show(com.intellij.ui.awt.RelativePoint(anchor, java.awt.Point(JBUI.scale(16), JBUI.scale(45))))
}
