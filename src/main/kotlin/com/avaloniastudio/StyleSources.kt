package com.avaloniastudio

import com.avaloniastudio.preview.DesignTarget
import com.intellij.openapi.command.WriteCommandAction
import com.intellij.openapi.fileEditor.FileDocumentManager
import com.intellij.openapi.project.Project
import com.intellij.openapi.ui.Messages
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.psi.PsiDocumentManager
import com.intellij.psi.PsiManager
import com.intellij.psi.xml.XmlFile
import com.intellij.psi.xml.XmlTag

internal data class StyleToken(val key: String, val variant: String, val file: VirtualFile, val offset: Int) {
    override fun toString() = "$key · $variant · ${file.name}"
}

internal class StyleSources(private val project: Project, private val view: VirtualFile, private val directory: VirtualFile?) {
    private val xaml = "http://schemas.microsoft.com/winfx/2006/xaml"
    private val avalonia = "https://github.com/avaloniaui"
    private fun xml(file: VirtualFile) = PsiManager.getInstance(project).findFile(file) as? XmlFile

    private fun tags(): List<XmlTag> {
        PsiDocumentManager.getInstance(project).commitAllDocuments()
        val visited = mutableSetOf<VirtualFile>()
        val result = mutableListOf<XmlTag>()
        fun visit(file: VirtualFile) {
            if (!visited.add(file)) return
            fun walk(tag: XmlTag) {
                result.add(tag)
                if (tag.localName in setOf("StyleInclude", "ResourceInclude", "MergeResourceInclude")) {
                    val path = tag.getAttributeValue("Source").orEmpty()
                    val included = when {
                        path.startsWith("/") -> directory?.findFileByRelativePath((runCatching { java.net.URI(path).path }.getOrNull() ?: path).removePrefix("/"))
                        path.startsWith("avares://") -> directory?.findFileByRelativePath(path.removePrefix("avares://").substringAfter('/'))
                        path.isNotBlank() -> file.parent?.findFileByRelativePath(path)
                        else -> null
                    }
                    if (included != null && directory != null &&
                        com.intellij.openapi.vfs.VfsUtilCore.isAncestor(directory, included, false)) visit(included)
                }
                tag.subTags.forEach(::walk)
            }
            xml(file)?.rootTag?.let(::walk)
        }
        visit(view)
        directory?.findChild("App.axaml")?.let(::visit)
        return result
    }

    fun tokens(): List<StyleToken> = tags().mapNotNull { tag ->
        val key = tag.getAttributeValue("Key", xaml) ?: return@mapNotNull null
        if (tag.localName == "ResourceDictionary" || !Regex("[A-Za-z_][A-Za-z0-9_.-]*").matches(key)) return@mapNotNull null
        val parent = tag.parentTag ?: return@mapNotNull null
        if (!(parent.localName == "ResourceDictionary" || parent.localName.endsWith(".Resources"))) return@mapNotNull null
        val variant = generateSequence(parent) { it.parentTag }.firstOrNull {
            it.parentTag?.localName?.endsWith(".ThemeDictionaries") == true
        }?.getAttributeValue("Key", xaml)?.let { value ->
            if (value.startsWith("{x:Static ")) value.removeSuffix("}").substringAfterLast('.') else value
        } ?: "Default"
        StyleToken(key, variant, tag.containingFile.virtualFile, tag.textRange.startOffset)
    }

    private fun edit(tag: XmlTag, label: String, action: () -> Unit): Boolean {
        val file = tag.containingFile
        if (!tag.isValid || !file.isWritable) return false
        WriteCommandAction.writeCommandAction(project, file).withName(label).run<RuntimeException> { action() }
        FileDocumentManager.getInstance().getDocument(file.virtualFile)?.let { FileDocumentManager.getInstance().saveDocument(it) }
        return true
    }

    private fun XmlTag.child(name: String): XmlTag =
        addSubTag(createChildTag(name, avalonia, null, false), false)

    fun addStyleFile() {
        val base = directory ?: return
        val descriptor = com.intellij.openapi.fileChooser.FileChooserDescriptorFactory.createSingleFileDescriptor("axaml")
            .withTitle("Add Style File")
            .withRoots(base)
        val file = com.intellij.openapi.fileChooser.FileChooser.chooseFile(descriptor, project, base) ?: return
        val relative = com.intellij.openapi.vfs.VfsUtilCore.getRelativePath(file, base, '/') ?: return
        PsiDocumentManager.getInstance(project).commitAllDocuments()
        val sheet = xml(file)?.rootTag
        if (sheet?.namespace != avalonia || sheet.localName !in setOf("Style", "Styles")) {
            Messages.showInfoMessage(project, "Choose an AXAML file with a Style or Styles root.", "Add Style File")
            return
        }
        val app = base.findChild("App.axaml")?.takeUnless { it == view }
        val scopes = if (app == null) arrayOf("Current view") else arrayOf("Current view", "Entire app")
        val scope = if (app == null) 0 else Messages.showChooseDialog(project, "Where should the styles apply?",
            "Add Style File", null, scopes, scopes[0])
        val owner = when (scope) { 0 -> view; 1 -> app ?: return; else -> return }
        if (owner == file) return
        val root = xml(owner)?.rootTag ?: return
        val source = java.net.URI(null, null, "/$relative", null).rawPath
        val styles = if (root.localName == "Styles") root else root.subTags.firstOrNull { it.localName.endsWith(".Styles") }
        if (styles?.subTags?.any { it.localName == "StyleInclude" && it.getAttributeValue("Source") == source } == true) return
        edit(root, "Add style file") {
            val destination = styles ?: root.child(root.localName + ".Styles")
            destination.child("StyleInclude").setAttribute("Source", source)
        }
    }

    fun setterLocations(selector: String, property: String): List<Pair<VirtualFile, Int>> =
        tags().filter { it.localName == "Style" && it.getAttributeValue("Selector") == selector }
            .flatMap { style ->
                style.subTags.filter { it.localName == "Setter" && it.getAttributeValue("Property") == property }
                    .map { it.containingFile.virtualFile to it.textRange.startOffset }
            }.distinct()

    fun writeSetter(target: DesignTarget, state: String, property: String, value: String): Boolean {
        val selector = target.kind + state
        val all = tags()
        val styles = all.filter { it.localName == "Style" && it.getAttributeValue("Selector") == selector &&
            it.parentTag?.localName?.endsWith("Styles") == true }
        val root = xml(view)?.rootTag ?: return false
        val style = when (styles.size) {
            0 -> null
            1 -> styles.first()
            else -> {
                val index = Messages.showChooseDialog(project, "Choose the shared style to edit", selector, null,
                    styles.map { it.containingFile.virtualFile.path + " @ " + it.textOffset }.toTypedArray(),
                    styles.first().containingFile.virtualFile.path + " @ " + styles.first().textOffset)
                styles.getOrNull(index) ?: return false
            }
        }
        val owner = style ?: root
        val existing = style?.subTags?.filter { it.localName == "Setter" && it.getAttributeValue("Property") == property }.orEmpty()
        if (existing.size > 1 || existing.any { it.subTags.isNotEmpty() }) {
            Messages.showInfoMessage(project, "Edit the existing structured setter in AXAML.", selector)
            return false
        }
        val stamp = owner.containingFile.modificationStamp
        val path = owner.containingFile.virtualFile.path
        if (Messages.showOkCancelDialog(project, "Set $property to $value for $selector in\n$path?",
                "Edit Shared Style", "Apply", "Cancel", null) != Messages.OK) return false
        if (!owner.isValid || owner.containingFile.modificationStamp != stamp) return false
        return edit(owner, "Set $selector $property") {
            val destination = style ?: run {
                val sectionName = root.localName + ".Styles"
                val section = root.findFirstSubTag(sectionName) ?: root.child(sectionName)
                section.child("Style").apply { setAttribute("Selector", selector) }
            }
            val setter = existing.singleOrNull() ?: destination.child("Setter").apply { setAttribute("Property", property) }
            setter.setAttribute("Value", value)
        }
    }

    fun editToken(token: StyleToken) {
        val tag = tags().find { it.containingFile.virtualFile == token.file && it.textRange.startOffset == token.offset &&
            it.getAttributeValue("Key", xaml) == token.key } ?: return
        val color = tag.getAttribute("Color")
        if (tag.subTags.isNotEmpty() || tag.attributes.any { it.namespace != xaml && !it.isNamespaceDeclaration && it != color }) {
            com.intellij.openapi.fileEditor.OpenFileDescriptor(project, token.file, token.offset).navigate(true)
            return
        }
        val value = Messages.showInputDialog(project, token.file.path, "Edit ${token.key} (${token.variant})",
            null, color?.value ?: tag.value.trimmedText, null) ?: return
        if (tag.isValid) edit(tag, "Edit design token") {
            if (color != null) color.setValue(value) else tag.value.text = value
        }
    }

    fun createToken() {
        val all = tags()
        val root = xml(view)?.rootTag ?: return
        val dictionaries = all.filter { it.localName == "ResourceDictionary" }
        val owners = listOf(root) + dictionaries.filter { it != root }
        val labels = owners.map { it.containingFile.virtualFile.path + " · " + (it.getAttributeValue("Key", xaml) ?: "Default") + " @ " + it.textOffset }
        val index = if (owners.size == 1) 0 else Messages.showChooseDialog(project, "Resource dictionary", "New Brush Token", null, labels.toTypedArray(), labels.first())
        val owner = owners.getOrNull(index) ?: return
        val key = Messages.showInputDialog(project, "Resource key", "New Brush Token", null)?.trim() ?: return
        if (!Regex("[A-Za-z_][A-Za-z0-9_.-]*").matches(key)) return
        val value = Messages.showInputDialog(project, "Brush color", "New Brush Token", null, "#4080C0", null) ?: return
        if (!Regex("#(?:[0-9a-fA-F]{3,4}|[0-9a-fA-F]{6}|[0-9a-fA-F]{8})").matches(value)) return
        edit(owner, "Add brush token") {
            val resources = if (owner.localName == "ResourceDictionary") owner else {
                val section = owner.subTags.firstOrNull { it.localName.endsWith(".Resources") } ?: owner.child(owner.localName + ".Resources")
                section.subTags.singleOrNull { it.localName == "ResourceDictionary" } ?: section
            }
            if (resources.subTags.none { it.getAttributeValue("Key", xaml) == key }) {
                resources.child("SolidColorBrush").apply { setAttribute("Key", xaml, key); setAttribute("Color", value) }
            }
        }
    }
}
