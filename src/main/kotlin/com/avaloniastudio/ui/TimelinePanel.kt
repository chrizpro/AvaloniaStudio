package com.avaloniastudio.ui

import com.avaloniastudio.preview.AnimationKey
import com.avaloniastudio.preview.AnimationTrack
import com.avaloniastudio.preview.TimelineProperty
import com.avaloniastudio.preview.VisualStates
import com.intellij.openapi.project.Project
import com.intellij.openapi.ui.ComboBox

import com.intellij.ui.JBColor
import com.intellij.ui.components.JBLabel

import com.intellij.util.ui.JBUI
import java.awt.BorderLayout
import java.awt.Dimension
import java.awt.FlowLayout
import java.awt.Graphics
import java.awt.Graphics2D
import java.awt.Polygon
import java.awt.event.MouseAdapter
import java.awt.event.MouseEvent
import javax.swing.DefaultComboBoxModel
import javax.swing.JButton
import javax.swing.JComponent
import javax.swing.JPanel
import javax.swing.JSpinner
import javax.swing.SpinnerNumberModel
import javax.swing.Timer

import kotlin.math.roundToInt

internal data class TimelineSelection(
    val document: Any,
    val start: Int,
    val name: String,
    val editable: Boolean,
    val properties: List<TimelineProperty>,
    val tracks: List<AnimationTrack>,
    val canvasChild: Boolean,
    val visualStates: VisualStates? = VisualStates(),
)

internal class TimelinePanel(
    private val project: Project,
    private val onTracksChanged: (Map<String, AnimationTrack?>) -> Boolean,
    private val onRecordTransforms: (Boolean) -> Unit,
    private val onResetTransform: (Int) -> Boolean,
    private val onSeek: (Int?, Map<String, String>, Boolean) -> Unit,
) : JPanel(BorderLayout()) {
    private val property = ComboBox<String>()
    private val addTrack = JButton("Add Track…")
    private val duration = JSpinner(SpinnerNumberModel(1000, 1, Int.MAX_VALUE, 100))
    private val time = JSpinner(SpinnerNumberModel(0, 0, Int.MAX_VALUE, 25))
    private val value = TimelineValueEditor(project) { save ->
        if (!updating) {
            if (save) setFrame() else stageValue()
        }
    }
    private val record = JButton("Set Keyframe")
    private val remove = JButton("Delete Keyframe")
    private val curve = JButton("Track Easing…")
    private val holdValues = javax.swing.JCheckBox("Hold Keyed Values", true).apply {
        toolTipText = "Use each property's last keyframe while scrubbing. Play always interpolates."
        addActionListener {
            updateFrame()
            preview()
        }
    }
    private val play = JButton("Play")
    private val reset = JButton("Show Base Values")
    private val resetTransform = JButton("Reset Transform").apply {
        toolTipText = "Reset animated transforms at the playhead or clear an editable rotation."
        addActionListener {
            if (!onResetTransform(currentTime())) status.text = "This control has no editable transform to reset."
        }
    }
    private var armedDocument: Any? = null
    private val recordTransforms = javax.swing.JToggleButton("Record").apply {
        toolTipText = "Arm recording, set a time, then edit any property or drag on the canvas. " +
            "Each change becomes a keyframe at the playhead."
        addActionListener { setRecording(isSelected) }
    }
    private val target = JBLabel("Select a control")
    private val status = JBLabel().apply { foreground = JBColor.GRAY }
    private val ruler = Ruler()
    private var selection: TimelineSelection? = null
    private val added = linkedSetOf<String>()
    private data class Draft(val value: String, val duration: Int)
    private val drafts = mutableMapOf<Int, MutableMap<String, Draft>>()
    private var updating = false
    private var playingFrom = 0L
    private var playingLength = 1000
    private val timer = Timer(70) {
        val elapsed = ((System.nanoTime() - playingFrom) / 1_000_000).coerceAtMost(playingLength.toLong()).toInt()
        seek(elapsed)
        if (elapsed >= playingLength) stop()
    }

    init {
        border = JBUI.Borders.empty(5, 8)
        preferredSize = Dimension(0, JBUI.scale(156))
        val toolbar = JPanel(FlowLayout(FlowLayout.LEFT, JBUI.scale(5), JBUI.scale(2))).apply {
            add(target)
            add(property)
            add(addTrack)
            add(JBLabel("Duration (ms)").apply { labelFor = duration })
            add(duration)
            add(JBLabel("Time (ms)").apply { labelFor = time })
            add(time)
            add(holdValues)
        }
        val actions = JPanel(FlowLayout(FlowLayout.LEFT, JBUI.scale(5), JBUI.scale(2))).apply {
            add(JBLabel("Value").apply { labelFor = value })
            add(value)
            add(record)
            add(recordTransforms)
            add(resetTransform)
            add(remove)
            add(curve)
            add(play)
            add(reset)
            add(status)
        }
        add(toolbar, BorderLayout.NORTH)
        add(ruler, BorderLayout.CENTER)
        add(actions, BorderLayout.SOUTH)
        configureSpinner(duration)
        configureSpinner(time)
        property.addActionListener { if (!updating) refreshTrack() }
        addTrack.addActionListener {
            val current = selection ?: return@addActionListener
            TimelineTrackDialog(project, current.properties, trackNames()).choose()?.let { selectTrack(it.attribute) }
        }
        time.addChangeListener {
            if (!updating) {
                refreshTrack()
                preview()
            }
        }
        duration.addChangeListener {
            if (!updating) {
                val name = currentProperty()
                if (name != null && descriptor(name)?.editable == true) {
                    val pending = draftsAtTime()
                    pending[name] = Draft(pending[name]?.value ?: value.text, currentDuration())
                    updateEnabled()
                }
            }
            ruler.repaint()
        }
        record.addActionListener { setFrame() }
        remove.addActionListener { deleteKeyframe() }
        curve.addActionListener {
            val track = track() ?: return@addActionListener
            val endpoint = selectedSegment(track)?.second
            val result = TimelineCurveDialog(project, if (endpoint == null) track.curve else endpoint.curve)
                .choose() ?: return@addActionListener
            val updated = if (endpoint == null) track.copy(curve = result.curve) else
                track.copy(keys = track.keys.map { if (it == endpoint) it.copy(curve = result.curve) else it })
            submit(mapOf(track.property to updated))
        }
        play.addActionListener {
            if (timer.isRunning) {
                stop()
            } else {
                playingLength = selection?.tracks?.maxOfOrNull { it.duration } ?: return@addActionListener
                playingFrom = System.nanoTime()
                play.text = "Stop"
                timer.start()
                seek(0)
            }
        }
        reset.addActionListener {
            stop()
            drafts.remove(currentTime())
            status.text = ""
            refreshTrack()
            onSeek(null, emptyMap(), false)
        }
        updateEnabled()
    }

    fun present(next: TimelineSelection?) {
        if (selection == next) return
        val old = selection
        val changed = old?.document !== next?.document || old?.start != next?.start
        val selectedProperty = currentProperty()
        selection = next
        target.text = next?.name ?: "Select a control"
        // Recording stays armed while you select other controls in the same file.
        if (recordTransforms.isSelected && next != null && next.document !== armedDocument) stopRecording()
        if (changed) {
            stop()
            added.clear()
            drafts.clear()
            status.text = ""
            updating = true
            time.value = 0
            updating = false
        }
        if (changed || old?.tracks != next?.tracks ||
            old?.properties.isNullOrEmpty() && next?.properties?.isNotEmpty() == true) {
            rebuildTracks(if (changed) null else selectedProperty)
            refreshTrack()
        }
        updateEnabled()
    }

    fun stopRecording() {
        if (recordTransforms.isSelected) setRecording(false)
    }

    private fun setRecording(enabled: Boolean) {
        recordTransforms.isSelected = enabled
        recordTransforms.text = if (enabled) "● Recording" else "Record"
        recordTransforms.foreground = if (enabled) JBColor.RED else null
        armedDocument = if (enabled) selection?.document else null
        status.text = if (enabled) "Set a time, then change properties or drag on the canvas." else ""
        onRecordTransforms(enabled)
        preview()
    }

    fun selectTrack(name: String, raw: String? = null) {
        val descriptor = descriptor(name)?.takeIf(TimelineProperty::editable) ?: return
        if (selection?.editable != true) return
        added.add(name)
        rebuildTracks(name)
        refreshTrack()
        raw?.let(descriptor::normalize)?.let {
            value.present(descriptor, it)
            stageValue()
        }
        value.focusInput()
    }

    private fun trackNames(): Set<String> = selection?.tracks.orEmpty().map { it.property }.toSet() + added

    private fun rebuildTracks(preferred: String?) {
        updating = true
        try {
            val names = trackNames()
            property.model = DefaultComboBoxModel(names.toTypedArray())
            if (preferred in names) property.selectedItem = preferred
        } finally {
            updating = false
        }
    }

    private fun descriptor(name: String?) = selection?.properties?.firstOrNull { it.attribute == name }
    private fun currentProperty() = property.selectedItem as? String
    private fun track(name: String? = currentProperty()) = selection?.tracks?.firstOrNull { it.property == name }
    private fun selectedSegment(track: AnimationTrack) =
        track.keys.zipWithNext().firstOrNull { (left, right) -> currentTime() > left.time && currentTime() <= right.time }

    private fun currentTime() = time.value as Int
    private fun currentDuration() = duration.value as Int

    private fun refreshTrack() {
        updating = true
        duration.value = drafts[currentTime()]?.get(currentProperty())?.duration ?: track()?.duration
            ?: maxOf(1000, currentTime(), selection?.tracks?.maxOfOrNull { it.duration } ?: 0)
        updating = false
        updateFrame()
        updateEnabled()
    }

    private fun updateFrame() {
        val descriptor = descriptor(currentProperty())
        val text = drafts[currentTime()]?.get(currentProperty())?.value ?: descriptor?.let {
            // An exact key time shows the saved key value, even if easing remaps playback time.
            track()?.keys?.firstOrNull { key -> key.time == currentTime() }?.value
                ?: track()?.previewValue(currentTime(), it, holdingKeyedValues()) ?: it.initial
        }
        value.present(descriptor, text.orEmpty())
        ruler.repaint()
        updateEnabled()
    }

    private fun updateEnabled() {
        val selected = currentProperty() != null
        val editable = selected && descriptor(currentProperty())?.editable == true && selection?.editable == true
        val hasTrack = track() != null
        property.isEnabled = selected
        addTrack.isEnabled = selection?.editable == true && selection?.properties?.isNotEmpty() == true
        duration.isEnabled = editable
        time.isEnabled = selection != null
        holdValues.isEnabled = selection?.tracks?.isNotEmpty() == true
        value.enableInput(editable)
        recordTransforms.isEnabled = recordTransforms.isSelected || selection?.editable == true
        resetTransform.isEnabled = selection?.let { it.canvasChild && it.editable } == true
        val count = drafts[currentTime()]?.size ?: 0
        record.text = if (count > 1) "Set $count Keyframes" else "Set Keyframe"
        record.isEnabled = editable || count > 0 && selection?.editable == true
        remove.isEnabled = editable && track()?.keys?.any { it.time == currentTime() } == true
        curve.isEnabled = editable && hasTrack && descriptor(currentProperty())?.discrete == false
        play.isEnabled = selection?.tracks?.isNotEmpty() == true
        val activeTrack = track()
        val segment = activeTrack?.let(::selectedSegment)
        val custom = if (segment == null) activeTrack?.curve != null else segment.second.curve != null
        val scope = if (segment == null) "Track" else "Segment"
        curve.text = if (custom) "$scope Curve: Custom…" else "$scope Easing…"
        curve.toolTipText = segment?.let { (left, right) ->
            "Edit the curve from ${left.time} ms to ${right.time} ms"
        } ?: "Edit easing across the whole track"
        reset.text = if (count > 0) "Discard Draft" else "Show Base Values"
        reset.toolTipText = if (count > 0) "Discard unsaved values at this time and show base values on the canvas"
            else "Stop playback and show the control's values before timeline sampling"
        reset.isEnabled = play.isEnabled || count > 0
        if (selection?.editable == false) status.text = "Edit this animation in AXAML."
        else if (status.text == "Edit this animation in AXAML.") status.text = ""
    }

    private fun draftsAtTime() = drafts.getOrPut(currentTime()) { linkedMapOf() }

    private fun deleteKeyframe() {
        if (!remove.isEnabled) return
        val track = track() ?: return
        val keys = track.keys.filterNot { it.time == currentTime() }
        if (keys.size != track.keys.size && submit(mapOf(track.property to track.copy(keys = keys).takeIf { keys.isNotEmpty() }))) {
            draftsAtTime().remove(track.property)
            refreshTrack()
            preview()
        }
    }

    private fun stageValue() {
        val name = currentProperty() ?: return
        if (selection?.editable != true) return
        val descriptor = descriptor(name)?.takeIf(TimelineProperty::editable) ?: return
        val normalized = descriptor.normalize(value.text)
        if (normalized == null) {
            status.text = "Enter a valid $name value. ${descriptor.hint}."
            return
        }
        stop()
        status.text = ""
        draftsAtTime()[name] = Draft(normalized, currentDuration())
        updateEnabled()
        preview()
    }

    private fun configureSpinner(spinner: JSpinner) {
        val field = (spinner.editor as JSpinner.DefaultEditor).textField
        field.columns = 6
        field.focusLostBehavior = javax.swing.JFormattedTextField.PERSIST
        fun apply() {
            if (updating || !spinner.isEnabled) return
            try {
                spinner.commitEdit()
                status.text = ""
            } catch (_: java.text.ParseException) {
                status.text = "Enter a valid time and duration."
            }
        }
        field.inputMap.put(javax.swing.KeyStroke.getKeyStroke(java.awt.event.KeyEvent.VK_ENTER, 0), "applyTimelineNumber")
        field.actionMap.put("applyTimelineNumber", object : javax.swing.AbstractAction() {
            override fun actionPerformed(event: java.awt.event.ActionEvent) = apply()
        })
        field.addFocusListener(object : java.awt.event.FocusAdapter() {
            override fun focusLost(event: java.awt.event.FocusEvent) {
                if (!event.isTemporary) apply()
            }
        })
    }

    private fun setFrame() {
        val item = currentProperty()
        val frameBeforeCommit = currentTime()
        val raw = value.text
        try {
            updating = true
            time.commitEdit()
            duration.commitEdit()
        } catch (_: java.text.ParseException) {
            status.text = "Enter a valid time and duration."
            return
        } finally {
            updating = false
        }
        val pending = draftsAtTime().toMutableMap()
        if (item != null && (pending.isEmpty() || pending.containsKey(item) || currentTime() != frameBeforeCommit)) {
            pending[item] = Draft(raw, currentDuration())
        }
        if (pending.isEmpty()) return
        val changes = linkedMapOf<String, AnimationTrack>()
        for ((name, draft) in pending) {
            val descriptor = descriptor(name) ?: return
            val normalized = descriptor.normalize(draft.value)
            if (normalized == null) {
                status.text = "$name requires ${descriptor.hint.lowercase()}."
                return
            }
            val existing = track(name)
            val keys = (existing?.keys.orEmpty().filterNot { it.time == currentTime() } +
                AnimationKey(currentTime(), normalized, existing?.keys?.firstOrNull { it.time == currentTime() }?.curve)).sortedBy { it.time }
            if (keys.last().time > draft.duration) {
                status.text = "$name duration must reach its last keyframe."
                return
            }
            changes[name] = AnimationTrack(name, draft.duration, existing?.curve, keys)
        }
        if (submit(changes)) {
            drafts.remove(currentTime())
            updateEnabled()
            preview()
        }
    }

    private fun submit(changes: Map<String, AnimationTrack?>): Boolean {
        stop()
        val accepted = onTracksChanged(changes)
        status.text = if (accepted) "" else "The selected control or its preview changed."
        return accepted
    }

    private fun holdingKeyedValues() = (recordTransforms.isSelected || holdValues.isSelected) && !timer.isRunning

    private fun preview() {
        val overrides = drafts[currentTime()].orEmpty().mapNotNull { (name, draft) ->
            descriptor(name)?.normalize(draft.value)?.let { name to it }
        }.toMap()
        onSeek(currentTime(), overrides, holdingKeyedValues())
    }

    private fun seek(millis: Int) {
        if (time.value != millis) time.value = millis
        else preview()
    }

    private fun stop() {
        timer.stop()
        play.text = "Play"
    }

    private inner class Ruler : JComponent() {
        private val inset get() = JBUI.scale(36)
        private val span get() = (width - 2 * inset).coerceAtLeast(1)

        init {
            preferredSize = Dimension(0, JBUI.scale(82))
            isFocusable = true
            toolTipText = "Click near a keyframe to select it, then press Delete to remove it."
            inputMap.put(javax.swing.KeyStroke.getKeyStroke(java.awt.event.KeyEvent.VK_DELETE, 0), "deleteKeyframe")
            actionMap.put("deleteKeyframe", object : javax.swing.AbstractAction() {
                override fun actionPerformed(event: java.awt.event.ActionEvent) = deleteKeyframe()
            })
            val mouse = object : MouseAdapter() {
                override fun mousePressed(event: MouseEvent) {
                    requestFocusInWindow()
                    val key = track()?.keys?.minByOrNull { kotlin.math.abs(xAt(it.time) - event.x) }
                    if (key != null && kotlin.math.abs(xAt(key.time) - event.x) <= JBUI.scale(10)) {
                        stop()
                        seek(key.time)
                    } else scrub(event)
                }
                override fun mouseDragged(event: MouseEvent) = scrub(event)
                private fun scrub(event: MouseEvent) {
                    if (!time.isEnabled) return
                    stop()
                    seek(((event.x - inset).toDouble() / span).coerceIn(0.0, 1.0).let {
                        (it * rulerDuration()).roundToInt()
                    })
                }
            }
            addMouseListener(mouse)
            addMouseMotionListener(mouse)
        }

        private fun xAt(millis: Int): Int =
            inset + (span * millis.toDouble() / rulerDuration()).roundToInt().coerceIn(0, span)

        private fun rulerDuration() = maxOf(currentDuration(), currentTime(),
            selection?.tracks?.maxOfOrNull { it.duration } ?: 0)

        private fun paintCurves(g: Graphics2D, track: AnimationTrack, top: Int, bottom: Int) {
            if (descriptor(track.property)?.discrete == true) return
            g.setRenderingHint(java.awt.RenderingHints.KEY_ANTIALIASING, java.awt.RenderingHints.VALUE_ANTIALIAS_ON)
            val stroke = g.stroke
            g.stroke = java.awt.BasicStroke(JBUI.scale(1.5f))
            for ((left, right) in track.keys.zipWithNext()) {
                val start = xAt(left.time).toDouble()
                val end = xAt(right.time).toDouble()
                if (start == end) continue
                val spline = right.curve
                val trackCurve = track.curve
                val path = java.awt.geom.Path2D.Double()
                path.moveTo(start, bottom.toDouble())
                if (spline != null) {
                    path.curveTo(start + (end - start) * spline.x1, bottom - (bottom - top) * spline.y1,
                        start + (end - start) * spline.x2, bottom - (bottom - top) * spline.y2, end, top.toDouble())
                } else if (trackCurve != null) {
                    val from = left.time.toDouble() / track.duration
                    val to = right.time.toDouble() / track.duration
                    val first = trackCurve.map(from)
                    val extent = trackCurve.map(to) - first
                    for (step in 1..20) {
                        val fraction = step / 20.0
                        val progress = if (extent <= 0) fraction else
                            (trackCurve.map(from + (to - from) * fraction) - first) / extent
                        path.lineTo(start + (end - start) * fraction, bottom - (bottom - top) * progress)
                    }
                } else {
                    path.lineTo(end, top.toDouble())
                }
                g.color = if (spline != null || trackCurve != null) JBColor(0x8752C0, 0xBA8AF5) else JBColor.GRAY
                g.draw(path)
            }
            g.stroke = stroke
        }

        override fun paintComponent(graphics: Graphics) {
            val g = graphics.create() as Graphics2D
            try {
                val baseline = JBUI.scale(28)
                g.font = JBUI.Fonts.smallFont()
                g.color = JBColor.GRAY
                g.drawLine(inset, baseline, inset + span, baseline)
                for (tick in 0..4) {
                    val x = inset + span * tick / 4
                    val at = rulerDuration().toLong() * tick / 4
                    val text = "${at} ms"
                    g.drawLine(x, baseline - 5, x, baseline)
                    g.drawString(text, x - g.fontMetrics.stringWidth(text) / 2, baseline - 8)
                }
                val graphTop = baseline + JBUI.scale(10)
                val graphBottom = minOf(height - JBUI.scale(3), baseline + JBUI.scale(43))
                track()?.takeIf { graphBottom > graphTop }?.let { paintCurves(g, it, graphTop, graphBottom) }
                g.color = JBColor(0x2764D6, 0x6296FF)
                for (key in track()?.keys.orEmpty()) {
                    val x = xAt(key.time)
                    val radius = JBUI.scale(5)
                    val diamond = Polygon(intArrayOf(x - radius, x, x + radius, x),
                        intArrayOf(baseline, baseline - radius, baseline, baseline + radius), 4)
                    g.fill(diamond)
                    if (key.time == currentTime()) {
                        g.color = JBColor(0xA44812, 0xFFAD66)
                        g.draw(diamond)
                        g.color = JBColor(0x2764D6, 0x6296FF)
                    }
                }
                if (selection != null) {
                    val x = xAt(currentTime())
                    g.color = JBColor(0xA44812, 0xFFAD66)
                    g.drawLine(x, baseline - 6, x, maxOf(baseline + JBUI.scale(16), graphBottom))
                }
            } finally {
                g.dispose()
            }
        }
    }
}
