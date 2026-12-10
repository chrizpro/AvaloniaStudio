package com.avaloniastudio.ui

import com.avaloniastudio.editing.thicknessEdges
import com.avaloniastudio.editing.CanvasHandles
import com.avaloniastudio.preview.DesignTarget
import com.intellij.ui.JBColor
import com.intellij.util.ui.JBUI
import com.intellij.util.ui.UIUtil
import java.awt.Graphics2D
import java.awt.GridLayout
import java.awt.Point
import java.awt.Rectangle
import javax.swing.JButton
import javax.swing.JComponent
import javax.swing.JMenuItem
import javax.swing.JPanel
import javax.swing.JPopupMenu
import kotlin.math.abs
import kotlin.math.roundToInt

internal data class LayoutTool(val bounds: Rectangle, val label: String, val hint: String, val target: DesignTarget,
    val click: ((Point) -> Unit)? = null, val drag: ((Point, Point) -> Unit)? = null,
    val menu: Boolean = false)

internal enum class LayoutToolMode(val label: String) {
    TRANSFORM("Transform"), MARGIN("Margin"), RESIZE("Resize"), ROTATE("Rotate"), PADDING("Padding"),
    GRID_SPAN("Grid Span"), GRID_TRACKS("Grid Tracks"), PANEL_GAP("Panel Gaps"),
}

internal fun layoutModes(target: DesignTarget, writable: Set<String>, handles: CanvasHandles): List<LayoutToolMode> = buildList {
    add(LayoutToolMode.TRANSFORM)
    if ("Margin" in writable) add(LayoutToolMode.MARGIN)
    if (handles.width != null || handles.height != null) add(LayoutToolMode.RESIZE)
    if (handles.rotate) add(LayoutToolMode.ROTATE)
    if ("Padding" in writable) add(LayoutToolMode.PADDING)
    if (target.position != null && ("Grid.RowSpan" in writable || "Grid.ColumnSpan" in writable))
        add(LayoutToolMode.GRID_SPAN)
    if (target.grid != null) add(LayoutToolMode.GRID_TRACKS)
    if (target.kind == "StackPanel" && "Spacing" in writable ||
        target.kind == "WrapPanel" && ("ItemSpacing" in writable || "LineSpacing" in writable))
        add(LayoutToolMode.PANEL_GAP)
}

internal fun paintLayoutTools(g: Graphics2D, tools: List<LayoutTool>) {
    g.font = UIUtil.getLabelFont().deriveFont(10f)
    for (tool in tools) {
        val r = tool.bounds
        val radius = if (tool.menu) JBUI.scale(8) else 2
        g.color = if (tool.menu) JBColor(0xF7F9FC, 0x283242) else JBColor(0xE7F0FF, 0x304665)
        g.fillRoundRect(r.x, r.y, r.width, r.height, radius, radius)
        g.color = JBColor(0x234E85, 0xDAE9FF)
        g.drawRoundRect(r.x, r.y, r.width, r.height, radius, radius)
        val textWidth = g.fontMetrics.stringWidth(tool.label)
        if (textWidth < r.width)
            g.drawString(tool.label, r.x + (r.width - textWidth) / 2,
                r.y + (r.height + g.fontMetrics.ascent - g.fontMetrics.descent) / 2)
    }
}

internal fun selectionTools(
    canvas: JComponent, target: DesignTarget, targets: List<DesignTarget>, writable: Set<String>,
    frame: Rectangle, sx: Double, sy: Double, viewport: Rectangle, mode: LayoutToolMode, handles: CanvasHandles,
    setMode: (LayoutToolMode) -> Unit,
    properties: (Map<String,String>) -> Unit, track: (Boolean,Int,String?,Boolean) -> Unit,
): List<LayoutTool> = buildList {
    val b = target.bounds
    if (b.isEmpty) return@buildList
    fun x(n: Double) = frame.x + (n*sx).roundToInt()
    fun y(n: Double) = frame.y + (n*sy).roundToInt()
    val h = JBUI.scale(16)
    fun tool(r: Rectangle, label: String, hint: String, click: ((Point)->Unit)? = null,
             drag: ((Point,Point)->Unit)? = null) {
        if (r.width > 0 && r.height > 0 && viewport.intersects(r)) add(LayoutTool(r,label,hint,target,click,drag))
    }
    fun popup(at: Point, choices: Map<String,()->Unit>) {
        JPopupMenu().apply {
            choices.forEach { (label, action) -> add(JMenuItem(label).apply { addActionListener { action() } }) }
            show(canvas,at.x,at.y)
        }
    }
    val canAlign = "HorizontalAlignment" in writable && "VerticalAlignment" in writable
    val modes = layoutModes(target, writable, handles)
    if (canAlign || modes.size > 1) {
        val label = (if (mode == LayoutToolMode.TRANSFORM) "Layout" else mode.label) + "  ▾"
        val width = canvas.getFontMetrics(UIUtil.getLabelFont().deriveFont(10f)).stringWidth(label) + JBUI.scale(16)
        val padding = JBUI.scale(4)
        val gap = JBUI.scale(24)
        val below = y(b.maxY) + gap
        val above = y(b.minY) - h - JBUI.scale(34)
        val toolbarY = (if (below + h <= viewport.maxY - padding) below else above)
            .coerceIn(viewport.y + padding, maxOf(viewport.y + padding, viewport.y + viewport.height - h - padding))
        val toolbarX = (x(b.centerX) - width / 2)
            .coerceIn(viewport.x + padding, maxOf(viewport.x + padding, viewport.x + viewport.width - width - padding))
        val badge = Rectangle(toolbarX, toolbarY, width, h)
        if (viewport.intersects(badge) && viewport.intersects(Rectangle(x(b.x), y(b.y),
                (b.width * sx).roundToInt().coerceAtLeast(1), (b.height * sy).roundToInt().coerceAtLeast(1)))) {
            add(LayoutTool(badge, label, "Layout tools for the selected control", target, click = {
                val menu = JPopupMenu()
                for (choice in modes) {
                    val item = when (choice) {
                        LayoutToolMode.PADDING, LayoutToolMode.GRID_SPAN -> JMenuItem(choice.label + "…")
                        else -> javax.swing.JRadioButtonMenuItem(choice.label, mode == choice)
                    }
                    item.addActionListener { setMode(choice) }
                    menu.add(item)
                }
                if (canAlign) {
                    menu.addSeparator()
                    menu.add(JMenuItem("Align").apply { isEnabled = false })
                    val picker = JPanel(GridLayout(3,3))
                    val icons = listOf("↖","↑","↗","←","•","→","↙","↓","↘")
                    for ((r,v) in listOf("Top","Center","Bottom").withIndex()) {
                        for ((c,a) in listOf("Left","Center","Right").withIndex()) picker.add(JButton(icons[r*3+c]).apply {
                            toolTipText = "$a, $v"
                            accessibleContext.accessibleName = toolTipText
                            addActionListener { menu.isVisible=false; properties(mapOf("HorizontalAlignment" to a,"VerticalAlignment" to v)) }
                        })
                    }
                    menu.add(picker)
                }
                menu.show(canvas, badge.x, badge.y + badge.height)
            }, menu = true))
        }
    }
    val spacing = mode.label
    if (mode == LayoutToolMode.MARGIN && spacing in writable) {
        val edges = thicknessEdges(target.layoutValues[spacing] ?: "0")?.map { it.toDouble() }
        if (edges != null) for (i in 0..3) {
            val offset = h / 2 + JBUI.scale(3)
            val px = x(when(i) { 0 -> b.minX; 2 -> b.maxX; else -> b.centerX }) + when(i) { 0 -> -offset; 2 -> offset; else -> 0 }
            val py = y(when(i) { 1 -> b.minY; 3 -> b.maxY; else -> b.centerY }) + when(i) { 1 -> -offset; 3 -> offset; else -> 0 }
            val edge = listOf("Left","Top","Right","Bottom")[i]
            tool(Rectangle(px-h/2,py-h/2,h,h),edge.take(1),"Drag $spacing.$edge",drag={ a,z ->
                val delta = if(i%2==0) (z.x-a.x)/sx/(target.moveLayout?.scaleX ?: 1.0)
                    else (z.y-a.y)/sy/(target.moveLayout?.scaleY ?: 1.0)
                val values=edges.toMutableList()
                values[i]=(values[i]+delta*(if(i<2) 1 else -1)).roundToInt().toDouble()
                properties(mapOf(spacing to values.joinToString(",") { it.toString().removeSuffix(".0") }))
            })
        }
    }
    target.grid?.takeIf { mode == LayoutToolMode.GRID_TRACKS }?.let { grid ->
        for(rows in listOf(false,true)) {
            val axis = if(rows) grid.rows else grid.columns
            for((i,t) in axis.tracks.withIndex()) {
                val r = if(rows) Rectangle((x(b.x)-2*h).coerceAtLeast(viewport.x),y(b.y+t.start),2*h,
                    y(b.y+t.end)-y(b.y+t.start)-1)
                    else Rectangle(x(b.x+t.start),(y(b.y)-h).coerceAtLeast(viewport.y),
                        x(b.x+t.end)-x(b.x+t.start)-1,h)
                val name=if(rows) "row" else "column"
                tool(r, (if(rows) "R" else "C")+i, "Click for $name options. Drag to set pixel size.", { at ->
                    val px=(t.end-t.start).roundToInt().coerceAtLeast(1).toString()
                    popup(at,linkedMapOf("Insert $name before" to { track(rows,i,null,false) },
                        "Insert $name after" to { track(rows,i+1,null,false) },
                        "Split $name" to { track(rows,i+1,null,true) },
                        "Auto" to { track(rows,i,"Auto",false) }, "Star (*)" to { track(rows,i,"*",false) },
                        "Pixels ($px)" to { track(rows,i,px,false) }))
                }, { a,z ->
                    val delta=if(rows) (z.y-a.y)/sy else (z.x-a.x)/sx
                    track(rows,i,(t.end-t.start+delta).roundToInt().coerceAtLeast(1).toString(),false)
                })
            }
        }
    }
    if(mode == LayoutToolMode.PANEL_GAP) {
        val horizontal=target.layoutValues["Orientation"]=="Horizontal"
        val children=targets.filter { it.parentStart==target.start && it.directChild && !it.bounds.isEmpty }
        for((first,second) in children.zipWithNext()) {
            val a=first.bounds
            val z=second.bounds
            val wrapped=target.kind=="WrapPanel" && (if(horizontal) z.x<a.x else z.y<a.y)
            val alongX=horizontal != wrapped
            val property=if(target.kind=="StackPanel") "Spacing" else if(wrapped) "LineSpacing" else "ItemSpacing"
            if(property !in writable) continue
            val px=if(alongX) (a.maxX+z.minX)/2 else z.centerX
            val py=if(alongX) z.centerY else (a.maxY+z.minY)/2
            tool(Rectangle(x(px)-5,y(py)-5,10,10),if(alongX) "↔" else "↕","Drag to adjust $property",drag={ from,to ->
                val delta=if(alongX) (to.x-from.x)/sx else (to.y-from.y)/sy
                val amount=(target.layoutValues[property]?.toDoubleOrNull() ?: 0.0)+delta
                properties(mapOf(property to amount.roundToInt().coerceAtLeast(0).toString()))
            })
        }
    }
}
