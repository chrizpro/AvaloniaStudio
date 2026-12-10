package com.avaloniastudio

import com.avaloniastudio.editing.AxamlStartTag
import com.avaloniastudio.editing.AxamlInsertion
import com.avaloniastudio.editing.AxamlHierarchy
import com.avaloniastudio.editing.BindingExpression
import com.avaloniastudio.editing.BindingExpression.Mode
import com.avaloniastudio.editing.DataContextScope
import com.avaloniastudio.editing.DataContextType
import com.avaloniastudio.editing.createDataContextEdit
import com.avaloniastudio.editing.CanvasLayoutCommand
import com.avaloniastudio.editing.CanvasMove
import com.avaloniastudio.editing.LiteralItems
import com.avaloniastudio.editing.VisualStateMarkup
import com.avaloniastudio.editing.PaletteControl
import com.avaloniastudio.editing.canvasDropAt
import com.avaloniastudio.editing.dragMeasurements
import com.avaloniastudio.editing.guideCanvasMove
import com.avaloniastudio.editing.planCanvasBatch
import com.avaloniastudio.editing.planCanvasMove
import com.avaloniastudio.preview.DesignMoveLayout
import com.avaloniastudio.preview.DesignTarget
import com.avaloniastudio.preview.GridAxis
import com.avaloniastudio.preview.GridCell
import com.avaloniastudio.preview.GridFootprint
import com.avaloniastudio.preview.GridLayout
import com.avaloniastudio.preview.GridTrack
import com.avaloniastudio.preview.StateEasing
import com.avaloniastudio.preview.StateTransition
import com.avaloniastudio.preview.TimelineProperty
import com.avaloniastudio.preview.VisualState
import com.avaloniastudio.preview.VisualStates
import com.avaloniastudio.ui.installLayoutSelection
import com.avaloniastudio.ui.insertionPoint
import com.avaloniastudio.ui.siblingPlacement
import com.avaloniastudio.ui.layoutNumber
import com.avaloniastudio.ui.layoutSpinner
import com.avaloniastudio.ui.numberField
import java.awt.Point
import java.awt.event.MouseEvent
import java.awt.geom.Point2D
import java.awt.geom.Rectangle2D
import javax.swing.JTree
import javax.swing.SwingUtilities
import javax.swing.tree.DefaultMutableTreeNode
import javax.swing.tree.TreePath

/** Designer checks that do not require an open Rider window. */
object DesignerSmoke {
    @JvmStatic
    fun main(args: Array<String>) {
        val slot = Rectangle2D.Double(25.0, 15.0, 100.0, 80.0)
        val child = target("Button", 10, box(50.0, 27.0), slot = slot)
        val proposed = CanvasMove.Properties(mapOf("Margin" to "12,12,0,0"), child.bounds)
        val labels = dragMeasurements(child, proposed)
        check(labels.map { it.label } == listOf("Left gap 25 · Margin.Left 12", "Margin.Top 12"))
        check(labels[0].line?.x1 == 25.0 && labels[1].line?.y1 == 15.0)
        verifySnappingAndBatchAlignment()
        verifySourceEdits()
        verifyControlName()
        verifyBindingModesAndContext()
        verifyPhaseTwoLayout()
        verifyCanvasDrops()
        verifyHierarchyRoundTrip()
        verifyAssetImports()
        verifyTimelineHold()
        verifyVisualStates()
        verifyClipboard()
        SwingUtilities.invokeAndWait(::verifyLayoutTreeSelection)
        SwingUtilities.invokeAndWait(::verifyTreeDropSlots)
        verifySelectionTools()
        verifyMarginMode()
        SwingUtilities.invokeAndWait(::verifyNumericLayoutEditors)
        println("AvaloniaStudio designer smoke checks passed.")
    }

    private fun verifyClipboard() {
        val clipboard = com.avaloniastudio.editing.AxamlClipboard
        val source = "<StackPanel>\n    <Border Name=\"Card\" Grid.Row=\"1\">\n        <TextBlock Text=\"a > b\" />\n    </Border>\n</StackPanel>"
        val start = source.indexOf("<Border")
        val border = DesignTarget("Border", "Border", start, source.indexOf("</Border>"), false, box(0.0, 0.0), 1,
            parentStart = 0, directChild = true, canDelete = true)
        val copied = clipboard.copy(source, listOf(border))
        check(copied == "<Border Name=\"Card\" Grid.Row=\"1\">\n    <TextBlock Text=\"a > b\" />\n</Border>") { copied.toString() }
        check(clipboard.elements(copied!!) == listOf(copied))
        check(clipboard.elements("<A /><!-- note --><B></B>") == listOf("<A />", "<B></B>"))
        check(clipboard.elements("plain text") == null && clipboard.elements("<A>") == null && clipboard.elements("<A />x") == null)
        val used = mutableSetOf("Card", "Card2")
        check(clipboard.uniqueNames("<Border x:Name=\"Card\" Tag=\"{Binding ElementName=Card}\" />", used) ==
            "<Border x:Name=\"Card3\" Tag=\"{Binding ElementName=Card}\" />")
        val panel = DesignTarget("StackPanel", "StackPanel", 0, 0, false, box(0.0, 0.0), 0)
        check(clipboard.place(copied, panel, emptyList(), mutableSetOf())!!.startsWith("<Border Name=\"Card\">"))
        val axis = GridAxis(listOf(GridTrack(0.0, 40.0), GridTrack(40.0, 80.0)), 1, null)
        val grid = DesignTarget("Grid", "Grid", 0, 0, false, box(0.0, 0.0), 0,
            grid = GridLayout(axis, axis, listOf(GridFootprint(1, 0, 1, 1))))
        val placed = clipboard.place(copied, grid, emptyList(), mutableSetOf())!!
        check(placed.startsWith("<Border Name=\"Card\" Grid.Row=\"0\" Grid.Column=\"0\">")) { placed }
        val full = DesignTarget("Grid", "Grid", 0, 0, false, box(0.0, 0.0), 0, grid = GridLayout(
            GridAxis(listOf(GridTrack(0.0, 40.0)), 1, null), GridAxis(listOf(GridTrack(0.0, 40.0)), 1, null),
            listOf(GridFootprint(0, 0, 1, 1))))
        check(clipboard.place("<Button />", full, emptyList(), mutableSetOf()) == null)
        val canvas = DesignTarget("Canvas", "Canvas", 0, 0, false, box(0.0, 0.0), 0)
        val sibling = DesignTarget("Button", "Button", 5, 5, false, box(0.0, 0.0), 1, parentStart = 0,
            layoutValues = mapOf("Canvas.Left" to "10", "Canvas.Top" to "20"))
        check(clipboard.place("<Button Canvas.Left=\"10\" Canvas.Top=\"20\" />", canvas, listOf(sibling), mutableSetOf()) ==
            "<Button Canvas.Left=\"26\" Canvas.Top=\"36\" />")
        check(clipboard.indentTail("<A>\n  <B />\n</A>", "    ") == "<A>\n      <B />\n    </A>")
    }

    private fun verifyVisualStates() {
        val first = VisualState("Rest", mapOf("Opacity" to "1", "Canvas.Left" to "0"))
        val second = VisualState("Faded", mapOf("Opacity" to "0.4", "Canvas.Left" to "80"))
        val edge = StateTransition(first.name, second.name, 300, StateEasing.EASE_IN_OUT)
        val graph = VisualStates(listOf(first, second), listOf(edge))
        val properties = listOf(
            TimelineProperty("Opacity", "Visual", "Double", "number", "1", null),
            TimelineProperty("Canvas.Left", "Canvas", "Double", "number", "0", null),
        )
        check(graph.valid() && !graph.copy(transitions = listOf(edge, edge)).valid())
        check(graph.sample(edge, 0.0, properties) == first.values)
        check(graph.sample(edge, 1.0, properties) == second.values)
        check(kotlin.math.abs(graph.sample(edge, 0.5, properties).getValue("Opacity").toDouble() - 0.7) < 0.000001)
        check(graph.rename("Faded", "Dim").transitions.single().to == "Dim")
        check(graph.remove("Rest").transitions.isEmpty())

        val source = """<Border x:Name="Card" />"""
        val control = target("Border", 0, box(0.0, 0.0)).copy(empty = true)
        val tag = checkNotNull(AxamlStartTag.read(source, 0, control.name))
        val edit = checkNotNull(VisualStateMarkup.edit(source, control, tag, graph))
        val expanded = source.replaceRange(edit.start, edit.end, edit.text)
        val opened = control.copy(empty = false, end = expanded.lastIndexOf("</Border>"))
        val openedTag = checkNotNull(AxamlStartTag.read(expanded, 0, control.name))
        check(VisualStateMarkup.read(expanded, opened, openedTag)?.graph == graph)
        val removed = checkNotNull(VisualStateMarkup.edit(expanded, opened, openedTag, VisualStates()))
        check(expanded.replaceRange(removed.start, removed.end, removed.text) == """<Border x:Name="Card" ></Border>""")

        val nested = """<Canvas><!-- unrelated --><Grid Tag='1 > 0'>$expanded</Grid></Canvas>"""
        val outer = target("Canvas", 0, box(0.0, 0.0)).copy(end = nested.indexOf("</Canvas>"))
        val outerTag = checkNotNull(AxamlStartTag.read(nested, 0, "Canvas"))
        check(VisualStateMarkup.read(nested, outer, outerTag) == null)
        val future = expanded.replace("v1:", "v2:")
        check(VisualStateMarkup.read(future, opened, openedTag)?.graph == null)
        check(VisualStateMarkup.edit(future, opened, openedTag, graph) == null)

        val exported = VisualStateMarkup.export(graph, "Border", VisualStateMarkup.AVALONIA, "Card.")
        check("x:Key=\"Card.Transition.Rest.Faded\"" in exported)
        check("Duration=\"00:00:00.300\"" in exported && "<SplineEasing" in exported)
        check("Property=\"(Canvas.Left)\" Value=\"80\"" in exported)
    }

    private fun verifyControlName() {
        val source = """<TextBox x:Name='Original' Text="Hello" />"""
        val target = target("TextBox", 0, box(0.0, 0.0)).copy(instanceName = "Original", empty = true)
        val tag = checkNotNull(AxamlStartTag.read(source, 0, target.name))
        val name = tag.properties(source, target).first { it.name == "Name" }
        check(name.value == "Original" && name.editable && !name.bindable)
        check(name.accepts("NameInput") && !name.accepts("two names"))
        val edit = tag.edit(tag.instanceNameAttribute(target.instanceName), "NameInput")
        check(source.replaceRange(edit.start, edit.end, edit.text) == """<TextBox x:Name='NameInput' Text="Hello" />""")
    }

    private fun verifyBindingModesAndContext() {
        val binding = "{CompiledBinding Name, Converter={StaticResource Identity}, StringFormat='a, Mode=TwoWay', Mode=OneTime}"
        check(BindingExpression.mode(binding) == Mode.OneTime)
        check(BindingExpression.withMode(binding, Mode.OneWayToSource) ==
            "{CompiledBinding Name, Converter={StaticResource Identity}, StringFormat='a, Mode=TwoWay', Mode=OneWayToSource}")
        check(BindingExpression.withMode("{Binding Mode=TwoWay, Path=Name}", Mode.Default) == "{Binding Path=Name}")
        check(BindingExpression.withMode("#NameInput.Text", Mode.TwoWay) == "{ReflectionBinding #NameInput.Text, Mode=TwoWay}")

        val source = "<Border />"
        val owner = target("Border", 0, box(0.0, 0.0)).copy(empty = true)
        val type = checkNotNull(DataContextType.parse("MyApp.ViewModels.EditorModel") { false })
        val root = checkNotNull(AxamlStartTag.read(source, 0, owner.name))
        val edits = checkNotNull(createDataContextEdit(source, owner, DataContextScope.RUNTIME, type, root))
        val edited = edits.sortedWith(compareByDescending<AxamlInsertion> { it.start }.thenByDescending { it.end })
            .fold(source) { text, edit -> text.replaceRange(edit.start, edit.end, edit.text) }
        check(edited == """<Border xmlns:vm="using:MyApp.ViewModels">
  <Border.DataContext><vm:EditorModel /></Border.DataContext>
</Border>""")
        check(DataContextType.parse("bad:EditorModel") { false } == null)
        check(DataContextType.parse("vm:EditorModel") { it == "vm" }?.name == "vm:EditorModel")
    }

    private fun verifyNumericLayoutEditors() {
        val padding = layoutSpinner("Padding left", "2.5")
        padding.value = padding.nextValue
        check(padding.layoutNumber() == "3.5")
        padding.numberField.text = "-1"
        check(padding.layoutNumber() == null)
        val span = layoutSpinner("Column span", "1", 1..3)
        span.value = span.nextValue
        check(span.layoutNumber() == "2")
        span.numberField.text = "2.5"
        check(span.layoutNumber() == null)
        span.numberField.text = "4"
        check(span.layoutNumber() == null)

        val axis = GridAxis(listOf(GridTrack(0.0, 40.0), GridTrack(40.0, 80.0)), 1, null)
        val position = com.avaloniastudio.preview.GridPosition(0, 0, 1, 1, 2, 2)
        val grid = GridLayout(axis, axis, listOf(GridFootprint(0, 0, 1, 1), GridFootprint(0, 1, 1, 1)))
        check(grid.spanError(position, 2, 1) == null)
        check(grid.spanError(position, 1, 2)?.contains("occupied") == true)
        check(grid.spanError(position, 3, 1)?.contains("past") == true)
    }

    private fun verifyMarginMode() {
        val slot = Rectangle2D.Double(0.0, 0.0, 200.0, 150.0)
        val start = Point2D.Double(130.0, 100.0)
        val end = Point2D.Double(140.0, 105.0)
        val child = target("Button", 10, Rectangle2D.Double(110.0, 85.0, 50.0, 30.0), 0, slot)
            .copy(parentKind = "Canvas", layoutValues = mapOf("Canvas.Right" to "20", "Canvas.Bottom" to "20",
                "Margin" to "0,0,20,15"))
        val move = com.avaloniastudio.editing.planMarginDrag(child, start, end) as CanvasMove.Properties
        check(move.values == mapOf("Margin" to "0,0,10,10"))
        check(move.outline.x == 120.0 && move.outline.y == 90.0)
        check(dragMeasurements(child, move).map { it.label.substringBefore(' ') } == listOf("Right", "Bottom"))
        val fill = child.copy(bounds = slot, parentKind = "Grid", layoutValues = emptyMap())
        check(com.avaloniastudio.editing.planMarginDrag(fill, start, end) is CanvasMove.Blocked)
    }

    private fun verifySelectionTools() {
        val button = target("Button", 10, Rectangle2D.Double(50.0, 50.0, 50.0, 25.0))
        val modes = com.avaloniastudio.ui.LayoutToolMode.entries.associateBy { it.label }
        val normal = modes.getValue("Transform")
        val margin = modes.getValue("Margin")
        val padding = modes.getValue("Padding")
        check(com.avaloniastudio.ui.layoutModes(button, emptySet(), com.avaloniastudio.editing.CanvasHandles()) == listOf(normal))
        check(com.avaloniastudio.ui.layoutModes(button, setOf("Margin", "Padding"), com.avaloniastudio.editing.CanvasHandles()) == listOf(normal, margin, padding))
        val child = button.copy(position = com.avaloniastudio.preview.GridPosition(0, 0, 1, 1, 2, 2))
        check(com.avaloniastudio.ui.layoutModes(child, setOf("Grid.RowSpan"), com.avaloniastudio.editing.CanvasHandles()) == listOf(normal, modes.getValue("Grid Span")))
    }

    private fun verifyTimelineHold() {
        val property = com.avaloniastudio.preview.TimelineProperty(
            "TranslateTransform.X", "TranslateTransform", "Double", "number", "0", null)
        val keys = listOf(
            com.avaloniastudio.preview.AnimationKey(0, "0"),
            com.avaloniastudio.preview.AnimationKey(250, "80"),
            com.avaloniastudio.preview.AnimationKey(750, "120"),
        )
        val track = com.avaloniastudio.preview.AnimationTrack(property.attribute, 1000, null, keys)
        check(track.previewValue(500, property, holdKeyedValues = true) == "80")
        check(track.previewValue(750, property, holdKeyedValues = true) == "120")
        check(track.previewValue(999, property, holdKeyedValues = true) == "120")
        check(track.previewValue(500, property, holdKeyedValues = false) == "100")
        val opacity = property.copy(attribute = "Opacity")
        val opacityTrack = track.copy(property = "Opacity", keys = keys.map { it.copy(value = (it.value.toDouble() / 200).toString()) })
        check(opacityTrack.previewValue(500, opacity, holdKeyedValues = true) == "0.4")
        check(opacityTrack.previewValue(500, opacity, holdKeyedValues = false) == "0.5")
        val fill = property.copy(attribute = "Fill", type = "IBrush", kind = "color")
        val colors = track.copy(property = "Fill", keys = listOf(
            com.avaloniastudio.preview.AnimationKey(0, "#FF0000"),
            com.avaloniastudio.preview.AnimationKey(750, "#0000FF")))
        check(colors.previewValue(500, fill, holdKeyedValues = true) == "#FF0000")
        check(colors.previewValue(500, fill, holdKeyedValues = false) != "#FF0000")
    }

    private fun verifyAssetImports() {
        val svg = """<svg viewBox="0 0 24 24"><path d="M 2 2 L 22 2 L 12 22 Z" fill="Blue"/></svg>"""
        val converter = com.avaloniastudio.editing.SvgToAxaml
        check(converter.convert(svg).startsWith("<Viewbox "))
        check(converter.convert(svg, com.avaloniastudio.editing.SvgToAxaml.Output.PATH_ICON).startsWith("<PathIcon "))
        check(converter.convert(svg, com.avaloniastudio.editing.SvgToAxaml.Output.DRAWING_IMAGE).contains("GeometryDrawing"))
        check(converter.convert(svg, com.avaloniastudio.editing.SvgToAxaml.Output.STREAM_GEOMETRY).startsWith("<StreamGeometry "))
        val figma = """{"nodes":{"5:1":{"document":{"type":"FRAME","layoutMode":"VERTICAL","itemSpacing":12,
            "paddingLeft":8,"children":[{"type":"TEXT","characters":"{Binding} & text"},
            {"type":"VECTOR","name":"Missing paths"},{"type":"RECTANGLE","fills":[{"type":"GRADIENT_LINEAR"}]}]}}}}"""
        val result = com.avaloniastudio.editing.FigmaToAxaml.convert(figma)
        check(result.markup.contains("""<StackPanel Orientation="Vertical" Spacing="12.0">"""))
        check(result.markup.contains("{}{Binding} &amp; text"))
        check(result.notes.size == 2)
    }

    private fun verifySnappingAndBatchAlignment() {
        val parent = target("Canvas", 0, Rectangle2D.Double(0.0, 0.0, 200.0, 150.0))
        val child = target("Button", 10, box(20.0, 50.0), parent.start, parent.bounds)
        val sibling = target("Button", 20, box(70.0, 100.0), parent.start, parent.bounds)
            .copy(layoutValues = mapOf("Canvas.Left" to "70"))
        val targets = listOf(parent, child, sibling)
        val origin = Point2D.Double(30.0, 55.0)
        val pointer = Point2D.Double(56.0, 55.0)
        fun plan(dx: Double, dy: Double) = planCanvasMove(child, targets, origin, Point2D.Double(pointer.x + dx, pointer.y + dy))
        val base = plan(0.0, 0.0)
        val guides = guideCanvasMove(child, targets, base, 1.0, 1.0, 6.0, false, ::plan)
        check(guides.move == base && guides.alignments.any { !it.snapped })
        val snap = guideCanvasMove(child, targets, base, 1.0, 1.0, 6.0, true, ::plan)
        check((snap.move as CanvasMove.Properties).outline.maxX == 70.0 && snap.alignments.single().snapped)
        check(guideCanvasMove(child, targets, base, 2.0, 2.0, 6.0, true, ::plan).move == base)
        val selected = listOf(child, sibling)
        val editable = mapOf(sibling.start to setOf("Canvas.Left"))
        check(planCanvasBatch(CanvasLayoutCommand.LEFT, selected, targets, editable) ==
            mapOf(sibling to mapOf("Canvas.Left" to "20")))
        check(planCanvasBatch(CanvasLayoutCommand.LEFT, selected, targets, emptyMap()) == null)
    }

    private fun verifySourceEdits() {
        val source = """<Grid RowDefinitions="Auto,2*" ColumnDefinitions="*" Tag="keep"><!-- preserve --></Grid>"""
        val grid = target("Grid", 0, box(0.0, 0.0), end = source.indexOf("</")).copy(
            grid = GridLayout(GridAxis(listOf(GridTrack(0.0, 20.0), GridTrack(20.0, 40.0)), 1, null),
                GridAxis(listOf(GridTrack(0.0, 20.0)), 1, null)))
        val tag = checkNotNull(AxamlStartTag.read(source, 0, "Grid"))
        val edit = checkNotNull(tag.editGridTracks(source, grid, true, listOf("Auto", "48"))).single()
        check(source.replaceRange(edit.start, edit.end, edit.text) == source.replace("Auto,2*", "Auto,48"))
        check(tag.editGridTracks(source, grid, true, listOf("Auto", "NaN")) == null)

        val itemsMarkup = """<ComboBox><!-- keep --><ComboBoxItem Content="old" /></ComboBox>"""
        val combo = target("ComboBox", 0, box(0.0, 0.0), end = itemsMarkup.indexOf("</"))
        val item = target("ComboBoxItem", itemsMarkup.indexOf("<ComboBoxItem"), box(0.0, 0.0), combo.start)
            .copy(empty = true)
        val items = checkNotNull(LiteralItems.read(itemsMarkup, combo, listOf(combo, item)))
        val changed = checkNotNull(items.edits(listOf("new & improved"))).single()
        check(itemsMarkup.replaceRange(changed.start, changed.end, changed.text) ==
            """<ComboBox><!-- keep --><ComboBoxItem Content="new &amp; improved" /></ComboBox>""")
    }

    private fun verifyCanvasDrops() {
        val source = """
            <StackPanel>
                <TextBox Name="First" />
                <TextBox Name="Second" />
            </StackPanel>
        """.trimIndent()
        val stack = target("StackPanel", 0, Rectangle2D.Double(0.0, 0.0, 160.0, 120.0),
            end = source.indexOf("</StackPanel>"))
        val first = target("TextBox", source.indexOf("<TextBox"), box(10.0, 10.0), stack.start).copy(canDrop = false)
        val second = first.copy(start = source.indexOf("<TextBox", first.start + 1), bounds = box(10.0, 30.0))
        val elsewhere = target("Canvas", 200, Rectangle2D.Double(180.0, 0.0, 100.0, 100.0))
        val targets = listOf(stack, first, second, elsewhere)
        val between = checkNotNull(canvasDropAt(targets, Point2D.Double(12.0, 25.0), elsewhere))
        val middle = checkNotNull(between.slot)
        check(middle.before == second && middle.line.y == 25.0 && middle.line.width == 160.0)
        for (layout in listOf(PaletteControl.GRID, PaletteControl.STACK_PANEL, PaletteControl.CANVAS)) {
            val layoutMarkup = layout.markupAt(between.target, between.cell)
            val insertLayout = checkNotNull(AxamlInsertion.before(source, between.target, checkNotNull(middle.before), layoutMarkup))
            check(source.replaceRange(insertLayout.start, insertLayout.end, insertLayout.text) ==
                source.replace("    <TextBox Name=\"Second\"", "    $layoutMarkup\n    <TextBox Name=\"Second\""))
        }
        val markup = PaletteControl.TEXT_BOX.markupAt(between.target, between.cell)
        val edit = checkNotNull(AxamlInsertion.before(source, between.target, second, markup))
        check(source.replaceRange(edit.start, edit.end, edit.text) ==
            source.replace("    <TextBox Name=\"Second\"", "    $markup\n    <TextBox Name=\"Second\""))
        check(canvasDropAt(targets, Point2D.Double(12.0, 12.0))?.slot?.before == first)
        check(canvasDropAt(targets, Point2D.Double(12.0, 32.0))?.slot?.before == second)
        val end = checkNotNull(canvasDropAt(targets, Point2D.Double(12.0, 38.0))?.slot)
        check(end.before == null && end.line.y == 40.0)

        val horizontal = stack.copy(layoutValues = mapOf("Orientation" to "Horizontal"))
        val horizontalSecond = second.copy(bounds = box(50.0, 10.0))
        val across = checkNotNull(canvasDropAt(listOf(horizontal, first, horizontalSecond),
            Point2D.Double(40.0, 12.0))?.slot)
        check(across.before == horizontalSecond && across.line.x == 40.0 && across.line.height == 120.0)
        check(canvasDropAt(listOf(stack), Point2D.Double(5.0, 5.0))?.target == stack)
        check(canvasDropAt(targets, Point2D.Double(202.0, 50.0), stack)?.target == elsewhere)

        val grid = target("Grid", 300, Rectangle2D.Double(0.0, 0.0, 100.0, 80.0), stack.start).copy(depth = 1,
            grid = GridLayout(GridAxis(listOf(GridTrack(0.0, 80.0)), 1, null),
                GridAxis(listOf(GridTrack(0.0, 50.0), GridTrack(50.0, 100.0)), 2, null),
                listOf(GridFootprint(0, 0, 1, 1))))
        val available = checkNotNull(canvasDropAt(listOf(stack, grid), Point2D.Double(70.0, 40.0), stack))
        check(available.target == grid && available.cell == GridCell(0, 1) && available.rejection == null)
        check(canvasDropAt(listOf(stack, grid), Point2D.Double(30.0, 40.0))?.rejection != null)
    }

    private fun verifyPhaseTwoLayout() {
        val xml = """<Grid ColumnDefinitions="*,*"><Border/><Border Grid.Column="1"/><TextBlock Grid.ColumnSpan="2"/></Grid>"""
        val axis = GridAxis(listOf(GridTrack(0.0,100.0),GridTrack(100.0,200.0)),2,null)
        val grid = target("Grid",0,Rectangle2D.Double(0.0,0.0,200.0,100.0), end=xml.indexOf("</Grid"))
            .copy(grid=GridLayout(GridAxis(listOf(GridTrack(0.0,100.0)),1,null),axis,
                listOf(GridFootprint(0,0,1,1),GridFootprint(0,1,1,1),GridFootprint(0,0,1,2))))
        fun child(name: String, at: Int, col: Int, span: Int) = target(name,at,box(15.0,10.0),0,grid.bounds)
            .copy(empty=true,canDelete=true,position=com.avaloniastudio.preview.GridPosition(0,col,1,span,1,2))
        val first = child("Border",xml.indexOf("<Border"),0,1)
        val second = child("Border",xml.lastIndexOf("<Border"),1,1)
        val across = child("TextBlock",xml.indexOf("<TextBlock"),0,2)
        val targets = listOf(grid,first,second,across)
        val edits = checkNotNull(com.avaloniastudio.editing.insertGridTrack(xml,grid,targets,false,1,false))
        val actual = edits.sortedByDescending { it.start }.fold(xml) { text, e -> text.replaceRange(e.start,e.end,e.text) }
        check(actual == xml.replace("*,*","*,*,*").replace("Column=\"1","Column=\"2").replace("Span=\"2","Span=\"3"))
        val start = Point2D.Double(16.0,12.0)
        val end = Point2D.Double(26.0,12.0)
        check(planCanvasMove(first,targets,start,end) is CanvasMove.Blocked)
        check("Margin" in (planCanvasMove(first,targets,start,end,offset=true) as CanvasMove.Properties).values)
        val wrap = grid.copy(kind="WrapPanel",grid=null,layoutValues=mapOf("Orientation" to "Horizontal"))
        val lineTwo = across.copy(bounds=box(0.0,40.0))
        val wrapped = canvasDropAt(listOf(wrap,first,second.copy(bounds=box(60.0,10.0)),lineTwo),Point2D.Double(90.0,16.0))
        check(wrapped?.slot?.before == lineTwo)
        val dock = grid.copy(kind="DockPanel",grid=null)
        check(canvasDropAt(listOf(dock,first),Point2D.Double(1.0,50.0))?.before == first)
        check(canvasDropAt(listOf(dock),Point2D.Double(100.0,50.0))?.dock == "Fill")
        val canvas = target("Canvas",500,Rectangle2D.Double(210.0,0.0,100.0,100.0))
        val move = planCanvasMove(first, targets+canvas,start,Point2D.Double(220.0,30.0)) as CanvasMove.Reorder
        check(move.parent == canvas && move.placement == mapOf("Canvas.Left" to "10","Canvas.Top" to "30"))
    }

    private fun verifyLayoutTreeSelection() {
        val selected = mutableListOf<String>()
        val root = DefaultMutableTreeNode("StackPanel").apply {
            add(DefaultMutableTreeNode("Button"))
            add(DefaultMutableTreeNode("TextBlock"))
        }
        val tree = JTree(root)
        tree.setSize(400, 250)
        tree.setSelectionRow(0)
        installLayoutSelection(tree) { path -> path?.lastPathComponent?.toString()?.let(selected::add) }
        tree.setSelectionRow(1)
        tree.setSelectionRow(2)
        check(selected == listOf("Button", "TextBlock")) { "Selection notifications: $selected" }
        tree.addSelectionRow(1)
        check(tree.selectionCount == 2)

        val row = checkNotNull(tree.getRowBounds(2))
        tree.dispatchEvent(MouseEvent(tree, MouseEvent.MOUSE_CLICKED, 0, 0,
            row.x + row.width + 20, row.y + row.height / 2, 1, false, MouseEvent.BUTTON1))
        check(tree.selectionRows.contentEquals(intArrayOf(2)))
        check(selected == listOf("Button", "TextBlock", "Button", "TextBlock"))
    }

    private fun box(x: Double, y: Double) = Rectangle2D.Double(x, y, 20.0, 10.0)

    private fun verifyHierarchyRoundTrip() {
        val field = """<a:TextBox Width='37' Text="{Binding Name}" />"""
        val button = "<a:Button />"
        val source = """
            <a:StackPanel xmlns:a="https://github.com/avaloniaui" xmlns:x="http://schemas.microsoft.com/winfx/2006/xaml" xmlns:vm="using:Demo" x:DataType="vm:Profile">
              <!-- keep this comment and the surrounding indentation -->
              $button
              $field
              <a:StackPanel Name="Inner" />
            </a:StackPanel>
        """.trimIndent()
        val root = target("a:StackPanel", 0, box(0.0, 0.0), end = source.indexOf("</"))
            .copy(kind = "StackPanel")
        fun leaf(name: String, start: Int) = target(name, start, box(0.0, 0.0), root.start)
            .copy(kind = name.substringAfter(':'), empty = true, canDelete = true)
        val item = leaf("a:TextBox", source.indexOf(field))
        val first = leaf("a:Button", source.indexOf(button))
        val inner = leaf("a:StackPanel", source.indexOf("<a:StackPanel Name"))
        fun apply(edits: List<AxamlInsertion>) = edits.sortedByDescending { it.start }
            .fold(source) { text, edit -> text.replaceRange(edit.start, edit.end, edit.text) }
        val width = checkNotNull(AxamlStartTag.read(source, item.start, item.name)).edit("Width", "42")
        check(apply(listOf(width)) == source.replace("'37'", "'42'"))
        val palette = PaletteControl.TEXT_BOX.markupAt(root, null)
        check(palette.startsWith("<a:TextBox "))
        val insert = checkNotNull(AxamlInsertion.before(source, root, item, palette))
        check(apply(listOf(insert)) == source.replace("  $field", "  $palette\n  $field"))
        val reorder = checkNotNull(AxamlHierarchy.move(source, item, root, first, null))
        val reordered = apply(reorder.edits)
        check(reordered == source.replace("  $button\n  $field", "  $field\n  $button"))
        check(reordered.startsWith(field, reorder.selectionOffset))
        val move = checkNotNull(AxamlHierarchy.move(source, item, inner, null, null))
        val moved = apply(move.edits)
        check(moved == source.replace("  $field\n", "").replace("Name=\"Inner\" />",
            "Name=\"Inner\" >\n    $field\n  </a:StackPanel>"))
        check(moved.startsWith(field, move.selectionOffset))
    }

    private fun verifyTreeDropSlots() {
        val root = DefaultMutableTreeNode("View")
        val stack = DefaultMutableTreeNode("StackPanel")
        val nested = DefaultMutableTreeNode("Nested")
        root.add(stack)
        stack.add(DefaultMutableTreeNode("TextBox"))
        stack.add(nested)
        nested.add(DefaultMutableTreeNode("Button"))
        val tree = JTree(root)
        tree.isRootVisible = false
        tree.setSize(320, 220)
        val parent = TreePath(stack.path)
        val path = TreePath(nested.path)
        tree.expandPath(parent)
        tree.expandPath(path)
        val row = tree.getPathBounds(path)
        val child = tree.getPathBounds(path.pathByAddingChild(nested.firstChild))
        val before = checkNotNull(siblingPlacement(tree, Point(row.x, row.y)))
        check(before.path == parent && before.index == 1)
        check(insertionPoint(tree, parent, before.index) == Point(row.x, row.y))
        val after = checkNotNull(siblingPlacement(tree, Point(row.x, row.y + row.height - 1)))
        check(after.path == parent && after.index == 2)
        check(insertionPoint(tree, parent, after.index) == Point(row.x, child.y + child.height))
        check(siblingPlacement(tree, Point(row.x, row.centerY.toInt())) == null)
    }

    private fun target(
        name: String, start: Int, bounds: Rectangle2D.Double, parent: Int? = null,
        slot: Rectangle2D.Double? = null, end: Int = start,
    ) = DesignTarget(name, name, start, end, false, bounds, 0, parentStart = parent, directChild = parent != null,
        moveLayout = slot?.let { DesignMoveLayout(it, 1.0, 1.0) })
}
