package com.avaloniastudio.editing

import com.avaloniastudio.preview.DesignTarget
import com.avaloniastudio.preview.ElementRange
import com.avaloniastudio.preview.GridCell
import kotlin.math.roundToInt

enum class PaletteControl(val element: String, private val defaults: String = "") {
    BUTTON("Button", "Content=\"Button\""),
    TEXT_BLOCK("TextBlock", "Text=\"Text\""),
    TEXT_BOX("TextBox", "Watermark=\"Enter text\""),
    CHECK_BOX("CheckBox", "Content=\"Check box\""),
    SLIDER("Slider", "Width=\"160\""),
    AUTO_COMPLETE_BOX("AutoCompleteBox", "Width=\"160\""),
    CALENDAR_DATE_PICKER("CalendarDatePicker"),
    DATE_PICKER("DatePicker"),
    TIME_PICKER("TimePicker"),
    NUMERIC_UP_DOWN("NumericUpDown", "Width=\"120\" Value=\"0\""),
    MASKED_TEXT_BOX("MaskedTextBox", "Width=\"160\""),
    COMBO_BOX("ComboBox", "MinWidth=\"128\""),
    RADIO_BUTTON("RadioButton", "Content=\"Option\""),
    TOGGLE_BUTTON("ToggleButton", "Content=\"Toggle\""),
    TOGGLE_SWITCH("ToggleSwitch"),
    REPEAT_BUTTON("RepeatButton", "Content=\"Repeat\""),
    SPLIT_BUTTON("SplitButton", "Content=\"Action\""),
    DROP_DOWN_BUTTON("DropDownButton", "Content=\"Options\""),
    LABEL("Label", "Content=\"Label\""),
    SELECTABLE_TEXT_BLOCK("SelectableTextBlock", "Text=\"Selectable text\""),
    PROGRESS_BAR("ProgressBar", "Width=\"160\" Value=\"40\""),
    IMAGE("Image", "Width=\"96\" Height=\"64\""),
    SEPARATOR("Separator"),
    LIST_BOX("ListBox", "MinWidth=\"120\" MinHeight=\"80\""),
    TREE_VIEW("TreeView", "MinWidth=\"120\" MinHeight=\"80\""),
    TREE_VIEW_ITEM("TreeViewItem", "Header=\"Item\""),
    EXPANDER("Expander", "Header=\"Details\" IsExpanded=\"True\" MinHeight=\"48\""),
    TAB_CONTROL("TabControl", "MinWidth=\"128\" MinHeight=\"80\""),
    TAB_ITEM("TabItem", "Header=\"Tab\""),
    CAROUSEL("Carousel", "MinWidth=\"128\" MinHeight=\"80\""),
    MENU("Menu", "MinHeight=\"32\""),
    MENU_ITEM("MenuItem", "Header=\"Menu item\""),
    CALENDAR("Calendar"),
    RECTANGLE("Rectangle", "Width=\"96\" Height=\"60\" Fill=\"CornflowerBlue\""),
    ELLIPSE("Ellipse", "Width=\"80\" Height=\"60\" Fill=\"CornflowerBlue\""),
    LINE("Line", "EndPoint=\"90,30\" Stroke=\"CornflowerBlue\" StrokeThickness=\"2\""),
    PATH("Path", "Data=\"M 0,30 L 30,0 L 60,30 Z\" Fill=\"CornflowerBlue\""),
    BORDER("Border", "MinWidth=\"96\" MinHeight=\"48\" BorderBrush=\"Gray\" BorderThickness=\"1\""),
    DOCK_PANEL("DockPanel", "MinWidth=\"96\" MinHeight=\"48\""),
    WRAP_PANEL("WrapPanel", "MinWidth=\"96\" MinHeight=\"48\""),
    UNIFORM_GRID("UniformGrid", "MinWidth=\"96\" MinHeight=\"48\""),
    RELATIVE_PANEL("RelativePanel", "MinWidth=\"96\" MinHeight=\"48\""),
    SCROLL_VIEWER("ScrollViewer", "MinWidth=\"96\" MinHeight=\"64\""),
    GRID_SPLITTER("GridSplitter", "Width=\"6\" MinHeight=\"24\""),
    STACK_PANEL("StackPanel", "MinWidth=\"96\" MinHeight=\"48\" Spacing=\"8\""),
    GRID("Grid", "MinWidth=\"96\" MinHeight=\"48\""),
    CANVAS("Canvas", "Width=\"200\" Height=\"120\"");

    fun markup(target: DesignTarget, x: Double, y: Double): String {
        val localX = x - target.bounds.x
        val localY = y - target.bounds.y
        return markupAt(target, target.grid?.cellAt(localX, localY), localX, localY)
    }

    internal fun markupAt(target: DesignTarget, cell: GridCell?, x: Double = 0.0, y: Double = 0.0, includeDefaults: Boolean = true): String {
        val prefix = target.name.substringBefore(':', "").let { if (it.isEmpty()) "" else "$it:" }
        val position = when (target.kind) {
            "Canvas" -> " ${prefix}Canvas.Left=\"${x.roundToInt()}\" ${prefix}Canvas.Top=\"${y.roundToInt()}\""
            "Grid" -> {
                val grid = target.grid ?: return ""
                if (cell == null || cell.row !in grid.rows.tracks.indices ||
                    cell.column !in grid.columns.tracks.indices || grid.isOccupied(cell)) return ""
                " ${prefix}Grid.Row=\"${cell.row}\" ${prefix}Grid.Column=\"${cell.column}\""
            }
            else -> ""
        }
        val attributes = if (!includeDefaults || defaults.isEmpty()) "" else " $defaults"
        return "<$prefix$element$attributes$position />"
    }

    override fun toString(): String = element
}

internal data class AxamlInsertion(val start: Int, val end: Int, val text: String) {
    companion object {
        fun create(source: String, target: DesignTarget, child: String): AxamlInsertion? {
            return create(source, ElementRange(target.name, target.start, target.end, target.empty), listOf(child))
        }

        fun before(source: String, parent: DesignTarget, sibling: DesignTarget, child: String): AxamlInsertion? {
            if (!sibling.directChild || sibling.parentStart != parent.start || sibling.start !in (parent.start + 1) until parent.end ||
                AxamlStartTag.read(source, sibling.start, sibling.name) == null) return null
            val lineStart = source.lastIndexOf('\n', sibling.start - 1) + 1
            val prefix = source.substring(lineStart, sibling.start)
            return if (prefix.all { it == ' ' || it == '\t' }) {
                AxamlInsertion(lineStart, lineStart, "$prefix$child\n")
            } else {
                AxamlInsertion(sibling.start, sibling.start, child)
            }
        }

        fun create(source: String, target: ElementRange, children: List<String>): AxamlInsertion? {
            if (!source.startsWith("<${target.name}", target.start)) return null
            val parentIndent = indentation(source, target.start)
            val childIndent = parentIndent + indentUnit(source)
            val markup = children.joinToString("\n") { "$childIndent$it" }
            if (target.empty) {
                val slash = closingSlash(source, target.start) ?: return null
                return AxamlInsertion(slash, slash + 2, ">\n$markup\n$parentIndent</${target.name}>")
            }
            if (!source.startsWith("</${target.name}", target.end)) return null
            val lineStart = source.lastIndexOf('\n', target.end - 1) + 1
            return if (source.substring(lineStart, target.end).all { it == ' ' || it == '\t' }) {
                AxamlInsertion(lineStart, lineStart, "$markup\n")
            } else {
                AxamlInsertion(target.end, target.end, "\n$markup\n$parentIndent")
            }
        }

        internal fun indentation(source: String, offset: Int): String {
            val lineStart = source.lastIndexOf('\n', offset - 1) + 1
            return source.substring(lineStart, offset).takeWhile { it == ' ' || it == '\t' }
        }

        internal fun indentUnit(source: String): String = source.lineSequence()
            .map { it.takeWhile { char -> char == ' ' || char == '\t' } to it.trimStart() }
            .filter { (indent, rest) -> indent.isNotEmpty() && rest.startsWith('<') }
            .map { (indent, _) -> indent }
            .minByOrNull { it.length } ?: "    "

        private fun closingSlash(source: String, start: Int): Int? {
            var quote: Char? = null
            for (index in start + 1 until source.length) {
                val char = source[index]
                if (quote != null) {
                    if (char == quote) quote = null
                } else when (char) {
                    '\'', '"' -> quote = char
                    '>' -> return (index - 1).takeIf { source[it] == '/' }
                }
            }
            return null
        }
    }
}
