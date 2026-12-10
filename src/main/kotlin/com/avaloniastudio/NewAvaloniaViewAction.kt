package com.avaloniastudio

import com.intellij.openapi.actionSystem.ActionUpdateThread
import com.intellij.openapi.actionSystem.AnAction
import com.intellij.openapi.actionSystem.AnActionEvent
import com.intellij.openapi.actionSystem.CommonDataKeys
import com.intellij.openapi.command.WriteCommandAction
import com.intellij.openapi.fileEditor.FileEditorManager
import com.intellij.openapi.fileTypes.FileTypeManager
import com.intellij.openapi.project.DumbAware
import com.intellij.openapi.project.Project
import com.intellij.openapi.roots.ProjectFileIndex
import com.intellij.openapi.ui.ComboBox
import com.intellij.openapi.ui.DialogWrapper
import com.intellij.openapi.ui.Messages
import com.intellij.openapi.ui.ValidationInfo
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.psi.PsiFileFactory
import com.intellij.psi.PsiManager
import com.intellij.ui.components.JBTextField
import com.intellij.util.ui.FormBuilder
import javax.swing.JComponent

internal class NewAvaloniaViewAction : AnAction(), DumbAware {
    override fun getActionUpdateThread() = ActionUpdateThread.BGT

    override fun update(event: AnActionEvent) {
        val directory = destination(event)
        event.presentation.isEnabledAndVisible = directory != null && ownerProject(event.project, directory) != null
    }

    override fun actionPerformed(event: AnActionEvent) {
        val project = event.project ?: return
        val directory = destination(event) ?: return
        val owner = ownerProject(project, directory) ?: return
        val dialog = ViewDialog(project, directory, owner.nameWithoutExtension)
        if (!dialog.showAndGet()) return
        val (name, namespace, kind) = dialog.result
        val axamlName = "$name.axaml"
        val codeName = "$axamlName.cs"
        val axaml = """<$kind xmlns="https://github.com/avaloniaui"
        xmlns:x="http://schemas.microsoft.com/winfx/2006/xaml"
        x:Class="$namespace.$name">
    <Grid />
</$kind>
"""
        val code = """using Avalonia.Controls;
using Avalonia.Markup.Xaml;

namespace $namespace;

public partial class $name : $kind
{
    public $name()
    {
        AvaloniaXamlLoader.Load(this);
    }
}
"""
        val psi = PsiManager.getInstance(project).findDirectory(directory) ?: return
        val factory = PsiFileFactory.getInstance(project)
        val types = FileTypeManager.getInstance()
        val created = runCatching {
            WriteCommandAction.writeCommandAction(project).withName("Create Avalonia View").compute<VirtualFile, Exception> {
                check(psi.findFile(axamlName) == null && psi.findFile(codeName) == null) { "A view with that name already exists." }
                val view = factory.createFileFromText(axamlName, types.getFileTypeByFileName(axamlName), axaml)
                val codeBehind = factory.createFileFromText(codeName, types.getFileTypeByFileName(codeName), code)
                val added = psi.add(view)
                try {
                    psi.add(codeBehind)
                    psi.findFile(axamlName)?.virtualFile ?: error("The AXAML file could not be opened.")
                } catch (error: Exception) {
                    added.delete()
                    throw error
                }
            }
        }
        created.onSuccess { FileEditorManager.getInstance(project).openFile(it, true) }
            .onFailure { Messages.showErrorDialog(project, it.message ?: "The view could not be created.", "New Avalonia View") }
    }

    private fun destination(event: AnActionEvent): VirtualFile? =
        event.getData(CommonDataKeys.VIRTUAL_FILE)?.let { if (it.isDirectory) it else it.parent }
            ?.takeIf { it.isInLocalFileSystem && it.isWritable }

    private fun ownerProject(project: Project?, directory: VirtualFile): VirtualFile? {
        if (project == null || !ProjectFileIndex.getInstance(project).isInContent(directory)) return null
        val root = project.basePath ?: return null
        for (ancestor in generateSequence(directory) { it.parent }) {
            if (ancestor.name in setOf("bin", "obj", ".idea", ".git")) return null
            ancestor.children.singleOrNull { !it.isDirectory && it.extension == "csproj" }?.let { return it }
            if (ancestor.path == root) break
        }
        return null
    }

    private data class NewView(val name: String, val namespace: String, val kind: String)

    private class ViewDialog(project: Project, private val directory: VirtualFile, initialNamespace: String) :
        DialogWrapper(project) {
        private val kind = ComboBox(arrayOf("Window", "UserControl"))
        private val name = JBTextField(20)
        private val namespace = JBTextField(initialNamespace, 20)
        val result get() = NewView(name.text.trim(), namespace.text.trim(), kind.selectedItem as String)

        init {
            title = "New Avalonia View"
            init()
        }

        override fun createCenterPanel(): JComponent = FormBuilder.createFormBuilder()
            .addLabeledComponent("Type", kind)
            .addLabeledComponent("Name", name)
            .addLabeledComponent("C# namespace", namespace)
            .panel

        override fun getPreferredFocusedComponent(): JComponent = name

        override fun doValidate(): ValidationInfo? {
            val (name, namespace) = result
            val identifier = Regex("[A-Za-z_][A-Za-z_0-9]*")
            if (!identifier.matches(name) || name in reservedWords)
                return ValidationInfo("Enter a valid C# class name.", this.name)
            if (namespace.split('.').any { !identifier.matches(it) || it in reservedWords })
                return ValidationInfo("Enter a dot-separated C# namespace.", this.namespace)
            if (directory.findChild("$name.axaml") != null || directory.findChild("$name.axaml.cs") != null)
                return ValidationInfo("A view with that name already exists.", this.name)
            return null
        }
    }

    companion object {
        private val reservedWords = """abstract as base bool break byte case catch char checked class const continue decimal
            default delegate do double else enum event explicit extern false finally fixed float for foreach goto if implicit
            in int interface internal is lock long namespace new null object operator out override params private protected
            public readonly ref return sbyte sealed short sizeof stackalloc static string struct switch this throw true try
            typeof uint ulong unchecked unsafe ushort using virtual void volatile while""".split(Regex("""\s+""")).toSet()
    }
}
