package com.avaloniastudio

import com.intellij.openapi.fileEditor.FileEditor
import com.intellij.openapi.fileEditor.FileEditorPolicy
import com.intellij.openapi.fileEditor.FileEditorProvider
import com.intellij.openapi.fileEditor.FileEditorState
import com.intellij.openapi.fileEditor.impl.text.TextEditorProvider
import com.intellij.openapi.project.DumbAware
import com.intellij.openapi.project.Project
import com.intellij.openapi.vfs.VirtualFile
import org.jdom.Element

/**
 * Opens Avalonia AXAML files in a split preview and source editor.
 */
class AvaloniaDesignEditorProvider : FileEditorProvider, DumbAware {

    override fun accept(project: Project, file: VirtualFile): Boolean =
        file.isInLocalFileSystem &&
            file.extension?.lowercase() in AXAML_EXTENSIONS &&
            !file.isDirectory &&
            TextEditorProvider.isTextFile(file)

    override fun createEditor(project: Project, file: VirtualFile): FileEditor =
        AvaloniaDesignEditor(project, file)

    override fun readState(sourceElement: Element, project: Project, file: VirtualFile): FileEditorState =
        TextEditorProvider.getInstance().readState(sourceElement, project, file)

    override fun writeState(state: FileEditorState, project: Project, targetElement: Element) =
        TextEditorProvider.getInstance().writeState(state, project, targetElement)

    override fun getEditorTypeId(): String = "avalonia-studio-designer"

    override fun getPolicy(): FileEditorPolicy = FileEditorPolicy.HIDE_OTHER_EDITORS

    private companion object {
        val AXAML_EXTENSIONS = setOf("axaml", "paml")
    }
}
