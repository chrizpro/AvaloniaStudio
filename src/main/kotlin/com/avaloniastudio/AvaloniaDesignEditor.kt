package com.avaloniastudio

import com.avaloniastudio.preview.PreviewSession
import com.avaloniastudio.ui.DesignSurfacePanel
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.diagnostic.thisLogger
import com.intellij.openapi.fileEditor.FileDocumentManager
import com.intellij.openapi.fileEditor.FileEditor
import com.intellij.openapi.fileEditor.FileEditorState
import com.intellij.openapi.util.Disposer
import com.intellij.openapi.util.UserDataHolderBase
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.util.Alarm
import com.intellij.util.ui.UIUtil
import java.awt.event.ComponentAdapter
import java.awt.event.ComponentEvent
import java.beans.PropertyChangeListener
import javax.swing.JComponent

/**
 * "Design" file editor for .axaml files: shows a live Avalonia-rendered preview
 * of the document, kept in sync with the text editor.
 */
class AvaloniaDesignEditor(
    private val project: com.intellij.openapi.project.Project,
    private val file: VirtualFile,
) : UserDataHolderBase(), FileEditor {

    private val disposer = Disposer.newDisposable("AvaloniaDesignEditor")
    private val alarm = Alarm(Alarm.ThreadToUse.SWING_THREAD, disposer)
    private val panel = DesignSurfacePanel()

    private val session = PreviewSession { event ->
        ApplicationManager.getApplication().invokeLater {
            if (Disposer.isDisposed(disposer)) return@invokeLater
            when (event) {
                is PreviewSession.Event.Ready -> { /* status cleared via Status("") */ }
                is PreviewSession.Event.Frame -> {
                    panel.status = ""
                    panel.frameScale = panel.canvas.displayScale()
                    panel.frame = event.image
                }
                is PreviewSession.Event.Failure -> panel.status = event.message
                is PreviewSession.Event.Status -> if (event.text.isNotBlank()) panel.status = event.text
            }
        }
    }

    private val document = FileDocumentManager.getInstance().getDocument(file)
    private var lastRenderedSeq: Long = -1

    init {
        Disposer.register(disposer, session)

        document?.addDocumentListener(object : com.intellij.openapi.editor.event.DocumentListener {
            override fun documentChanged(event: com.intellij.openapi.editor.event.DocumentEvent) {
                scheduleRender()
            }
        }, disposer)

        panel.canvas.onResized = { _, _ -> scheduleRender() }

        scheduleRender()
    }

    private fun scheduleRender() {
        alarm.cancelAllRequests()
        alarm.addRequest({ requestRender() }, DEBOUNCE_MS)
    }

    private fun requestRender() {
        val doc = document ?: return
        if (Disposer.isDisposed(disposer) || panel.canvas.width <= 0 || panel.canvas.height <= 0) return
        val xaml = ApplicationManager.getApplication().runReadAction<String> { doc.text }
        val scale = panel.canvas.displayScale()
        lastRenderedSeq = session.render(xaml, panel.canvas.width, panel.canvas.height, scale)
    }

    override fun getComponent(): JComponent = panel
    override fun getPreferredFocusedComponent(): JComponent = panel.canvas
    override fun getName(): String = "Design"
    override fun getFile(): VirtualFile = file

    override fun setState(state: FileEditorState) {}
    override fun isModified(): Boolean = false
    override fun isValid(): Boolean = true
    override fun addPropertyChangeListener(listener: PropertyChangeListener) {}
    override fun removePropertyChangeListener(listener: PropertyChangeListener) {}
    override fun getCurrentLocation() = null

    override fun selectNotify() = scheduleRender()
    override fun deselectNotify() {}

    override fun dispose() {
        Disposer.dispose(disposer)
    }

    private companion object {
        const val DEBOUNCE_MS = 250
    }
}
