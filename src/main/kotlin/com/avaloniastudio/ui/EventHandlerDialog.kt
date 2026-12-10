package com.avaloniastudio.ui

import com.avaloniastudio.preview.DesignTarget
import com.intellij.openapi.project.Project
import com.intellij.openapi.fileChooser.FileChooser
import com.intellij.openapi.fileChooser.FileChooserDescriptorFactory
import com.intellij.openapi.ui.ComboBox
import com.intellij.openapi.ui.DialogWrapper
import com.intellij.openapi.ui.ValidationInfo
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.ui.components.JBLabel
import com.intellij.ui.components.JBTextField
import com.intellij.util.ui.FormBuilder
import javax.swing.JComponent
import javax.swing.JButton
import javax.swing.JPanel
import java.awt.BorderLayout

internal class EventHandlerDialog(
    project: Project,
    target: DesignTarget,
    private val codeBehind: String,
    private val values: Map<String, String>,
    private val directory: VirtualFile?,
    defaultFile: VirtualFile?,
) : DialogWrapper(project) {
    data class Assignment(val event: String, val method: String, val file: VirtualFile?)

    private var file = defaultFile
    private val fileLabel = JBLabel(defaultFile?.name ?: "Choose a C# file").apply {
        toolTipText = defaultFile?.path
    }
    private val signatures = target.events.associate { it.name to it.parameters }
    private val event = ComboBox(signatures.keys.sortedWith(
        compareBy<String> { PRIMARY_EVENTS.indexOf(it).takeIf { rank -> rank >= 0 } ?: Int.MAX_VALUE }
            .thenBy { it },
    ).toTypedArray())
    private val method = JBTextField(22)
    private val signature = JBLabel()
    private val fileChoice = JButton("Browse…").apply {
        addActionListener {
            val descriptor = FileChooserDescriptorFactory.createSingleFileDescriptor("cs")
                .withTitle("Choose Code-Behind File")
            FileChooser.chooseFile(descriptor, project, file ?: directory)?.let {
                file = it
                fileLabel.text = it.name
                fileLabel.toolTipText = it.path
            }
        }
    }

    init {
        title = "Event Handlers for ${target.displayName()}"
        setOKButtonText("Apply")
        event.addActionListener { loadAssignment() }
        loadAssignment()
        init()
    }

    private fun loadAssignment() {
        val name = event.selectedItem as String
        method.text = values[name].orEmpty()
        signature.text = "void Handler(${signatures.getValue(name)})"
    }

    override fun createCenterPanel(): JComponent = FormBuilder.createFormBuilder()
        .addLabeledComponent("Code-behind", JBLabel(codeBehind))
        .addLabeledComponent("C# file", JPanel(BorderLayout(8, 0)).apply {
            add(fileLabel, BorderLayout.CENTER)
            add(fileChoice, BorderLayout.EAST)
        })
        .addLabeledComponent("Event", event)
        .addLabeledComponent("Method", method)
        .addLabeledComponent("Signature", signature)
        .addComponent(JBLabel("A missing method is created in the chosen class."))
        .addComponent(JBLabel("Leave Method blank to clear the assignment."))
        .panel

    override fun getPreferredFocusedComponent(): JComponent = method

    override fun doValidate(): ValidationInfo? {
        val name = method.text.trim()
        return when {
            name.isEmpty() -> null
            !IDENTIFIER.matches(name) -> ValidationInfo("Enter a valid C# method name.", method)
            file?.extension?.equals("cs", ignoreCase = true) != true -> ValidationInfo("Choose a C# file.", fileChoice)
            else -> null
        }
    }

    fun choose(): Assignment? =
        if (showAndGet()) Assignment(event.selectedItem as String, method.text.trim(), file) else null

    companion object {
        private val IDENTIFIER = Regex("""[\p{L}_][\p{L}\p{Nd}_]*""")
        private val PRIMARY_EVENTS = listOf(
            "Click", "IsCheckedChanged", "Checked", "Unchecked", "TextChanged", "SelectionChanged",
            "ValueChanged", "ScrollChanged", "PointerPressed", "KeyDown", "Loaded",
        )
    }
}
