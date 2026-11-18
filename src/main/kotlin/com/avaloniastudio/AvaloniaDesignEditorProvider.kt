package com.avaloniastudio

import com.intellij.openapi.fileEditor.FileEditor
import com.intellij.openapi.fileEditor.FileEditorPolicy
import com.intellij.openapi.fileEditor.FileEditorProvider
import com.intellij.openapi.project.DumbAware
import com.intellij.openapi.project.Project
import com.intellij.openapi.vfs.VirtualFile

/**
 * Adds a "Design" tab (live Avalonia preview) alongside the text editor
 * for Avalonia AXAML files.
 */
class AvaloniaDesignEditorProvider : FileEditorProvider, DumbAware {

    override fun accept(project: Project, file: VirtualFile): Boolean =
        file.isInLocalFileSystem &&
            file.extension?.lowercase() in AXAML_EXTENSIONS &&
            !file.isDirectory

    override fun createEditor(project: Project, file: VirtualFile): FileEditor =
        AvaloniaDesignEditor(project, file)

    override fun getEditorTypeId(): String = "avalonia-studio-designer"

    override fun getPolicy(): FileEditorPolicy = FileEditorPolicy.PLACE_BEFORE_DEFAULT_EDITOR

    private companion object {
        val AXAML_EXTENSIONS = setOf("axaml", "paml")
    }
}
