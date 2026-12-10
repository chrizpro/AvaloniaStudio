package com.avaloniastudio.ui

import com.avaloniastudio.preview.StateEasing
import com.avaloniastudio.preview.StateTransition
import com.avaloniastudio.preview.TimelineProperty
import com.avaloniastudio.preview.VisualState
import com.avaloniastudio.preview.VisualStates
import com.intellij.openapi.ide.CopyPasteManager
import com.intellij.openapi.project.Project
import com.intellij.openapi.ui.ComboBox
import com.intellij.openapi.ui.DialogWrapper
import com.intellij.openapi.ui.Messages
import com.intellij.openapi.ui.ValidationInfo
import com.intellij.ui.TitledSeparator
import com.intellij.ui.components.JBLabel
import com.intellij.ui.components.JBList
import com.intellij.ui.components.JBScrollPane
import com.intellij.ui.components.JBTextField
import com.intellij.util.ui.JBUI
import java.awt.BorderLayout
import java.awt.FlowLayout
import java.awt.GridLayout
import java.awt.datatransfer.StringSelection
import java.awt.event.HierarchyEvent
import javax.swing.DefaultComboBoxModel
import javax.swing.JButton
import javax.swing.JComponent
import javax.swing.JPanel
import javax.swing.JSlider
import javax.swing.ListSelectionModel
import javax.swing.Timer

internal class VisualStatesPanel(
    private val project: Project,
    private val saveGraph: (VisualStates) -> Boolean,
    private val seek: (Map<String, String>) -> Unit,
    private val export: (VisualStates) -> String?,
) : JPanel(BorderLayout(0, JBUI.scale(6))) {
    private var selection: TimelineSelection? = null
    private var graph: VisualStates? = null
    private var updating = false
    private var started = 0L
    private var canvasState: String? = null
    private val timer = Timer(65) { tick() }
    private val target = JBLabel("Select a control in the designer")
    private val status = JBLabel(" ")
    private val state = ComboBox<VisualState>()
    private val transition = ComboBox<StateTransition>()
    private val values = JBList<Map.Entry<String, String>>().apply {
        selectionMode = ListSelectionModel.SINGLE_SELECTION
        setCellRenderer { _, entry, _, selected, _ ->
            JBLabel("${entry?.key.orEmpty()}   ${entry?.value.orEmpty()}").apply {
                border = JBUI.Borders.empty(2, 6)
                isOpaque = selected
                if (selected) {
                    background = selectionBackground
                    foreground = selectionForeground
                }
            }
        }
    }
    private val progress = JSlider(0, 1000, 0)
    private val elapsed = JBLabel("0 ms")
    private val addState = JButton("Add…").apply { addActionListener { nameState(false) } }
    private val renameState = JButton("Rename…").apply { addActionListener { nameState(true) } }
    private val deleteState = JButton("Remove").apply { addActionListener { removeState() } }
    private val setValue = JButton("Set Property…").apply { addActionListener { editValue() } }
    private val deleteValue = JButton("Remove Property").apply { addActionListener { removeValue() } }
    private val previewState = JButton("Go to State").apply { addActionListener { showState() } }
    private val addEdge = JButton("Add…").apply { addActionListener { editTransition(null) } }
    private val changeEdge = JButton("Edit…").apply { addActionListener { currentEdge()?.let(::editTransition) } }
    private val deleteEdge = JButton("Remove").apply {
        addActionListener { currentEdge()?.let { edge -> graph?.let { commit(it.copy(transitions = it.transitions - edge)) } } }
    }
    private val play = JButton("Play").apply { addActionListener { play() } }
    private val restore = JButton("Restore Design").apply { addActionListener { clearPreview() } }
    private val copy = JButton("Copy AXAML…").apply { addActionListener { copyMarkup() } }

    init {
        border = JBUI.Borders.empty(6)
        target.border = JBUI.Borders.emptyLeft(4)
        add(target, BorderLayout.NORTH)
        add(JPanel(GridLayout(1, 2, JBUI.scale(10), 0)).apply {
            add(JPanel(BorderLayout()).apply {
                add(section("States", row(state, addState, renameState, deleteState)), BorderLayout.NORTH)
                add(JBScrollPane(values), BorderLayout.CENTER)
                add(row(setValue, deleteValue, previewState), BorderLayout.SOUTH)
            })
            add(JPanel(BorderLayout()).apply {
                add(section("Transitions", row(transition, addEdge, changeEdge, deleteEdge)), BorderLayout.NORTH)
                add(JPanel(BorderLayout()).apply {
                    progress.accessibleContext.accessibleName = "Transition position"
                    add(progress, BorderLayout.CENTER)
                    add(elapsed, BorderLayout.EAST)
                }, BorderLayout.CENTER)
                add(row(play, restore, copy), BorderLayout.SOUTH)
            })
        }, BorderLayout.CENTER)
        add(status, BorderLayout.SOUTH)
        state.addActionListener { if (!updating) refreshValues() }
        transition.addActionListener {
            if (!updating) {
                stop()
                resetProgress()
                updateEnabled()
            }
        }
        values.addListSelectionListener { updateEnabled() }
        progress.addChangeListener {
            if (!updating) previewTransition(progress.value / 1000.0)
            elapsed.text = "${((currentEdge()?.duration ?: 0).toLong() * progress.value) / 1000L} ms"
        }
        addHierarchyListener {
            if (it.changeFlags and HierarchyEvent.SHOWING_CHANGED.toLong() != 0L && !isShowing) clearPreview()
        }
        updateEnabled()
    }

    fun present(next: TimelineSelection?) {
        val old = selection
        val sameControl = old?.document === next?.document && old?.start == next?.start
        selection = next
        target.text = next?.name ?: "Select a control in the designer"
        val nextGraph = next?.visualStates
        if (!sameControl || graph != nextGraph) {
            stop()
            canvasState = null
            val stateName = currentState()?.name.takeIf { sameControl }
            val edge = currentEdge().takeIf { sameControl }
            status.text = if (next != null && nextGraph == null) "Visual States data is unreadable or from a newer version." else " "
            displayGraph(nextGraph, stateName, edge)
        } else updateEnabled()
    }

    fun clearPreview() {
        stop()
        canvasState = null
        resetProgress()
        seek(emptyMap())
        if (graph != null) status.text = " "
    }

    private fun displayGraph(next: VisualStates?, preferredState: String?, preferredEdge: StateTransition?) {
        graph = next
        updating = true
        state.model = DefaultComboBoxModel(next?.states.orEmpty().toTypedArray())
        next?.states?.find { it.name == preferredState }?.let { state.selectedItem = it }
        transition.model = DefaultComboBoxModel(next?.transitions.orEmpty().toTypedArray())
        next?.transitions?.find { it.from == preferredEdge?.from && it.to == preferredEdge?.to }
            ?.let { transition.selectedItem = it }
        updating = false
        resetProgress()
        refreshValues()
    }

    private fun refreshValues() {
        values.setListData(currentState()?.values?.toSortedMap()?.entries.orEmpty().toTypedArray())
        updateEnabled()
    }

    private fun updateEnabled() {
        val available = graph != null && selection != null
        val hasState = available && currentState() != null
        addState.isEnabled = available
        renameState.isEnabled = hasState
        deleteState.isEnabled = hasState
        setValue.isEnabled = hasState && properties().isNotEmpty()
        deleteValue.isEnabled = hasState && values.selectedValue != null
        previewState.isEnabled = hasState
        addEdge.isEnabled = available && graph?.states.orEmpty().size >= 2
        changeEdge.isEnabled = available && currentEdge() != null
        deleteEdge.isEnabled = changeEdge.isEnabled
        play.isEnabled = changeEdge.isEnabled
        progress.isEnabled = play.isEnabled
        restore.isEnabled = available
        copy.isEnabled = available && graph?.states.orEmpty().any { it.values.isNotEmpty() }
    }

    private fun commit(next: VisualStates, preferredState: String? = currentState()?.name, edge: StateTransition? = currentEdge()) {
        stop()
        if (!saveGraph(next)) {
            status.text = "The control changed. Wait for the preview to refresh and try again."
            return
        }
        status.text = " "
        canvasState = null
        displayGraph(next, preferredState, edge)
    }

    private fun nameState(rename: Boolean) {
        val current = graph ?: return
        val old = if (rename) currentState()?.name ?: return else null
        val field = JBTextField(old.orEmpty(), 22)
        if (!prompt(if (rename) "Rename Visual State" else "Add Visual State", row(JBLabel("Name"), field), field) {
                val name = field.text.trim()
                when {
                    !VisualStates.STATE_NAME.matches(name) -> ValidationInfo("Use letters, numbers and underscores. Start with a letter or underscore.", field)
                    current.states.any { it.name == name && it.name != old } -> ValidationInfo("A state with that name already exists.", field)
                    else -> null
                }
            }) return
        val name = field.text.trim()
        if (old == name) return
        val next = if (old == null) current.copy(states = current.states + VisualState(name)) else current.rename(old, name)
        commit(next, name)
    }

    private fun removeState() {
        val name = currentState()?.name ?: return
        val current = graph ?: return
        val linked = current.transitions.count { it.from == name || it.to == name }
        val detail = if (linked > 0) " This also removes $linked linked transition(s)." else ""
        if (Messages.showYesNoDialog(project, "Remove the state $name?$detail", "Remove Visual State",
                Messages.getQuestionIcon()) == Messages.YES) commit(current.remove(name), null)
    }

    private fun editValue() {
        val current = currentState() ?: return
        val properties = properties()
        if (properties.isEmpty()) return
        val property = ComboBox(properties.toTypedArray())
        properties.find { it.attribute == values.selectedValue?.key }?.let { property.selectedItem = it }
        val value = JBTextField(18)
        val hint = JBLabel()
        fun descriptor() = property.selectedItem as TimelineProperty
        fun fill() {
            val selected = descriptor()
            value.text = current.values[selected.attribute] ?: selected.initial.orEmpty()
            hint.text = selected.hint
        }
        property.addActionListener { fill() }
        fill()
        property.accessibleContext.accessibleName = "Property"
        value.accessibleContext.accessibleName = "State value"
        if (!prompt("Set Property in ${current.name}", JPanel(GridLayout(0, 1)).apply {
                add(row(JBLabel("Property"), property))
                add(row(JBLabel("Value"), value))
                add(row(hint))
            }, value) {
                if (descriptor().normalize(value.text) == null) ValidationInfo(descriptor().hint, value) else null
            }) return
        val selected = descriptor()
        val normalized = selected.normalize(value.text) ?: return
        changeValues(current.copy(values = current.values + (selected.attribute to normalized)))
    }

    private fun removeValue() {
        val current = currentState() ?: return
        val name = values.selectedValue?.key ?: return
        changeValues(current.copy(values = current.values - name))
    }

    private fun changeValues(state: VisualState) {
        val current = graph ?: return
        if (currentState() == state) return
        commit(current.copy(states = current.states.map { if (it.name == state.name) state else it }))
    }

    private fun editTransition(edge: StateTransition?) {
        val current = graph ?: return
        val states = current.states.map { it.name }.toTypedArray()
        val from = ComboBox(states).apply { selectedItem = edge?.from ?: currentState()?.name ?: states.first() }
        val to = ComboBox(states).apply { selectedItem = edge?.to ?: states.first { it != from.selectedItem } }
        val duration = JBTextField((edge?.duration ?: 300).toString(), 8)
        val easing = ComboBox(StateEasing.entries.toTypedArray()).apply { selectedItem = edge?.easing ?: StateEasing.LINEAR }
        if (!prompt(if (edge == null) "Add State Transition" else "Edit State Transition", JPanel(GridLayout(0, 1)).apply {
                add(row(JBLabel("From"), from, JBLabel("To"), to))
                add(row(JBLabel("Duration (ms)"), duration))
                add(row(JBLabel("Easing"), easing))
            }, from) {
                when {
                    from.selectedItem == to.selectedItem -> ValidationInfo("Choose two different states.", to)
                    current.transitions.any { it != edge && it.from == from.selectedItem && it.to == to.selectedItem } ->
                        ValidationInfo("This transition already exists.", to)
                    duration.text.trim().toIntOrNull()?.let { it > 0 } != true ->
                        ValidationInfo("Enter a positive duration in milliseconds.", duration)
                    else -> null
                }
            }) return
        val next = StateTransition(from.selectedItem as String, to.selectedItem as String,
            duration.text.trim().toInt(), easing.selectedItem as StateEasing)
        if (next == edge) return
        commit(current.copy(transitions = current.transitions.filterNot { it == edge } + next), edge = next)
    }

    private fun showState() {
        val current = currentState() ?: return
        stop()
        val invalid = invalidValues(current)
        if (invalid.isNotEmpty()) {
            status.text = "Update unavailable or invalid properties in ${current.name}: ${invalid.joinToString()}."
            return
        }
        val edge = graph?.transitions?.firstOrNull { it.from == canvasState && it.to == current.name }
        if (edge != null) {
            transition.selectedItem = edge
            startPlayback()
            return
        }
        seek(current.values)
        canvasState = current.name
        status.text = "Canvas state: ${current.name}"
    }

    private fun play() {
        if (timer.isRunning) {
            stop()
            return
        }
        startPlayback()
    }

    private fun startPlayback() {
        if (!previewTransition(0.0)) return
        resetProgress()
        started = System.nanoTime()
        elapsed.text = "0 ms"
        timer.start()
        play.text = "Stop"
    }

    private fun tick() {
        val edge = currentEdge() ?: return stop()
        if (!isShowing) return clearPreview()
        val position = (((System.nanoTime() - started) / 1e6) / edge.duration * 1000).toInt().coerceIn(0, 1000)
        progress.value = position
        if (position == 1000) stop()
    }

    private fun previewTransition(fraction: Double): Boolean {
        val current = graph ?: return false
        val edge = currentEdge() ?: return false
        val problem = edgeProblem(current, edge)
        if (problem != null) {
            status.text = problem
            stop()
            return false
        }
        seek(current.sample(edge, fraction, properties()))
        canvasState = when (fraction) {
            0.0 -> edge.from
            1.0 -> edge.to
            else -> null
        }
        status.text = canvasState?.let { "Canvas state: $it" } ?: "Previewing $edge."
        return true
    }

    private fun edgeProblem(current: VisualStates, edge: StateTransition): String? {
        val (from, to) = current.endpoints(edge)
        val missing = (from.values.keys - to.values.keys) + (to.values.keys - from.values.keys)
        return when {
            missing.isNotEmpty() -> "Set ${missing.joinToString()} in both states for $edge."
            from.values.isEmpty() -> "Set a property in both states for $edge."
            invalidValues(from).isNotEmpty() || invalidValues(to).isNotEmpty() ->
                "Update unavailable or invalid properties for $edge."
            else -> null
        }
    }

    private fun copyMarkup() {
        val current = graph ?: return
        val error = current.transitions.firstNotNullOfOrNull { edgeProblem(current, it) }
            ?: current.states.firstOrNull { invalidValues(it).isNotEmpty() }
                ?.let { "Update unavailable or invalid properties in ${it.name} before exporting." }
        if (error != null) {
            status.text = error
            return
        }
        val markup = export(current)
        if (markup == null) {
            status.text = "Wait for the designer to refresh and try again."
            return
        }
        CopyPasteManager.getInstance().setContents(StringSelection(markup))
        status.text = "Copied Avalonia animation resources."
    }

    private fun invalidValues(state: VisualState): Set<String> {
        val properties = properties().associateBy { it.attribute }
        return state.values.filter { (name, value) -> properties[name]?.normalize(value) == null }.keys
    }

    private fun stop() {
        timer.stop()
        play.text = "Play"
    }

    private fun resetProgress() {
        updating = true
        progress.value = 0
        updating = false
        elapsed.text = "0 ms"
    }

    private fun properties() = selection?.properties.orEmpty().filter(TimelineProperty::editable)
    private fun currentState() = state.selectedItem as? VisualState
    private fun currentEdge() = transition.selectedItem as? StateTransition
    private fun row(vararg components: JComponent) = JPanel(FlowLayout(FlowLayout.LEADING, JBUI.scale(4), JBUI.scale(2))).apply {
        components.forEach { add(it) }
    }

    private fun section(title: String, controls: JComponent) = JPanel(BorderLayout()).apply {
        add(TitledSeparator(title), BorderLayout.NORTH)
        add(controls, BorderLayout.CENTER)
    }

    private fun prompt(
        title: String, content: JComponent, focus: JComponent, validate: () -> ValidationInfo?,
    ): Boolean = object : DialogWrapper(project) {
        init {
            this.title = title
            init()
        }
        override fun createCenterPanel() = content
        override fun getPreferredFocusedComponent() = focus
        override fun doValidate() = validate()
    }.showAndGet()
}
