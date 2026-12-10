package com.avaloniastudio.ui

import com.intellij.openapi.ide.CopyPasteManager
import com.intellij.openapi.project.Project
import com.intellij.openapi.ui.DialogWrapper
import com.intellij.ui.components.JBLabel
import com.intellij.ui.components.JBScrollPane
import com.intellij.ui.components.JBTextArea
import com.intellij.util.ui.JBUI
import java.awt.BorderLayout
import java.awt.Font
import java.awt.datatransfer.StringSelection
import java.awt.event.ActionEvent
import javax.swing.Action
import javax.swing.JComponent
import javax.swing.JPanel

internal class DesignerTextDialog(
    project: Project,
    title: String,
    private val description: String,
    private val output: String,
    private val copyLabel: String,
    private val extraAction: Pair<String, () -> Unit>? = null,
    private val clipboardText: String = output,
) : DialogWrapper(project) {
    init {
        this.title = title
        setCancelButtonText("Close")
        init()
    }

    override fun createCenterPanel(): JComponent = JPanel(BorderLayout(0, JBUI.scale(8))).apply {
        add(JBLabel(description), BorderLayout.NORTH)
        add(JBScrollPane(JBTextArea(output, 14, 70).apply {
            isEditable = false
            font = Font(Font.MONOSPACED, Font.PLAIN, font.size)
            caretPosition = 0
        }), BorderLayout.CENTER)
    }

    override fun createActions(): Array<Action> {
        val copy = object : DialogWrapperAction(copyLabel) {
            override fun doAction(event: ActionEvent) {
                CopyPasteManager.getInstance().setContents(StringSelection(clipboardText))
                close(OK_EXIT_CODE)
            }
        }
        val extra = extraAction?.let { (label, action) ->
            object : DialogWrapperAction(label) {
                override fun doAction(event: ActionEvent) {
                    action()
                    close(CANCEL_EXIT_CODE)
                }
            }
        }
        return listOfNotNull(copy, extra, cancelAction).toTypedArray()
    }
}
