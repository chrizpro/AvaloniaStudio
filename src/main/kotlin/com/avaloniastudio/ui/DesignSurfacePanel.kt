package com.avaloniastudio.ui

import com.avaloniastudio.editing.PaletteControl
import com.avaloniastudio.editing.CanvasDrop
import com.avaloniastudio.editing.CanvasMove
import com.avaloniastudio.editing.planMarginDrag
import com.avaloniastudio.editing.CanvasHandle
import com.avaloniastudio.editing.CanvasHandles
import com.avaloniastudio.editing.DragAlignment
import com.avaloniastudio.editing.dragMeasurements
import com.avaloniastudio.editing.guideCanvasMove
import com.avaloniastudio.editing.canvasAngle
import com.avaloniastudio.editing.canvasAspect
import com.avaloniastudio.editing.canvasOutline
import com.avaloniastudio.editing.controlContains
import com.avaloniastudio.editing.canvasDropAt
import com.avaloniastudio.editing.planCanvasMove
import com.avaloniastudio.editing.planHandleMove
import com.avaloniastudio.editing.rotation
import com.avaloniastudio.preview.DesignTarget
import com.intellij.icons.AllIcons
import com.intellij.ui.JBColor
import com.intellij.ui.components.JBLabel
import com.intellij.util.ui.JBUI
import com.intellij.util.ui.UIUtil
import java.awt.BorderLayout
import java.awt.Cursor
import java.awt.FlowLayout
import java.awt.Graphics
import java.awt.Graphics2D
import java.awt.Point
import java.awt.Rectangle
import java.awt.RenderingHints
import java.awt.dnd.DnDConstants
import java.awt.dnd.DropTarget
import java.awt.dnd.DropTargetAdapter
import java.awt.dnd.DropTargetDragEvent
import java.awt.dnd.DropTargetDropEvent
import java.awt.dnd.DropTargetEvent
import java.awt.event.ComponentAdapter
import java.awt.event.ComponentEvent
import java.awt.event.MouseAdapter
import java.awt.event.MouseEvent
import java.awt.event.ActionEvent
import java.awt.event.KeyEvent
import java.awt.event.KeyAdapter
import java.awt.image.BufferedImage
import java.awt.geom.Point2D
import java.awt.geom.AffineTransform
import java.awt.geom.Ellipse2D
import java.awt.geom.Line2D
import java.awt.geom.Rectangle2D
import javax.swing.JComponent
import javax.swing.AbstractAction
import javax.swing.KeyStroke
import javax.swing.ButtonGroup
import javax.swing.JButton
import javax.swing.JCheckBoxMenuItem
import javax.swing.JPanel
import javax.swing.JMenuItem
import javax.swing.JMenu
import javax.swing.JPopupMenu
import javax.swing.JRadioButtonMenuItem
import javax.swing.JToggleButton
import javax.swing.event.PopupMenuEvent
import javax.swing.event.PopupMenuListener
import javax.swing.SwingConstants
import javax.swing.Timer
import kotlin.math.roundToInt

/**
 * Design surface: a status bar on top, and a canvas that paints the latest
 * rendered frame centered at the current zoom.
 */
class DesignSurfacePanel : JPanel(BorderLayout()) {

    val canvas = CanvasComponent()
    internal var onProjectControlDrop: ((ProjectControl, CanvasDrop, Point2D.Double) -> Boolean)? = null
    internal var onSvgDrop: ((java.io.File, CanvasDrop, Point2D.Double) -> Boolean)? = null
    internal var onInsert: ((PaletteControl, CanvasDrop, Point2D.Double) -> Boolean)? = null
    internal var onEditPadding: (() -> Unit)? = null
    internal var onEditGridSpan: (() -> Unit)? = null
    internal var onGridTrack: ((DesignTarget, Boolean, Int, String?, Boolean) -> Unit)? = null
    internal var onMove: ((DesignTarget, CanvasMove) -> Unit)? = null
    internal var handles = CanvasHandles()
        set(value) {
            field = value
            canvas.repaint()
        }
    internal var writableDragProperties: Set<String> = emptySet()
    var templateHits = emptyList<com.avaloniastudio.preview.TemplateHit>()
    var onTemplateSource: ((Int) -> Unit)? = null
    var onSelect: ((DesignTarget?) -> Unit)? = null
    var onDeleteSelection: (() -> Unit)? = null
    var onBindEvent: (() -> Unit)? = null
    /** Commits a new root size in logical pixels; null leaves that axis unchanged. */
    internal var onResizeRoot: ((Double?, Double?) -> Unit)? = null
    internal var clipboard: DesignerClipboard? = null
        set(value) {
            field = value
            value?.installKeys(canvas)
        }
    var preferSelectedContainer: Boolean = false
        set(value) {
            field = value
            updateStatus()
        }
    var selection: DesignTarget? = null
        set(value) {
            field = value
            canvas.repaint()
            updateStatus()
        }

    var targets: List<DesignTarget> = emptyList()
        set(value) {
            field = value
            canvas.highlight = null
            showDropNotice(null)
        }

    internal val statusLabel = JBLabel("Starting preview…", SwingConstants.CENTER).apply {
        foreground = JBColor.GRAY
        border = JBUI.Borders.empty(4)
    }

    var status: String = "Starting preview…"
        set(value) {
            field = value
            updateStatus()
        }

    private var dropNotice: String? = null

    fun showDropNotice(message: String?) {
        if (dropNotice == message) return
        dropNotice = message
        updateStatus()
    }

    private fun updateStatus() {
        val preferred = selection?.takeIf { preferSelectedContainer && it.canDrop }
        val destination = canvas.highlight
        val label = when {
            status.isNotBlank() -> status
            destination?.rejection != null -> destination.rejection
            destination?.dock != null -> "Dock ${destination.dock} in ${destination.target.displayName()}"
            destination != null -> destination.target.displayName() + (destination.cell?.let {
                "  ·  Row ${it.row}, column ${it.column}"
            } ?: destination.slot?.let { slot ->
                slot.before?.let { "  ·  Insert before ${it.displayName()}" } ?: "  ·  Insert at end"
            }.orEmpty())
            dropNotice != null -> dropNotice.orEmpty()
            preferred != null -> "${preferred.displayName()} selected"
            else -> "Drag a control onto a highlighted container"
        }
        statusLabel.text = label
        statusLabel.toolTipText = label
    }

    private data class MoveGesture(
        val target: DesignTarget, val pixelStart: Point, val previewStart: Point2D.Double,
        val handle: CanvasHandle? = null, val handles: CanvasHandles = CanvasHandles(), val offset: Boolean = false,
        val margin: Boolean = false,
    )
    private data class DragPointer(val location: Point, val snap: Boolean)
    private data class RootResize(
        val target: DesignTarget, val kind: CanvasHandle, val pixelStart: Point, val scaleX: Double, val scaleY: Double,
    )
    private data class ScaledFrame(val source: BufferedImage, val width: Int, val height: Int, val bitmap: BufferedImage)
    private data class HandlePoint(val kind: CanvasHandle, val point: Point2D.Double, val origin: Point2D.Double? = null, val hoverOnly: Boolean = false) {
        val cursor: Int get() = handleCursor(kind)
    }

    private companion object {
        const val MIN_ROOT_SIZE = 40.0

        fun handleCursor(kind: CanvasHandle): Int = when (kind) {
            CanvasHandle.MOVE -> Cursor.MOVE_CURSOR
            CanvasHandle.ROTATE -> Cursor.CROSSHAIR_CURSOR
            CanvasHandle.WIDTH -> Cursor.E_RESIZE_CURSOR
            CanvasHandle.HEIGHT -> Cursor.S_RESIZE_CURSOR
            CanvasHandle.CORNER -> Cursor.SE_RESIZE_CURSOR
        }
    }

    var frameScale: Double = 1.0
    internal var previewStale = false
        set(value) {
            field = value
            canvas.repaint()
        }

    var frame: BufferedImage? = null
        set(value) {
            field = value
            updateZoomControls()
            canvas.repaint()
        }

    private val zoomLevels = listOf(0.25, 0.50, 0.75, 1.0, 1.25, 1.50, 2.0)
    private var zoom: Double? = null
    private var showGridLayouts = false
    private val guides = CanvasGuides()

    private val zoomSelect = JToggleButton("Zoom", AllIcons.General.ArrowDownSmall).apply {
        toolTipText = "Preview zoom"
        horizontalTextPosition = SwingConstants.LEFT
        accessibleContext.accessibleName = "Preview zoom"
        addActionListener {
            if (!isSelected) return@addActionListener
            val button = this
            val choices = listOf("Fit" to null) + zoomLevels.map { zoomLabel(it) to it }
            JPopupMenu().apply {
                val group = ButtonGroup()
                choices.forEach { (label, scale) ->
                    add(JRadioButtonMenuItem(label, zoom == scale).apply {
                        group.add(this)
                        addActionListener { setZoom(scale) }
                    })
                }
                addPopupMenuListener(object : PopupMenuListener {
                    override fun popupMenuWillBecomeVisible(event: PopupMenuEvent) = Unit
                    override fun popupMenuWillBecomeInvisible(event: PopupMenuEvent) {
                        button.isSelected = false
                    }
                    override fun popupMenuCanceled(event: PopupMenuEvent) {
                        button.isSelected = false
                    }
                })
                show(button, 0, button.height)
            }
        }
    }

    private val zoomOut = zoomButton("−", "Zoom out") { nextZoom(false)?.let(::setZoom) }
    private val zoomIn = zoomButton("+", "Zoom in") { nextZoom(true)?.let(::setZoom) }

    internal fun createToolbar(
        refresh: () -> Unit, restart: () -> Unit, importSvg: () -> Unit, importFigma: () -> Unit, agentSettings: () -> Unit, alignmentMenu: () -> JMenu,
    ): JPanel =
        JPanel(FlowLayout(FlowLayout.LEFT, JBUI.scale(4), JBUI.scale(4))).apply {
            add(zoomOut)
            add(zoomSelect)
            add(zoomIn)
            add(toolbarButton("Fit", "Fit preview to the canvas") { setZoom(null) })
            add(JButton("Guides", AllIcons.General.ArrowDownSmall).apply {
                horizontalTextPosition = SwingConstants.LEFT
                toolTipText = "Show canvas rulers, dot grid and crosshair"
                val button = this
                addActionListener {
                    JPopupMenu().apply {
                        add(guideItem("Rulers", guides.rulers) { guides.rulers = it })
                        add(guideItem("Show all Grid layouts", showGridLayouts) { showGridLayouts = it })
                        add(guideItem("Dot Grid", guides.dotGrid) { guides.dotGrid = it })
                        add(guideItem("Crosshair", guides.crosshair) { guides.crosshair = it })
                        add(guideItem("Drag Measurements", guides.dragMeasurements) { guides.dragMeasurements = it })
                        add(guideItem("Alignment Guides (Shift to Snap)", guides.alignmentGuides) { guides.alignmentGuides = it })
                        show(button, 0, button.height)
                    }
                }
            })
            add(toolbarButton("Refresh", "Render the current AXAML again", refresh))
            add(JButton("Tools", AllIcons.General.ArrowDownSmall).apply {
                horizontalTextPosition = SwingConstants.LEFT
                val button = this
                addActionListener {
                    JPopupMenu().apply {
                        add(JMenuItem("Convert SVG to AXAML…").apply { addActionListener { importSvg() } })
                        add(JMenuItem("Import Figma Node JSON…").apply { addActionListener { importFigma() } })
                        add(JMenuItem("Agent MCP…").apply { addActionListener { agentSettings() } })
                        add(JMenuItem("Restart Preview").apply { addActionListener { restart() } })
                        addSeparator()
                        add(alignmentMenu())
                        show(button, 0, button.height)
                    }
                }
            })
        }

    private fun zoomButton(label: String, description: String, action: () -> Unit) =
        toolbarButton(label, description, action).apply {
            margin = JBUI.insets(1, 5)
            preferredSize = java.awt.Dimension(JBUI.scale(30), preferredSize.height)
        }

    private fun toolbarButton(label: String, description: String, action: () -> Unit) =
        JButton(label).apply {
            toolTipText = description
            accessibleContext.accessibleName = description
            addActionListener { action() }
        }

    private fun guideItem(label: String, checked: Boolean, change: (Boolean) -> Unit) =
        JCheckBoxMenuItem(label, checked).apply {
            addActionListener {
                change(isSelected)
                updateZoomControls()
                canvas.repaint()
            }
        }

    private fun zoomLabel(scale: Double): String = "${(scale * 100).roundToInt()}%"

    private fun setZoom(scale: Double?) {
        zoom = scale
        if (scale == null) canvas.resetPan()
        updateZoomControls()
        canvas.repaint()
    }

    private fun updateZoomControls() {
        zoomSelect.text = (zoom ?: canvas.fitScale())?.let(::zoomLabel) ?: "Zoom"
        zoomOut.isEnabled = nextZoom(false) != null
        zoomIn.isEnabled = nextZoom(true) != null
    }

    private fun nextZoom(increase: Boolean): Double? {
        val current = zoom ?: canvas.fitScale() ?: return null
        return if (increase) zoomLevels.firstOrNull { it > current + 1e-6 }
        else zoomLevels.lastOrNull { it < current - 1e-6 }
    }

    init {
        background = JBColor.PanelBackground
        add(canvas, BorderLayout.CENTER)
        updateZoomControls()
    }

    inner class CanvasComponent : JComponent(), com.intellij.openapi.actionSystem.UiDataProvider {

        override fun uiDataSnapshot(sink: com.intellij.openapi.actionSystem.DataSink) {
            clipboard?.provide(sink)
        }

        private var rootResize: RootResize? = null
        private var rootPreview: Pair<Double, Double>? = null

        var onResized: ((Int, Int) -> Unit)? = null
        private var pointer: Point? = null
        private var pan = Point()
        private var panOrigin: Point? = null
        private var panStart = Point()
        private var overlayPress: Pair<LayoutTool, Point>? = null
        private var hoveredHandle: CanvasHandle? = null
        private var toolMode = LayoutToolMode.TRANSFORM
        private var toolModeTarget: Int? = null

        private fun activeToolMode(target: DesignTarget): LayoutToolMode {
            if (toolModeTarget != target.start) {
                toolModeTarget = target.start
                toolMode = LayoutToolMode.TRANSFORM
            }
            if (toolMode != LayoutToolMode.TRANSFORM && toolMode !in layoutModes(target, writableDragProperties, handles))
                toolMode = LayoutToolMode.TRANSFORM
            return toolMode
        }
        private var moveGesture: MoveGesture? = null
        private var movePreview: CanvasMove? = null
        private var movePointer: Point? = null
        private var pendingDrag: DragPointer? = null
        private var scaledFrame: ScaledFrame? = null
        private val dragTimer = Timer(16) {
            val pending = pendingDrag ?: return@Timer
            pendingDrag = null
            updateMove(pending.location, pending.snap)
        }.apply { isRepeats = false }
        private var alignments = emptyList<DragAlignment>()
        private var draggedControl = false
        internal var highlight: CanvasDrop? = null
            set(value) {
                if (field == value) return
                field = value
                repaint()
                updateStatus()
            }

        init {
            isOpaque = true
            isFocusable = true
            accessibleContext?.accessibleName = "Avalonia design canvas"
            toolTipText = "Drag a control to move it. Middle-drag to pan a zoomed preview."
            getInputMap(WHEN_FOCUSED).put(KeyStroke.getKeyStroke(KeyEvent.VK_DELETE, 0), "deleteDesignSelection")
            actionMap.put("deleteDesignSelection", object : AbstractAction() {
                override fun actionPerformed(event: ActionEvent) {
                    if (moveGesture == null) onDeleteSelection?.invoke()
                }
            })
            getInputMap(WHEN_FOCUSED).put(KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0), "cancelCanvasMove")
            actionMap.put("cancelCanvasMove", object : AbstractAction() {
                override fun actionPerformed(event: ActionEvent) {
                    overlayPress = null
                    showDropNotice(null)
                    if (rootResize != null) clearRootResize()
                    else if (moveGesture != null) clearMove()
                    else {
                        toolMode = LayoutToolMode.TRANSFORM
                        repaint()
                    }
                }
            })
            getInputMap(WHEN_FOCUSED).put(KeyStroke.getKeyStroke(KeyEvent.VK_L, 0), "showLayoutTools")
            actionMap.put("showLayoutTools", object : AbstractAction() {
                override fun actionPerformed(event: ActionEvent) {
                    layoutTools().firstOrNull { it.menu }?.let { it.click?.invoke(it.bounds.location) }
                }
            })
            for ((key, dx, dy) in listOf(Triple(KeyEvent.VK_LEFT,-1,0), Triple(KeyEvent.VK_RIGHT,1,0),
                Triple(KeyEvent.VK_UP,0,-1), Triple(KeyEvent.VK_DOWN,0,1))) {
                val action = "nudgeSpacing$key"
                getInputMap(WHEN_FOCUSED).put(KeyStroke.getKeyStroke(key, java.awt.event.InputEvent.ALT_DOWN_MASK), action)
                actionMap.put(action, object : AbstractAction() {
                    override fun actionPerformed(e: ActionEvent) {
                        val target = selection ?: return
                        val name = "Margin"
                        if (name !in writableDragProperties) return
                        val edges = com.avaloniastudio.editing.thicknessEdges(target.layoutValues[name] ?: "0")
                            ?.map(String::toDouble)?.toMutableList() ?: return
                        val i = if (dx != 0) 0 else 1
                        edges[i] += (dx+dy).toDouble()
                        onMove?.invoke(target, CanvasMove.Properties(mapOf(name to edges.joinToString(",") {
                            it.toString().removeSuffix(".0")
                        }), target.bounds))
                    }
                })
            }
            addKeyListener(object : KeyAdapter() {
                override fun keyPressed(event: KeyEvent) = refreshShift(event, true)
                override fun keyReleased(event: KeyEvent) = refreshShift(event, false)

                private fun refreshShift(event: KeyEvent, pressed: Boolean) {
                    if (event.keyCode == KeyEvent.VK_SHIFT && draggedControl) {
                        val location = pendingDrag?.location ?: movePointer ?: return
                        pendingDrag = null
                        dragTimer.stop()
                        updateMove(location, pressed)
                    }
                }
            })
            addComponentListener(object : ComponentAdapter() {
                override fun componentResized(e: ComponentEvent) {
                    updateZoomControls()
                    onResized?.invoke(width, height)
                }
            })
            val mouse = object : MouseAdapter() {
                override fun mousePressed(event: MouseEvent) {
                    if (event.button == MouseEvent.BUTTON1) {
                        dragTimer.stop()
                        pendingDrag = null
                        draggedControl = false
                        val tool = layoutTools().lastOrNull { it.bounds.contains(event.point) }
                        if (tool != null) {
                            overlayPress = tool to event.point
                            requestFocusInWindow()
                            return
                        }
                        val handle = handleAt(event.point)
                        if (handle == null) {
                            val grip = rootGripAt(event.point)
                            val img = frame
                            val rect = frameBounds()
                            if (grip != null && img != null && rect != null) {
                                rootResize = RootResize(grip.first, grip.second, event.point,
                                    rect.width * frameScale / img.width, rect.height * frameScale / img.height)
                                rootPreview = grip.first.bounds.width to grip.first.bounds.height
                                moveGesture = null
                                requestFocusInWindow()
                                return
                            }
                        }
                        val point = previewPoint(event.point, requireFrame = handle == null)
                        val selected = selection
                        val mode = selected?.let(::activeToolMode) ?: LayoutToolMode.TRANSFORM
                        val editingBody = mode != LayoutToolMode.TRANSFORM && selected != null &&
                            point != null && controlContains(selected, point)
                        val target = if (handle != null || editingBody) selected else point?.let(::targetAt)
                        val margin = editingBody && mode == LayoutToolMode.MARGIN
                        val dragHandle = handle?.kind ?: if (editingBody && mode == LayoutToolMode.RESIZE) resizeBodyHandle() else null
                        moveGesture = if (point != null && target != null && (!editingBody || margin || dragHandle != null))
                            MoveGesture(target, event.point, point, dragHandle, handles, event.isAltDown, margin) else null
                    }
                    if (event.button == MouseEvent.BUTTON2 && frame != null && zoom != null) {
                        val rect = frameBounds() ?: return
                        val viewport = viewport()
                        panStart = Point(rect.x - viewport.x - (viewport.width - rect.width) / 2,
                            rect.y - viewport.y - (viewport.height - rect.height) / 2)
                        panOrigin = event.point
                        cursor = Cursor.getPredefinedCursor(Cursor.MOVE_CURSOR)
                    }
                    showEventMenu(event)
                }

                override fun mouseReleased(event: MouseEvent) {
                    val resize = rootResize
                    if (event.button == MouseEvent.BUTTON1 && resize != null) {
                        updateRootResize(event.point, event.isShiftDown)
                        val size = rootPreview
                        clearRootResize()
                        draggedControl = true
                        if (size != null) {
                            val width = size.first.takeIf { resize.kind != CanvasHandle.HEIGHT &&
                                kotlin.math.abs(it - resize.target.bounds.width) >= 0.5 }
                            val height = size.second.takeIf { resize.kind != CanvasHandle.WIDTH &&
                                kotlin.math.abs(it - resize.target.bounds.height) >= 0.5 }
                            if (width != null || height != null) onResizeRoot?.invoke(width, height)
                        }
                        return
                    }
                    if (event.button == MouseEvent.BUTTON1) {
                        overlayPress?.let { (tool, from) ->
                            overlayPress = null
                            draggedControl = true
                            if (selection === tool.target && tool.target in targets) {
                                if (from.distance(event.point) >= JBUI.scale(3)) tool.drag?.invoke(from, event.point)
                                else tool.click?.invoke(event.point)
                            }
                            repaint()
                            return
                        }
                        if (draggedControl && moveGesture != null) updateMove(event.point, event.isShiftDown)
                        val gesture = moveGesture
                        val plan = movePreview
                        draggedControl = draggedControl || gesture?.handle != null
                        clearMove()
                        if (gesture != null && plan != null && plan !is CanvasMove.Blocked) {
                            onMove?.invoke(gesture.target, plan)
                        } else if (plan is CanvasMove.Blocked) {
                            showDropNotice(plan.message)
                        }
                    }
                    if (event.button == MouseEvent.BUTTON2) {
                        panOrigin = null
                        cursor = Cursor.getDefaultCursor()
                    }
                    showEventMenu(event)
                }

                override fun mouseExited(event: MouseEvent) {
                    if (hoveredHandle != null) {
                        hoveredHandle = null
                        repaint()
                    }
                    trackPointer(null)
                }
                override fun mouseMoved(event: MouseEvent) {
                    val handle = handleAt(event.point)
                    val hover = handle?.kind?.takeIf { handle.hoverOnly }
                    if (hoveredHandle != hover) {
                        hoveredHandle = hover
                        repaint()
                    }
                    val bodyMode = selection?.takeIf { target ->
                        previewPoint(event.point)?.let { controlContains(target, it) } == true
                    }?.let(::activeToolMode)
                    val bodyCursor = when (bodyMode) {
                        LayoutToolMode.MARGIN -> Cursor.MOVE_CURSOR
                        LayoutToolMode.RESIZE -> resizeBodyHandle()?.let(::handleCursor) ?: Cursor.DEFAULT_CURSOR
                        else -> Cursor.DEFAULT_CURSOR
                    }
                    val rootGrip = if (handle == null) rootGripAt(event.point) else null
                    cursor = Cursor.getPredefinedCursor(handle?.cursor ?: rootGrip?.second?.let(::handleCursor) ?: bodyCursor)
                    toolTipText = layoutTools().lastOrNull { it.bounds.contains(event.point) }?.hint ?: handle?.kind?.label ?: rootGrip?.let { "Resize ${it.first.kind}" } ?: "Drag a control to move it. Middle-drag to pan a zoomed preview."
                    trackPointer(event.point)
                }
                override fun mouseDragged(event: MouseEvent) {
                    if (rootResize != null) {
                        updateRootResize(event.point, event.isShiftDown)
                        trackPointer(event.point)
                        return
                    }
                    overlayPress?.let { (tool, origin) ->
                        pointer = event.point
                        showDropNotice(tool.hint + "  �  " + (event.x-origin.x) + ", " + (event.y-origin.y))
                        repaint()
                        return
                    }
                    panOrigin?.let {
                        pan = Point(panStart.x + event.x - it.x, panStart.y + event.y - it.y)
                        repaint()
                    }
                    if (panOrigin == null && moveGesture != null) {
                        if (!draggedControl) updateMove(event.point, event.isShiftDown)
                        else {
                            pendingDrag = DragPointer(event.point, event.isShiftDown)
                            if (!dragTimer.isRunning) dragTimer.start()
                        }
                    }
                    trackPointer(event.point)
                }

                private fun showEventMenu(event: MouseEvent) {
                    if (!event.isPopupTrigger) return
                    val target = previewPoint(event.point)?.let { targetAt(it) } ?: return
                    onSelect?.invoke(target)
                    requestFocusInWindow()
                    JPopupMenu().apply {
                        clipboard?.addMenuItems(this)
                        if (target.events.isNotEmpty()) {
                            if (componentCount > 0) addSeparator()
                            add(JMenuItem("Event Handlers…").apply {
                                addActionListener { onBindEvent?.invoke() }
                            })
                        }
                        if (componentCount > 0) show(this@CanvasComponent, event.x, event.y)
                    }
                }

                override fun mouseClicked(event: MouseEvent) {
                    if (event.button != MouseEvent.BUTTON1 || draggedControl) return
                    showDropNotice(null)
                    val point = previewPoint(event.point)
                    val template = if (point == null || previewStale) null else templateHits.lastOrNull { it.bounds.contains(point) }
                    if (template != null) {
                        onTemplateSource?.invoke(template.start)
                        return
                    }
                    onSelect?.invoke(point?.let { targetAt(it) })
                    requestFocusInWindow()
                }
            }
            addMouseListener(mouse)
            addMouseMotionListener(mouse)
            DropTarget(this, DnDConstants.ACTION_COPY, object : DropTargetAdapter() {
                override fun dragEnter(event: DropTargetDragEvent) = updateDrag(event)
                override fun dragOver(event: DropTargetDragEvent) = updateDrag(event)
                override fun dropActionChanged(event: DropTargetDragEvent) = updateDrag(event)
                override fun dragExit(event: DropTargetEvent) {
                    highlight = null
                    trackPointer(null)
                }

                private fun updateDrag(event: DropTargetDragEvent) {
                    trackPointer(event.location)
                    highlight = if (event.isDataFlavorSupported(ControlPalette.controlFlavor) ||
                        event.isDataFlavorSupported(ProjectControl.flavor) ||
                        event.isDataFlavorSupported(java.awt.datatransfer.DataFlavor.javaFileListFlavor)) {
                        previewPoint(event.location)?.let(::destinationAt)
                    } else null
                    if (highlight?.rejection == null && highlight != null) {
                        showDropNotice(null)
                        event.acceptDrag(DnDConstants.ACTION_COPY)
                    } else {
                        highlight?.rejection?.let(::showDropNotice)
                        event.rejectDrag()
                    }
                }

                override fun drop(event: DropTargetDropEvent) {
                    highlight = null
                    trackPointer(null)
                    val point = previewPoint(event.location)
                    val destination = point?.let(::destinationAt)
                    destination?.rejection?.let {
                        showDropNotice(it)
                        event.rejectDrop()
                        return
                    }
                    if (point == null || destination == null || (!event.isDataFlavorSupported(ControlPalette.controlFlavor) &&
                        !event.isDataFlavorSupported(ProjectControl.flavor) &&
                        !event.isDataFlavorSupported(java.awt.datatransfer.DataFlavor.javaFileListFlavor)) ||
                        event.isDataFlavorSupported(java.awt.datatransfer.DataFlavor.javaFileListFlavor)) {
                        event.rejectDrop()
                        return
                    }
                    event.acceptDrop(DnDConstants.ACTION_COPY)
                    var inserted = false
                    try {
                        val file = svgDropFile(event.transferable)
                        val control = if (file == null) ControlPalette.readControl(event.transferable) else null
                        val custom = ProjectControl.read(event.transferable)
                        inserted = when {
                            custom != null -> onProjectControlDrop?.invoke(custom, destination, point) == true
                            file != null -> onSvgDrop?.invoke(file, destination, point) == true
                            control != null -> onInsert?.invoke(control, destination, point) == true
                            else -> false
                        }
                        if (inserted) requestFocusInWindow()
                    } finally {
                        event.dropComplete(inserted)
                    }
                }
            })
        }

        /** Display scale of the monitor this canvas is on (1.0, 1.5, 2.0…). */
        fun displayScale(): Double =
            graphicsConfiguration?.defaultTransform?.scaleX ?: 1.0

        internal fun resetPan() {
            pan = Point()
        }

        private fun updateMove(location: Point, snap: Boolean) {
            val gesture = moveGesture ?: return
            if (!draggedControl) {
                if (gesture.pixelStart.distance(location) < JBUI.scale(5)) return
                draggedControl = true
                requestFocusInWindow()
                onSelect?.invoke(gesture.target)
            }
            movePointer = location
            val point = previewPoint(location, requireFrame = gesture.handle == null)
            alignments = emptyList()
            movePreview = when {
                gesture.target !in targets -> CanvasMove.Blocked("The layout changed. Start the drag again.")
                point == null -> null
                else -> {
                    fun plan(at: Point2D.Double): CanvasMove {
                        val move = when {
                            gesture.margin -> planMarginDrag(gesture.target, gesture.previewStart, at)
                            gesture.handle == null -> planCanvasMove(gesture.target, targets, gesture.previewStart, at, gesture.offset)
                            else -> planHandleMove(gesture.target, targets, gesture.handles, gesture.handle, gesture.previewStart, at, gesture.offset)
                        }
                        return if (move is CanvasMove.Properties && !writableDragProperties.containsAll(move.values.keys))
                            CanvasMove.Blocked("This move would change a bound or read-only property.") else move
                    }
                    val base = plan(point)
                    val rect = frameBounds()
                    val img = frame
                    if (!guides.alignmentGuides || rect == null || img == null) base
                    else {
                        val guided = guideCanvasMove(gesture.target, targets, base,
                            rect.width * frameScale / img.width, rect.height * frameScale / img.height, 6.0, snap) { dx, dy ->
                            plan(Point2D.Double(point.x + dx, point.y + dy))
                        }
                        alignments = guided.alignments
                        guided.move
                    }
                }
            }
            cursor = if (movePreview is CanvasMove.Properties || movePreview is CanvasMove.Reorder)
                Cursor.getPredefinedCursor(gesture.handle?.let(::handleCursor) ?: Cursor.MOVE_CURSOR)
                else Cursor.getDefaultCursor()
            showDropNotice((movePreview as? CanvasMove.Blocked)?.message)
            repaint()
        }

        /** The root target and the grip under [point]: right edge, bottom edge or bottom-right corner. */
        private fun rootGripAt(point: Point): Pair<DesignTarget, CanvasHandle>? {
            if (moveGesture != null || !viewport().contains(point)) return null
            return rootGrips().minByOrNull { it.third.distanceSq(point) }
                ?.takeIf { it.third.distance(point) <= JBUI.scale(8) }?.let { it.first to it.second }
        }

        private fun rootGrips(): List<Triple<DesignTarget, CanvasHandle, Point2D.Double>> {
            if (previewStale || onResizeRoot == null) return emptyList()
            val root = targets.firstOrNull { it.parentStart == null && !it.bounds.isEmpty } ?: return emptyList()
            val img = frame ?: return emptyList()
            val rect = frameBounds() ?: return emptyList()
            val scaleX = rect.width * frameScale / img.width
            val scaleY = rect.height * frameScale / img.height
            val bounds = root.bounds
            val right = rect.x + bounds.maxX * scaleX
            val bottom = rect.y + bounds.maxY * scaleY
            return listOf(
                Triple(root, CanvasHandle.WIDTH, Point2D.Double(right, rect.y + bounds.centerY * scaleY)),
                Triple(root, CanvasHandle.HEIGHT, Point2D.Double(rect.x + bounds.centerX * scaleX, bottom)),
                Triple(root, CanvasHandle.CORNER, Point2D.Double(right, bottom)),
            )
        }

        private fun updateRootResize(location: Point, snap: Boolean) {
            val resize = rootResize ?: return
            if (resize.target !in targets) {
                clearRootResize()
                return
            }
            fun size(start: Double, delta: Int, scale: Double): Double {
                val raw = (start + delta / scale).coerceAtLeast(MIN_ROOT_SIZE)
                return if (snap) (kotlin.math.round(raw / 10.0) * 10.0).coerceAtLeast(MIN_ROOT_SIZE) else kotlin.math.round(raw)
            }
            val bounds = resize.target.bounds
            val width = if (resize.kind == CanvasHandle.HEIGHT) bounds.width
                else size(bounds.width, location.x - resize.pixelStart.x, resize.scaleX)
            val height = if (resize.kind == CanvasHandle.WIDTH) bounds.height
                else size(bounds.height, location.y - resize.pixelStart.y, resize.scaleY)
            rootPreview = width to height
            showDropNotice("${resize.target.kind}  ·  ${sizeText(width)} × ${sizeText(height)}" +
                if (snap) "" else "  ·  Hold Shift to snap to 10")
            repaint()
        }

        private fun clearRootResize() {
            rootResize = null
            rootPreview = null
            cursor = Cursor.getDefaultCursor()
            showDropNotice(null)
            repaint()
        }

        private fun sizeText(value: Double) = value.roundToInt().toString()

        private fun paintRootResize(g: Graphics2D, rect: Rectangle, scaleX: Double, scaleY: Double) {
            val graphics = g.create() as Graphics2D
            try {
                graphics.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
                val accent = JBColor(0x2764D6, 0x6296FF)
                val resize = rootResize
                val size = rootPreview
                if (resize != null && size != null) {
                    val bounds = resize.target.bounds
                    val outline = Rectangle2D.Double(rect.x + bounds.x * scaleX, rect.y + bounds.y * scaleY,
                        size.first * scaleX, size.second * scaleY)
                    graphics.color = accent
                    graphics.stroke = java.awt.BasicStroke(JBUI.scale(1.5f), java.awt.BasicStroke.CAP_BUTT,
                        java.awt.BasicStroke.JOIN_MITER, 10f, floatArrayOf(JBUI.scale(5f), JBUI.scale(4f)), 0f)
                    graphics.draw(outline)
                    val label = "${sizeText(size.first)} × ${sizeText(size.second)}"
                    graphics.font = JBUI.Fonts.smallFont()
                    val metrics = graphics.fontMetrics
                    val pad = JBUI.scale(4)
                    val x = (outline.maxX - metrics.stringWidth(label) - pad * 3).toInt()
                    val y = (outline.maxY - metrics.height - pad * 3).toInt()
                    graphics.fillRoundRect(x, y, metrics.stringWidth(label) + pad * 2, metrics.height + pad, pad, pad)
                    graphics.color = java.awt.Color.WHITE
                    graphics.drawString(label, x + pad, y + pad / 2 + metrics.ascent)
                    return
                }
                if (moveGesture != null || highlight != null) return
                val side = JBUI.scale(7).toDouble()
                for ((_, kind, point) in rootGrips()) {
                    val shape = Rectangle2D.Double(point.x - side / 2, point.y - side / 2, side, side)
                    graphics.color = JBColor.PanelBackground
                    graphics.fill(shape)
                    graphics.color = if (kind == CanvasHandle.CORNER) accent else JBColor.GRAY
                    graphics.draw(shape)
                }
            } finally {
                graphics.dispose()
            }
        }

        private fun clearMove() {
            if (moveGesture == null && movePreview == null) return
            moveGesture = null
            movePreview = null
            movePointer = null
            pendingDrag = null
            dragTimer.stop()
            alignments = emptyList()
            cursor = Cursor.getDefaultCursor()
            showDropNotice(null)
            repaint()
        }

        private fun trackPointer(location: Point?) {
            pointer = location
            if (guides.crosshair) repaint()
        }

        private fun viewport(): Rectangle {
            val left = if (guides.rulers) guides.rulerWidth else 0
            val top = if (guides.rulers) guides.rulerHeight else 0
            return Rectangle(left, top, (width - left).coerceAtLeast(0), (height - top).coerceAtLeast(0))
        }

        internal fun fitScale(): Double? {
            val image = frame ?: return null
            val viewport = viewport()
            val inset = JBUI.scale(20)
            return minOf(
                (viewport.width - inset * 2).coerceAtLeast(1) * frameScale / image.width,
                (viewport.height - inset * 2).coerceAtLeast(1) * frameScale / image.height,
                1.0,
            )
        }

        private fun frameBounds(viewport: Rectangle = viewport()): Rectangle? {
            val image = frame ?: return null
            val scale = zoom ?: fitScale() ?: return null
            val drawW = (image.width * scale / frameScale).toInt().coerceAtLeast(1)
            val drawH = (image.height * scale / frameScale).toInt().coerceAtLeast(1)
            val x = centeredOffset(viewport.width, drawW, pan.x)
            val y = centeredOffset(viewport.height, drawH, pan.y)
            return Rectangle(viewport.x + x, viewport.y + y, drawW, drawH)
        }

        private fun centeredOffset(available: Int, size: Int, pan: Int): Int {
            val extra = available - size
            val center = extra / 2
            return if (extra < 0) (center + pan).coerceIn(extra, 0) else center
        }

        private fun previewPoint(location: Point, requireFrame: Boolean = true): Point2D.Double? {
            val viewport = viewport()
            if (!viewport.contains(location)) return null
            val rect = frameBounds(viewport)?.takeIf { !requireFrame || it.contains(location) } ?: return null
            val image = frame ?: return null
            return Point2D.Double(
                (location.x - rect.x) * image.width / (rect.width * frameScale),
                (location.y - rect.y) * image.height / (rect.height * frameScale),
            )
        }

        private fun targetAt(point: Point2D.Double): DesignTarget? = targets.asReversed()
            .asSequence()
            .filter { controlContains(it, point) }
            .maxByOrNull { it.depth }

        private fun destinationAt(point: Point2D.Double): CanvasDrop? =
            canvasDropAt(targets, point, selection.takeIf { preferSelectedContainer })

        override fun paintComponent(g: Graphics) {
            val g2 = g as Graphics2D
            g2.color = UIUtil.getPanelBackground().darker().darker()
            g2.fillRect(0, 0, width, height)

            val img = frame ?: return
            val viewport = viewport()
            val rect = frameBounds(viewport) ?: return
            val scaleX = rect.width * frameScale / img.width
            val scaleY = rect.height * frameScale / img.height
            val frameGraphics = g2.create() as Graphics2D
            try {
                frameGraphics.clip(viewport)
                paintFrame(frameGraphics, img, rect, scaleX, scaleY)
                paintRootResize(frameGraphics, rect, scaleX, scaleY)
                if (highlight == null && movePreview == null && rootResize == null) paintHandles(frameGraphics, rect, scaleX, scaleY)
                if (previewStale) {
                    val text = "Stale preview"
                    val x = viewport.x + JBUI.scale(8)
                    val y = viewport.y + JBUI.scale(8)
                    val pad = JBUI.scale(5)
                    frameGraphics.font = UIUtil.getLabelFont()
                    val metrics = frameGraphics.fontMetrics
                    frameGraphics.color = JBColor.PanelBackground
                    frameGraphics.fillRoundRect(x, y, metrics.stringWidth(text) + pad * 2, metrics.height + pad * 2, pad, pad)
                    frameGraphics.color = JBColor.foreground()
                    frameGraphics.drawString(text, x + pad, y + pad + metrics.ascent)
                }
            } finally {
                frameGraphics.dispose()
            }
            if (guides.rulers) guides.paintRulers(g2, viewport, rect, scaleX, scaleY)
        }

        private fun paintFrame(g2: Graphics2D, img: BufferedImage, rect: Rectangle, scaleX: Double, scaleY: Double) {
            // Subtle shadow/backing under the surface.
            g2.color = JBColor(0x9AA0A6.toInt() and 0xffffff, 0x3C3F41)
            g2.fillRect(rect.x - 1, rect.y - 1, rect.width + 2, rect.height + 2)

            drawPreviewImage(g2, img, rect)
            guides.paintOverlay(g2, rect, scaleX, scaleY, pointer)
            if (showGridLayouts) {
                g2.color = java.awt.Color(35, 130, 214, 155)
                fun x(value: Double) = rect.x + (value * scaleX).toInt()
                fun y(value: Double) = rect.y + (value * scaleY).toInt()
                for (target in targets) {
                    val grid = target.grid ?: continue
                    val bounds = target.bounds
                    if (bounds.isEmpty) continue
                    val left = x(bounds.minX)
                    val right = x(bounds.maxX)
                    val top = y(bounds.minY)
                    val bottom = y(bounds.maxY)
                    g2.drawRect(left, top, right - left, bottom - top)
                    grid.columns.tracks.dropLast(1).forEach { track ->
                        val divider = x(bounds.x + track.end)
                        g2.drawLine(divider, top, divider, bottom)
                    }
                    grid.rows.tracks.dropLast(1).forEach { track ->
                        val divider = y(bounds.y + track.end)
                        g2.drawLine(left, divider, right, divider)
                    }
                }
            }
            val preview = movePreview
            val slot = when (preview) {
                is CanvasMove.Reorder -> preview.parent.bounds
                is CanvasMove.Properties -> if (preview.values.keys.any { it == "Grid.Row" || it == "Grid.Column" })
                    preview.outline else moveGesture?.target?.moveLayout?.slot
                is CanvasMove.Blocked -> moveGesture?.target?.moveLayout?.slot
                null -> null
            }
            if (slot != null && !slot.isEmpty) {
                val overlay = g2.create() as Graphics2D
                try {
                    overlay.clip(rect)
                    overlay.color = JBColor(0x476F9F, 0x90B5EA)
                    overlay.stroke = java.awt.BasicStroke(JBUI.scale(1.5f), java.awt.BasicStroke.CAP_BUTT,
                        java.awt.BasicStroke.JOIN_MITER, 10f, floatArrayOf(JBUI.scale(5f), JBUI.scale(4f)), 0f)
                    overlay.draw(screenTransform(rect, scaleX, scaleY).createTransformedShape(slot))
                } finally {
                    overlay.dispose()
                }
            }
            val moveOutline = when (preview) {
                is CanvasMove.Properties -> preview.outline
                is CanvasMove.Reorder -> preview.outline
                else -> null
            }
            if (moveOutline != null) {
                val overlay = g2.create() as Graphics2D
                try {
                    overlay.clip(rect)
                    val angle = (preview as? CanvasMove.Properties)?.angle ?: 0.0
                    val aspect = moveGesture?.let { canvasAspect(it.target) } ?: 1.0
                    val box = screenTransform(rect, scaleX, scaleY)
                        .createTransformedShape(canvasOutline(moveOutline, angle, aspect))
                    overlay.color = JBColor(0x2764D6, 0x6296FF)
                    overlay.stroke = java.awt.BasicStroke(JBUI.scale(2).toFloat())
                    overlay.draw(box)
                    if (preview is CanvasMove.Properties) {
                        overlay.composite = java.awt.AlphaComposite.SrcOver.derive(0.15f)
                        overlay.fill(box)
                    }
                } finally {
                    overlay.dispose()
                }
            }
            val warnings = g2.create() as Graphics2D
            try {
                warnings.clip(rect)
                warnings.color = JBColor(0xBA7016, 0xFFBD66)
                warnings.stroke = java.awt.BasicStroke(1.5f, 0, 0, 10f, floatArrayOf(4f, 3f), 0f)
                for (target in targets) {
                    val layout = target.moveLayout ?: continue
                    val m = com.avaloniastudio.editing.thicknessEdges(target.layoutValues["Margin"] ?: "0")
                        ?.map(String::toDouble) ?: continue
                    if (m.all { it == 0.0 }) continue
                    if ((m[0]+m[2])*layout.scaleX > layout.slot.width ||
                        (m[1]+m[3])*layout.scaleY > layout.slot.height || !layout.slot.contains(target.bounds))
                        warnings.draw(screenTransform(rect, scaleX, scaleY).createTransformedShape(layout.slot))
                }
            } finally {
                warnings.dispose()
            }
            val highlighted = highlight?.target ?: selection
            highlighted?.let {
                val bounds = it.bounds
                val outline = Rectangle2D.Double(
                    rect.x + bounds.x * scaleX, rect.y + bounds.y * scaleY,
                    bounds.width * scaleX, bounds.height * scaleY,
                )
                val overlay = g2.create() as Graphics2D
                try {
                    overlay.clip(rect)
                    overlay.color = if (highlight?.rejection == null) JBColor(0x2764D6, 0x6296FF)
                        else JBColor(0xBD383B, 0xFA7374)
                    overlay.stroke = java.awt.BasicStroke(JBUI.scale(2f))
                    overlay.draw(screenTransform(rect, scaleX, scaleY)
                        .createTransformedShape(canvasOutline(bounds, canvasAngle(it), canvasAspect(it))))
                    val grid = it.grid
                    val cell = highlight?.cell
                    if (grid != null) {
                        val showOccupied = highlight != null || it == selection
                        if (showOccupied) {
                            overlay.composite = java.awt.AlphaComposite.SrcOver.derive(0.09f)
                            for (occupied in grid.occupied) {
                                val firstRow = grid.rows.tracks.getOrNull(occupied.row) ?: continue
                                val lastRow = grid.rows.tracks.getOrNull(occupied.row + occupied.rowSpan - 1) ?: continue
                                val firstColumn = grid.columns.tracks.getOrNull(occupied.column) ?: continue
                                val lastColumn = grid.columns.tracks.getOrNull(occupied.column + occupied.columnSpan - 1) ?: continue
                                overlay.fill(Rectangle2D.Double(outline.x + firstColumn.start * scaleX,
                                    outline.y + firstRow.start * scaleY, (lastColumn.end - firstColumn.start) * scaleX,
                                    (lastRow.end - firstRow.start) * scaleY))
                            }
                        }
                        overlay.composite = java.awt.AlphaComposite.SrcOver.derive(0.40f)
                        overlay.stroke = java.awt.BasicStroke(1f)
                        for (track in grid.rows.tracks.drop(1)) {
                            val y = outline.y + track.start * scaleY
                            overlay.draw(java.awt.geom.Line2D.Double(outline.minX, y, outline.maxX, y))
                        }
                        for (track in grid.columns.tracks.drop(1)) {
                            val x = outline.x + track.start * scaleX
                            overlay.draw(java.awt.geom.Line2D.Double(x, outline.minY, x, outline.maxY))
                        }
                    }
                    val slot = highlight?.slot
                    if (slot != null) {
                        val line = slot.line
                        val x = rect.x + line.minX * scaleX
                        val y = rect.y + line.minY * scaleY
                        overlay.stroke = java.awt.BasicStroke(JBUI.scale(3f), java.awt.BasicStroke.CAP_ROUND,
                            java.awt.BasicStroke.JOIN_ROUND)
                        overlay.draw(Line2D.Double(x, y, x + line.width * scaleX, y + line.height * scaleY))
                    } else if (highlight != null) {
                        val area = if (grid != null && cell != null) {
                            val row = grid.rows.tracks[cell.row]
                            val col = grid.columns.tracks[cell.column]
                            Rectangle2D.Double(outline.x + col.start * scaleX, outline.y + row.start * scaleY,
                                (col.end - col.start) * scaleX, (row.end - row.start) * scaleY)
                        } else highlight?.zone?.let { z -> Rectangle2D.Double(rect.x + z.x * scaleX, rect.y + z.y * scaleY, z.width * scaleX, z.height * scaleY) } ?: outline
                        overlay.composite = java.awt.AlphaComposite.SrcOver
                        overlay.draw(area)
                        overlay.composite = java.awt.AlphaComposite.SrcOver.derive(0.15f)
                        overlay.fill(area)
                    }
                } finally {
                    overlay.dispose()
                }
            }
            val measurements = if (preview != null && guides.dragMeasurements)
                moveGesture?.let { dragMeasurements(it.target, preview) }.orEmpty() else emptyList()
            guides.paintDrag(g2, rect, screenTransform(rect, scaleX, scaleY), movePointer, measurements, alignments)
        }

        private fun drawPreviewImage(g: Graphics2D, source: BufferedImage, rect: Rectangle) {
            val transform = g.transform
            val width = (rect.width * transform.scaleX).roundToInt().coerceAtLeast(1)
            val height = (rect.height * transform.scaleY).roundToInt().coerceAtLeast(1)
            val image = if ((width != source.width || height != source.height) && width.toLong() * height <= 8_000_000) {
                val previous = scaledFrame
                if (previous != null && previous.source === source && previous.width == width && previous.height == height) {
                    previous.bitmap
                } else {
                    val scaled = BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB_PRE)
                    val painter = scaled.createGraphics()
                    try {
                        painter.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR)
                        painter.drawImage(source, 0, 0, width, height, null)
                    } finally {
                        painter.dispose()
                    }
                    scaledFrame = ScaledFrame(source, width, height, scaled)
                    scaled
                }
            } else {
                scaledFrame = null
                source
            }
            if (image === source) g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR)
            g.drawImage(image, rect.x, rect.y, rect.width, rect.height, null)
        }

        private fun screenTransform(rect: Rectangle, scaleX: Double, scaleY: Double): AffineTransform =
            AffineTransform.getTranslateInstance(rect.x.toDouble(), rect.y.toDouble()).apply { scale(scaleX, scaleY) }

        private fun setToolMode(mode: LayoutToolMode) {
            when (mode) {
                LayoutToolMode.PADDING -> { onEditPadding?.invoke(); return }
                LayoutToolMode.GRID_SPAN -> { onEditGridSpan?.invoke(); return }
                else -> Unit
            }
            toolMode = mode
            hoveredHandle = null
            showDropNotice(when (mode) {
                LayoutToolMode.MARGIN -> "Margin mode · Drag the control within its layout slot."
                LayoutToolMode.RESIZE -> "Resize mode · Drag the control or a resize handle."
                LayoutToolMode.ROTATE -> "Rotate mode · Drag the rotation handle."
                else -> null
            })
            repaint()
        }

        private fun resizeBodyHandle(): CanvasHandle? = when {
            handles.width != null && handles.height != null -> CanvasHandle.CORNER
            handles.width != null -> CanvasHandle.WIDTH
            handles.height != null -> CanvasHandle.HEIGHT
            else -> null
        }

        private fun layoutTools(): List<LayoutTool> {
            val target = selection ?: return emptyList()
            if (previewStale || target !in targets) return emptyList()
            val rect = frameBounds() ?: return emptyList()
            val img = frame ?: return emptyList()
            return selectionTools(this, target, targets, writableDragProperties, rect,
                rect.width * frameScale / img.width, rect.height * frameScale / img.height, viewport(),
                activeToolMode(target), handles, ::setToolMode,
                { values -> onMove?.invoke(target, CanvasMove.Properties(values, target.bounds)) },
                { rows, index, value, split -> onGridTrack?.invoke(target, rows, index, value, split) })
        }

        private fun handleAt(point: Point): HandlePoint? {
            if (!viewport().contains(point)) return null
            val img = frame ?: return null
            val rect = frameBounds() ?: return null
            val candidates = handlePoints(rect, rect.width * frameScale / img.width, rect.height * frameScale / img.height)
            return candidates.minByOrNull { it.point.distanceSq(point) }
                ?.takeIf { it.point.distance(point) <= JBUI.scale(8) }
        }

        private fun handlePoints(rect: Rectangle, scaleX: Double, scaleY: Double): List<HandlePoint> {
            val target = selection ?: return emptyList()
            val bounds = target.bounds
            val mode = activeToolMode(target)
            if (bounds.isEmpty || previewStale || mode !in setOf(LayoutToolMode.TRANSFORM, LayoutToolMode.RESIZE, LayoutToolMode.ROTATE))
                return emptyList()
            val transform = screenTransform(rect, scaleX, scaleY).apply {
                concatenate(rotation(bounds, canvasAngle(target), canvasAspect(target)))
            }
            fun position(x: Double, y: Double): Point2D.Double =
                transform.transform(Point2D.Double(x, y), Point2D.Double()) as Point2D.Double
            fun above(x: Double, distance: Int) = position(x, bounds.y - JBUI.scale(distance) / scaleY)
            fun visible(point: Point2D.Double): Boolean {
                val area = viewport()
                area.grow(-JBUI.scale(6), -JBUI.scale(6))
                return area.contains(point)
            }
            return buildList {
                if (handles.move && mode == LayoutToolMode.TRANSFORM) {
                    val outside = above(bounds.x, 10)
                    if (visible(outside)) add(HandlePoint(CanvasHandle.MOVE, outside))
                }
                if (handles.rotate && mode != LayoutToolMode.RESIZE) {
                    val outside = above(bounds.centerX, 24)
                    if (visible(outside)) {
                        add(HandlePoint(CanvasHandle.ROTATE, outside, position(bounds.centerX, bounds.y)))
                    } else {
                        val below = position(bounds.centerX, bounds.maxY + JBUI.scale(24) / scaleY)
                        if (visible(below)) add(HandlePoint(CanvasHandle.ROTATE, below, position(bounds.centerX, bounds.maxY)))
                    }
                }
                if (mode == LayoutToolMode.ROTATE) return@buildList
                val x = handles.width?.let { bounds.x + bounds.width * it.handleSide }
                val y = handles.height?.let { bounds.y + bounds.height * it.handleSide }
                if (x != null) add(HandlePoint(CanvasHandle.WIDTH, position(x, bounds.centerY),
                    hoverOnly = mode == LayoutToolMode.TRANSFORM && y != null && bounds.height * scaleY < JBUI.scale(44)))
                if (y != null) add(HandlePoint(CanvasHandle.HEIGHT, position(bounds.centerX, y),
                    hoverOnly = mode == LayoutToolMode.TRANSFORM && x != null && bounds.width * scaleX < JBUI.scale(64)))
                if (x != null && y != null) add(HandlePoint(CanvasHandle.CORNER, position(x, y)))
            }
        }

        private fun paintHandles(g: Graphics2D, rect: Rectangle, scaleX: Double, scaleY: Double) {
            val graphics = g.create() as Graphics2D
            try {
                graphics.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
                val accent = JBColor(0x2764D6, 0x6296FF)
                val diameter = JBUI.scale(8).toDouble()
                val radius = diameter / 2
                for ((kind, point, origin, hoverOnly) in handlePoints(rect, scaleX, scaleY)) {
                    if (hoverOnly && kind != hoveredHandle) continue
                    graphics.color = accent
                    origin?.let { graphics.draw(Line2D.Double(it, point)) }
                    val shape = if (kind == CanvasHandle.ROTATE)
                        Ellipse2D.Double(point.x - radius, point.y - radius, diameter, diameter)
                    else Rectangle2D.Double(point.x - radius, point.y - radius, diameter, diameter)
                    graphics.color = if (kind == CanvasHandle.MOVE) accent else JBColor.PanelBackground
                    graphics.fill(shape)
                    graphics.color = accent
                    graphics.draw(shape)
                    if (kind == CanvasHandle.MOVE) {
                        graphics.color = java.awt.Color.WHITE
                        graphics.draw(Line2D.Double(point.x - 3, point.y, point.x + 3, point.y))
                        graphics.draw(Line2D.Double(point.x, point.y - 3, point.x, point.y + 3))
                    }
                }
                paintLayoutTools(graphics, layoutTools())
                overlayPress?.let { (_, origin) ->
                    pointer?.let { graphics.drawLine(origin.x, origin.y, it.x, it.y) }
                }
            } finally {
                graphics.dispose()
            }
        }
    }
}
