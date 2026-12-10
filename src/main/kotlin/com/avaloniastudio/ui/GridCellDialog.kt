package com.avaloniastudio.ui

import com.avaloniastudio.preview.DesignTarget
import com.avaloniastudio.preview.GridCell
import com.avaloniastudio.preview.GridLayout
import com.intellij.openapi.project.Project
import com.intellij.openapi.ui.DialogWrapper
import com.intellij.openapi.ui.ValidationInfo
import com.intellij.ui.components.JBTextField
import com.intellij.util.ui.FormBuilder
import javax.swing.JComponent

internal class GridCellDialog(
    project: Project,
    target: DesignTarget,
    private val grid: GridLayout,
    initial: GridCell,
) : DialogWrapper(project) {
    private val rows = grid.rows.tracks.size
    private val columns = grid.columns.tracks.size
    private val row = JBTextField(initial.row.toString(), 6)
    private val column = JBTextField(initial.column.toString(), 6)

    init {
        title = "Add to ${target.displayName()}"
        setOKButtonText("Add Control")
        init()
    }

    override fun createCenterPanel(): JComponent = FormBuilder.createFormBuilder()
        .addLabeledComponent("Row (0–${rows - 1})", row)
        .addLabeledComponent("Column (0–${columns - 1})", column)
        .panel

    override fun getPreferredFocusedComponent(): JComponent = row

    override fun doValidate(): ValidationInfo? {
        val r = index(row, rows) ?: return ValidationInfo("Enter a row from 0 to ${rows - 1}.", row)
        val c = index(column, columns) ?: return ValidationInfo("Enter a column from 0 to ${columns - 1}.", column)
        return if (grid.isOccupied(GridCell(r, c))) {
            ValidationInfo("Row $r, column $c is occupied. Choose an empty cell.", column)
        } else null
    }

    fun choose(): GridCell? {
        if (!showAndGet()) return null
        val cell = GridCell(index(row, rows) ?: return null, index(column, columns) ?: return null)
        return cell.takeUnless(grid::isOccupied)
    }

    private fun index(field: JBTextField, count: Int): Int? =
        field.text.trim().toIntOrNull()?.takeIf { it in 0 until count }
}
