package com.avaloniastudio

import com.avaloniastudio.agent.DesignerMcpServer
import com.avaloniastudio.agent.string
import com.avaloniastudio.editing.AxamlInsertion
import com.avaloniastudio.editing.AxamlHierarchy
import com.avaloniastudio.editing.AxamlStartTag
import com.avaloniastudio.editing.DesignProperty
import com.avaloniastudio.editing.CodeBehindHandler
import com.avaloniastudio.editing.CanvasDrop
import com.avaloniastudio.editing.CanvasMove
import com.avaloniastudio.editing.CanvasHandles
import com.avaloniastudio.editing.CanvasLayoutCommand
import com.avaloniastudio.editing.availableCanvasHandles
import com.avaloniastudio.editing.planCanvasBatch
import com.avaloniastudio.editing.BindingExpression
import com.avaloniastudio.editing.DataContextScope
import com.avaloniastudio.editing.createDataContextEdit
import com.avaloniastudio.editing.PaletteControl
import com.avaloniastudio.editing.RootLayout
import com.avaloniastudio.editing.PropertyFormat
import com.avaloniastudio.editing.PropertyGroup
import com.avaloniastudio.editing.thicknessEdges
import com.avaloniastudio.editing.SvgToAxaml
import com.avaloniastudio.editing.HierarchyEdit
import com.avaloniastudio.editing.LiteralItems
import com.avaloniastudio.editing.TimelineEdits
import com.avaloniastudio.editing.VisualStateMarkup
import com.avaloniastudio.preview.VisualStates
import com.avaloniastudio.preview.AnimationTrack
import com.avaloniastudio.preview.DesignTarget
import com.avaloniastudio.preview.GridCell
import com.avaloniastudio.preview.GridLayout
import com.avaloniastudio.preview.PreviewSession
import com.avaloniastudio.preview.TimelineProperty
import com.avaloniastudio.preview.TimelineSample
import com.avaloniastudio.ui.DesignSurfacePanel
import com.avaloniastudio.ui.DesignerContext
import com.avaloniastudio.ui.DesignerTextDialog
import com.avaloniastudio.ui.GridCellDialog
import com.avaloniastudio.ui.GridTracksDialog
import com.avaloniastudio.ui.LiteralItemsDialog
import com.avaloniastudio.ui.EventHandlerDialog
import com.avaloniastudio.ui.PropertyBindingDialog
import com.avaloniastudio.ui.DataContextDialog
import com.avaloniastudio.ui.TimelineSelection
import com.avaloniastudio.editing.gridFullMessage
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.application.ModalityState
import com.intellij.openapi.application.WriteIntentReadAction
import com.intellij.openapi.command.WriteCommandAction
import com.intellij.openapi.components.service
import com.intellij.openapi.diagnostic.thisLogger
import com.intellij.openapi.editor.RangeMarker
import com.intellij.openapi.editor.ScrollType
import com.intellij.openapi.editor.colors.EditorColors
import com.intellij.openapi.editor.event.DocumentEvent
import com.intellij.openapi.editor.event.DocumentListener
import com.intellij.openapi.editor.markup.HighlighterLayer
import com.intellij.openapi.editor.markup.HighlighterTargetArea
import com.intellij.openapi.editor.markup.RangeHighlighter
import com.avaloniastudio.editing.AxamlClipboard
import com.avaloniastudio.preview.ElementRange
import com.intellij.openapi.ide.CopyPasteManager
import kotlin.math.roundToLong
import com.intellij.openapi.fileEditor.FileDocumentManager
import com.intellij.openapi.fileEditor.FileEditorState
import com.intellij.openapi.fileEditor.FileEditorStateLevel
import com.intellij.openapi.fileEditor.OpenFileDescriptor
import com.intellij.openapi.fileEditor.TextEditor
import com.intellij.openapi.fileEditor.impl.text.TextEditorProvider
import com.intellij.openapi.fileChooser.FileChooser
import com.intellij.openapi.fileChooser.FileChooserDescriptorFactory
import com.intellij.pom.Navigatable
import com.intellij.openapi.project.Project
import com.intellij.openapi.ui.Messages
import com.intellij.openapi.util.Disposer
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.openapi.vfs.VirtualFileManager
import com.intellij.openapi.vfs.newvfs.BulkFileListener
import com.intellij.openapi.vfs.newvfs.events.VFileEvent
import com.intellij.ui.JBSplitter
import com.intellij.util.Alarm
import com.intellij.util.concurrency.AppExecutorUtil
import com.intellij.util.ui.JBUI
import com.google.gson.Gson
import com.google.gson.JsonObject
import java.awt.BorderLayout
import java.awt.FlowLayout
import java.awt.geom.Point2D
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.Base64
import java.util.concurrent.ExecutionException
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import javax.imageio.ImageIO
import javax.swing.ButtonGroup
import javax.swing.JComponent
import javax.swing.JMenu
import javax.swing.JMenuItem
import javax.swing.JPanel
import javax.swing.JToggleButton

class AvaloniaDesignEditor(
    private val project: Project,
    private val virtualFile: VirtualFile,
    private val source: TextEditor = TextEditorProvider.getInstance().createEditor(project, virtualFile) as TextEditor,
) : TextEditor by source {
    private val disposer = Disposer.newDisposable("AvaloniaDesignEditor")
    private val alarm = Alarm(Alarm.ThreadToUse.SWING_THREAD, disposer)
    private val context = project.service<DesignerContext>()
    private val panel = DesignSurfacePanel()
    private val previewToolbar = panel.createToolbar(
        ::refreshPreview, ::restartPreview, ::convertSvg, ::importFigma, ::showAgentSettings, ::canvasAlignmentMenu,
    )
    private var previewState: String? = null
    private val stateButton = javax.swing.JButton("State: Normal")
    private val themePicker = javax.swing.JComboBox(arrayOf("Project theme", "Light", "Dark", "HighContrast"))
    private val origins = mutableMapOf<Int, Map<String, String>>()
    private val styleCandidates = mutableMapOf<Int, Map<String, List<com.avaloniastudio.preview.StyleCandidate>>>()
    private val inspectorMetadata = mutableMapOf<Int, List<com.avaloniastudio.preview.InspectorProperty>>()
    private val bindings = mutableMapOf<Int, List<String>>()
    internal var catalog = emptyList<String>()
        private set
    private var agent: DesignerMcpServer? = null
    private val preferences = com.intellij.ide.util.PropertiesComponent.getInstance(project)
    private val split = JBSplitter(preferences.getBoolean("avaloniastudio.stackedSplit", false), "avaloniastudio.previewProportion", 0.52f)
    private val stacked = JToggleButton("Stack panes", split.orientation).apply {
        toolTipText = "Place the designer above the AXAML editor"
        addActionListener {
            split.orientation = isSelected
            preferences.setValue("avaloniastudio.stackedSplit", isSelected)
        }
    }
    private val body = JPanel(BorderLayout())
    private val root = JPanel(BorderLayout())
    private val fileDocuments = FileDocumentManager.getInstance()
    private val document = source.editor.document
    private var renderRequest: RenderRequest? = null
    private var renderInFlight = false
    private var renderPending = false
    private var forceReloadPending = false
    private var displayedSequence: Long? = null
    private val timelineMetadata = mutableMapOf<Int, List<TimelineProperty>>()
    private val timelineLookups = mutableSetOf<Int>()
    private var recordTransforms = false
    private var holdKeyedValues = false
    private var displayedTimelineSample: TimelineSample? = null
    private var numericLayoutPreview: Pair<Long, TimelineSample>? = null
    private var pendingTimeline: PendingTimeline? = null
    private var timelineTime: Int? = null
    private var timelineDraft = emptyMap<String, String>()
    private var visualStateValues = emptyMap<String, String>()
    private var previewTab: Pair<Int, Int>? = null
    private var displayedStamp: Long? = null
    private var selectionAnchor: RangeMarker? = null
    private var selection: DesignTarget? = null
    private var firstFrame = true
    private var codeHighlight: RangeHighlighter? = null
    private var mode = Mode.SPLIT
    private val modeButtons = mutableMapOf<Mode, JToggleButton>()
    private val previewProject = generateSequence(virtualFile.parent) { directory ->
        directory.parent.takeUnless { directory.path == project.basePath }
    }.firstNotNullOfOrNull { directory ->
        directory.children.singleOrNull { !it.isDirectory && it.extension == "csproj" }
    }

    private enum class Mode(val title: String) { DESIGN("Design"), SPLIT("Split"), AXAML("AXAML") }

    private data class PendingTimeline(
        val stamp: Long, val start: Int, val tracks: List<AnimationTrack>,
        val descriptors: Map<String, TimelineProperty>,
    )

    private data class RenderRequest(val seq: Long, val stamp: Long, val scale: Double, val sample: TimelineSample?)

    private val session = PreviewSession { event ->
        ApplicationManager.getApplication().invokeLater {
            if (Disposer.isDisposed(disposer)) return@invokeLater
            when (event) {
                is PreviewSession.Event.Ready -> {
                    catalog = event.controls
                    context.refreshControlCatalog(this)
                }
                is PreviewSession.Event.Frame -> {
                    val request = renderRequest ?: return@invokeLater
                    if (event.seq != request.seq) return@invokeLater
                    renderInFlight = false
                    if (document.modificationStamp != request.stamp) {
                        if (renderPending) requestRender()
                        return@invokeLater
                    }
                    if (displayedStamp != request.stamp || request.sample == null) timelineMetadata.clear()
                    bindings.clear()
                    timelineLookups.clear()
                    displayedStamp = request.stamp
                    displayedSequence = event.seq
                    displayedTimelineSample = request.sample
                    panel.frameScale = request.scale
                    panel.frame = event.image
                    panel.previewStale = false
                    panel.targets = event.targets
                    panel.status = if (event.targets.isEmpty()) "No editable controls in this preview" else ""
                    val offset = selectionAnchor?.takeIf { it.isValid }?.startOffset
                    showSelection(event.targets.firstOrNull { it.start == offset })
                    panel.templateHits = event.templateHits
                    if (source.editor.contentComponent.isFocusOwner) selectAtCaret()
                    if (renderPending) requestRender()
                    else refreshTimelinePreview()
                    if (firstFrame) {
                        firstFrame = false
                        thisLogger().info("Rendered ${virtualFile.name} in AvaloniaStudio with ${event.targets.size} editable controls")
                    }
                }
                is PreviewSession.Event.TimelineProperties -> {
                    if (event.frame != displayedSequence || displayedStamp != document.modificationStamp) return@invokeLater
                    origins[event.start] = event.origins
                    styleCandidates[event.start] = event.candidates
                    inspectorMetadata[event.start] = event.inspector
                    bindings[event.start] = event.bindings
                    timelineMetadata[event.start] = event.properties
                    val target = selection?.takeIf { it.start == event.start } ?: return@invokeLater
                    refreshProperties()
                    if (pendingTimeline?.stamp == displayedStamp) pendingTimeline = null
                    refreshTimelinePreview()
                }
                is PreviewSession.Event.Failure -> {
                    if (event.seq != renderRequest?.seq) return@invokeLater
                    renderInFlight = false
                    clearPreviewTargets()
                    panel.status = event.message
                    if (renderPending) requestRender()
                }
                is PreviewSession.Event.Status -> if (event.text.isNotBlank()) {
                    if (event.terminal) {
                        renderRequest = null
                        renderInFlight = false
                    }
                    clearPreviewTargets()
                    panel.status = event.text
                    if (event.terminal && renderPending) requestRender()
                }
            }
        }
    }

    init {
        Disposer.register(disposer, source)
        Disposer.register(disposer, session)
        Disposer.register(disposer) { stopAgent() }
        val group = ButtonGroup()
        val toolbar = JPanel(FlowLayout(FlowLayout.RIGHT, JBUI.scale(4), JBUI.scale(4))).apply {
            themePicker.toolTipText = "Preview theme"
            themePicker.addActionListener { scheduleRender() }
            add(themePicker)
            stateButton.toolTipText = "Preview a pseudo-class or style class on the selected control."
            stateButton.addActionListener {
                javax.swing.JPopupMenu().apply {
                    add(JMenuItem("How State Preview Works").apply {
                        addActionListener {
                            Messages.showInfoMessage(project,
                                "Select a control and choose a state such as :pointerover or a custom class such as .primary. " +
                                    "The preview applies matching Avalonia styles to that control. " +
                                    "Editing a property in this mode offers to update the shared style. Choose Normal to return to local editing.",
                                "State Preview")
                        }
                    })
                    addSeparator()
                    for (state in listOf("Normal", ":pointerover", ":pressed", ":disabled", ":focus", ":checked", "Custom class…")) {
                        add(JMenuItem(state).apply {
                            addActionListener {
                                val next = when (state) {
                                    "Normal" -> null
                                    "Custom class…" -> {
                                        val name = Messages.showInputDialog(project, "Style class name", "Preview Style Class", null)
                                            ?.trim()?.removePrefix(".") ?: return@addActionListener
                                        if (!Regex("[A-Za-z_][A-Za-z0-9_-]*").matches(name)) return@addActionListener
                                        ".$name"
                                    }
                                    else -> state
                                }
                                previewState = next
                                stateButton.text = "State: " + (next ?: "Normal")
                                scheduleRender()
                            }
                        })
                    }
                }.show(stateButton, 0, stateButton.height)
            }
            add(stateButton)
            add(stacked)
            for (available in Mode.entries) {
                val button = JToggleButton(available.title, available == Mode.SPLIT)
                button.addActionListener { setMode(available, focus = true) }
                modeButtons[available] = button
                group.add(button)
                add(button)
            }
        }
        root.add(JPanel(BorderLayout()).apply {
            border = JBUI.Borders.emptyLeft(6)
            add(previewToolbar, BorderLayout.WEST)
            add(panel.statusLabel, BorderLayout.CENTER)
            add(toolbar, BorderLayout.EAST)
        }, BorderLayout.NORTH)
        root.add(body, BorderLayout.CENTER)
        applyMode()

        source.editor.caretModel.addCaretListener(object : com.intellij.openapi.editor.event.CaretListener {
            override fun caretPositionChanged(event: com.intellij.openapi.editor.event.CaretEvent) {
                if (!source.editor.contentComponent.isFocusOwner || displayedStamp != document.modificationStamp) return
                selectAtCaret()
            }
        }, disposer)
        document.addDocumentListener(object : DocumentListener {
            override fun documentChanged(event: DocumentEvent) {
                origins.clear()
                styleCandidates.clear()
                inspectorMetadata.clear()
                displayedStamp = null
                previewTab = null
                panel.targets = emptyList()
                panel.selection = null
                panel.previewStale = panel.frame != null
                scheduleRender()
            }
        }, disposer)
        previewProject?.parent?.let { directory ->
            ApplicationManager.getApplication().messageBus.connect(disposer).subscribe(
                VirtualFileManager.VFS_CHANGES, object : BulkFileListener {
                    override fun after(events: List<VFileEvent>) {
                        if (events.any { it.path.startsWith("${directory.path}/") &&
                                it.path != virtualFile.path && it.path.endsWith(".axaml", ignoreCase = true) }) {
                            refreshPreview()
                        }
                    }
                },
            )
        }

        panel.canvas.onResized = { _, _ -> scheduleRender() }
        panel.onProjectControlDrop = { control, destination, point ->
            WriteIntentReadAction.compute<Boolean> {
                dropProjectControl(control, destination.target.start, destination.before?.start, destination, point)
            }
        }
        panel.onSvgDrop = { file, destination, point ->
            WriteIntentReadAction.compute<Boolean> {
                dropSvgFile(file, destination.target.start, destination.before?.start, destination, point)
            }
        }
        panel.onInsert = { control, destination, point ->
            WriteIntentReadAction.compute<Boolean> { insertControl(control, destination, point) }
        }
        panel.onGridTrack = { target, rows, index, value, split ->
            WriteIntentReadAction.run(Runnable {
                val stamp = displayedStamp?.takeIf(::isCurrentTreeEdit) ?: return@Runnable
                if (target !in panel.targets) return@Runnable
                val text = document.text
                val tag = AxamlStartTag.read(text, target.start, target.name) ?: return@Runnable
                val edits = if (value == null) com.avaloniastudio.editing.insertGridTrack(text, target, panel.targets, rows, index, split)
                    else tag.gridTracks(text, target, rows)?.map { it.value }?.toMutableList()?.let { tracks ->
                        if (index !in tracks.indices) null else {
                            tracks[index] = value
                            tag.editGridTracks(text, target, rows, tracks)
                        }
                    }
                if (edits == null) panel.showDropNotice("This track or its child placement is controlled by AXAML.")
                else if (edits.isNotEmpty()) applyEdits("Edit Grid track", stamp, edits)
            })
        }
        panel.onEditPadding = ::editPaddingNumbers
        panel.onEditGridSpan = ::editGridSpanNumbers
        panel.onMove = { target, move ->
            WriteIntentReadAction.run(Runnable { applyCanvasMove(target, move) })
        }
        panel.onSelect = { selected ->
            WriteIntentReadAction.run(Runnable {
                context.clearMultipleSelection(this)
                panel.preferSelectedContainer = false
                setAnchor(selected?.start, selected?.name)
                showSelection(selected, scrollToSource = true)
            })
        }
        panel.onTemplateSource = { offset ->
            if (displayedStamp == document.modificationStamp) {
                if (mode == Mode.DESIGN) setMode(Mode.SPLIT)
                source.editor.caretModel.moveToOffset(offset)
                source.editor.scrollingModel.scrollToCaret(ScrollType.MAKE_VISIBLE)
                source.editor.contentComponent.requestFocusInWindow()
            }
        }
        panel.onDeleteSelection = {
            WriteIntentReadAction.run(Runnable { deleteSelection() })
        }
        panel.onBindEvent = ::bindEvent
        panel.onResizeRoot = { width, height ->
            WriteIntentReadAction.run(Runnable { resizeRoot(width, height) })
        }
        panel.clipboard = com.avaloniastudio.ui.DesignerClipboard(
            canCopy = { canCopyControls() },
            canPaste = { canPasteControls() },
            copy = { cut -> WriteIntentReadAction.run(Runnable { copyControls(cut = cut) }) },
            paste = { WriteIntentReadAction.run(Runnable { pasteControls() }) },
        )
    }

    private fun setMode(newMode: Mode, focus: Boolean = false) {
        if (mode == newMode) return
        mode = newMode
        modeButtons.getValue(mode).isSelected = true
        applyMode()
        if (focus) preferredFocusedComponent?.requestFocusInWindow()
    }

    private fun applyMode() {
        themePicker.isVisible = mode != Mode.AXAML
        stateButton.isVisible = mode != Mode.AXAML
        stacked.isVisible = mode == Mode.SPLIT
        previewToolbar.isVisible = mode != Mode.AXAML
        panel.statusLabel.isVisible = mode != Mode.AXAML
        body.removeAll()
        split.firstComponent = null
        split.secondComponent = null
        val component = when (mode) {
            Mode.DESIGN -> panel
            Mode.AXAML -> source.component
            Mode.SPLIT -> split.apply {
                firstComponent = panel
                secondComponent = source.component
            }
        }
        body.add(component, BorderLayout.CENTER)
        body.revalidate()
        body.repaint()
        if (mode != Mode.AXAML) scheduleRender()
    }

    private fun scheduleRender() {
        alarm.cancelAllRequests()
        if (mode != Mode.AXAML && !Disposer.isDisposed(disposer)) {
            alarm.addRequest({ requestRender() }, DEBOUNCE_MS)
        }
    }

    private fun refreshPreview() {
        forceReloadPending = true
        scheduleRender()
    }

    private fun restartPreview() {
        renderRequest = null
        renderInFlight = false
        renderPending = false
        clearPreviewTargets()
        panel.status = "Restarting preview…"
        session.restart()
        scheduleRender()
    }

    private fun requestRender() {
        if (Disposer.isDisposed(disposer) || !panel.canvas.isShowing || panel.canvas.width <= 0 || panel.canvas.height <= 0) return
        if (renderInFlight) {
            renderPending = true
            return
        }
        renderPending = false
        val (xaml, stamp) = ApplicationManager.getApplication().runReadAction<Pair<String, Long>> {
            document.text to document.modificationStamp
        }
        val scale = panel.canvas.displayScale()
        val pending = pendingTimeline?.takeIf { it.stamp == stamp }
        val timelineSample = when {
            pending != null -> sampleTimeline(pending.start, pending.tracks, pending.descriptors)
            displayedStamp == stamp && timelineSampleReady() -> currentTimelineSample()
            displayedStamp == stamp && timelineTime != null -> displayedTimelineSample?.takeIf { it.start == selection?.start }
            else -> null
        }
        val sample = mergedPreviewSample(timelineSample, stamp)
        val seq = session.render(xaml, panel.canvas.width, panel.canvas.height, scale, sample, previewProject?.path, previewTab,
            forceReloadPending, themePicker.selectedItem?.toString()?.takeUnless { it == "Project theme" },
            previewState?.let { state -> selectionAnchor?.takeIf { it.isValid }?.startOffset?.let { it to state } }, virtualFile.path)
        forceReloadPending = false
        renderRequest = RenderRequest(seq, stamp, scale, sample)
        renderInFlight = true
    }

    private fun currentTimelineSample(): TimelineSample? {
        val target = selection ?: return null
        val properties = timelineProperties(target).associateBy { it.attribute }
        return sampleTimeline(target.start, target.timeline?.tracks.orEmpty(), properties)
    }

    private fun sampleTimeline(
        start: Int, tracks: List<AnimationTrack>, properties: Map<String, TimelineProperty>,
    ): TimelineSample? {
        if (visualStateValues.isNotEmpty()) return TimelineSample(start, visualStateValues)
        val time = timelineTime ?: return null
        val values = tracks.mapNotNull { track ->
            properties[track.property]?.let { track.previewValue(time, it, holdKeyedValues) }
                ?.let { track.property to it }
        }.toMap() + timelineDraft
        return if (values.isEmpty()) null else TimelineSample(start, values)
    }

    private fun timelineSampleReady(): Boolean {
        val target = selection ?: return true
        return visualStateValues.isNotEmpty() || timelineTime == null || target.timeline?.tracks.isNullOrEmpty() ||
            target.start in timelineMetadata || target.timelineProperties.isNotEmpty()
    }

    private fun refreshTimelinePreview() {
        if (!renderInFlight && displayedStamp == document.modificationStamp && timelineSampleReady() &&
            mergedPreviewSample(currentTimelineSample(), document.modificationStamp) != displayedTimelineSample) requestRender()
    }

    private fun mergedPreviewSample(sample: TimelineSample?, stamp: Long): TimelineSample? {
        val layout = numericLayoutPreview?.takeIf { it.first == stamp }?.second
            ?.takeIf { it.start == selection?.start } ?: return sample
        val animated = sample?.takeIf { it.start == layout.start }?.values.orEmpty()
        val values = animated + layout.values
        return if (values.isEmpty()) null else layout.copy(values = values)
    }

    private fun previewLayoutNumbers(target: DesignTarget, stamp: Long, values: Map<String, String>) {
        if (selection?.start != target.start || !isCurrentTreeEdit(stamp)) return
        numericLayoutPreview = stamp to TimelineSample(target.start, values)
        if (!renderInFlight && displayedStamp == stamp) requestRender()
    }

    internal fun recordCanvasTransforms(enabled: Boolean) {
        if (recordTransforms == enabled) return
        recordTransforms = enabled
        refreshProperties()
    }

    internal fun seekTimeline(time: Int?, draft: Map<String, String> = emptyMap(), hold: Boolean = false) {
        timelineTime = time
        timelineDraft = draft
        holdKeyedValues = hold
        refreshTimelinePreview()
    }

    internal fun seekVisualState(values: Map<String, String>) {
        if (values.isNotEmpty() && (selection == null || displayedStamp != document.modificationStamp)) return
        visualStateValues = values
        refreshTimelinePreview()
    }

    private fun clearPreviewTargets() {
        displayedStamp = null
        displayedSequence = null
        displayedTimelineSample = null
        numericLayoutPreview = null
        pendingTimeline = null
        timelineMetadata.clear()
        timelineLookups.clear()
        panel.previewStale = panel.frame != null
        panel.targets = emptyList()
        showSelection(null)
    }

    private fun selectAtCaret() {
        val offset = source.editor.caretModel.offset
        val psi = com.intellij.psi.PsiDocumentManager.getInstance(project)
        if (!psi.isCommitted(document)) {
            psi.performForCommittedDocument(document) {
                if (!Disposer.isDisposed(disposer) && source.editor.contentComponent.isFocusOwner &&
                    displayedStamp == document.modificationStamp) selectAtCaret()
            }
            return
        }
        val leaf = psi.getPsiFile(document)?.findElementAt(offset)
        val tag = com.intellij.psi.util.PsiTreeUtil.getParentOfType(leaf, com.intellij.psi.xml.XmlTag::class.java, false)
        val target = generateSequence(tag) { it.parentTag }.mapNotNull { ancestor ->
            panel.targets.firstOrNull { it.start == ancestor.textOffset || it.start == ancestor.textRange.startOffset }
        }.firstOrNull()
        if (target?.start == selection?.start) return
        context.clearMultipleSelection(this)
        setAnchor(target?.start, target?.name)
        showSelection(target)
    }

    private fun setAnchor(start: Int?, name: String?) {
        selectionAnchor?.dispose()
        selectionAnchor = if (start != null && name != null) {
            document.createRangeMarker(start, start + name.length + 1)
        } else null
    }

    private fun showSelection(target: DesignTarget?, scrollToSource: Boolean = false) {
        val changed = selection?.start != target?.start
        stateButton.isEnabled = target != null
        if (changed && previewState != null && target?.start != selectionAnchor?.startOffset) {
            previewState = null
            stateButton.text = "State: Normal"
            scheduleRender()
        } else if (changed && previewState != null) scheduleRender()
        if (changed) {
            timelineTime = null
            timelineDraft = emptyMap()
            visualStateValues = emptyMap()
        }
        selection = target
        panel.selection = target
        val editor = source.editor
        codeHighlight?.let(editor.markupModel::removeHighlighter)
        codeHighlight = null
        val tag = target?.let { AxamlStartTag.read(document.text, it.start, it.name) }
        if (target != null && tag != null) {
            codeHighlight = editor.markupModel.addRangeHighlighter(
                EditorColors.SEARCH_RESULT_ATTRIBUTES, target.start, tag.end,
                HighlighterLayer.SELECTION - 1, HighlighterTargetArea.EXACT_RANGE,
            )
            if (scrollToSource && mode == Mode.SPLIT) {
                editor.caretModel.moveToOffset(target.start)
                editor.scrollingModel.scrollToCaret(ScrollType.MAKE_VISIBLE)
            }
        }
        refreshProperties()
        if (changed && scrollToSource) seekTimeline(null)
    }

    internal fun refreshProperties() {
        val target = selection?.takeIf { displayedStamp == document.modificationStamp }
        context.updateLayout(this, panel.targets, target?.start, displayedStamp)
        if (target == null) {
            panel.handles = CanvasHandles()
            panel.writableDragProperties = emptySet()
            context.update(this, null, emptyList(), false)
            context.updateTimeline(this, null)
            return
        }
        val text = document.text
        val tag = AxamlStartTag.read(text, target.start, target.name)
        val baseProperties = tag?.inspectorProperties(text, target).orEmpty()
        // While recording, show the animated values at the playhead so each edit starts from what the canvas shows.
        val sampled = if (recordTransforms) displayedTimelineSample?.takeIf { it.start == target.start }?.values.orEmpty()
            else emptyMap()
        val properties = if (sampled.isEmpty()) baseProperties else baseProperties.map { property ->
            sampled[property.name]?.takeIf { property.editable }?.let { property.copy(value = it) } ?: property
        }
        val editable = baseProperties.filter(DesignProperty::editable).mapTo(mutableSetOf(), DesignProperty::name)
        val canRotate = tag?.canEditCanvasRotation(text, target) == true ||
            recordTransforms && target.timeline?.tracks?.any { "Transform." in it.property } == true &&
            "CanvasRotation" in target.layoutValues
        panel.handles = availableCanvasHandles(target, panel.targets, editable, canRotate)
        panel.writableDragProperties = if (canRotate) editable + "RenderTransform" else editable
        publishTimeline(target, tag)
        context.update(this, target.displayName(), properties, target.events.isNotEmpty(), target.start)
        val sequence = displayedSequence
        if (sequence != null && tag != null && timelineLookups.add(target.start))
            session.inspectTimeline(sequence, target.start)
    }

    private fun timelineProperties(target: DesignTarget): List<TimelineProperty> =
        timelineMetadata[target.start] ?: target.timelineProperties

    private fun publishTimeline(target: DesignTarget, tag: AxamlStartTag?) {
        context.updateTimeline(this, tag?.let {
            val metadata = VisualStateMarkup.read(document.text, target, it)
            TimelineSelection(this, target.start, target.displayName(), target.timeline?.editable == true,
                timelineProperties(target).map { property ->
                    property.copy(initial = it.value(property.attribute)?.let(property::normalize) ?: property.initial)
                }, target.timeline?.tracks.orEmpty(), target.parentKind == "Canvas",
                if (metadata == null) VisualStates() else metadata.graph)
        })
    }

    internal fun editVisualStates(graph: VisualStates): Boolean {
        val target = selection ?: return false
        val stamp = displayedStamp?.takeIf(::isCurrentTreeEdit) ?: return false
        if (!graph.valid()) return false
        val text = document.text
        val tag = AxamlStartTag.read(text, target.start, target.name) ?: return false
        val edit = VisualStateMarkup.edit(text, target, tag, graph) ?: return false
        if (!applyEdit("Edit visual states", stamp, edit)) return false
        visualStateValues = emptyMap()
        return true
    }

    internal fun exportVisualStates(graph: VisualStates): String? {
        val target = selection ?: return null
        displayedStamp?.takeIf(::isCurrentTreeEdit) ?: return null
        val psi = com.intellij.psi.PsiDocumentManager.getInstance(project)
        psi.commitDocument(document)
        val tag = com.intellij.psi.util.PsiTreeUtil.getParentOfType(
            psi.getPsiFile(document)?.findElementAt(target.start + 1), com.intellij.psi.xml.XmlTag::class.java, false,
        )?.takeIf { it.textRange.startOffset == target.start } ?: return null
        val namespace = tag.namespace.ifEmpty { VisualStateMarkup.AVALONIA }
        val prefix = "${target.instanceName ?: target.kind}."
        return VisualStateMarkup.export(graph, tag.localName, namespace, prefix)
    }

    internal fun editTimeline(changes: Map<String, AnimationTrack?>, groupId: String? = null): Boolean {
        val target = selection ?: return false
        val stamp = displayedStamp?.takeIf(::isCurrentTreeEdit) ?: return false
        val timeline = target.timeline?.takeIf { it.editable } ?: return false
        val text = document.text
        val properties = timelineProperties(target).associateBy { it.attribute }
        for ((name, track) in changes) {
            val property = properties[name]?.takeIf(TimelineProperty::editable) ?: return false
            if (track != null && (track.property != name || track.duration <= 0 || track.keys.isEmpty() ||
                    track.keys.any { it.time !in 0..track.duration || property.normalize(it.value) == null } ||
                    track.keys.zipWithNext().any { (first, second) -> first.time >= second.time })) return false
        }
        val remaining = timeline.tracks.filterNot { it.property in changes }
        val tracks = (remaining + changes.values.filterNotNull()).sortedBy { it.property }
        val names = panel.targets.mapNotNull { it.instanceName }.toSet()
        val generatedName = generateSequence(1) { it + 1 }
            .map { if (it == 1) "AnimationTarget" else "AnimationTarget$it" }
            .first { it !in names }
        val edits = TimelineEdits.create(text, target, tracks, generatedName) ?: return false
        if (edits.isEmpty()) return true
        if (!applyEdits("Edit animation keyframes", stamp, edits, groupId = groupId)) return false
        pendingTimeline = PendingTimeline(document.modificationStamp, target.start, tracks, properties)
        return true
    }

    internal fun selectFromTree(start: Int) {
        if (displayedStamp != document.modificationStamp) return
        val target = panel.targets.firstOrNull { it.start == start } ?: return
        showTreeDropFeedback(null)
        panel.preferSelectedContainer = target.canDrop
        setAnchor(target.start, target.name)
        showSelection(target, scrollToSource = true)
    }

    internal fun editProperty(property: DesignProperty, value: String): Boolean {
        val target = selection ?: return false
        val stamp = displayedStamp ?: return false
        // Consecutive live edits of one field merge into a single undo step.
        val group = "AvaloniaStudio.property.${virtualFile.path}.${target.start}.${property.name}"
        if (property.format == PropertyFormat.NAME)
            return editProperty(target, stamp, property, value, interactive = true, groupId = group)
        if (recordTransforms) {
            if (!isCurrentTreeEdit(stamp) || !property.accepts(value)) return false
            val animatable = timelineProperties(target).firstOrNull { it.attribute == property.name && it.editable }
            if (animatable != null && target.timeline?.editable == true) {
                val normalized = animatable.normalize(
                    if (property.format == PropertyFormat.THICKNESS || property.format == PropertyFormat.PADDING)
                        thicknessEdges(value)?.joinToString(",") ?: value else value,
                ) ?: return false
                return recordValues(target, mapOf(property.name to normalized), group)
            }
            showTreeDropFeedback("${property.name} can't be animated, so the base value was changed.")
        }
        previewState?.let { state ->
            if (!property.accepts(value) || property.name in setOf("Rows", "Columns")) return false
            return styleSources().writeSetter(target, state, property.name, value)
        }
        return editProperty(target, stamp, property, value, interactive = true, groupId = group)
    }

    /** Writes each value as a keyframe at the playhead, adding a base key at 0 ms for a new track. */
    private fun recordValues(target: DesignTarget, values: Map<String, String>, groupId: String? = null): Boolean {
        if (values.isEmpty()) return false
        val time = timelineTime ?: 0
        val text = document.text
        val tag = AxamlStartTag.read(text, target.start, target.name)
        val properties = timelineProperties(target).associateBy { it.attribute }
        val tracks = target.timeline?.tracks.orEmpty().associateBy { it.property }
        val changes = values.mapValues { (name, value) ->
            val property = properties[name]?.takeIf(TimelineProperty::editable) ?: return false
            val normalized = property.normalize(value) ?: return false
            val existing = tracks[name]
            val keys = existing?.keys.orEmpty().filterNot { it.time == time }.toMutableList()
            if (keys.isEmpty() && time > 0) {
                val base = tag?.value(name)?.let(property::normalize) ?: property.initial?.let(property::normalize)
                    ?: return false
                keys += com.avaloniastudio.preview.AnimationKey(0, base)
            }
            val curve = existing?.keys?.firstOrNull { it.time == time }?.curve
            keys += com.avaloniastudio.preview.AnimationKey(time, normalized, curve)
            AnimationTrack(name, maxOf(existing?.duration ?: 1000, time), existing?.curve, keys.sortedBy { it.time })
        }
        return editTimeline(changes, groupId)
    }

    internal fun resetProperty(requested: DesignProperty): Boolean {
        if (previewState != null) return false
        val target = selection ?: return false
        val stamp = displayedStamp?.takeIf(::isCurrentTreeEdit) ?: return false
        val text = document.text
        val tag = AxamlStartTag.read(text, target.start, target.name) ?: return false
        val property = tag.inspectorProperties(text, target).firstOrNull { it.name == requested.name } ?: return false
        if (!property.locallySet || !property.editable) return false
        if (property.format == PropertyFormat.NAME) return editProperty(target, stamp, property, "", interactive = true)
        val edit = tag.removeAttribute(property.name) ?: return false
        return applyEdit("Reset ${property.name}", stamp, edit)
    }

    private fun editPaddingNumbers() {
        val target = selection ?: return
        val stamp = displayedStamp?.takeIf(::isCurrentTreeEdit) ?: return
        val text = document.text
        val tag = AxamlStartTag.read(text, target.start, target.name) ?: return
        val property = tag.inspectorProperties(text, target).firstOrNull { it.name == "Padding" && it.editable } ?: return
        val initial = thicknessEdges(property.value) ?: return
        val fields = listOf("Left", "Top", "Right", "Bottom").zip(initial).map { (label, value) ->
            label to com.avaloniastudio.ui.layoutSpinner("Padding $label", value)
        }
        com.avaloniastudio.ui.showLayoutNumberEditor(panel.canvas, "Padding", fields,
            preview = { numbers -> previewLayoutNumbers(target, stamp, mapOf("Padding" to numbers.joinToString(","))) },
            closed = { values ->
                numericLayoutPreview = null
                if (values != null && values.map(String::toDouble) != initial.map(String::toDouble)) {
                    WriteIntentReadAction.run(Runnable {
                        if (selection?.start == target.start && isCurrentTreeEdit(stamp))
                            editProperty(target, stamp, property, values.joinToString(","), interactive = true)
                    })
                }
                refreshTimelinePreview()
            })
    }

    private fun editGridSpanNumbers() {
        val target = selection ?: return
        val stamp = displayedStamp?.takeIf(::isCurrentTreeEdit) ?: return
        val position = target.position ?: return
        val grid = panel.targets.firstOrNull { it.start == target.parentStart }?.grid ?: return
        val text = document.text
        val tag = AxamlStartTag.read(text, target.start, target.name) ?: return
        val properties = tag.inspectorProperties(text, target).associateBy { it.name }
        val spans = listOf("Grid.RowSpan", "Grid.ColumnSpan")
        val initial = listOf(position.rowSpan, position.columnSpan)
        val maximum = listOf(grid.rows.tracks.size - position.row, grid.columns.tracks.size - position.column)
        if (maximum.any { it < 1 }) return
        val fields = spans.mapIndexed { index, name ->
            val label = if (index == 0) "Row span" else "Column span"
            label to com.avaloniastudio.ui.layoutSpinner(label, initial[index].toString(), 1..maximum[index]).apply {
                isEnabled = properties[name]?.editable == true
                editor.isEnabled = isEnabled
                (editor as javax.swing.JSpinner.DefaultEditor).textField.isEnabled = isEnabled
            }
        }
        fun changes(values: List<String>) = spans.mapIndexedNotNull { index, name ->
            val value = values[index]
            (name to value).takeIf { fields[index].second.isEnabled && value.toInt() != initial[index] }
        }.toMap()
        com.avaloniastudio.ui.showLayoutNumberEditor(panel.canvas, "Grid Span", fields,
            validateValues = { grid.spanError(position, it[0].toInt(), it[1].toInt()) },
            preview = { values -> previewLayoutNumbers(target, stamp, changes(values)) },
            closed = { values ->
                numericLayoutPreview = null
                if (values != null) {
                    WriteIntentReadAction.run(Runnable {
                        if (selection?.start != target.start || !isCurrentTreeEdit(stamp)) return@Runnable
                        val edits = changes(values).map { (name, value) -> tag.edit(name, value) }
                        if (edits.isNotEmpty()) applyEdits("Set Grid span", stamp, edits)
                    })
                }
                refreshTimelinePreview()
            })
    }

    internal fun editGridTracks() {
        val target = selection ?: return
        val stamp = displayedStamp?.takeIf(::isCurrentTreeEdit) ?: return
        val text = document.text
        val tag = AxamlStartTag.read(text, target.start, target.name) ?: return
        val rows = tag.gridTracks(text, target, true)
        val columns = tag.gridTracks(text, target, false)
        if (rows == null || columns == null || (rows + columns).none { it.editable }) {
            Messages.showInfoMessage(project, "Edit this Grid's track definitions in AXAML.", "Grid Tracks")
            return
        }
        val (newRows, newColumns) = GridTracksDialog(project, rows, columns).choose() ?: return
        WriteIntentReadAction.run(Runnable {
            if (!isCurrentTreeEdit(stamp) || selection?.start != target.start) return@Runnable
            val rowEdits = tag.editGridTracks(text, target, true, newRows) ?: return@Runnable
            val columnEdits = tag.editGridTracks(text, target, false, newColumns) ?: return@Runnable
            val edits = rowEdits + columnEdits
            if (edits.isNotEmpty()) applyEdits("Edit Grid Tracks", stamp, edits)
        })
    }

    internal fun editLiteralItems() {
        val target = selection ?: return
        val stamp = displayedStamp?.takeIf(::isCurrentTreeEdit) ?: return
        val items = LiteralItems.read(document.text, target, panel.targets)
        if (items == null) {
            val choice = Messages.showDialog(project, "This collection uses markup that needs to be edited in AXAML.",
                "Edit Items", arrayOf("Open AXAML", "Close"), 0, Messages.getInformationIcon())
            if (choice == 0) openTargetSource(target)
            return
        }
        val values = LiteralItemsDialog(project, target.kind, items.values).choose() ?: return
        WriteIntentReadAction.run(Runnable {
            if (!isCurrentTreeEdit(stamp) || selection?.start != target.start) return@Runnable
            val edits = items.edits(values) ?: return@Runnable
            if (edits.isNotEmpty()) applyEdits("Edit ${target.kind} items", stamp, edits)
        })
    }

    private fun openTargetSource(target: DesignTarget) {
        if (mode == Mode.DESIGN) setMode(Mode.SPLIT)
        val editor = source.editor
        editor.caretModel.moveToOffset(target.start.coerceAtMost(document.textLength))
        editor.scrollingModel.scrollToCaret(ScrollType.MAKE_VISIBLE)
        source.preferredFocusedComponent?.requestFocusInWindow()
    }

    internal fun previewSelectedTab() {
        val target = selection?.takeIf { it.kind == "TabItem" && it.directChild } ?: return
        val stamp = displayedStamp?.takeIf(::isCurrentTreeEdit) ?: return
        val parent = panel.targets.firstOrNull { it.start == target.parentStart && it.kind == "TabControl" } ?: return
        if (!isCurrentTreeEdit(stamp)) return
        val tabs = panel.targets.filter { it.parentStart == parent.start && it.kind == "TabItem" && it.directChild }
        val index = tabs.indexOf(target)
        if (index < 0) return
        previewTab = parent.start to index
        scheduleRender()
    }

    private fun editProperty(
        target: DesignTarget, stamp: Long, requested: DesignProperty, value: String, interactive: Boolean,
        groupId: String? = null,
    ): Boolean {
        if (document.modificationStamp != stamp) return false
        val text = document.text
        val tag = AxamlStartTag.read(text, target.start, target.name) ?: return false
        // Live editing keeps its field while the document changes, so resolve the property by name.
        val property = tag.inspectorProperties(text, target).firstOrNull {
            it.name == requested.name && it.format == requested.format
        } ?: return false
        if (!property.editable || !property.accepts(value)) return false
        if (property.value == value) return true
        if (property.format == PropertyFormat.NAME) {
            if (value.isNotEmpty() && panel.targets.any { it.start != target.start && it.instanceName == value }) {
                showTreeDropFeedback("Another control already uses the name $value.")
                return false
            }
            val attribute = tag.instanceNameAttribute(target.instanceName)
            val nameEdit = if (value.isEmpty()) tag.removeAttribute(attribute) ?: return true else tag.edit(attribute, value)
            val style = target.timeline?.style
            val styleTag = style?.let { AxamlStartTag.read(text, it.start, it.name) }
            val selector = styleTag?.value("Selector")
            if (selector != null && target.instanceName != null && selector.endsWith("#${target.instanceName}")) {
                if (value.isEmpty()) {
                    showTreeDropFeedback("This name identifies the animation target. Keep a name or remove the tracks first.")
                    return false
                }
                val selectorEdit = styleTag.edit("Selector", selector.substringBeforeLast('#') + "#$value")
                return applyEdits("Rename animated control", stamp, listOf(nameEdit, selectorEdit), interactive, groupId)
            }
            return applyEdits("Set Name", stamp, listOf(nameEdit), interactive, groupId)
        }
        if (property.name == "Grid.RowSpan" || property.name == "Grid.ColumnSpan") {
            val position = target.position ?: return false
            val grid = panel.targets.firstOrNull { it.start == target.parentStart }?.grid ?: return false
            val rows = if (property.name == "Grid.RowSpan") value.toInt() else position.rowSpan
            val columns = if (property.name == "Grid.ColumnSpan") value.toInt() else position.columnSpan
            grid.spanError(position, rows, columns)?.let { message ->
                if (interactive) showTreeDropFeedback(message)
                return false
            }
        }
        if (property.name == "Rows" || property.name == "Columns") {
            val edits = tag.resizeGrid(text, target, property.name, value.toInt()) ?: return false
            return applyEdits("Set ${property.name}", stamp, edits, interactive, groupId)
        }
        val edit = when (property.format) {
            PropertyFormat.CANVAS_OFFSET -> if (value == "Auto") tag.removeAttribute(property.name) ?: return true
                else tag.edit(property.name, value)
            PropertyFormat.THICKNESS, PropertyFormat.PADDING ->
                tag.edit(property.name, thicknessEdges(value)?.joinToString(",") ?: return false)
            else -> tag.edit(property.name, value)
        }
        return applyEdits("Set ${property.name}", stamp, listOf(edit), interactive, groupId)
    }

    internal fun bindEvent() {
        val target = selection ?: return
        val stamp = displayedStamp ?: return
        if (document.modificationStamp != stamp || target.events.isEmpty()) return
        val codeBehind = target.codeBehind
        if (codeBehind.isNullOrBlank()) {
            Messages.showInfoMessage(project, "Add x:Class to the AXAML root and create the matching C# partial class.",
                "Event Handlers")
            return
        }
        val tag = AxamlStartTag.read(document.text, target.start, target.name) ?: return
        val values = target.events.associate { it.name to tag.value(it.name).orEmpty() }
        val directory = virtualFile.parent
        val defaultFile = directory?.findChild("${virtualFile.name}.cs")
            ?: directory?.findChild("${codeBehind.substringAfterLast('.')}.cs")
        val (name, handler, file) = EventHandlerDialog(project, target, codeBehind, values, directory, defaultFile)
            .choose() ?: return
        if (!isCurrentTreeEdit(stamp)) return
        if (handler.isEmpty()) {
            val edit = tag.removeAttribute(name) ?: return
            WriteIntentReadAction.run(Runnable { applyEdit("Clear $name handler", stamp, edit) })
            return
        }
        val codeFile = file ?: return
        val code = fileDocuments.getDocument(codeFile) ?: return
        val codeStamp = code.modificationStamp
        val sourceText = ApplicationManager.getApplication().runReadAction<String> { code.text }
        val axamlEdit = if (values[name] == handler) null else tag.edit(name, handler)
        val parameters = target.events.first { it.name == name }.csharpParameters
        AppExecutorUtil.getAppExecutorService().execute {
            val planned = runCatching { CodeBehindHandler.plan(sourceText, codeBehind, handler, parameters) }
            ApplicationManager.getApplication().invokeLater {
                if (!isCurrentTreeEdit(stamp) || code.modificationStamp != codeStamp || !codeFile.isValid) return@invokeLater
                val plan = planned.getOrElse {
                    Messages.showErrorDialog(project, it.message ?: "The C# method could not be planned.", "Event Handlers")
                    return@invokeLater
                }
                if (plan.offset !in 0..code.textLength) return@invokeLater
                if ((axamlEdit != null && !fileDocuments.requestWriting(document, project)) ||
                    (plan.text.isNotEmpty() && !fileDocuments.requestWriting(code, project))) return@invokeLater
                var applied = false
                WriteCommandAction.runWriteCommandAction(project, "Set $name handler", null, Runnable {
                    if (document.modificationStamp == stamp && code.modificationStamp == codeStamp) {
                        if (plan.text.isNotEmpty()) code.insertString(plan.offset, plan.text)
                        if (axamlEdit != null) document.replaceString(axamlEdit.start, axamlEdit.end, axamlEdit.text)
                        applied = true
                    }
                })
                if (applied) {
                    val methodOffset = plan.text.indexOf("void $handler").takeIf { it >= 0 }?.plus(5) ?: 0
                    OpenFileDescriptor(project, codeFile, plan.offset + methodOffset).navigate(true)
                }
            }
        }
    }

    private fun styleSources() = StyleSources(project, virtualFile, previewProject?.parent)

    private fun AxamlStartTag.inspectorProperties(text: String, target: DesignTarget): List<DesignProperty> {
        val curated = properties(text, target)
        val names = curated.mapTo(hashSetOf()) { it.name }
        val body = if (!target.empty && target.end >= end) text.substring(end, target.end) else ""
        return curated + inspectorMetadata[target.start].orEmpty().filter { it.name !in names }.map { info ->
            val raw = value(info.name)
            val format = when (info.editor) {
                "Boolean" -> PropertyFormat.BOOLEAN
                "Integer" -> PropertyFormat.INTEGER
                "Number" -> PropertyFormat.NUMBER
                "Thickness" -> PropertyFormat.THICKNESS
                "Brush" -> PropertyFormat.BRUSH
                else -> PropertyFormat.TEXT
            }
            val structured = Regex("[.]"+ Regex.escape(info.name) + """[\s/>]""").containsMatchIn(body) ||
                info.name in setOf("Content", "Child", "Text") && body.isNotBlank()
            val editable = info.editor != null && !structured && raw?.trimStart()?.startsWith('{') != true
            DesignProperty(info.name, raw ?: info.value.takeUnless { it == "(null)" }.orEmpty(), format, editable,
                PropertyGroup.COMPONENT, declaredBy = info.owner, bindable = info.editor != null && !structured,
                locallySet = raw != null, choices = info.choices.ifEmpty { format.choices }, extended = true)
        }
    }

    internal fun addStyleFile() = styleSources().addStyleFile()

    internal fun inspectStyle(property: DesignProperty) {
        val rows = selection?.let { styleCandidates[it.start]?.get(property.name) }.orEmpty()
        val effective = propertyOrigin(property)
        val description = rows.joinToString("\n\n") { row ->
            val state = if (row.wins) "Effective" else "Overridden"
            "$state · ${row.source} · ${row.priority}\n${row.value}"
        }.ifBlank { effective }
        val locations = rows.mapNotNull { it.source.takeIf { source -> source.startsWith("Style ") }?.removePrefix("Style ") }
            .distinct().flatMap { styleSources().setterLocations(it, property.name) }.distinct()
        val open = if (locations.isEmpty()) null else "Go to Setter…" to {
            val labels = locations.map { (file, offset) -> "${file.path} · $offset" }.toTypedArray()
            val index = if (labels.size == 1) 0 else Messages.showChooseDialog(project, "Choose a matching setter.",
                "Go to Setter", null, labels, labels[0])
            locations.getOrNull(index)?.let { (file, offset) -> OpenFileDescriptor(project, file, offset).navigate(true) }
            Unit
        }
        DesignerTextDialog(project, "${property.name} Style Sources", effective, description, "Copy", open).show()
    }

    internal fun propertyOrigin(property: DesignProperty): String =
        selection?.let { origins[it.start]?.get(property.name) }
            ?: if (property.locallySet) "Local · " + property.value else "No runtime value available"

    internal fun tokens() = styleSources().tokens()
    internal fun editToken(token: StyleToken) = styleSources().editToken(token)
    internal fun createToken() = styleSources().createToken()

    internal fun applyToken(property: DesignProperty, token: StyleToken): Boolean {
        val target = selection ?: return false
        val stamp = displayedStamp?.takeIf(::isCurrentTreeEdit) ?: return false
        if (!property.bindable || token !in tokens()) return false
        val tag = AxamlStartTag.read(document.text, target.start, target.name) ?: return false
        if (property !in tag.inspectorProperties(document.text, target)) return false
        val value = "{DynamicResource " + token.key + "}"
        previewState?.let { return styleSources().writeSetter(target, it, property.name, value) }
        return applyEdit("Apply design token", stamp, tag.edit(property.name, value))
    }

    internal fun bindProperty(property: DesignProperty) {
        val target = selection ?: return
        val stamp = displayedStamp ?: return
        if (!property.bindable || !isCurrentTreeEdit(stamp)) return
        val text = document.text
        val tag = AxamlStartTag.read(text, target.start, target.name) ?: return
        if (property !in tag.inspectorProperties(text, target)) return
        val value = PropertyBindingDialog(project, property.name, property.value, bindings[target.start].orEmpty()).choose() ?: return
        if (value == property.value || !isCurrentTreeEdit(stamp)) return
        previewState?.let {
            if (value.isNotEmpty()) styleSources().writeSetter(target, it, property.name, value)
            return
        }
        val edit = if (value.isEmpty()) {
            if (!BindingExpression.isBinding(property.value)) return
            tag.removeAttribute(property.name) ?: return
        } else tag.edit(property.name, value)
        WriteIntentReadAction.run(Runnable { applyEdit("Set ${property.name} binding", stamp, edit) })
    }

    internal fun setDataContext() {
        val target = selection ?: return
        val stamp = displayedStamp?.takeIf(::isCurrentTreeEdit) ?: return
        val psi = com.intellij.psi.PsiDocumentManager.getInstance(project)
        psi.commitDocument(document)
        val tag = com.intellij.psi.util.PsiTreeUtil.getParentOfType(
            psi.getPsiFile(document)?.findElementAt(target.start + 1), com.intellij.psi.xml.XmlTag::class.java, false,
        )?.takeIf { it.textRange.startOffset == target.start } ?: return
        val avaloniaNamespace = "https://github.com/avaloniaui"
        val scopes = buildList {
            if (tag.getAttribute("DataContext") == null && tag.subTags.none {
                    it.localName.endsWith(".DataContext") && it.localName != "Design.DataContext"
                }) add(DataContextScope.RUNTIME)
            if (tag.parentTag == null && tag.attributes.none {
                    it.localName == "Design.DataContext" && (it.namespace.isEmpty() || it.namespace == avaloniaNamespace)
                } && tag.subTags.none { it.localName == "Design.DataContext" && it.namespace == avaloniaNamespace }) {
                add(DataContextScope.PREVIEW)
            }
        }
        if (scopes.isEmpty()) {
            val choice = Messages.showDialog(project, "This control already sets a data context. Edit its existing declaration in AXAML.",
                "Data Context", arrayOf("Open AXAML", "Close"), 0, Messages.getInformationIcon())
            if (choice == 0) openTargetSource(target)
            return
        }
        val root = generateSequence(tag) { it.parentTag }.last()
        val rootStart = AxamlStartTag.read(document.text, root.textRange.startOffset, root.name) ?: return
        val (scope, type) = DataContextDialog(project, target.kind, scopes) { prefix ->
            rootStart.value("xmlns:$prefix")?.isNotEmpty() == true
        }.choose() ?: return
        WriteIntentReadAction.run(Runnable {
            if (!isCurrentTreeEdit(stamp) || selection?.start != target.start) return@Runnable
            val edits = createDataContextEdit(document.text, target, scope, type, rootStart)
                ?: return@Runnable
            applyEdits("Set Data Context", stamp, edits)
        })
    }

    private fun insertControl(control: PaletteControl, destination: CanvasDrop, point: Point2D.Double): Boolean {
        val stamp = displayedStamp ?: return false
        val target = destination.target
        val markup = control.markupAt(target, destination.cell, point.x - target.bounds.x, point.y - target.bounds.y)
        val placed = destination.dock?.takeUnless { it == "Fill" }?.let {
            val prefix = target.name.substringBefore(':', "").let { ns -> if (ns.isEmpty()) "" else "$ns:" }
            markup.removeSuffix(" />") + " ${prefix}DockPanel.Dock=\"$it\" />"
        } ?: markup
        return insertMarkup(control, target, stamp, placed, destination.before)
    }

    internal fun resetSelectedTransform(time: Int): Boolean {
        val target = selection ?: return false
        val stamp = displayedStamp?.takeIf(::isCurrentTreeEdit) ?: return false
        val tracks = target.timeline?.tracks.orEmpty().filter { it.property.startsWith("TranslateTransform.") ||
            it.property.startsWith("RotateTransform.") || it.property.startsWith("ScaleTransform.") }
        if (tracks.isNotEmpty()) {
            return editTimeline(tracks.associate { track ->
                val key = track.keys.firstOrNull { it.time == time }
                val identity = if (track.property.startsWith("ScaleTransform.")) "1" else "0"
                val replacement = com.avaloniastudio.preview.AnimationKey(time, identity, key?.curve)
                track.property to track.copy(duration = maxOf(track.duration, time),
                    keys = (track.keys.filterNot { it.time == time } + replacement).sortedBy { it.time })
            })
        }
        val text = document.text
        val tag = AxamlStartTag.read(text, target.start, target.name) ?: return false
        if (!tag.canEditCanvasRotation(text, target)) return false
        val edit = tag.removeAttribute("RenderTransform") ?: return false
        return applyEdit("Reset transform", stamp, edit)
    }

    private fun recordCanvasMove(target: DesignTarget, move: CanvasMove.Properties): Boolean {
        val values = mutableMapOf<String, Double>()
        fun translation(axis: String, near: String, far: String) {
            for ((property, sign) in listOf(near to 1.0, far to -1.0)) {
                val next = move.values[property]?.toDoubleOrNull() ?: continue
                val previous = target.layoutValues[property]?.toDoubleOrNull() ?: 0.0
                val channel = "TranslateTransform.$axis"
                val current = displayedTimelineSample?.takeIf { it.start == target.start }
                    ?.values?.get(channel)?.toDoubleOrNull() ?: 0.0
                values[channel] = current + (next - previous) * sign
                break
            }
        }
        if ("Width" in move.values || "Height" in move.values) {
            val layout = target.moveLayout ?: return false
            fun scale(property: String, channel: String, rendered: Double, pixelsPerUnit: Double) {
                val next = move.values[property]?.toDoubleOrNull() ?: return
                val current = displayedTimelineSample?.takeIf { it.start == target.start }
                    ?.values?.get(channel)?.toDoubleOrNull() ?: 1.0
                if (rendered > 0) values[channel] = current * next * pixelsPerUnit / rendered
            }
            scale("Width", "ScaleTransform.ScaleX", target.bounds.width, layout.scaleX)
            scale("Height", "ScaleTransform.ScaleY", target.bounds.height, layout.scaleY)
        } else if ("RenderTransform" in move.values) {
            move.values["RenderTransform"]?.removePrefix("rotate(")?.removeSuffix("deg)")?.toDoubleOrNull()
                ?.let { values["RotateTransform.Angle"] = it }
        } else {
            translation("X", "Canvas.Left", "Canvas.Right")
            translation("Y", "Canvas.Top", "Canvas.Bottom")
        }
        if (values.isEmpty()) return false
        return recordValues(target, values.mapValues { (_, value) -> value.toString().removeSuffix(".0") })
    }

    private fun applyCanvasMove(target: DesignTarget, move: CanvasMove) {
        val stamp = displayedStamp?.takeIf(::isCurrentTreeEdit) ?: return
        if (target !in panel.targets) return
        if (recordTransforms) {
            if (move !is CanvasMove.Properties) {
                if (move is CanvasMove.Reorder) showTreeDropFeedback("Moving a control to another parent can't be recorded.")
                return
            }
            val recorded = if (target.parentKind == "Canvas") recordCanvasMove(target, move) else {
                val values = move.values.mapNotNull { (name, value) ->
                    if (name == "RenderTransform") value.removePrefix("rotate(").removeSuffix("deg)").toDoubleOrNull()
                        ?.let { "RotateTransform.Angle" to it.toString().removeSuffix(".0") }
                    else name to value
                }.toMap()
                recordValues(target, values)
            }
            if (!recorded) showTreeDropFeedback("These changes can't be recorded as keyframes for this control.")
            return
        }
        val text = document.text
        when (move) {
            is CanvasMove.Reorder -> {
                val sourceTag = AxamlStartTag.read(text, target.start, target.name) ?: return
                if (target.parentStart != move.parent.start) {
                    val keys = listOf("Grid.Row","Grid.Column","Grid.RowSpan","Grid.ColumnSpan",
                        "Canvas.Top","Canvas.Left","Canvas.Right","Canvas.Bottom","DockPanel.Dock")
                    if (keys.any { sourceTag.value(it)?.trimStart()?.startsWith("{") == true }) {
                        showTreeDropFeedback("This control has bound placement. Reparent it in AXAML.")
                        return
                    }
                }
                val edit = AxamlHierarchy.move(text, target, move.parent, move.before, move.cell, move.placement) ?: return
                applyHierarchyEdit("Move ${target.kind}", stamp, edit)
            }
            is CanvasMove.Properties -> {
                val tag = AxamlStartTag.read(text, target.start, target.name) ?: return
                val properties = tag.properties(text, target).associateBy(DesignProperty::name)
                val edits = move.values.map { (name, value) ->
                    val editable = if (name == "RenderTransform") tag.canEditCanvasRotation(text, target)
                        else properties[name]?.let { it.editable && it.accepts(value) } == true
                    if (!editable) {
                        showTreeDropFeedback("$name is controlled by AXAML markup or a binding.")
                        return
                    }
                    tag.edit(name, value)
                }
                if (edits.isNotEmpty()) applyEdits("Move ${target.kind}", stamp, edits)
            }
            is CanvasMove.Blocked -> Unit
        }
    }

    private fun canvasAlignmentMenu(): JMenu = WriteIntentReadAction.compute<JMenu> {
        val offsets = context.selectedLayoutOffsets(this)
        val stamp = displayedStamp?.takeIf(::isCurrentTreeEdit)
        val text = if (stamp != null && offsets.size > 1) document.text else ""
        val targets = panel.targets.associateBy(DesignTarget::start)
        val selected = offsets.mapNotNull(targets::get)
        val tags = if (text.isEmpty()) emptyMap() else selected.mapNotNull { target ->
            AxamlStartTag.read(text, target.start, target.name)?.let { target to it }
        }.toMap()
        val editable = tags.entries.associate { (target, tag) ->
            target.start to tag.properties(text, target).filter(DesignProperty::editable)
                .mapTo(mutableSetOf(), DesignProperty::name)
        }
        JMenu("Align Selected Canvas Controls").apply {
            toolTipText = "Select siblings in the Layout Tree. The first control is the reference."
            for (command in CanvasLayoutCommand.entries) {
                if (command == CanvasLayoutCommand.WIDTH || command == CanvasLayoutCommand.DISTRIBUTE_X) addSeparator()
                val changes = if (tags.size == selected.size)
                    planCanvasBatch(command, selected, panel.targets, editable) else null
                add(JMenuItem(command.label).apply {
                    isEnabled = stamp != null && changes != null
                    addActionListener {
                        if (stamp == null || changes == null) return@addActionListener
                        WriteIntentReadAction.run(Runnable {
                            if (!isCurrentTreeEdit(stamp) || context.selectedLayoutOffsets(this@AvaloniaDesignEditor) != offsets)
                                return@Runnable
                            val edits = changes.flatMap { (target, values) ->
                                values.map { (name, value) -> tags.getValue(target).edit(name, value) }
                            }
                            applyEdits(command.label, stamp, edits)
                        })
                    }
                })
            }
        }
    }

    internal fun projectControls(): List<com.avaloniastudio.ui.ProjectControl> {
        val root = previewProject?.parent ?: return emptyList()
        val controls = mutableListOf<com.avaloniastudio.ui.ProjectControl>()
        val psi = com.intellij.psi.PsiManager.getInstance(project)
        val excluded = setOf("bin", "obj", "packages", "node_modules", "build")
        com.intellij.openapi.vfs.VfsUtilCore.iterateChildrenRecursively(root, { child ->
            if (!child.isDirectory || child == root) true else
                !child.name.startsWith('.') && child.name !in excluded &&
                    child.children.none { !it.isDirectory && it.extension == "csproj" }
        }) { file ->
            if (file != virtualFile && file.extension.equals("axaml", true) && file.length <= 512 * 1024) {
                val tag = (psi.findFile(file) as? com.intellij.psi.xml.XmlFile)?.rootTag
                if (tag?.localName == "UserControl" && tag.namespace == "https://github.com/avaloniaui") {
                    tag.getAttributeValue("Class", "http://schemas.microsoft.com/winfx/2006/xaml")
                        ?.let(com.avaloniastudio.ui.ProjectControl::parse)?.let(controls::add)
                }
            }
            true
        }
        return controls.distinct().sortedBy { it.qualifiedName }
    }

    internal fun dropProjectControl(
        control: com.avaloniastudio.ui.ProjectControl, start: Int, before: Int?,
        drop: CanvasDrop? = null, point: Point2D.Double? = null,
    ): Boolean {
        val stamp = displayedStamp?.takeIf(::isCurrentTreeEdit) ?: return false
        if (control.namespace.isEmpty()) {
            if (control.name !in catalog) return false
            val target = panel.targets.firstOrNull { it.start == start } ?: return false
            val prefix = target.name.substringBefore(':', "").let { if (it.isEmpty()) "" else "$it:" }
            return insertAsset("", start, before, stamp, drop, point, elementName = prefix + control.name)
        }
        if (control !in projectControls()) return false
        val text = document.text
        val rootTarget = panel.targets.firstOrNull { it.parentStart == null } ?: return false
        val rootTag = AxamlStartTag.read(text, rootTarget.start, rootTarget.name) ?: return false
        val namespace = "using:${control.namespace}"
        val existing = rootTag.attributeNames().firstOrNull { it.startsWith("xmlns:") && rootTag.value(it) == namespace }
        val prefix = existing?.substringAfter(':') ?: generateSequence(1) { it + 1 }
            .map { if (it == 1) "custom" else "custom$it" }
            .first { "xmlns:$it" !in rootTag.attributeNames() }
        val declaration = if (existing == null) rootTag.edit("xmlns:$prefix", namespace) else null
        return insertAsset("", start, before, stamp, drop, point, declaration, "$prefix:${control.name}")
    }

    internal fun dropSvgFile(
        file: java.io.File, start: Int, before: Int?, drop: CanvasDrop? = null, point: Point2D.Double? = null,
    ): Boolean {
        val stamp = displayedStamp?.takeIf(::isCurrentTreeEdit) ?: return false
        return runCatching {
            val bytes = file.inputStream().use { it.readNBytes(SvgToAxaml.MAX_BYTES + 1) }
            require(bytes.size <= SvgToAxaml.MAX_BYTES) { "The SVG exceeds 512 KB." }
            insertAsset(SvgToAxaml.convert(bytes.toString(Charsets.UTF_8).removePrefix("\uFEFF")), start, before, stamp, drop, point)
        }.getOrElse {
            showTreeDropFeedback(it.message ?: "The SVG could not be imported.")
            false
        }
    }

    private fun insertAsset(
        markup: String, start: Int, before: Int?, stamp: Long, drop: CanvasDrop? = null, point: Point2D.Double? = null,
        rootDeclaration: AxamlInsertion? = null, elementName: String? = null,
    ): Boolean {
        if (!isCurrentTreeEdit(stamp)) return false
        val target = panel.targets.firstOrNull { it.start == start && it.canDrop && !it.isViewRoot } ?: return false
        val sibling = before?.let { offset ->
            panel.targets.firstOrNull { it.start == offset && it.parentStart == start } ?: return false
        }
        val cell = drop?.cell ?: target.grid?.let { grid ->
            grid.rows.tracks.indices.firstNotNullOfOrNull { row ->
                grid.columns.tracks.indices.map { column -> com.avaloniastudio.preview.GridCell(row, column) }
                    .firstOrNull { !grid.isOccupied(it) }
            }
        }
        val shell = PaletteControl.BORDER.markupAt(target, cell,
            point?.let { it.x - target.bounds.x } ?: 0.0, point?.let { it.y - target.bounds.y } ?: 0.0,
            includeDefaults = false)
        if (shell.isEmpty()) return false
        val name = shell.substring(1).substringBefore(' ')
        val dock = drop?.dock?.takeUnless { it == "Fill" }?.let {
            val prefix = name.substringBefore(':', "").let { if (it.isEmpty()) "" else "$it:" }
            " ${prefix}DockPanel.Dock=\"$it\""
        }.orEmpty()
        val placed = if (elementName == null) shell.removeSuffix(" />") + "$dock>\n$markup\n</$name>"
            else "<$elementName" + shell.substringAfter(name).removeSuffix(" />") + "$dock />"
        return insertMarkup(PaletteControl.BORDER, target, stamp, placed, sibling, rootDeclaration)
    }

    private fun importFigma() {
        val file = FileChooser.chooseFile(FileChooserDescriptorFactory.createSingleFileDescriptor("json")
            .withTitle("Import Figma Node JSON"), project, null) ?: return
        val converter = com.avaloniastudio.editing.FigmaToAxaml
        val result = runCatching {
            require(file.length <= converter.MAX_BYTES) { "Use a Figma node response under 1 MB." }
            converter.convert(String(file.contentsToByteArray(), file.charset))
        }.getOrElse {
            Messages.showErrorDialog(project, it.message ?: "Could not read the node.", "Import Figma")
            return
        }
        val text = if (result.notes.isEmpty()) "Review the mapped AXAML." else
            "${result.notes.size} import notes are shown above the mapped AXAML."
        val preview = result.notes.joinToString("\n").let { if (it.isEmpty()) result.markup else "$it\n\n${result.markup}" }
        val selected = selection?.takeIf { it.canDrop && !it.isViewRoot }
        val stamp = displayedStamp
        val insert = if (selected == null || stamp == null) null else "Insert Into Selected Container" to {
            WriteIntentReadAction.run(Runnable {
                if (!insertAsset(result.markup, selected.start, null, stamp)) {
                    showTreeDropFeedback("Select a container with space and try importing again.")
                }
            })
        }
        com.avaloniastudio.ui.DesignerTextDialog(project, "Import Figma", text, preview, "Copy AXAML", insert,
            clipboardText = result.markup).show()
    }

    private fun convertSvg() {
        val descriptor = FileChooserDescriptorFactory.createSingleFileDescriptor("svg")
            .withTitle("Convert SVG to AXAML")
        val file = FileChooser.chooseFile(descriptor, project, null) ?: return
        val outputs = SvgToAxaml.Output.entries
        val index = Messages.showChooseDialog(project, "Choose the AXAML output", "Convert SVG to AXAML",
            null, outputs.map { it.label }.toTypedArray(), outputs.first().label)
        val output = outputs.getOrNull(index) ?: return
        val result = runCatching {
            require(file.length <= SvgToAxaml.MAX_BYTES) { "The SVG exceeds 512 KB." }
            SvgToAxaml.convert(String(file.contentsToByteArray(), file.charset).removePrefix("\uFEFF"), output)
        }
        result.onSuccess { markup ->
            DesignerTextDialog(project, "Convert SVG to AXAML", "Paste the generated AXAML into your view.",
                markup, "Copy AXAML").show()
        }.onFailure { error ->
            Messages.showErrorDialog(project, error.message ?: "The SVG could not be converted.", "Convert SVG to AXAML")
        }
    }

    private fun showAgentSettings() {
        val server = agent ?: try {
            lateinit var started: DesignerMcpServer
            started = DesignerMcpServer { name, args -> runAgentTool(started, name, args) }
            started.also { agent = it }
        } catch (error: IOException) {
            Messages.showErrorDialog(project, "Could not start the local MCP endpoint. ${error.message}", "Agent MCP")
            return
        }
        DesignerTextDialog(project, "Agent MCP", "Connect a Streamable HTTP MCP client to this editor using the URL and bearer token below.",
            server.configuration, "Copy Configuration", "Stop Agent" to ::stopAgent).show()
    }

    private fun stopAgent() {
        val server = agent ?: return
        agent = null
        server.close()
    }

    private fun runAgentTool(server: DesignerMcpServer, name: String, args: JsonObject): Map<String, Any> {
        if (name == "get_preview") {
            val image = onDesignerThread(server) { _: Long ->
                panel.frame ?: error("The designer has no rendered preview.")
            }
            return previewContent(image)
        }
        return onDesignerThread(server) { stamp ->
            when (name) {
                "inspect_design" -> DesignerMcpServer.content(Gson().toJson(agentSnapshot(stamp)))
                "insert_svg" -> {
                    require(args.string("revision") == stamp.toString()) { "The revision changed. Inspect the designer again." }
                    val offset = args.get("offset")?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isNumber }
                        ?.asString?.toIntOrNull() ?: error("Supply an integer container offset.")
                    val markup = SvgToAxaml.convert(args.string("svg") ?: error("Supply SVG text."))
                    check(insertAsset(markup, offset, null, stamp)) { "This container cannot accept the SVG." }
                    DesignerMcpServer.content("Inserted SVG. Inspect the designer before making another edit.")
                }
                "set_layout_property" -> {
                    require(args.string("revision") == stamp.toString()) { "The revision changed. Inspect the designer again." }
                    val offset = args.get("offset")?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isNumber }
                        ?.asString?.toIntOrNull() ?: error("Supply an integer control offset.")
                    val target = panel.targets.firstOrNull { it.start == offset } ?: error("Control was not found.")
                    val property = agentLayoutProperties(document.text, target)
                        .firstOrNull { it.name == args.string("property") && it.editable }
                        ?: error("The property is unavailable or read-only.")
                    val value = args.string("value") ?: error("Supply a string property value.")
                    check(editProperty(target, stamp, property, value, interactive = false)) {
                        "The value was invalid or the editor could not apply it."
                    }
                    DesignerMcpServer.content("Applied ${property.name}. Inspect the designer before making another edit.")
                }
                else -> error("Unknown designer tool.")
            }
        }
    }

    private fun <T> onDesignerThread(server: DesignerMcpServer, action: (Long) -> T): T {
        val app = ApplicationManager.getApplication()
        val task = FutureTask {
            WriteIntentReadAction.compute<T> {
                check(agent === server && context.isActive(this) && mode != Mode.AXAML) {
                    "Activate the connected designer tab in Design or Split mode."
                }
                val stamp = displayedStamp?.takeIf { it == document.modificationStamp }
                    ?: error("The AXAML preview is updating or has a render error.")
                action(stamp)
            }
        }
        app.invokeLater({ task.run() }, ModalityState.nonModal())
        return try {
            task.get(8, TimeUnit.SECONDS)
        } catch (_: TimeoutException) {
            task.cancel(false)
            error("Rider is busy. Close any open dialog and retry.")
        } catch (_: InterruptedException) {
            task.cancel(false)
            Thread.currentThread().interrupt()
            error("The agent endpoint stopped.")
        } catch (failure: ExecutionException) {
            when (val cause = failure.cause) {
                is IllegalArgumentException -> throw cause
                is IllegalStateException -> throw cause
                else -> {
                    thisLogger().warn("The designer could not process an MCP tool call.", cause)
                    error("The designer could not process the tool call.")
                }
            }
        }
    }

    private fun agentSnapshot(stamp: Long): Map<String, Any?> {
        val text = document.text
        return mapOf(
            "file" to virtualFile.name,
            "revision" to stamp.toString(),
            "selectedOffset" to selection?.start,
            "controls" to panel.targets.map { target ->
                val bounds = target.bounds
                mapOf(
                    "offset" to target.start, "parentOffset" to target.parentStart, "kind" to target.kind,
                    "name" to target.instanceName, "acceptsChildren" to target.canDrop,
                    "bounds" to mapOf("x" to bounds.x, "y" to bounds.y, "width" to bounds.width, "height" to bounds.height),
                    "layout" to agentLayoutProperties(text, target).map {
                        mapOf("property" to it.name, "value" to it.value, "editable" to it.editable,
                            "choices" to it.format.choices, "minimum" to it.limits?.first, "maximum" to it.limits?.last)
                    },
                )
            },
        )
    }

    private fun agentLayoutProperties(text: String, target: DesignTarget): List<DesignProperty> =
        AxamlStartTag.read(text, target.start, target.name)?.properties(text, target).orEmpty().filter {
            it.group in setOf(PropertyGroup.LAYOUT, PropertyGroup.GRID_PLACEMENT, PropertyGroup.GRID_SIZE,
                PropertyGroup.CANVAS_PLACEMENT) || it.name in setOf("Orientation", "Spacing")
        }

    private fun previewContent(image: BufferedImage): Map<String, Any> {
        val bytes = ByteArrayOutputStream()
        ImageIO.write(image, "png", bytes)
        return mapOf("content" to listOf(mapOf("type" to "image", "mimeType" to "image/png",
            "data" to Base64.getEncoder().encodeToString(bytes.toByteArray()))))
    }

    internal fun chooseRootLayout(layout: RootLayout) {
        val stamp = displayedStamp ?: return
        if (document.modificationStamp != stamp) return
        val root = panel.targets.firstOrNull { it.isViewRoot } ?: return
        val child = panel.targets.firstOrNull { it.start == root.rootContentStart }
        if (RootLayout.of(child) == layout) return
        val edit = AxamlHierarchy.rootLayout(document.text, root, child, layout) ?: run {
            showTreeDropFeedback("This root has content or properties that require a manual AXAML edit.")
            return
        }
        applyHierarchyEdit("Set root layout to ${layout.element}", stamp, edit)
    }

    internal fun queueTreeMove(start: Int, parentStart: Int, before: Int?, stamp: Long): Boolean {
        if (document.modificationStamp != stamp || displayedStamp != stamp) return false
        val item = panel.targets.firstOrNull { it.start == start && it.canDelete && it.directChild } ?: return false
        val parent = panel.targets.firstOrNull { it.start == parentStart && it.canDrop && !it.isViewRoot } ?: return false
        if (parent.start == item.start || (!item.empty && parent.start in item.start until item.end)) return false
        val sibling = before?.let { offset ->
            panel.targets.firstOrNull { it.start == offset && it.parentStart == parentStart && it.directChild }
                ?: return false
        }
        if (sibling?.start == start) return false
        val crossParent = item.parentStart != parentStart
        val grid = parent.grid.takeIf { crossParent }
        if (crossParent && parent.kind == "Grid" && grid?.nextOpenCells.isNullOrEmpty()) {
            showTreeDropFeedback(gridFullMessage(parent.displayName()))
            return false
        }
        val previous = previousSibling(parent, sibling)
        ApplicationManager.getApplication().invokeLater {
            if (!isCurrentTreeEdit(stamp)) return@invokeLater
            val cell = if (grid == null) null else chooseTreeCell(parent, grid, previous, sibling) ?: return@invokeLater
            WriteIntentReadAction.run(Runnable {
                if (!isCurrentTreeEdit(stamp)) return@Runnable
                val edit = AxamlHierarchy.move(document.text, item, parent, sibling, cell) ?: return@Runnable
                applyHierarchyEdit("Move ${item.kind}", stamp, edit)
            })
        }
        return true
    }

    internal fun queueTreeDrop(start: Int, before: Int?, control: PaletteControl): Boolean {
        val stamp = displayedStamp ?: return false
        if (document.modificationStamp != stamp) return false
        val target = panel.targets.firstOrNull { it.start == start && it.canDrop } ?: return false
        val sibling = before?.let { offset ->
            panel.targets.firstOrNull { it.start == offset && it.parentStart == start && it.directChild } ?: return false
        }
        val grid = target.grid
        if (target.kind == "Grid" && grid == null) return false
        if (grid?.nextOpenCells?.isEmpty() == true) {
            showTreeDropFeedback(gridFullMessage(target.displayName()))
            return false
        }
        val previous = previousSibling(target, sibling)
        ApplicationManager.getApplication().invokeLater {
            if (!isCurrentTreeEdit(stamp)) return@invokeLater
            val cell = if (grid == null) null else chooseTreeCell(target, grid, previous, sibling) ?: return@invokeLater
            WriteIntentReadAction.run(Runnable {
                if (context.isActive(this)) insertMarkup(control, target, stamp, control.markupAt(target, cell), sibling)
            })
        }
        return true
    }

    /** Offsets the canvas and Layout Tree act on: the tree's multiple selection, otherwise the selected control. */
    private fun clipboardOffsets(offsets: List<Int>?): List<Int> =
        offsets?.takeIf { it.isNotEmpty() } ?: context.selectedLayoutOffsets(this).takeIf { it.size > 1 }
            ?: listOfNotNull(selection?.start)

    internal fun canCopyControls(offsets: List<Int>? = null): Boolean {
        if (displayedStamp != document.modificationStamp) return false
        val chosen = clipboardOffsets(offsets)
        return panel.targets.any { it.start in chosen && it.parentStart != null }
    }

    internal fun canPasteControls(): Boolean = displayedStamp == document.modificationStamp && panel.targets.isNotEmpty() &&
        CopyPasteManager.getInstance().areDataFlavorsAvailable(java.awt.datatransfer.DataFlavor.stringFlavor)

    /** Copies the selected elements' AXAML to the clipboard, then deletes them when [cut] is set. */
    internal fun copyControls(offsets: List<Int>? = null, cut: Boolean = false): Boolean {
        val stamp = displayedStamp?.takeIf { it == document.modificationStamp } ?: return false
        val chosen = clipboardOffsets(offsets)
        val selected = panel.targets.filter { it.start in chosen && it.parentStart != null && (!cut || it.canDelete) }
        if (selected.isEmpty()) {
            showTreeDropFeedback(if (cut) "Select controls that can be removed." else "Select controls to copy.")
            return false
        }
        val markup = AxamlClipboard.copy(document.text, selected) ?: run {
            showTreeDropFeedback("This control's markup could not be copied.")
            return false
        }
        CopyPasteManager.getInstance().setContents(java.awt.datatransfer.StringSelection(markup))
        if (cut) deleteTreeSelection(selected.map { it.start }, stamp)
        else showTreeDropFeedback(if (selected.size == 1) "Copied ${selected.first().displayName()}" else
            "Copied ${selected.size} controls")
        return true
    }

    /**
     * Pastes clipboard AXAML into the selected container, or after the selected control in its parent.
     * Names are made unique and attached layout properties are adjusted for the new parent.
     */
    internal fun pasteControls(offsets: List<Int>? = null): Boolean {
        val stamp = displayedStamp?.takeIf(::isCurrentTreeEdit) ?: return false
        val clipboard = runCatching {
            CopyPasteManager.getInstance().getContents<String>(java.awt.datatransfer.DataFlavor.stringFlavor)
        }.getOrNull().orEmpty()
        val elements = AxamlClipboard.elements(clipboard) ?: run {
            showTreeDropFeedback("The clipboard doesn't contain AXAML elements.")
            return false
        }
        val text = document.text
        val anchor = clipboardOffsets(offsets).lastOrNull()?.let { offset -> panel.targets.firstOrNull { it.start == offset } }
        val root = panel.targets.firstOrNull { it.parentStart == null }
        val rootContent = root?.rootContentStart?.let { start -> panel.targets.firstOrNull { it.start == start } }
        fun copiedItself(target: DesignTarget) = AxamlClipboard.copy(text, listOf(target))?.trim() == clipboard.trim()
        val (parent, sibling) = when {
            anchor == null || anchor.isViewRoot -> when {
                rootContent?.canDrop == true -> rootContent to null
                root != null && root.isViewRoot && rootContent == null && elements.size == 1 -> root to null
                else -> null to null
            }
            anchor.canDrop && (anchor.kind != "Grid" || anchor.grid != null) && !copiedItself(anchor) -> anchor to null
            else -> {
                val container = panel.targets.firstOrNull { it.start == anchor.parentStart }
                val next = panel.targets.firstOrNull {
                    it.parentStart == anchor.parentStart && it.directChild && it.start > anchor.start
                }
                container to next?.takeIf { anchor.directChild }
            }
        }
        if (parent == null || !parent.canDrop || (parent.isViewRoot && parent.rootContentStart != null)) {
            showTreeDropFeedback("Select a panel to paste into. A ${root?.kind ?: "view"} holds a single child.")
            return false
        }
        val used = (AxamlClipboard.namesIn(text) + panel.targets.mapNotNull { it.instanceName }).toMutableSet()
        val taken = mutableSetOf<GridCell>()
        val placed = elements.map { element ->
            AxamlClipboard.place(AxamlClipboard.uniqueNames(element, used), parent, panel.targets, taken) ?: run {
                showTreeDropFeedback(gridFullMessage(parent.displayName()))
                return false
            }
        }
        val insertion = if (sibling == null) {
            val indent = AxamlInsertion.indentation(text, parent.start) + AxamlInsertion.indentUnit(text)
            AxamlInsertion.create(text, ElementRange(parent.name, parent.start, parent.end, parent.empty),
                placed.map { AxamlClipboard.indentTail(it, indent) })
        } else {
            val indent = AxamlInsertion.indentation(text, sibling.start)
            AxamlInsertion.before(text, parent, sibling,
                placed.joinToString("\n$indent") { AxamlClipboard.indentTail(it, indent) })
        } ?: run {
            showTreeDropFeedback("${parent.displayName()} can't accept pasted controls here.")
            return false
        }
        val action = if (placed.size == 1) "Paste ${AxamlClipboard.elementName(placed.first())}" else "Paste controls"
        if (!applyEdits(action, stamp, listOf(insertion))) return false
        val firstLine = placed.first().lineSequence().first()
        val offset = insertion.start + insertion.text.indexOf(firstLine).coerceAtLeast(0)
        context.clearMultipleSelection(this)
        panel.preferSelectedContainer = false
        setAnchor(offset, AxamlClipboard.elementName(placed.first()))
        if (mode == Mode.SPLIT) {
            source.editor.scrollingModel.scrollTo(source.editor.offsetToLogicalPosition(offset), ScrollType.MAKE_VISIBLE)
        }
        return true
    }

    /**
     * Resizes the root from the canvas. A Window stores its own Width and Height. Other roots store a design-time
     * size so the runtime layout is unchanged.
     */
    internal fun resizeRoot(width: Double?, height: Double?) {
        val stamp = displayedStamp?.takeIf(::isCurrentTreeEdit) ?: return
        val root = panel.targets.firstOrNull { it.parentStart == null } ?: return
        val text = document.text
        val tag = AxamlStartTag.read(text, root.start, root.name) ?: return
        val blend = tag.attributeNames().firstOrNull {
            it.startsWith("xmlns:") && tag.value(it) == "http://schemas.microsoft.com/expression/blend/2008"
        }?.substringAfter(':')
        fun attribute(axis: String): String = when {
            root.kind == "Window" -> axis
            blend != null && tag.value("$blend:Design$axis") != null -> "$blend:Design$axis"
            tag.value(axis) != null -> axis
            blend != null -> "$blend:Design$axis"
            else -> "Design.$axis"
        }
        val edits = listOfNotNull(width?.let { "Width" to it }, height?.let { "Height" to it }).map { (axis, size) ->
            val name = attribute(axis)
            if (tag.value(name)?.trimStart()?.startsWith("{") == true) {
                showTreeDropFeedback("$name is bound. Change it in AXAML.")
                return
            }
            tag.edit(name, size.roundToLong().coerceAtLeast(1).toString())
        }
        if (edits.isNotEmpty()) applyEdits("Resize ${root.kind}", stamp, edits)
    }

    private fun isCurrentTreeEdit(stamp: Long): Boolean =
        !Disposer.isDisposed(disposer) && context.isActive(this) && document.modificationStamp == stamp

    private fun previousSibling(parent: DesignTarget, sibling: DesignTarget?): DesignTarget? = sibling?.let {
        panel.targets.lastOrNull { item -> item.parentStart == parent.start && item.directChild && item.start < it.start }
    }

    private fun chooseTreeCell(parent: DesignTarget, grid: GridLayout, previous: DesignTarget?, sibling: DesignTarget?): GridCell? =
        grid.suggestedCell(previous?.position, sibling?.position)
            ?: GridCellDialog(project, parent, grid, grid.nextOpenCells.first()).choose()

    private fun applyHierarchyEdit(action: String, stamp: Long, edit: HierarchyEdit) {
        if (!applyEdits(action, stamp, edit.edits)) return
        panel.preferSelectedContainer = false
        setAnchor(edit.selectionOffset, edit.selectionName)
        if (mode == Mode.SPLIT) {
            source.editor.scrollingModel.scrollTo(source.editor.offsetToLogicalPosition(edit.selectionOffset),
                ScrollType.MAKE_VISIBLE)
        }
    }

    internal fun showTreeDropFeedback(message: String?) {
        panel.statusLabel.isVisible = mode != Mode.AXAML || message != null
        panel.showDropNotice(message)
    }

    private fun insertMarkup(
        control: PaletteControl, target: DesignTarget, stamp: Long, markup: String, sibling: DesignTarget? = null,
        rootDeclaration: AxamlInsertion? = null,
    ): Boolean {
        if (document.modificationStamp != stamp) return false
        if (target.isViewRoot && RootLayout.entries.none { it.element == control.element }) {
            showTreeDropFeedback("Choose Grid, StackPanel, Canvas or Rectangle for the root content.")
            return false
        }
        if (markup.isEmpty()) return false
        val insertion = (if (sibling == null) AxamlInsertion.create(document.text, target, markup)
            else AxamlInsertion.before(document.text, target, sibling, markup)) ?: return false
        if (!applyEdits("Insert ${control.element}", stamp, listOfNotNull(insertion, rootDeclaration))) return false
        panel.preferSelectedContainer = false
        val shift = rootDeclaration?.let { it.text.length - (it.end - it.start) } ?: 0
        val offset = insertion.start + shift + insertion.text.indexOf(markup)
        val name = markup.drop(1).takeWhile { !it.isWhitespace() && it != '/' && it != '>' }
        setAnchor(offset, name)
        if (mode == Mode.SPLIT) {
            source.editor.scrollingModel.scrollTo(source.editor.offsetToLogicalPosition(offset), ScrollType.MAKE_VISIBLE)
        }
        return true
    }

    private fun deleteSelection() {
        val target = selection ?: return
        val stamp = displayedStamp ?: return
        deleteTreeSelection(listOf(target.start), stamp)
    }

    internal fun deleteTreeSelection(offsets: List<Int>, stamp: Long) {
        if (document.modificationStamp != stamp || displayedStamp != stamp) return
        val selected = panel.targets.filter { it.canDelete && it.start in offsets }
        if (selected.isEmpty()) return
        val text = document.text
        val outermost = selected.filter { item ->
            selected.none { it.start < item.start && item.start < it.end }
        }
        val deletions = outermost.map { item ->
            AxamlStartTag.read(text, item.start, item.name)?.deletion(text, item) ?: return
        }
        val action = if (selected.size == 1) "Delete ${selected.first().kind}" else "Delete selected controls"
        if (applyEdits(action, stamp, deletions)) {
            context.clearMultipleSelection(this)
            setAnchor(null, null)
            showSelection(null)
        }
    }

    private fun applyEdit(action: String, stamp: Long, edit: AxamlInsertion): Boolean =
        applyEdits(action, stamp, listOf(edit))

    private fun applyEdits(
        action: String, stamp: Long, edits: List<AxamlInsertion>, interactive: Boolean = true, groupId: String? = null,
    ): Boolean {
        if (interactive) {
            if (!fileDocuments.requestWriting(document, project)) return false
        } else if (!virtualFile.isWritable || !document.isWritable) return false
        var applied = false
        WriteCommandAction.runWriteCommandAction(project, action, groupId, Runnable {
            if (document.modificationStamp == stamp) {
                for (edit in edits.sortedWith(compareByDescending<AxamlInsertion> { it.start }.thenByDescending { it.end })) {
                    document.replaceString(edit.start, edit.end, edit.text)
                }
                applied = true
            }
        })
        return applied
    }

    override fun getComponent(): JComponent = root
    override fun getPreferredFocusedComponent(): JComponent? =
        if (mode == Mode.DESIGN) panel.canvas else source.preferredFocusedComponent

    override fun getName(): String = "AvaloniaStudio"
    override fun getFile(): VirtualFile = virtualFile
    override fun getState(level: FileEditorStateLevel): FileEditorState = source.getState(level)
    override fun setState(state: FileEditorState, exactState: Boolean) = source.setState(state, exactState)
    override fun getBackgroundHighlighter() = source.backgroundHighlighter
    override fun getCurrentLocation() = source.currentLocation
    override fun getStructureViewBuilder() = source.structureViewBuilder
    override fun isEditorLoaded(): Boolean = source.isEditorLoaded

    override fun navigateTo(descriptor: Navigatable) {
        if (mode == Mode.DESIGN) setMode(Mode.SPLIT)
        source.navigateTo(descriptor)
    }

    override fun selectNotify() {
        source.selectNotify()
        context.activate(this)
        scheduleRender()
    }

    override fun deselectNotify() {
        context.deactivate(this)
        source.deselectNotify()
    }

    override fun dispose() {
        context.deactivate(this)
        selectionAnchor?.dispose()
        Disposer.dispose(disposer)
    }

    private companion object {
        const val DEBOUNCE_MS = 90
    }
}
