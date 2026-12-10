package com.avaloniastudio.ui

import com.avaloniastudio.AvaloniaDesignEditor
import com.avaloniastudio.editing.DesignProperty
import com.avaloniastudio.preview.DesignTarget
import com.intellij.ide.util.PropertiesComponent
import com.intellij.openapi.application.WriteIntentReadAction
import com.intellij.openapi.components.Service
import com.intellij.openapi.components.service
import com.intellij.openapi.project.DumbAware
import com.intellij.openapi.project.Project
import com.intellij.openapi.wm.ToolWindow
import com.intellij.openapi.wm.ToolWindowFactory
import com.intellij.openapi.wm.ToolWindowManager
import com.intellij.ui.content.ContentFactory
import com.intellij.ui.JBSplitter
import com.intellij.ui.TitledSeparator
import com.intellij.util.ui.JBUI
import java.awt.BorderLayout
import javax.swing.JPanel

@Service(Service.Level.PROJECT)
internal class DesignerContext(private val project: Project) {
    private var active: AvaloniaDesignEditor? = null
    private var controlsPalette: ControlPalette? = null
    private var inspector: PropertiesPanel? = null
    private var kind: String? = null
    private var properties = emptyList<DesignProperty>()
    private var canBindEvents = false
    private var subject: Any? = null
    private var outline: LayoutTree? = null
    private var targets = emptyList<DesignTarget>()
    private var selection: Int? = null
    private var treeStamp: Long? = null
    private var timeline: TimelinePanel? = null
    private var visualStates: VisualStatesPanel? = null
    private var timelineSelection: TimelineSelection? = null

    fun activate(editor: AvaloniaDesignEditor) {
        if (active == editor) return
        active = editor
        refreshControlCatalog(editor)
        editor.refreshProperties()
        val manager = ToolWindowManager.getInstance(project)
        manager.invokeLater {
            if (active == null || project.isDisposed) return@invokeLater
            val settings = PropertiesComponent.getInstance(project)
            if (!settings.getBoolean(DOCKS_SHOWN)) {
                val controls = manager.getToolWindow(CONTROLS_ID) ?: return@invokeLater
                val properties = manager.getToolWindow(PROPERTIES_ID) ?: return@invokeLater
                controls.show()
                properties.show()
                settings.setValue(DOCKS_SHOWN, true)
            }
            if (!settings.getBoolean(TIMELINE_SHOWN)) {
                manager.getToolWindow(TIMELINE_ID)?.show()
                settings.setValue(TIMELINE_SHOWN, true)
            }
        }
    }

    fun deactivate(editor: AvaloniaDesignEditor) {
        if (active != editor) return
        timeline?.stopRecording()
        editor.recordCanvasTransforms(false)
        update(editor, null, emptyList(), false)
        updateLayout(editor, emptyList(), null, null)
        updateTimeline(editor, null)
        active = null
    }

    fun update(
        editor: AvaloniaDesignEditor, kind: String?, properties: List<DesignProperty>, canBindEvents: Boolean,
        start: Int? = null,
    ) {
        if (active != editor) return
        this.kind = kind
        this.properties = properties
        this.canBindEvents = canBindEvents
        subject = start?.let { editor to it }
        inspector?.present(kind, properties, canBindEvents, subject)
    }

    fun createInspector(): PropertiesPanel = PropertiesPanel(
        onCommit = { property, value ->
            WriteIntentReadAction.compute<Boolean> { active?.editProperty(property, value) == true }
        },
        onBindEvent = { active?.bindEvent() },
        onAddStyleFile = { active?.addStyleFile() },
        onInspectStyle = { active?.inspectStyle(it) },
        propertyOrigin = { active?.propertyOrigin(it).orEmpty() },
        tokens = { active?.tokens().orEmpty() },
        applyToken = { property, token -> WriteIntentReadAction.compute<Boolean> { active?.applyToken(property, token) == true } },
        editToken = { active?.editToken(it) },
        createToken = { active?.createToken() },
        onBindProperty = { property -> active?.bindProperty(property) },
        onSetDataContext = { active?.setDataContext() },
        onReset = { property ->
            WriteIntentReadAction.compute<Boolean> { active?.resetProperty(property) == true }
        },
        onEditGridTracks = { active?.editGridTracks() },
        onEditLiteralItems = { active?.editLiteralItems() },
        onPreviewTab = { active?.previewSelectedTab() },
        canAddTrack = { name -> timelineSelection?.editable == true &&
            timelineSelection?.properties?.any { it.attribute == name && it.editable } == true },
        onAddTrack = { name, value ->
            ToolWindowManager.getInstance(project).getToolWindow(TIMELINE_ID)?.show {
                val manager = ToolWindowManager.getInstance(project).getToolWindow(TIMELINE_ID)?.contentManager
                manager?.contents?.firstOrNull { it.component === timeline }?.let { manager.setSelectedContent(it) }
                timeline?.selectTrack(name, value)
            }
        },
    ).also {
        inspector = it
        it.present(kind, properties, canBindEvents, subject)
    }

    fun updateLayout(editor: AvaloniaDesignEditor, items: List<DesignTarget>, selected: Int?, stamp: Long?) {
        if (active != editor) return
        targets = items
        selection = selected
        treeStamp = stamp
        outline?.present(items, selected, editor, stamp)
    }

    fun refreshControlCatalog(editor: AvaloniaDesignEditor) {
        if (active == editor) controlsPalette?.presentCatalog(editor.catalog)
    }

    fun createControls(): JBSplitter {
        val tree = LayoutTree(
            onSelect = { start ->
                WriteIntentReadAction.run(Runnable { active?.selectFromTree(start) })
            },
            onDrop = { start, before, control ->
                WriteIntentReadAction.compute<Boolean> { active?.queueTreeDrop(start, before, control) == true }
            },
            onProjectControlDrop = { start, before, control ->
                WriteIntentReadAction.compute<Boolean> { active?.dropProjectControl(control, start, before) == true }
            },
            onSvgDrop = { start, before, file ->
                WriteIntentReadAction.compute<Boolean> { active?.dropSvgFile(file, start, before) == true }
            },
            onDropFeedback = { active?.showTreeDropFeedback(it) },
            onMove = { start, parent, before, stamp ->
                WriteIntentReadAction.compute<Boolean> { active?.queueTreeMove(start, parent, before, stamp) == true }
            },
            onRootLayout = { layout ->
                WriteIntentReadAction.run(Runnable { active?.chooseRootLayout(layout) })
            },
            onDelete = { offsets, stamp ->
                WriteIntentReadAction.run(Runnable { active?.deleteTreeSelection(offsets, stamp) })
            },
            createClipboard = { selected ->
                DesignerClipboard(
                    canCopy = { active?.canCopyControls(selected()) == true },
                    canPaste = { active?.canPasteControls() == true },
                    copy = { cut -> WriteIntentReadAction.run(Runnable { active?.copyControls(selected(), cut) }) },
                    paste = { WriteIntentReadAction.run(Runnable { active?.pasteControls(selected()) }) },
                )
            },
        )
        outline = tree
        tree.present(targets, selection, active, treeStamp)
        return JBSplitter(true, "avaloniastudio.layoutTreeProportion", 0.44f).apply {
            firstComponent = section("Layout Tree", tree)
            secondComponent = section("Controls", ControlPalette { active?.projectControls().orEmpty() }.also {
                controlsPalette = it
                it.presentCatalog(active?.catalog.orEmpty())
            })
        }
    }

    fun isActive(editor: AvaloniaDesignEditor): Boolean = active == editor

    fun selectedLayoutOffsets(editor: AvaloniaDesignEditor): List<Int> =
        if (active == editor) outline?.selectedOffsets().orEmpty() else emptyList()

    fun updateTimeline(editor: AvaloniaDesignEditor, selection: TimelineSelection?) {
        if (active != editor) return
        timelineSelection = selection
        timeline?.present(selection)
        visualStates?.present(selection)
    }

    fun createTimeline(): TimelinePanel = TimelinePanel(
        project,
        onResetTransform = { time ->
            WriteIntentReadAction.compute<Boolean> { active?.resetSelectedTransform(time) == true }
        },
        onRecordTransforms = { active?.recordCanvasTransforms(it) },
        onTracksChanged = { tracks ->
            WriteIntentReadAction.compute<Boolean> { active?.editTimeline(tracks) == true }
        },
        onSeek = { millis, draft, hold -> active?.seekTimeline(millis, draft, hold) },
    ).also {
        timeline = it
        it.present(timelineSelection)
    }

    fun createVisualStates(): VisualStatesPanel = VisualStatesPanel(
        project,
        saveGraph = { graph ->
            WriteIntentReadAction.compute<Boolean> { active?.editVisualStates(graph) == true }
        },
        seek = { values -> active?.seekVisualState(values) },
        export = { graph -> WriteIntentReadAction.compute<String?> { active?.exportVisualStates(graph) } },
    ).also {
        visualStates = it
        it.present(timelineSelection)
    }

    fun clearMultipleSelection(editor: AvaloniaDesignEditor) {
        if (active == editor) outline?.clearMultipleSelection()
    }

    private fun section(title: String, component: javax.swing.JComponent) = JPanel(BorderLayout()).apply {
        border = JBUI.Borders.empty(6, 8, 4, 8)
        add(TitledSeparator(title), BorderLayout.NORTH)
        add(component, BorderLayout.CENTER)
    }

    companion object {
        const val CONTROLS_ID = "Avalonia Controls"
        const val PROPERTIES_ID = "Avalonia Properties"
        const val TIMELINE_ID = "Avalonia Timeline"
        private const val DOCKS_SHOWN = "avaloniastudio.docksShown"
        private const val TIMELINE_SHOWN = "avaloniastudio.timelineShown"
    }
}

class TimelineToolWindow : ToolWindowFactory, DumbAware {
    override fun createToolWindowContent(project: Project, toolWindow: ToolWindow) {
        val context = project.service<DesignerContext>()
        val factory = ContentFactory.getInstance()
        toolWindow.contentManager.addContent(factory.createContent(context.createTimeline(), "Keyframes", false))
        toolWindow.contentManager.addContent(factory.createContent(context.createVisualStates(), "Visual States", false))
    }
}

class ControlsToolWindow : ToolWindowFactory, DumbAware {
    override fun createToolWindowContent(project: Project, toolWindow: ToolWindow) {
        val content = ContentFactory.getInstance().createContent(project.service<DesignerContext>().createControls(), null, false)
        toolWindow.contentManager.addContent(content)
    }
}

class PropertiesToolWindow : ToolWindowFactory, DumbAware {
    override fun createToolWindowContent(project: Project, toolWindow: ToolWindow) {
        val panel = project.service<DesignerContext>().createInspector()
        val content = ContentFactory.getInstance().createContent(panel, null, false)
        toolWindow.contentManager.addContent(content)
    }
}
