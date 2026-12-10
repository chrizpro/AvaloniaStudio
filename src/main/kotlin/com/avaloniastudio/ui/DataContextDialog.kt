package com.avaloniastudio.ui

import com.avaloniastudio.editing.DataContextScope
import com.avaloniastudio.editing.DataContextType
import com.intellij.openapi.project.Project
import com.intellij.openapi.ui.ComboBox
import com.intellij.openapi.ui.DialogWrapper
import com.intellij.openapi.ui.ValidationInfo
import com.intellij.ui.components.JBLabel
import com.intellij.ui.components.JBTextField
import com.intellij.util.ui.FormBuilder
import javax.swing.JComponent

internal class DataContextDialog(
    project: Project, target: String, scopes: List<DataContextScope>, private val boundPrefix: (String) -> Boolean,
) : DialogWrapper(project) {
    private val usage = ComboBox(scopes.toTypedArray())
    private val type = JBTextField(34).apply { emptyText.text = "MyApp.ViewModels.MainViewModel" }

    init {
        title = "Set Data Context for $target"
        setOKButtonText("Set Data Context")
        init()
    }

    override fun createCenterPanel(): JComponent = FormBuilder.createFormBuilder()
        .addLabeledComponent("Use in", usage)
        .addLabeledComponent("View model type", type)
        .addComponent(JBLabel("Use a public type with a parameterless constructor."))
        .addComponent(JBLabel("Enter its CLR name or use a declared prefix such as vm:MainViewModel."))
        .addComponent(JBLabel("Child controls inherit this context unless they provide their own."))
        .panel

    override fun getPreferredFocusedComponent(): JComponent = type

    override fun doValidate(): ValidationInfo? =
        if (DataContextType.parse(type.text, boundPrefix) == null) ValidationInfo("Enter a qualified view model type.", type)
        else null

    fun choose(): Pair<DataContextScope, DataContextType>? = if (showAndGet()) {
        DataContextType.parse(type.text, boundPrefix)?.let { usage.selectedItem as DataContextScope to it }
    } else null
}
