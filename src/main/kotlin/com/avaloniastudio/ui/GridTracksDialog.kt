package com.avaloniastudio.ui

import com.avaloniastudio.editing.GridTrackValue
import com.avaloniastudio.editing.validGridTrack
import com.intellij.openapi.project.Project
import com.intellij.openapi.ui.DialogWrapper
import com.intellij.openapi.ui.ValidationInfo
import com.intellij.ui.components.JBLabel
import com.intellij.ui.components.JBScrollPane
import com.intellij.ui.table.JBTable
import com.intellij.util.ui.JBUI
import java.awt.BorderLayout
import javax.swing.JComponent
import javax.swing.JPanel
import javax.swing.JTabbedPane
import javax.swing.table.AbstractTableModel

internal class GridTracksDialog(project: Project, rows: List<GridTrackValue>, columns: List<GridTrackValue>) :
    DialogWrapper(project) {
    private val rowModel = Tracks("Row", rows)
    private val columnModel = Tracks("Column", columns)
    private val rowTable = JBTable(rowModel)
    private val columnTable = JBTable(columnModel)

    init {
        title = "Edit Grid Tracks"
        init()
    }

    override fun createCenterPanel(): JComponent = JPanel(BorderLayout(0, JBUI.scale(8))).apply {
        add(JBLabel("Use Auto, a number, or a star value such as 2*."), BorderLayout.NORTH)
        add(JTabbedPane().apply {
            addTab("Rows", JBScrollPane(rowTable))
            addTab("Columns", JBScrollPane(columnTable))
            preferredSize = JBUI.size(360, 250)
        }, BorderLayout.CENTER)
    }

    override fun doValidate(): ValidationInfo? {
        for ((table, model) in listOf(rowTable to rowModel, columnTable to columnModel)) {
            if (table.isEditing && !table.cellEditor.stopCellEditing())
                return ValidationInfo("Finish the current track edit.", table)
            val invalid = model.values.indices.firstOrNull { model.original[it].editable && !validGridTrack(model.values[it]) }
            if (invalid != null) return ValidationInfo("${model.axis} $invalid has an invalid size.", table)
        }
        return null
    }

    fun choose(): Pair<List<String>, List<String>>? =
        if (showAndGet()) rowModel.values.toList() to columnModel.values.toList() else null

    private class Tracks(val axis: String, val original: List<GridTrackValue>) : AbstractTableModel() {
        val values = original.map(GridTrackValue::value).toMutableList()
        override fun getRowCount(): Int = values.size
        override fun getColumnCount(): Int = 2
        override fun getColumnName(column: Int): String = if (column == 0) axis else "Size"
        override fun getValueAt(row: Int, column: Int): Any = if (column == 0) row else values[row]
        override fun isCellEditable(row: Int, column: Int): Boolean = column == 1 && original[row].editable
        override fun setValueAt(value: Any?, row: Int, column: Int) {
            values[row] = value?.toString()?.trim().orEmpty()
            fireTableCellUpdated(row, column)
        }
    }
}
