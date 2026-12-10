package com.avaloniastudio.ui

import com.intellij.openapi.project.Project
import com.intellij.openapi.ui.DialogWrapper
import com.intellij.ui.components.JBLabel
import com.intellij.ui.components.JBScrollPane
import com.intellij.ui.components.JBTextArea
import com.intellij.util.ui.JBUI
import java.awt.BorderLayout
import javax.swing.JComponent
import javax.swing.JPanel

internal class LiteralItemsDialog(project: Project, kind: String, values: List<String>) : DialogWrapper(project) {
    private val lines = JBTextArea(values.joinToString("\n"), 12, 40)

    init {
        title = "Edit $kind Items"
        init()
    }

    override fun createCenterPanel(): JComponent = JPanel(BorderLayout(0, JBUI.scale(6))).apply {
        add(JBLabel("Enter one text item per line."), BorderLayout.NORTH)
        add(JBScrollPane(lines), BorderLayout.CENTER)
    }

    override fun getPreferredFocusedComponent(): JComponent = lines

    fun choose(): List<String>? = if (showAndGet()) lines.text.lines().filter(String::isNotBlank) else null
}
