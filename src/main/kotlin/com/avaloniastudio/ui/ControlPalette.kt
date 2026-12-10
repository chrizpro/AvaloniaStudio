package com.avaloniastudio.ui

import com.avaloniastudio.editing.PaletteControl
import com.avaloniastudio.editing.PaletteControl.*
import com.intellij.ui.JBColor
import com.intellij.ui.components.JBCheckBox
import com.intellij.ui.components.JBLabel
import com.intellij.ui.components.JBList
import com.intellij.ui.components.JBScrollPane
import com.intellij.ui.components.JBTextField
import com.intellij.util.ui.JBUI
import java.awt.BorderLayout
import java.awt.Dimension
import java.awt.Font
import java.awt.event.MouseAdapter
import java.awt.event.MouseEvent
import java.awt.event.ActionEvent
import java.awt.event.KeyEvent
import java.awt.datatransfer.DataFlavor
import java.awt.datatransfer.Transferable
import java.awt.datatransfer.UnsupportedFlavorException
import javax.swing.JComponent
import javax.swing.JButton
import javax.swing.AbstractAction
import javax.swing.KeyStroke
import javax.swing.JSlider
import javax.swing.JProgressBar
import javax.swing.JPanel
import javax.swing.ListSelectionModel
import javax.swing.SwingConstants
import javax.swing.TransferHandler
import javax.swing.event.DocumentEvent
import javax.swing.event.DocumentListener

internal class ControlPalette(private val projectControls: () -> List<ProjectControl>) : JPanel(BorderLayout()) {
    private data class Row(val title: String, val control: PaletteControl? = null, val expanded: Boolean = false, val custom: ProjectControl? = null)

    private var catalog = emptyList<ProjectControl>()
    private var refreshRows: () -> Unit = {}

    fun presentCatalog(names: List<String>) {
        val included = PaletteControl.entries.mapTo(hashSetOf()) { it.element }
        val next = names.filterNot(included::contains).map { ProjectControl("", it) }
        if (catalog == next) return
        catalog = next
        refreshRows()
    }

    private val groups = linkedMapOf(
        "Common" to listOf(BUTTON, TEXT_BOX, CHECK_BOX, SLIDER, TEXT_BLOCK),
        "Input" to listOf(AUTO_COMPLETE_BOX, CALENDAR_DATE_PICKER, DATE_PICKER, TIME_PICKER, NUMERIC_UP_DOWN,
            MASKED_TEXT_BOX, COMBO_BOX, RADIO_BUTTON, TOGGLE_BUTTON, TOGGLE_SWITCH, REPEAT_BUTTON,
            SPLIT_BUTTON, DROP_DOWN_BUTTON),
        "Display" to listOf(LABEL, SELECTABLE_TEXT_BLOCK, PROGRESS_BAR, IMAGE, SEPARATOR, CALENDAR),
        "Navigation" to listOf(LIST_BOX, TREE_VIEW, TREE_VIEW_ITEM, EXPANDER, TAB_CONTROL, TAB_ITEM,
            CAROUSEL, MENU, MENU_ITEM),
        "Shapes" to listOf(RECTANGLE, ELLIPSE, LINE, PATH),
        "Layout" to listOf(GRID, STACK_PANEL, CANVAS, BORDER, DOCK_PANEL, WRAP_PANEL, UNIFORM_GRID,
            RELATIVE_PANEL, SCROLL_VIEWER, GRID_SPLITTER),
    )

    init {
        preferredSize = Dimension(JBUI.scale(240), 0)
        border = JBUI.Borders.empty(8)
        val search = JBTextField().apply { emptyText.text = "Search controls" }
        val collapsed = groups.keys.filter { it != "Common" }.toMutableSet()
        var customControls = emptyList<ProjectControl>()
        collapsed.addAll(listOf("Custom", "More Avalonia Controls"))
        add(JPanel(BorderLayout()).apply {
            border = JBUI.Borders.emptyBottom(6)
            add(search)
        }, BorderLayout.NORTH)

        val controls = JBList<Row>().apply {
            accessibleContext.accessibleName = "Avalonia controls"
            selectionMode = ListSelectionModel.SINGLE_SELECTION
            fixedCellHeight = JBUI.scale(37)
            cellRenderer = javax.swing.ListCellRenderer { list, row, _, selected, _ ->
                val control = row.control
                if (control == null && row.custom == null) {
                    JBLabel((if (row.expanded) "▾  " else "▸  ") + row.title).apply {
                        font = font.deriveFont(Font.BOLD)
                        border = JBUI.Borders.empty(8, 6, 0, 6)
                        if (row.title == "Custom")
                            toolTipText = "Create a UserControl with New Avalonia View, build the project, then expand Custom."
                    }
                } else {
                    JPanel(BorderLayout(JBUI.scale(8), 0)).apply {
                        background = if (selected) list.selectionBackground else list.background
                        border = JBUI.Borders.empty(3, 6)
                        add(JBLabel("⠿").apply { foreground = JBColor.GRAY }, BorderLayout.WEST)
                        add(JBLabel(row.title).apply {
                            foreground = if (selected) list.selectionForeground else list.foreground
                        }, BorderLayout.CENTER)
                        if (control != null) add(preview(control), BorderLayout.EAST)
                    }
                }
            }
            dragEnabled = true
            transferHandler = object : TransferHandler() {
                override fun getSourceActions(component: JComponent) = COPY

                override fun createTransferable(component: JComponent): Transferable? {
                    val row = selectedValue ?: return null
                    val value = row.control?.name ?: row.custom?.qualifiedName ?: return null
                    val type = if (row.custom == null) controlFlavor else ProjectControl.flavor
                    return object : Transferable {
                        override fun getTransferDataFlavors() = arrayOf(type)
                        override fun isDataFlavorSupported(flavor: DataFlavor) = flavor == type
                        override fun getTransferData(flavor: DataFlavor): String {
                            if (!isDataFlavorSupported(flavor)) throw UnsupportedFlavorException(flavor)
                            return value
                        }
                    }
                }
            }
        }
        add(JBScrollPane(controls).apply { border = JBUI.Borders.empty() }, BorderLayout.CENTER)

        fun filter() {
            val query = search.text.trim()
            val rows = buildList {
                for ((group, entries) in groups) {
                    val matches = entries.filter { it.element.contains(query, ignoreCase = true) }
                    if (matches.isNotEmpty()) {
                        val expanded = query.isNotEmpty() || group !in collapsed
                        add(Row(group, expanded = expanded))
                        if (expanded) matches.forEach { add(Row(it.element, it)) }
                    }
                }
            }
            val matches = customControls.filter { it.qualifiedName.contains(query, ignoreCase = true) }
            val expanded = "Custom" !in collapsed || query.isNotEmpty()
            val customRows = if (query.isEmpty() || matches.isNotEmpty()) {
                listOf(Row("Custom", expanded = expanded)) + if (!expanded) emptyList() else
                    matches.map { Row(it.name, custom = it) }
            } else emptyList()
            val additional = catalog.filter { it.name.contains(query, ignoreCase = true) }
            val showAdditional = "More Avalonia Controls" !in collapsed || query.isNotEmpty()
            val catalogRows = if (additional.isEmpty()) emptyList() else
                listOf(Row("More Avalonia Controls", expanded = showAdditional)) +
                    if (showAdditional) additional.map { Row(it.name, custom = it) } else emptyList()
            controls.setListData((rows + catalogRows + customRows).toTypedArray())
        }
        fun toggle(row: Row?) {
            if (row == null || (row.control != null || row.custom != null) || search.text.isNotBlank()) return
            if (!collapsed.add(row.title)) {
                collapsed.remove(row.title)
                if (row.title == "Custom") customControls = projectControls()
            }
            filter()
            val index = (0 until controls.model.size).firstOrNull { controls.model.getElementAt(it).title == row.title }
            if (index != null) controls.selectedIndex = index
        }
        controls.addMouseListener(object : MouseAdapter() {
            override fun mouseClicked(event: MouseEvent) {
                if (event.button != MouseEvent.BUTTON1 || event.clickCount != 1) return
                val index = controls.locationToIndex(event.point)
                if (index >= 0 && controls.getCellBounds(index, index)?.contains(event.point) == true) {
                    toggle(controls.model.getElementAt(index))
                }
            }
        })
        controls.inputMap.put(KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, 0), "toggleControlGroup")
        controls.actionMap.put("toggleControlGroup", object : AbstractAction() {
            override fun actionPerformed(event: ActionEvent) = toggle(controls.selectedValue)
        })
        search.document.addDocumentListener(object : DocumentListener {
            override fun insertUpdate(e: DocumentEvent) {
                if (customControls.isEmpty()) customControls = projectControls()
                filter()
            }
            override fun removeUpdate(e: DocumentEvent) = filter()
            override fun changedUpdate(e: DocumentEvent) = filter()
        })
        refreshRows = ::filter
        filter()
    }

    private fun preview(control: PaletteControl): JComponent {
        val component = when (control) {
            BUTTON -> JButton("Button").apply { margin = JBUI.insets(1, 4) }
            TEXT_BOX, MASKED_TEXT_BOX, AUTO_COMPLETE_BOX, NUMERIC_UP_DOWN -> JBTextField()
            CHECK_BOX, RADIO_BUTTON, TOGGLE_SWITCH -> JBCheckBox("", true).apply {
                horizontalAlignment = SwingConstants.CENTER
            }
            SLIDER -> JSlider(0, 100, 42)
            PROGRESS_BAR -> JProgressBar(0, 100).apply { value = 40 }
            TEXT_BLOCK, SELECTABLE_TEXT_BLOCK, LABEL -> JBLabel("Aa", JBLabel.CENTER)
            GRID, UNIFORM_GRID -> JBLabel("▦", JBLabel.CENTER)
            STACK_PANEL, WRAP_PANEL, LIST_BOX, MENU, MENU_ITEM -> JBLabel("☰", JBLabel.CENTER)
            CANVAS, RELATIVE_PANEL -> JBLabel("⬚", JBLabel.CENTER)
            ELLIPSE -> JBLabel("◯", JBLabel.CENTER)
            LINE -> JBLabel("╱", JBLabel.CENTER)
            PATH -> JBLabel("△", JBLabel.CENTER)
            else -> JBLabel("□", JBLabel.CENTER)
        }
        return JPanel(java.awt.GridBagLayout()).apply {
            isOpaque = false
            preferredSize = Dimension(JBUI.scale(65), JBUI.scale(28))
            component.preferredSize = Dimension(JBUI.scale(60), JBUI.scale(24))
            add(component)
        }
    }

    companion object {
        val controlFlavor = DataFlavor("application/x-avaloniastudio-control;class=java.lang.String")

        fun readControl(transfer: Transferable): PaletteControl? {
            val name = try {
                transfer.getTransferData(controlFlavor)
            } catch (_: UnsupportedFlavorException) {
                return null
            } catch (_: java.io.IOException) {
                return null
            }
            return PaletteControl.entries.firstOrNull { it.name == name }
        }
    }
}
