package com.avaloniastudio.editing

import com.avaloniastudio.preview.DesignTarget
import com.avaloniastudio.preview.ElementRange
import com.avaloniastudio.preview.GridCell

internal enum class RootLayout(val element: String) {
    GRID("Grid"), STACK_PANEL("StackPanel"), CANVAS("Canvas"), RECTANGLE("Rectangle");

    companion object {
        fun of(target: DesignTarget?) = entries.firstOrNull { it.element == target?.kind }
    }
}

internal data class HierarchyEdit(val edits: List<AxamlInsertion>, val selectionOffset: Int, val selectionName: String)

internal object AxamlHierarchy {
    private val gridPlacement = listOf("Grid.Row", "Grid.Column", "Grid.RowSpan", "Grid.ColumnSpan")
    private val canvasPlacement = listOf("Canvas.Left", "Canvas.Top", "Canvas.Right", "Canvas.Bottom")
    private val gridSettings = listOf("RowDefinitions", "ColumnDefinitions", "RowSpacing", "ColumnSpacing", "ShowGridLines")
    private val stackSettings = listOf("Orientation", "Spacing", "AreHorizontalSnapPointsRegular", "AreVerticalSnapPointsRegular")
    private val commonShapeLayout = setOf("Width", "Height", "MinWidth", "MinHeight", "MaxWidth", "MaxHeight",
        "Margin", "HorizontalAlignment", "VerticalAlignment", "Name", "x:Name", "Opacity", "IsVisible", "ClipToBounds",
        "IsHitTestVisible")

    fun rootLayout(source: String, root: DesignTarget, child: DesignTarget?, layout: RootLayout): HierarchyEdit? {
        if (!root.isViewRoot || !root.canChangeRootLayout || root.rootContentStart != child?.start) return null
        if (child == null) {
            if (!root.canDrop) return null
            val name = prefix(root.name) + layout.element
            val markup = if (layout == RootLayout.RECTANGLE) "<$name Fill=\"CornflowerBlue\" />" else "<$name />"
            val edit = AxamlInsertion.create(source, root, markup) ?: return null
            return HierarchyEdit(listOf(edit), edit.start + edit.text.indexOf(markup), name)
        }

        val oldLayout = RootLayout.of(child) ?: return null
        if (oldLayout == layout) return null
        val tag = AxamlStartTag.read(source, child.start, child.name) ?: return null
        if (tag.elementEnd(source, child.range()) == null) return null
        val name = prefix(child.name) + layout.element

        val obsolete = when (oldLayout) {
            RootLayout.GRID -> gridSettings
            RootLayout.STACK_PANEL -> stackSettings
            RootLayout.CANVAS -> emptyList()
            RootLayout.RECTANGLE -> listOf("Fill", "Stroke", "StrokeThickness", "RadiusX", "RadiusY")
        }
        if ((oldLayout == RootLayout.RECTANGLE || layout == RootLayout.RECTANGLE) &&
            (tag.attributeNames().any { it !in commonShapeLayout && it !in obsolete } ||
                child.layoutProperties.any { it.name.substringAfter('.') !in obsolete })) return null
        val edits = buildList {
            add(AxamlInsertion(child.start + 1, child.start + 1 + child.name.length, name))
            if (!child.empty) add(AxamlInsertion(child.end + 2, child.end + 2 + child.name.length, name))
            addAll(obsolete.mapNotNull(tag::removeAttribute))
            if (layout == RootLayout.RECTANGLE) add(tag.addAttributes(" Fill=\"CornflowerBlue\""))
            for (property in child.layoutProperties) {
                val propertyName = property.name.substringAfter('.')
                val propertyTag = AxamlStartTag.read(source, property.start, property.name) ?: return null
                if (propertyName in obsolete) {
                    add(propertyTag.deletion(source, property) ?: return null)
                } else {
                    val updated = "${prefix(property.name)}${layout.element}.$propertyName"
                    add(AxamlInsertion(property.start + 1, property.start + 1 + property.name.length, updated))
                    if (!property.empty) add(AxamlInsertion(property.end + 2, property.end + 2 + property.name.length, updated))
                }
            }
        }
        return HierarchyEdit(edits, child.start, name)
    }

    fun move(
        source: String, item: DesignTarget, parent: DesignTarget, before: DesignTarget?, cell: GridCell?, placement: Map<String,String> = emptyMap(),
    ): HierarchyEdit? {
        if (!item.canDelete || !item.directChild || !parent.canDrop || parent.isViewRoot || parent.start == item.start ||
            before?.start == item.start) return null
        val tag = AxamlStartTag.read(source, item.start, item.name) ?: return null
        val end = tag.elementEnd(source, item.range()) ?: return null
        if (parent.start in item.start until end) return null

        val crossParent = item.parentStart != parent.start
        val attributes = buildList {
            placement.forEach { (key,value) ->
                if (tag.value(key)?.trimStart()?.startsWith("{") == true) return null
                add(tag.edit(key,value))
            }
            if (!crossParent) return@buildList
            if (parent.kind != "DockPanel") tag.removeAttribute("DockPanel.Dock")?.let(::add)
            if (placement.containsKey("Canvas.Left")) tag.removeAttribute("Canvas.Right")?.let(::add)
            if (placement.containsKey("Canvas.Top")) tag.removeAttribute("Canvas.Bottom")?.let(::add)
            addAll(gridPlacement.mapNotNull(tag::removeAttribute))
            if (parent.kind != "Canvas") addAll(canvasPlacement.mapNotNull(tag::removeAttribute))
            if (parent.kind == "Grid") {
                val position = cell ?: return null
                val grid = parent.grid ?: return null
                if (position.row !in grid.rows.tracks.indices || position.column !in grid.columns.tracks.indices ||
                    grid.isOccupied(position)) return null
                val prefix = prefix(parent.name)
                add(tag.addAttributes(" ${prefix}Grid.Row=\"${position.row}\" ${prefix}Grid.Column=\"${position.column}\""))
            }
        }
        val markup = StringBuilder(source.substring(item.start, end))
        for (edit in attributes.sortedByDescending { it.start }) {
            markup.replace(edit.start - item.start, edit.end - item.start, edit.text)
        }
        val xml = markup.toString()
        val insertion = (if (before == null) AxamlInsertion.create(source, parent, xml)
            else AxamlInsertion.before(source, parent, before, xml)) ?: return null
        val removal = tag.deletion(source, item) ?: return null
        if (insertion.end > removal.start && insertion.start < removal.end) return null
        val shift = if (removal.start < insertion.start) removal.start - removal.end else 0
        val selected = insertion.start + insertion.text.indexOf(xml) + shift
        return HierarchyEdit(listOf(insertion, removal), selected, item.name)
    }

    private fun DesignTarget.range() = ElementRange(name, start, end, empty)
    private fun prefix(name: String) = name.substringBefore(':', "").let { if (it.isEmpty()) "" else "$it:" }
}
