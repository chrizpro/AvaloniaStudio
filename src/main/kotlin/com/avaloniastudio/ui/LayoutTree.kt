package com.avaloniastudio.ui

import com.avaloniastudio.preview.DesignTarget
import com.avaloniastudio.editing.PaletteControl
import com.avaloniastudio.editing.RootLayout
import com.avaloniastudio.editing.gridFullMessage
import com.intellij.ui.JBColor
import com.intellij.openapi.actionSystem.DataSink
import com.intellij.openapi.actionSystem.UiDataProvider
import com.intellij.ui.TreeSpeedSearch
import com.intellij.ui.components.JBScrollPane
import com.intellij.ui.treeStructure.Tree
import com.intellij.util.ui.JBUI
import java.awt.Graphics
import java.awt.Point
import java.awt.event.InputEvent
import java.awt.datatransfer.DataFlavor
import java.awt.datatransfer.Transferable
import java.awt.datatransfer.UnsupportedFlavorException
import java.awt.event.MouseAdapter
import java.awt.event.MouseEvent
import java.awt.event.ActionEvent
import java.awt.event.KeyEvent
import javax.swing.DropMode
import javax.swing.JComponent
import javax.swing.JMenuItem
import javax.swing.JPopupMenu
import javax.swing.JRadioButtonMenuItem
import javax.swing.ButtonGroup
import javax.swing.JTree
import javax.swing.TransferHandler
import javax.swing.AbstractAction
import javax.swing.KeyStroke
import javax.swing.tree.DefaultMutableTreeNode
import javax.swing.tree.DefaultTreeModel
import javax.swing.tree.TreePath
import javax.swing.tree.TreeSelectionModel

internal class LayoutTree(
    onSelect: (Int) -> Unit,
    onDrop: (Int, Int?, PaletteControl) -> Boolean,
    onProjectControlDrop: (Int, Int?, ProjectControl) -> Boolean,
    onSvgDrop: (Int, Int?, java.io.File) -> Boolean,
    onDropFeedback: (String?) -> Unit,
    onMove: (Int, Int, Int?, Long) -> Boolean,
    onRootLayout: (RootLayout) -> Unit,
    onDelete: (List<Int>, Long) -> Unit,
    createClipboard: (selected: () -> List<Int>) -> DesignerClipboard,
) : JBScrollPane() {
    private data class Entry(
        val start: Int, val parent: Int?, val label: String, val canDrop: Boolean, val directChild: Boolean,
        val dropRejection: String?,
        val movable: Boolean,
        val viewRoot: Boolean,
        val canChangeRootLayout: Boolean,
    ) {
        override fun toString() = label
    }
    private data class Destination(val parent: Entry, val before: Entry?, val placement: TreePlacement)
    private data class Drag(val document: Any, val stamp: Long, val start: Int)

    private val root = DefaultMutableTreeNode()
    private val model = DefaultTreeModel(root)
    private val moveFlavor = DataFlavor(DataFlavor.javaJVMLocalObjectMimeType + ";class=" + Drag::class.java.name,
        "AvaloniaStudio tree item", Drag::class.java.classLoader)
    private var document: Any? = null
    private var stamp: Long? = null
    private var insertion: TreePlacement? = null
    private var rootLayout: RootLayout? = null
    private val clipboard = createClipboard { selectedOffsets() }
    private val tree = object : Tree(model), UiDataProvider {
        override fun uiDataSnapshot(sink: DataSink) = clipboard.provide(sink)

        override fun paintComponent(graphics: Graphics) {
            super.paintComponent(graphics)
            val location = insertion ?: return
            val point = insertionPoint(this, location.path, location.index) ?: return
            val limit = visibleRect.x + visibleRect.width - JBUI.scale(6)
            val x = point.x.coerceAtLeast(visibleRect.x + JBUI.scale(4))
            if (x >= limit) return
            val paint = graphics.create()
            try {
                paint.color = JBColor(0x2465D5, 0x5895FF)
                val line = JBUI.scale(2)
                val dot = JBUI.scale(6)
                paint.fillRect(x, point.y - line / 2, limit - x, line)
                paint.fillOval(x - dot / 2, point.y - dot / 2, dot, dot)
            } finally {
                paint.dispose()
            }
        }
    }.apply {
        isRootVisible = false
        showsRootHandles = true
        border = JBUI.Borders.emptyBottom(12)
        emptyText.text = "Open an AXAML design to see its layout"
        selectionModel.selectionMode = TreeSelectionModel.DISCONTIGUOUS_TREE_SELECTION
        accessibleContext.accessibleName = "Avalonia layout tree"
        dragEnabled = true
        dropMode = DropMode.ON_OR_INSERT
        addPropertyChangeListener("dropLocation") {
            if (dropLocation == null) insertion = null
            repaint()
        }
        transferHandler = object : TransferHandler() {
            override fun getSourceActions(component: JComponent) = MOVE

            override fun createTransferable(component: JComponent): Transferable? {
                if (selectionCount != 1) return null
                val item = selectedEntry()?.takeIf { it.movable } ?: return null
                val drag = Drag(document ?: return null, stamp ?: return null, item.start)
                return object : Transferable {
                    override fun getTransferDataFlavors() = arrayOf(moveFlavor)
                    override fun isDataFlavorSupported(flavor: DataFlavor) = flavor == moveFlavor
                    override fun getTransferData(flavor: DataFlavor): Any {
                        if (!isDataFlavorSupported(flavor)) throw UnsupportedFlavorException(flavor)
                        return drag
                    }
                }
            }

            private fun move(support: TransferSupport): Drag? {
                if (!support.isDataFlavorSupported(moveFlavor)) return null
                val drag = support.transferable.getTransferData(moveFlavor) as? Drag ?: return null
                return drag.takeIf { it.document === document && it.stamp == stamp }
            }

            private fun destination(support: TransferSupport, drag: Drag?): Destination? {
                if (!support.isDrop || (support.sourceDropActions and COPY == 0 &&
                        support.sourceDropActions and MOVE == 0)) return null
                val location = support.dropLocation as? JTree.DropLocation ?: return null
                val component = support.component as JTree
                val point = location.dropPoint
                val placement = siblingPlacement(component, point)
                    ?: location.path?.let { TreePlacement(it, location.childIndex) }
                val preferred = placement?.let(::destination)
                if (preferred != null && accepts(preferred, drag)) return preferred

                // A row edge can suggest a slot in a full or non-droppable parent.
                // In that case the container under the pointer is still a valid target.
                val path = component.getClosestPathForLocation(point.x, point.y) ?: return preferred
                val bounds = component.getPathBounds(path) ?: return preferred
                if (point.y !in bounds.y until bounds.y + bounds.height) return preferred
                return destination(TreePlacement(path, -1))?.takeIf { accepts(it, drag) } ?: preferred
            }

            private fun destination(placement: TreePlacement): Destination? {
                val node = placement.path.lastPathComponent as? DefaultMutableTreeNode ?: return null
                val parent = (node.userObject as? Entry)?.takeIf { it.canDrop } ?: return null
                val index = placement.index
                val before = if (index in 0 until node.childCount) {
                    val child = node.getChildAt(index) as? DefaultMutableTreeNode ?: return null
                    (child.userObject as? Entry)?.takeIf { it.directChild } ?: return null
                } else null
                return Destination(parent, before, placement)
            }

            private fun rejection(destination: Destination, drag: Drag?): String? {
                val sameParent = drag != null &&
                    entries.firstOrNull { it.start == drag.start }?.parent == destination.parent.start
                return destination.parent.dropRejection.takeUnless { sameParent }
            }

            private fun accepts(destination: Destination, drag: Drag?): Boolean =
                rejection(destination, drag) == null && (drag == null || canMove(drag, destination))

            override fun canImport(support: TransferSupport): Boolean {
                val drag = if (support.isDrop) move(support) else null
                val destination = destination(support, drag)
                val rejection = destination?.let { rejection(it, drag) }
                val fromPalette = support.isDrop && (support.isDataFlavorSupported(ControlPalette.controlFlavor) ||
                    support.isDataFlavorSupported(ProjectControl.flavor) ||
                    support.isDataFlavorSupported(java.awt.datatransfer.DataFlavor.javaFileListFlavor))
                val valid = destination != null && (fromPalette || (drag != null && canMove(drag, destination)))
                if (!valid || rejection != null) {
                    insertion = null
                    support.component.repaint()
                    if (rejection != null) onDropFeedback(rejection)
                    if (support.isDrop) support.setShowDropLocation(false)
                    return false
                }
                insertion = destination?.placement?.takeIf { it.index >= 0 }
                support.component.repaint()
                onDropFeedback(null)
                support.setDropAction(if (fromPalette) COPY else MOVE)
                support.setShowDropLocation(true)
                return true
            }

            override fun importData(support: TransferSupport): Boolean {
                if (!canImport(support)) return false
                val drag = move(support)
                val destination = destination(support, drag) ?: return false
                insertion = null
                support.component.repaint()
                drag?.let { return onMove(it.start, destination.parent.start, destination.before?.start, it.stamp) }
                ProjectControl.read(support.transferable)?.let { return onProjectControlDrop(destination.parent.start, destination.before?.start, it) }
                svgDropFile(support.transferable)?.let { return onSvgDrop(destination.parent.start, destination.before?.start, it) }
                val control = ControlPalette.readControl(support.transferable) ?: return false
                return onDrop(destination.parent.start, destination.before?.start, control)
            }

            private fun canMove(drag: Drag, destination: Destination): Boolean {
                if (destination.parent.viewRoot || destination.before?.start == drag.start) return false
                val moving = nodes[drag.start] ?: return false
                val parent = nodes[destination.parent.start] ?: return false
                if (moving.isNodeDescendant(parent)) return false
                if (moving.parent == parent) {
                    val next = moving.nextSibling?.userObject as? Entry
                    if (next?.start == destination.before?.start) return false
                }
                return true
            }
        }
    }
    private var entries: List<Entry> = emptyList()
    private var nodes = emptyMap<Int, DefaultMutableTreeNode>()
    private var updating = false
    private val selectionOrder = linkedSetOf<Int>()

    init {
        setViewportView(tree)
        TreeSpeedSearch.installOn(tree, true) { path -> path.lastPathComponent.toString() }
        tree.toolTipText = "Type to find a control by name or type"
        border = JBUI.Borders.empty()
        tree.inputMap.put(KeyStroke.getKeyStroke(KeyEvent.VK_DELETE, 0), "deleteLayoutSelection")
        tree.actionMap.put("deleteLayoutSelection", object : AbstractAction() {
            override fun actionPerformed(event: ActionEvent) {
                val version = stamp ?: return
                val offsets = tree.selectionPaths.orEmpty().mapNotNull { path ->
                    ((path.lastPathComponent as? DefaultMutableTreeNode)?.userObject as? Entry)?.start
                }
                if (offsets.isNotEmpty()) onDelete(offsets, version)
            }
        })
        clipboard.installKeys(tree)
        installLayoutSelection(tree) { path ->
            if (!updating) {
                selectedOffsets()
                entryAt(path)?.let { onSelect(it.start) }
            }
        }
        tree.addMouseListener(object : MouseAdapter() {
            override fun mousePressed(event: MouseEvent) = showMenu(event)
            override fun mouseReleased(event: MouseEvent) = showMenu(event)

            private fun showMenu(event: MouseEvent) {
                if (!event.isPopupTrigger) return
                val path = tree.getPathForLocation(event.x, event.y) ?: return
                val node = path.lastPathComponent as? DefaultMutableTreeNode ?: return
                val entry = node.userObject as? Entry ?: return
                if (!tree.isPathSelected(path)) tree.selectionPath = path
                JPopupMenu().apply {
                    clipboard.addMenuItems(this)
                    if (entry.viewRoot) {
                        addSeparator()
                        val group = ButtonGroup()
                        for (layout in RootLayout.entries) {
                            add(JRadioButtonMenuItem("Use ${layout.element}", layout == rootLayout).apply {
                                isEnabled = entry.canChangeRootLayout
                                group.add(this)
                                addActionListener { onRootLayout(layout) }
                            })
                        }
                        if (!entry.canChangeRootLayout) {
                            addSeparator()
                            add(JMenuItem("Change this layout in AXAML").apply { isEnabled = false })
                        }
                    }
                    show(tree, event.x, event.y)
                }
            }

        })
    }

    private fun selectedEntry(): Entry? = entryAt(tree.selectionModel.leadSelectionPath)

    private fun entryAt(path: TreePath?): Entry? =
        (path?.lastPathComponent as? DefaultMutableTreeNode)?.userObject as? Entry

    fun selectedOffsets(): List<Int> {
        val current = tree.selectionPaths.orEmpty().mapNotNull { path ->
            ((path.lastPathComponent as? DefaultMutableTreeNode)?.userObject as? Entry)?.start
        }
        selectionOrder.retainAll(current.toSet())
        selectionOrder.addAll(current)
        return selectionOrder.toList()
    }

    fun clearMultipleSelection() {
        if (tree.selectionCount <= 1) return
        updating = true
        try {
            tree.clearSelection()
            selectionOrder.clear()
        } finally {
            updating = false
        }
    }

    fun present(targets: List<DesignTarget>, selected: Int?, document: Any?, stamp: Long?) {
        if (this.document !== document) selectionOrder.clear()
        this.document = document
        this.stamp = stamp
        val viewRoot = targets.firstOrNull { it.isViewRoot }
        val content = viewRoot?.rootContentStart?.let { start -> targets.firstOrNull { it.start == start } }
        rootLayout = RootLayout.of(content)
        val next = targets.map { target ->
            val label = buildString {
                append(target.displayName())
                target.grid?.let { append(" (${it.rows.tracks.size} × ${it.columns.tracks.size})") }
                target.position?.let { append("  ·  R${it.row} C${it.column}") }
            }
            Entry(target.start, target.parentStart, label,
                target.canDrop && (target.kind != "Grid" || target.grid != null), target.directChild,
                if (target.grid?.nextOpenCells?.isEmpty() == true) gridFullMessage(target.displayName()) else null,
                target.directChild && target.canDelete, target.isViewRoot, target.canChangeRootLayout)
        }
        updating = true
        try {
            if (entries != next) {
                val expanded = nodes.filterValues { tree.isExpanded(TreePath(it.path)) }.keys
                val first = entries.isEmpty()
                entries = next
                root.removeAllChildren()
                nodes = next.associate { it.start to DefaultMutableTreeNode(it) }
                next.forEach { (start, parent) -> (nodes[parent] ?: root).add(nodes.getValue(start)) }
                model.reload()
                tree.expandPath(TreePath(root.path))
                nodes.forEach { (offset, node) ->
                    if (offset in expanded || (first && node.level <= 2)) tree.expandPath(TreePath(node.path))
                }
            }
            val path = nodes[selected]?.let { TreePath(it.path) }
            if (tree.selectionPath != path && !(path != null && tree.isPathSelected(path))) {
                tree.selectionPath = path
                path?.let(tree::scrollPathToVisible)
            }
        } finally {
            updating = false
        }
    }
}

internal fun installLayoutSelection(tree: JTree, onSelect: (TreePath?) -> Unit) {
    tree.addTreeSelectionListener { event ->
        // Swing updates the tree's lead path after selection listeners run.
        onSelect(event.newLeadSelectionPath)
    }
    tree.addMouseListener(object : MouseAdapter() {
        override fun mouseClicked(event: MouseEvent) {
            if (event.button != MouseEvent.BUTTON1 || event.clickCount != 1 || event.isPopupTrigger ||
                event.modifiersEx and (InputEvent.CTRL_DOWN_MASK or InputEvent.META_DOWN_MASK or
                    InputEvent.SHIFT_DOWN_MASK or InputEvent.ALT_DOWN_MASK) != 0) return
            val path = tree.getClosestPathForLocation(event.x, event.y) ?: return
            val bounds = tree.getPathBounds(path) ?: return
            if (event.y in bounds.y until bounds.y + bounds.height && event.x >= bounds.x + bounds.width &&
                (tree.selectionCount != 1 || tree.selectionPath != path)) tree.selectionPath = path
        }
    })
}

internal data class TreePlacement(val path: TreePath, val index: Int)

internal fun siblingPlacement(tree: JTree, point: Point): TreePlacement? {
    val row = tree.getClosestRowForLocation(point.x, point.y)
    val path = tree.getPathForRow(row) ?: return null
    val bounds = tree.getRowBounds(row) ?: return null
    val parent = path.parentPath ?: return null
    if (parent.pathCount < 2) return null
    val node = path.lastPathComponent as? DefaultMutableTreeNode ?: return null
    val container = parent.lastPathComponent as? DefaultMutableTreeNode ?: return null
    val index = container.getIndex(node)
    val edge = maxOf(3, bounds.height / 3)
    return when {
        point.y < bounds.y + edge -> TreePlacement(parent, index)
        point.y >= bounds.y + bounds.height - edge -> TreePlacement(parent, index + 1)
        else -> null
    }
}

internal fun insertionPoint(tree: JTree, parent: TreePath, index: Int): Point? {
    val node = parent.lastPathComponent as? DefaultMutableTreeNode ?: return null
    if (index !in 0..node.childCount) return null
    if (index < node.childCount) {
        val next = parent.pathByAddingChild(node.getChildAt(index))
        tree.getPathBounds(next)?.let { return Point(it.x, it.y) }
    }
    if (index > 0) {
        val previous = parent.pathByAddingChild(node.getChildAt(index - 1))
        val bounds = tree.getPathBounds(previous)
        if (bounds != null) {
            val row = tree.getRowForPath(previous) + 1
            var bottom = bounds.y + bounds.height
            for (candidate in row until tree.rowCount) {
                val path = tree.getPathForRow(candidate) ?: break
                if (!previous.isDescendant(path)) break
                tree.getRowBounds(candidate)?.let { bottom = it.y + it.height }
            }
            return Point(bounds.x, bottom)
        }
    }
    return tree.getPathBounds(parent)?.let { Point(it.x + JBUI.scale(16), it.y + it.height) }
}
