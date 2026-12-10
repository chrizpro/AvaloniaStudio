package com.avaloniastudio.ui

import com.avaloniastudio.preview.TimelineProperty
import com.intellij.openapi.project.Project
import com.intellij.openapi.ui.DialogWrapper
import com.intellij.ui.CollectionListModel
import com.intellij.ui.ColoredListCellRenderer
import com.intellij.ui.DocumentAdapter
import com.intellij.ui.SimpleTextAttributes
import com.intellij.ui.components.JBList
import com.intellij.ui.components.JBScrollPane
import com.intellij.ui.components.JBTextField
import com.intellij.util.ui.JBUI
import java.awt.BorderLayout
import java.awt.Dimension
import javax.swing.JList
import javax.swing.JPanel
import javax.swing.event.DocumentEvent

internal class TimelineTrackDialog(
    project: Project, private val properties: List<TimelineProperty>, private val added: Set<String>,
) : DialogWrapper(project) {
    private val search = JBTextField().apply {
        emptyText.text = "Search property, declaring class, or value type"
        accessibleContext.accessibleName = emptyText.text
    }
    private val model = CollectionListModel<TimelineProperty>()
    private val list = JBList(model).apply {
        selectionMode = javax.swing.ListSelectionModel.SINGLE_SELECTION
        emptyText.text = "No matching properties"
        cellRenderer = object : ColoredListCellRenderer<TimelineProperty>() {
            override fun customizeCellRenderer(
                list: JList<out TimelineProperty>, item: TimelineProperty, index: Int, selected: Boolean, hasFocus: Boolean,
            ) {
                append(item.attribute, if (item.editable) SimpleTextAttributes.REGULAR_ATTRIBUTES else SimpleTextAttributes.GRAYED_ATTRIBUTES)
                val detail = when {
                    item.attribute in added -> " · In timeline"
                    item.reason != null -> " · ${item.reason}"
                    item.discrete -> " · Discrete"
                    else -> ""
                }
                append("   ${item.owner} · ${item.type}$detail", SimpleTextAttributes.GRAYED_ATTRIBUTES)
            }
        }
    }

    init {
        title = "Add Animation Track"
        setOKButtonText("Add Track")
        init()
        search.document.addDocumentListener(object : DocumentAdapter() {
            override fun textChanged(event: DocumentEvent) = filter()
        })
        list.addListSelectionListener { isOKActionEnabled = list.selectedValue?.editable == true }
        filter()
    }

    override fun getPreferredFocusedComponent() = search

    override fun createCenterPanel() = JPanel(BorderLayout(0, JBUI.scale(8))).apply {
        preferredSize = Dimension(JBUI.scale(590), JBUI.scale(365))
        add(search, BorderLayout.NORTH)
        add(JBScrollPane(list), BorderLayout.CENTER)
    }

    fun choose(): TimelineProperty? = if (showAndGet()) list.selectedValue?.takeIf { it.editable } else null

    private fun filter() {
        val query = search.text.trim()
        val previous = list.selectedValue
        val items = properties.filter {
            it.attribute.contains(query, true) || it.owner.contains(query, true) || it.type.contains(query, true)
        }.sortedWith(compareBy({ !it.editable }, { it.attribute in added }, { it.attribute }))
        model.replaceAll(items)
        list.selectedIndex = items.indexOf(previous).takeIf { it >= 0 }
            ?: items.indexOfFirst { it.editable }
        isOKActionEnabled = list.selectedValue?.editable == true
    }
}
