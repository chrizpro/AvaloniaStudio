package com.avaloniastudio.ui

import com.avaloniastudio.editing.BindingExpression
import com.intellij.openapi.project.Project
import com.intellij.openapi.ui.ComboBox
import com.intellij.openapi.ui.DialogWrapper
import com.intellij.openapi.ui.ValidationInfo
import com.intellij.ui.components.JBLabel
import com.intellij.ui.components.JBTextField
import com.intellij.util.ui.FormBuilder
import javax.swing.JComponent
import javax.swing.event.DocumentEvent
import javax.swing.event.DocumentListener

internal class PropertyBindingDialog(project: Project, property: String, current: String, choices: List<String>) : DialogWrapper(project) {
    private val input = JBTextField(current.takeIf(BindingExpression::isBinding).orEmpty(), 36)
    private var syncingMode = false
    private val mode = ComboBox(BindingExpression.Mode.entries.toTypedArray()).apply {
        selectedItem = BindingExpression.mode(input.text)
        addActionListener {
            if (!syncingMode) {
                val rewritten = BindingExpression.withMode(input.text, selectedItem as BindingExpression.Mode)
                if (rewritten != null) setExpression(rewritten) else syncMode()
            }
        }
    }

    private val picker = ComboBox((listOf("Choose a source…") + choices).toTypedArray()).apply {
        addActionListener {
            if (selectedIndex > 0) {
                val choice = selectedItem.toString()
                val selectedMode = mode.selectedItem as BindingExpression.Mode
                setExpression(BindingExpression.withMode(choice, selectedMode) ?: choice)
            }
        }
        isEnabled = choices.isNotEmpty()
    }

    init {
        input.document.addDocumentListener(object : DocumentListener {
            override fun insertUpdate(event: DocumentEvent) = syncMode()
            override fun removeUpdate(event: DocumentEvent) = syncMode()
            override fun changedUpdate(event: DocumentEvent) = syncMode()
        })
        title = "Bind $property"
        setOKButtonText("Apply")
        init()
    }

    override fun createCenterPanel(): JComponent = FormBuilder.createFormBuilder()
        .addLabeledComponent("View model or named control", picker)
        .addLabeledComponent("Path or expression", input)
        .addLabeledComponent("Mode", mode)
        .addComponent(JBLabel("Use a data-context path such as Title or a named control such as #NameBox.Text."))
        .addComponent(JBLabel("Leave the field blank to remove the binding."))
        .panel

    override fun getPreferredFocusedComponent(): JComponent = input

    private fun setExpression(expression: String) {
        input.text = expression
    }

    private fun syncMode() {
        syncingMode = true
        try {
            mode.selectedItem = BindingExpression.mode(input.text)
        } finally {
            syncingMode = false
        }
    }

    override fun doValidate(): ValidationInfo? =
        if (BindingExpression.fromInput(input.text) == null)
            ValidationInfo("Enter a property path or an Avalonia binding expression.", input)
        else null

    fun choose(): String? = if (showAndGet()) BindingExpression.fromInput(input.text) else null
}
