package com.avaloniastudio.ui

import com.avaloniastudio.StyleToken
import com.avaloniastudio.editing.DesignProperty
import com.avaloniastudio.editing.PropertyFormat
import com.avaloniastudio.editing.PropertyGroup
import com.intellij.ui.JBColor
import com.intellij.ui.ColorChooserService
import com.avaloniastudio.editing.BindingExpression
import com.avaloniastudio.editing.thicknessEdges
import com.intellij.openapi.ui.ComboBox
import com.intellij.ui.components.JBCheckBox
import com.intellij.ui.components.JBLabel
import com.intellij.ui.components.JBScrollPane
import com.intellij.ui.components.JBTextField
import com.intellij.ui.components.JBTextArea
import com.intellij.util.ui.JBUI
import java.awt.BorderLayout
import java.awt.Dimension
import java.awt.Font
import java.awt.Color
import java.awt.GridBagConstraints
import java.awt.GridBagLayout
import java.awt.GridLayout
import javax.swing.BoxLayout
import javax.swing.JPanel
import javax.swing.JButton
import javax.swing.JMenuItem
import javax.swing.JPopupMenu
import javax.swing.JToggleButton
import javax.swing.SwingConstants
import javax.swing.JComponent
import javax.swing.JSeparator
import javax.swing.ScrollPaneConstants
import javax.swing.event.DocumentEvent
import javax.swing.event.DocumentListener

internal class PropertiesPanel(
    private val onCommit: (DesignProperty, String) -> Boolean,
    private val onAddStyleFile: () -> Unit,
    private val onInspectStyle: (DesignProperty) -> Unit,
    private val propertyOrigin: (DesignProperty) -> String,
    private val tokens: () -> List<StyleToken>,
    private val applyToken: (DesignProperty, StyleToken) -> Boolean,
    private val editToken: (StyleToken) -> Unit,
    private val createToken: () -> Unit,
    private val onBindEvent: () -> Unit,
    private val onBindProperty: (DesignProperty) -> Unit,
    private val onSetDataContext: () -> Unit,
    private val onReset: (DesignProperty) -> Boolean,
    private val onEditGridTracks: () -> Unit,
    private val onEditLiteralItems: () -> Unit,
    private val onPreviewTab: () -> Unit,
    private val canAddTrack: (String) -> Boolean,
    private val onAddTrack: (String, String?) -> Unit,
) : JPanel(BorderLayout()) {
    private val form = JPanel().apply {
        layout = BoxLayout(this, BoxLayout.Y_AXIS)
        border = JBUI.Borders.empty(0, 10, 8, 10)
    }
    private val tokenFlavor = java.awt.datatransfer.DataFlavor(
        java.awt.datatransfer.DataFlavor.javaJVMLocalObjectMimeType + ";class=" + StyleToken::class.java.name,
        "Avalonia design token", StyleToken::class.java.classLoader,
    )
    private val tokenList = javax.swing.JList<StyleToken>().apply {
        visibleRowCount = 4
        dragEnabled = true
        selectionMode = javax.swing.ListSelectionModel.SINGLE_SELECTION
        transferHandler = object : javax.swing.TransferHandler() {
            override fun getSourceActions(component: JComponent) = COPY
            override fun createTransferable(component: JComponent): java.awt.datatransfer.Transferable? {
                val token = selectedValue ?: return null
                return object : java.awt.datatransfer.Transferable {
                    override fun getTransferDataFlavors() = arrayOf(tokenFlavor)
                    override fun isDataFlavorSupported(flavor: java.awt.datatransfer.DataFlavor) = flavor == tokenFlavor
                    override fun getTransferData(flavor: java.awt.datatransfer.DataFlavor): Any {
                        if (!isDataFlavorSupported(flavor)) throw java.awt.datatransfer.UnsupportedFlavorException(flavor)
                        return token
                    }
                }
            }
        }
    }
    private val tokenShelf = JPanel(BorderLayout()).apply {
        isVisible = false
        add(JBScrollPane(tokenList), BorderLayout.CENTER)
        add(JPanel(java.awt.FlowLayout(java.awt.FlowLayout.LEADING)).apply {
            add(JButton("New Brush…").apply { addActionListener { createToken(); refreshTokens() } })
            add(JButton("Edit…").apply { addActionListener { tokenList.selectedValue?.let(editToken); refreshTokens() } })
        }, BorderLayout.SOUTH)
    }

    private fun refreshTokens() {
        tokenList.setListData(tokens().toTypedArray())
    }

    private val heading = JBLabel().apply {
        font = JBUI.Fonts.label().deriveFont(Font.BOLD)
        border = JBUI.Borders.empty(10, 12)
        isVisible = false
    }
    private val allProperties = JBCheckBox("All properties").apply {
        toolTipText = "Show the full property list reported by Avalonia, including read-only values."
        addActionListener { rebuildForm() }
    }
    private val search = JBTextField().apply {
        emptyText.text = "Search properties"
        accessibleContext.accessibleName = "Search Avalonia properties"
    }
    private val message = JBTextArea().apply {
        isEditable = false
        isFocusable = false
        isOpaque = false
        lineWrap = true
        wrapStyleWord = true
        font = JBUI.Fonts.label()
        foreground = JBColor.RED
        border = JBUI.Borders.empty(6, 10)
        isVisible = false
    }
    private var shownKind: String? = null
    private var shownProperties = emptyList<DesignProperty>()
    private var shownEvents = false
    private var shownSubject: Any? = null
    private val expansionByType = mutableMapOf<Pair<String, String>, Boolean>()
    /** Updates a built editor with a new value from the document, without rebuilding the form. */
    private val refreshers = mutableMapOf<String, (DesignProperty) -> Unit>()
    private val liveTimers = mutableListOf<javax.swing.Timer>()
    /** True while the panel writes values into editors, so their listeners don't commit them back. */
    private var refreshing = false

    init {
        preferredSize = Dimension(JBUI.scale(250), 0)
        val surface = JPanel(BorderLayout()).apply { add(form, BorderLayout.NORTH) }
        add(JPanel(BorderLayout()).apply {
            add(JPanel(BorderLayout()).apply {
                add(heading, BorderLayout.CENTER)
                add(JToggleButton("Tokens").apply {
                    addActionListener {
                        if (isSelected) refreshTokens()
                        tokenShelf.isVisible = isSelected
                    }
                }, BorderLayout.EAST)
            }, BorderLayout.NORTH)
            add(JPanel(BorderLayout()).apply {
                border = JBUI.Borders.empty(0, 10, 6, 10)
                add(JPanel(BorderLayout(JBUI.scale(4), 0)).apply {
                    add(search, BorderLayout.CENTER)
                    add(allProperties, BorderLayout.EAST)
                }, BorderLayout.NORTH)
                add(tokenShelf, BorderLayout.CENTER)
            }, BorderLayout.CENTER)
        }, BorderLayout.NORTH)
        add(JBScrollPane(surface).apply {
            border = JBUI.Borders.empty()
            horizontalScrollBarPolicy = ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER
        }, BorderLayout.CENTER)
        add(message, BorderLayout.SOUTH)
        search.document.addDocumentListener(object : DocumentListener {
            override fun insertUpdate(event: DocumentEvent) = rebuildForm()
            override fun removeUpdate(event: DocumentEvent) = rebuildForm()
            override fun changedUpdate(event: DocumentEvent) = rebuildForm()
        })
        rebuildForm()
    }

    fun present(kind: String?, properties: List<DesignProperty>, canBindEvents: Boolean, subject: Any? = null) {
        if (shownKind == kind && shownEvents == canBindEvents && shownSubject == subject) {
            if (shownProperties == properties) return
            val visible = { list: List<DesignProperty> ->
                if (allProperties.isSelected || search.text.isNotBlank()) list else list.filterNot { it.extended }
            }
            // Same editors: write the new values in place so a field being typed in keeps focus and caret.
            if (visible(shownProperties).map(::editorShape) == visible(properties).map(::editorShape)) {
                val previous = shownProperties.associateBy { it.name }
                shownProperties = properties
                refreshing = true
                try {
                    for (property in properties) {
                        if (previous[property.name]?.value != property.value) refreshers[property.name]?.invoke(property)
                    }
                } finally {
                    refreshing = false
                }
                return
            }
        }
        shownKind = kind
        shownProperties = properties
        shownEvents = canBindEvents
        shownSubject = subject
        rebuildForm()
    }

    /** Everything that decides which editor a property gets. Value changes alone keep the editor. */
    private fun editorShape(property: DesignProperty): List<Any?> = listOf(
        property.name, property.format, property.editable, property.group, property.declaredBy, property.bindable,
        property.choices, property.extended, property.limits, BindingExpression.isBinding(property.value),
        property.editable && property.value in property.choices,
        property.format == PropertyFormat.BOOLEAN && (property.value.equals("true", true) || property.value.equals("false", true)),
        (property.format == PropertyFormat.THICKNESS || property.format == PropertyFormat.PADDING) &&
            thicknessEdges(property.value) != null,
        property.value.toIntOrNull() != null && property.name in setOf("Grid.RowSpan", "Grid.ColumnSpan"),
    )

    private fun current(property: DesignProperty): DesignProperty =
        shownProperties.firstOrNull { it.name == property.name } ?: property

    /** Commits after typing pauses or when the field loses focus. Returns a function that cancels the pending commit. */
    private fun liveCommit(field: javax.swing.text.JTextComponent, commit: () -> Unit): () -> Unit {
        val timer = javax.swing.Timer(LIVE_DELAY_MS) { commit() }.apply { isRepeats = false }
        liveTimers += timer
        field.document.addDocumentListener(object : DocumentListener {
            override fun insertUpdate(event: DocumentEvent) = changed()
            override fun removeUpdate(event: DocumentEvent) = changed()
            override fun changedUpdate(event: DocumentEvent) = changed()
            private fun changed() {
                if (!refreshing) timer.restart()
            }
        })
        field.addFocusListener(object : java.awt.event.FocusAdapter() {
            override fun focusLost(event: java.awt.event.FocusEvent) {
                if (!event.isTemporary && timer.isRunning) {
                    timer.stop()
                    commit()
                }
            }
        })
        return { timer.stop() }
    }

    private fun rebuildForm() {
        liveTimers.forEach { it.stop() }
        liveTimers.clear()
        refreshers.clear()
        val kind = shownKind
        val query = search.text.trim()
        val properties = shownProperties.filter {
            (!it.extended || allProperties.isSelected || query.isNotEmpty()) &&
                (it.name.contains(query, ignoreCase = true) || label(it.name).contains(query, ignoreCase = true) ||
                    it.declaredBy?.contains(query, ignoreCase = true) == true)
        }
        heading.text = kind.orEmpty()
        heading.isVisible = kind != null
        form.removeAll()
        showMessage("")
        if (query.isEmpty()) {
            form.add(JBLabel("Styles").apply { border = JBUI.Borders.empty(8, 0, 3, 0) })
            form.add(JButton("Add Style File…").apply {
                alignmentX = LEFT_ALIGNMENT
                addActionListener { onAddStyleFile() }
            })
        }
        if (kind == null) {
            showEmpty()
        } else {
            val showDataContext = shownProperties.any { it.group == PropertyGroup.IDENTITY } &&
                (query.isEmpty() || "data context datacontext".contains(query, ignoreCase = true))
            if (showDataContext) {
                form.add(JButton("Data Context…").apply {
                    alignmentX = LEFT_ALIGNMENT
                    addActionListener { onSetDataContext() }
                })
            }
            val metrics = getFontMetrics(JBUI.Fonts.label())
            val labelWidth = properties.maxOfOrNull { metrics.stringWidth(label(it.name)) } ?: 0
            val type = kind.substringBefore(' ')
            val sections = properties.sortedBy { it.group }.groupBy { it.declaredBy ?: type }
            val defaultSection = sections.entries.lastOrNull { (_, fields) ->
                fields.any { !it.extended && it.group >= PropertyGroup.CONTENT }
            }?.key ?: sections.keys.firstOrNull()
            for ((owner, fields) in sections) {
                val key = type to owner
                form.add(section(owner, fields, labelWidth,
                    query.isNotEmpty() || (expansionByType[key] ?: (owner == defaultSection || owner == PropertyGroup.LAYOUT.owner || owner == PropertyGroup.IDENTITY.owner))) {
                    if (query.isEmpty()) expansionByType[key] = it
                })
            }
            if (!showDataContext && properties.isEmpty() && query.isNotEmpty()) form.add(JBLabel("No matching properties."))
            if (shownProperties.any { it.group == PropertyGroup.GRID_SIZE } &&
                (query.isEmpty() || "grid tracks".contains(query, ignoreCase = true))) {
                form.add(JButton("Edit Grid Tracks…").apply {
                    alignmentX = LEFT_ALIGNMENT
                    addActionListener { onEditGridTracks() }
                })
            }
            if (shownEvents && (query.isEmpty() || "event handlers".contains(query, ignoreCase = true))) {
                form.add(JButton("Event Handlers…").apply {
                    alignmentX = LEFT_ALIGNMENT
                    addActionListener { onBindEvent() }
                })
            }
            if (type in setOf("ComboBox", "ListBox") && (query.isEmpty() || "edit items".contains(query, ignoreCase = true))) {
                form.add(JButton("Edit Items…").apply {
                    alignmentX = LEFT_ALIGNMENT
                    addActionListener { onEditLiteralItems() }
                })
            }
            if (type == "TabItem" && (query.isEmpty() || "preview this tab".contains(query, ignoreCase = true))) {
                form.add(JButton("Preview This Tab").apply {
                    alignmentX = LEFT_ALIGNMENT
                    addActionListener { onPreviewTab() }
                })
            }
        }
        revalidate()
        repaint()
    }

    private fun showEmpty() {
        form.add(JBLabel("Select a control to view its properties.").apply {
            foreground = JBColor.GRAY
            border = JBUI.Borders.empty(12, 2)
        })
    }

    private fun section(
        owner: String, fields: List<DesignProperty>, labelWidth: Int,
        expanded: Boolean, onToggle: (Boolean) -> Unit,
    ): JComponent {
        val rows = JPanel(GridBagLayout())
        fields.forEachIndexed { index, property ->
            val editor = propertyEditor(property)
            if (property.bindable) {
                val drop = object : javax.swing.TransferHandler() {
                    override fun canImport(support: TransferSupport): Boolean =
                        support.isDrop && support.isDataFlavorSupported(tokenFlavor)

                    override fun importData(support: TransferSupport): Boolean {
                        if (!canImport(support)) return false
                        val token = support.transferable.getTransferData(tokenFlavor) as StyleToken
                        return applyToken(property, token)
                    }
                }
                fun installDrop(component: java.awt.Component) {
                    if (component is javax.swing.text.JTextComponent) {
                        val original = component.transferHandler
                        component.transferHandler = object : javax.swing.TransferHandler() {
                            override fun canImport(support: TransferSupport) =
                                drop.canImport(support) || original?.canImport(support) == true
                            override fun importData(support: TransferSupport) =
                                if (drop.canImport(support)) drop.importData(support) else original?.importData(support) == true
                            override fun getSourceActions(c: JComponent) = original?.getSourceActions(c) ?: NONE
                            override fun exportToClipboard(c: JComponent, clip: java.awt.datatransfer.Clipboard, action: Int) {
                                original?.exportToClipboard(c, clip, action)
                            }
                            override fun exportAsDrag(c: JComponent, e: java.awt.event.InputEvent, action: Int) {
                                original?.exportAsDrag(c, e, action)
                            }
                        }
                    } else if (component is java.awt.Container) component.components.forEach(::installDrop)
                }
                if (editor !is javax.swing.text.JTextComponent) editor.transferHandler = drop
                installDrop(editor)
            }
            rows.add(JBLabel(label(property.name)).apply {
                labelFor = editor
                toolTipText = property.name
                preferredSize = Dimension(labelWidth, preferredSize.height)
            }, GridBagConstraints().apply {
                gridx = 0
                gridy = index
                anchor = GridBagConstraints.LINE_START
                insets = JBUI.insets(2, 0, 2, 8)
            })
            rows.add(withPropertyActions(property, editor), GridBagConstraints().apply {
                gridx = 1
                gridy = index
                weightx = 1.0
                fill = GridBagConstraints.HORIZONTAL
                insets = JBUI.insets(2, 0)
            })
        }
        rows.isVisible = expanded
        rows.border = JBUI.Borders.emptyBottom(6)
        val header = JToggleButton().apply {
            isSelected = expanded
            horizontalAlignment = SwingConstants.LEFT
            font = JBUI.Fonts.label().deriveFont(Font.BOLD)
            isContentAreaFilled = false
            border = JBUI.Borders.empty(7, 0)
            accessibleContext.accessibleName = owner
            fun updateLabel() {
                text = (if (isSelected) "▾  " else "▸  ") + owner
            }
            updateLabel()
            addActionListener {
                rows.isVisible = isSelected
                updateLabel()
                onToggle(isSelected)
                form.revalidate()
                form.repaint()
            }
        }
        return object : JPanel(BorderLayout()) {
            override fun getMaximumSize(): Dimension = Dimension(Int.MAX_VALUE, preferredSize.height)
        }.apply {
            alignmentX = LEFT_ALIGNMENT
            add(JPanel(BorderLayout()).apply {
                add(JSeparator(), BorderLayout.NORTH)
                add(header, BorderLayout.CENTER)
            }, BorderLayout.NORTH)
            add(rows, BorderLayout.CENTER)
        }
    }

    private fun withPropertyActions(property: DesignProperty, input: JComponent): JComponent {
        val hasBinding = BindingExpression.isBinding(property.value)
        val actions = JButton(if (hasBinding) "ƒx" else "⋯").apply {
            margin = JBUI.insets(0, 4)
            toolTipText = "${property.name} actions"
            accessibleContext.accessibleName = toolTipText
            addActionListener {
                val button = this
                val property = current(property)
                JPopupMenu().apply {
                    add(JMenuItem(propertyOrigin(property)).apply { isEnabled = false })
                    add(JMenuItem("Inspect Style Sources…").apply {
                        addActionListener { onInspectStyle(property) }
                    })
                    if (property.bindable) {
                        val menu = javax.swing.JMenu("Use Design Token")
                        for (token in tokens().distinctBy { it.key }) menu.add(JMenuItem(token.key).apply {
                            addActionListener { if (!applyToken(property, token)) showMessage("The token could not be applied.") }
                        })
                        menu.isEnabled = menu.itemCount > 0
                        add(menu)
                    }
                    if (property.bindable) add(JMenuItem(if (hasBinding) "Edit Binding…" else "Set Binding…").apply {
                        addActionListener { onBindProperty(property) }
                    })
                    if (property.locallySet && property.editable) add(JMenuItem("Reset Local Value").apply {
                        addActionListener {
                            showMessage(if (onReset(property)) "" else "The selected control changed.")
                        }
                    })
                    if (canAddTrack(property.name)) {
                        add(JMenuItem("Add to Timeline").apply {
                            addActionListener {
                                val text = (input as? JBTextField)?.text ?: property.value
                                onAddTrack(property.name, text.takeIf { it != property.value })
                            }
                        })
                    }
                    if (property.format == PropertyFormat.BRUSH && property.editable) {
                        add(JMenuItem("Choose Color…").apply {
                            addActionListener {
                                val color = ColorChooserService.getInstance()
                                    .showDialog(button, "Choose ${property.name}", readColor(property.value), true)
                                    ?: return@addActionListener
                                val value = if (color.alpha == 255) "#%06X".format(color.rgb and 0xffffff)
                                    else "#%08X".format(color.rgb)
                                showMessage(if (onCommit(property, value)) "" else "The selected control changed.")
                            }
                        })
                    }
                    show(button, 0, button.height)
                }
            }
        }
        return JPanel(BorderLayout(JBUI.scale(2), 0)).apply {
            add(input, BorderLayout.CENTER)
            add(actions, BorderLayout.EAST)
        }
    }

    private fun readColor(value: String): Color? {
        if (!value.startsWith('#')) return null
        val hex = value.drop(1).let { digits ->
            if (digits.length in 3..4) digits.map { "$it$it" }.joinToString("") else digits
        }
        return hex.toLongOrNull(16)?.let { Color(it.toInt(), hex.length == 8) }
    }

    private fun propertyEditor(property: DesignProperty): JComponent {
        val choices = property.choices
        if (property.editable && property.value in choices) {
            return ComboBox(choices.toTypedArray()).apply {
                selectedItem = property.value
                accessibleContext.accessibleName = property.name
                addActionListener {
                    if (refreshing) return@addActionListener
                    val value = selectedItem as String
                    showMessage(if (onCommit(property, value)) "" else "The selected control changed.")
                }
                refreshers[property.name] = { if (it.value in choices && selectedItem != it.value) selectedItem = it.value }
            }
        }
        if (property.editable && property.format == PropertyFormat.PADDING) {
            thicknessEdges(property.value)?.let { return paddingEditor(property, it) }
        }
        if (property.editable && property.name in setOf("Grid.RowSpan", "Grid.ColumnSpan")) {
            val range = property.limits
            if (range != null && !range.isEmpty() && property.value.toIntOrNull() != null) {
                val spinner = layoutSpinner(label(property.name), property.value, range)
                fun apply(live: Boolean) {
                    val value = spinner.layoutNumber()
                    showMessage(when {
                        value == null -> if (live) "" else "Enter a whole number from ${range.first} to ${range.last}."
                        value == current(property).value || onCommit(property, value) -> ""
                        else -> "The span could not be applied. Check the Grid and occupied cells."
                    })
                }
                val cancelLive = liveCommit(spinner.numberField) { apply(live = true) }
                spinner.numberField.addActionListener { cancelLive(); apply(live = false) }
                refreshers[property.name] = { updated ->
                    updated.value.toIntOrNull()?.takeIf { !spinner.numberField.isFocusOwner && it in range }
                        ?.let { spinner.value = it }
                }
                return spinner
            }
        }
        if (property.editable && property.format == PropertyFormat.THICKNESS) {
            thicknessEdges(property.value)?.let { return edgeEditor(property, it) }
        }
        if (property.format == PropertyFormat.BOOLEAN && property.editable &&
            (property.value.equals("true", true) || property.value.equals("false", true))) {
            return JBCheckBox("", property.value.equals("true", true)).apply {
                accessibleContext.accessibleName = label(property.name)
                addActionListener {
                    if (refreshing) return@addActionListener
                    val value = if (isSelected) "True" else "False"
                    if (!onCommit(property, value)) {
                        isSelected = !isSelected
                        showMessage("The selected control changed.")
                    } else {
                        showMessage("")
                    }
                }
                refreshers[property.name] = { isSelected = it.value.equals("true", true) }
            }
        }
        return JBTextField(property.value, 5).apply {
            minimumSize = Dimension(JBUI.scale(40), preferredSize.height)
            isEditable = property.editable
            toolTipText = when {
                !isEditable -> "Edit ${property.name} in AXAML"
                property.format == PropertyFormat.NAME -> "Use this name in bindings such as #NameInput.Text. Changes apply as you type."
                property.name == "Grid.Row" || property.name == "Grid.Column" ->
                    "Zero-based AXAML index. Changes apply as you type."
                property.format == PropertyFormat.CANVAS_OFFSET -> "Enter a position or Auto to clear the offset."
                else -> "Changes to ${property.name} apply as you type"
            }
            val field = this
            fun apply(live: Boolean) {
                if (!field.isEditable) return
                val value = if (property.format == PropertyFormat.TEXT) field.text else field.text.trim()
                // An empty name would drop the attribute mid-edit, so only Enter clears it.
                if (live && value.isEmpty() && property.format == PropertyFormat.NAME) return
                if (value == current(property).value) {
                    showMessage("")
                    return
                }
                showMessage(when {
                    !property.accepts(value) && property.format == PropertyFormat.NAME ->
                        "Start the name with a letter or underscore. Use only letters, digits, and underscores."
                    !property.accepts(value) -> property.limits?.let { range ->
                        if (range.isEmpty()) "Adjust the grid position or span in AXAML."
                        else "Enter ${range.first}–${range.last} for ${label(property.name).lowercase()}."
                    } ?: "Enter a valid ${label(property.name).lowercase()} value."
                    !onCommit(property, value) -> "The selected control changed."
                    else -> ""
                })
            }
            if (property.editable) {
                val cancelLive = liveCommit(this) { apply(live = true) }
                addActionListener {
                    cancelLive()
                    apply(live = false)
                }
            }
            refreshers[property.name] = { updated ->
                if (!field.isFocusOwner && field.text != updated.value) field.text = updated.value
            }
        }
    }

    private fun paddingEditor(property: DesignProperty, values: List<String>): JComponent {
        val names = listOf("Left", "Top", "Right", "Bottom")
        val fields = names.zip(values).map { (edge, value) -> layoutSpinner("Padding $edge", value) }
        return JPanel(GridLayout(2, 2, JBUI.scale(4), JBUI.scale(2))).apply {
            fun apply(live: Boolean) {
                val edited = fields.mapNotNull { it.layoutNumber() }
                val shown = thicknessEdges(current(property).value)?.map(String::toDouble)
                showMessage(when {
                    edited.size != fields.size -> if (live) "" else "Enter nonnegative numbers for all four padding edges."
                    edited.map(String::toDouble) == shown -> ""
                    onCommit(property, edited.joinToString(",")) -> ""
                    else -> "The selected control changed."
                })
            }
            fields.forEachIndexed { index, spinner ->
                val cancelLive = liveCommit(spinner.numberField) { apply(live = true) }
                spinner.numberField.addActionListener { cancelLive(); apply(live = false) }
                add(JPanel(BorderLayout(JBUI.scale(2), 0)).apply {
                    add(JBLabel(names[index].take(1)).apply { labelFor = spinner.numberField }, BorderLayout.WEST)
                    add(spinner, BorderLayout.CENTER)
                })
            }
            refreshers[property.name] = { updated ->
                val edges = thicknessEdges(updated.value)
                if (edges != null && fields.none { it.numberField.isFocusOwner }) {
                    fields.zip(edges).forEach { (spinner, edge) -> edge.toDoubleOrNull()?.let { spinner.value = it.coerceAtLeast(0.0) } }
                }
            }
        }
    }

    private fun edgeEditor(property: DesignProperty, values: List<String>): JComponent {
        val names = listOf("Left", "Top", "Right", "Bottom")
        val fields = names.zip(values).map { (edge, value) ->
            JBTextField(value, 3).apply {
                accessibleContext.accessibleName = "${property.name} $edge"
                toolTipText = "${property.name} $edge. Changes apply as you type."
            }
        }
        return JPanel(GridLayout(2, 2, JBUI.scale(4), JBUI.scale(2))).apply {
            fun apply(live: Boolean) {
                val value = fields.joinToString(",") { it.text.trim() }
                val shown = thicknessEdges(current(property).value)?.map(String::toDouble)
                showMessage(when {
                    !property.accepts(value) ->
                        if (live) "" else "Enter valid numbers for all four ${property.name.lowercase()} edges."
                    thicknessEdges(value)?.map(String::toDouble) == shown -> ""
                    !onCommit(property, value) -> "The selected control changed."
                    else -> ""
                })
            }
            fields.forEachIndexed { index, input ->
                val cancelLive = liveCommit(input) { apply(live = true) }
                input.addActionListener { cancelLive(); apply(live = false) }
                add(JPanel(BorderLayout(JBUI.scale(2), 0)).apply {
                    add(JBLabel(names[index].take(1)).apply { labelFor = input }, BorderLayout.WEST)
                    add(input, BorderLayout.CENTER)
                })
            }
            refreshers[property.name] = { updated ->
                val edges = thicknessEdges(updated.value)
                if (edges != null && fields.none { it.isFocusOwner }) fields.zip(edges).forEach { (field, edge) ->
                    if (field.text != edge) field.text = edge
                }
            }
        }
    }

    private fun showMessage(text: String) {
        message.text = text
        message.isVisible = text.isNotEmpty()
    }

    private fun label(name: String): String = when (name) {
        "IsEnabled" -> "Enabled"
        "IsChecked" -> "Checked"
        "Grid.RowSpan" -> "Row span"
        "Grid.ColumnSpan" -> "Column span"
        "HorizontalAlignment" -> "Horizontal"
        "VerticalAlignment" -> "Vertical"
        else -> name.substringAfterLast('.')
    }

    private companion object {
        const val LIVE_DELAY_MS = 250
    }
}
