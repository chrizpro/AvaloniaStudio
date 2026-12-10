package com.avaloniastudio.editing

import com.intellij.openapi.util.text.StringUtil
import org.w3c.dom.Element
import org.w3c.dom.Node
import org.xml.sax.InputSource
import org.xml.sax.SAXException
import org.xml.sax.helpers.DefaultHandler
import java.awt.geom.AffineTransform
import java.io.StringReader
import javax.xml.XMLConstants
import javax.xml.parsers.DocumentBuilderFactory

internal object SvgToAxaml {
    enum class Output(val label: String) {
        EDITABLE_VIEW("Editable view"), STREAM_GEOMETRY("StreamGeometry"),
        PATH_ICON("PathIcon"), DRAWING_IMAGE("DrawingImage");
        override fun toString() = label
    }

    const val MAX_BYTES = 512 * 1024
    private const val SVG = "http://www.w3.org/2000/svg"
    private val numberPattern = Regex("""[+-]?(?:\d+\.?\d*|\.\d+)(?:[eE][+-]?\d+)?""")
    private val separators = Regex("""[\s,]*""")
    private val transformPattern = Regex("""([a-zA-Z]+)\s*\(([^()]*)\)""")
    private val paintKeys = setOf("fill", "fill-rule", "fill-opacity", "stroke", "stroke-width", "stroke-opacity",
        "stroke-linecap", "stroke-linejoin", "stroke-miterlimit", "color")
    private val shapeKeys = mapOf(
        "path" to setOf("d"), "rect" to setOf("x", "y", "width", "height", "rx", "ry"),
        "circle" to setOf("cx", "cy", "r"), "ellipse" to setOf("cx", "cy", "rx", "ry"),
        "line" to setOf("x1", "y1", "x2", "y2"), "polyline" to setOf("points"), "polygon" to setOf("points"),
        "svg" to setOf("viewBox", "width", "height", "version", "preserveAspectRatio"),
        "g" to emptySet(),
    )
    private val commonColors = ("black silver gray grey white maroon red purple fuchsia green lime olive yellow " +
        "navy blue teal aqua orange cyan magenta brown pink gold rebeccapurple transparent").split(' ').toSet()

    fun convert(svg: String, output: Output = Output.EDITABLE_VIEW): String {
        require(svg.length <= MAX_BYTES) { "The SVG exceeds 512 KB." }
        val parser = DocumentBuilderFactory.newInstance().apply {
            isNamespaceAware = true
            setFeature("http://apache.org/xml/features/disallow-doctype-decl", true)
            setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD, "")
            setAttribute(XMLConstants.ACCESS_EXTERNAL_SCHEMA, "")
        }.newDocumentBuilder().apply { setErrorHandler(DefaultHandler()) }
        val root = try {
            parser.parse(InputSource(StringReader(svg))).documentElement
        } catch (error: SAXException) {
            throw IllegalArgumentException("Invalid SVG XML. ${error.message}", error)
        }
        require(root.localName == "svg" && root.namespaceURI in listOf(SVG, null)) { "Expected an SVG document." }
        require(root.getElementsByTagName("*").length <= 2500) { "The SVG has too many elements to import." }
        val rootAttrs = attributes(root, "svg")
        val box = rootAttrs["viewBox"]?.let(::numbers)
        require(box == null || box.size == 4) { "The SVG viewBox must contain four numbers." }
        val width = rootAttrs["width"]?.let(::pixels) ?: box?.get(2)
        val height = rootAttrs["height"]?.let(::pixels) ?: box?.get(3)
        require(width != null && height != null && width > 0 && height > 0) {
            "Supply a positive SVG viewBox or positive pixel width and height."
        }
        val (x, y, w, h) = box ?: listOf(0.0, 0.0, width, height)
        require(w > 0 && h > 0) { "The SVG viewBox must have positive dimensions." }
        val aspect = rootAttrs["preserveAspectRatio"]?.trim()?.replace(Regex("""\s+"""), " ")
        val stretch = when (aspect) {
            null, "xMidYMid", "xMidYMid meet" -> "Uniform"
            "xMidYMid slice" -> "UniformToFill"
            "none" -> "Fill"
            else -> throw IllegalArgumentException("Unsupported preserveAspectRatio: $aspect.")
        }
        val size = " Width=\"$w\" Height=\"$h\""
        val initial = mapOf("fill" to "black", "stroke" to "none", "color" to "black")
        val view = buildString {
            appendLine("<Viewbox xmlns=\"https://github.com/avaloniaui\" Width=\"$width\" Height=\"$height\" Stretch=\"$stretch\" ClipToBounds=\"True\">")
            appendLine("  <Canvas$size>")
            val translation = AffineTransform.getTranslateInstance(-x, -y)
            appendGraphics(root, "svg", rootAttrs, initial, size, "    ", translation, 0)
            appendLine("  </Canvas>")
            append("</Viewbox>")
        }
        if (output == Output.EDITABLE_VIEW) return view
        val paths = Regex("""<Path\s[^<>]+/>""").findAll(view).toList()
        require(paths.size == 1 && !view.contains("RenderTransform") && !view.contains("Opacity=")) {
            "Choose Editable view for SVGs with multiple paths, transforms or opacity."
        }
        val path = paths.single().value
        fun attr(name: String) = Regex("""\s${Regex.escape(name)}="([^"]*)"""").find(path)?.groupValues?.get(1)
        val data = checkNotNull(attr("Data"))
        val xmlns = """xmlns="https://github.com/avaloniaui""""
        val fill = attr("Fill")
        val stroke = attr("Stroke")
        return when (output) {
            Output.EDITABLE_VIEW -> view
            Output.STREAM_GEOMETRY -> "<StreamGeometry $xmlns>$data</StreamGeometry>"
            Output.PATH_ICON -> {
                require(stroke == null && fill != null) { "PathIcon requires a filled path without a stroke." }
                """<PathIcon $xmlns Data="$data" Foreground="$fill" Width="$width" Height="$height" />"""
            }
            Output.DRAWING_IMAGE -> {
                val brush = fill?.let { """ Brush="$it"""" }.orEmpty()
                val pen = stroke?.let {
                    """<GeometryDrawing.Pen><Pen Brush="$it" Thickness="${attr("StrokeThickness")}" LineCap="${attr("StrokeLineCap")}" LineJoin="${attr("StrokeJoin")}" MiterLimit="${attr("StrokeMiterLimit")}" /></GeometryDrawing.Pen>"""
                }.orEmpty()
                """<DrawingImage $xmlns><GeometryDrawing Geometry="$data"$brush>$pen</GeometryDrawing></DrawingImage>"""
            }
        }
    }

    private fun StringBuilder.appendGraphics(
        element: Element, kind: String, attrs: Map<String, String>, inherited: Map<String, String>, size: String,
        indent: String, offset: AffineTransform, depth: Int,
    ) {
        require(depth <= 64) { "The SVG has too many nested groups." }
        val paint = inherited + attrs.filter { it.key in paintKeys && it.value != "inherit" }
        val opacity = attrs["opacity"]?.let(::fraction) ?: 1.0
        val transform = AffineTransform(offset)
        attrs["transform"]?.let { transform.concatenate(transform(it)) }
        val children = kind == "svg" || kind == "g"
        val graphics = (0 until element.childNodes.length).mapNotNull { index ->
            val node = element.childNodes.item(index)
            require(node.nodeType !in setOf(Node.TEXT_NODE, Node.CDATA_SECTION_NODE) || node.textContent.isBlank()) {
                "Unsupported SVG text."
            }
            (node as? Element)?.takeUnless { it.localName in setOf("title", "desc", "metadata") }
        }
        require(children || graphics.isEmpty()) { "Unsupported child element in <$kind>." }
        val data = if (children) null else geometry(kind, attrs).takeIf(String::isNotBlank) ?: return
        val tag = if (children) "Canvas" else "Path"
        append("$indent<$tag$size")
        if (opacity != 1.0) append(" Opacity=\"$opacity\"")
        if (!transform.isIdentity) append(" RenderTransformOrigin=\"0,0\"")
        if (data != null) {
            val rule = when (paint["fill-rule"]) {
                null, "nonzero" -> "F1"
                "evenodd" -> "F0"
                else -> throw IllegalArgumentException("Unsupported SVG fill-rule.")
            }
            append(" Stretch=\"None\" Data=\"$rule ${StringUtil.escapeXmlEntities(data)}\"")
            color(paint, "fill")?.let { append(" Fill=\"$it\"") }
            val strokeWidth = paint["stroke-width"]?.let(::pixels) ?: 1.0
            require(strokeWidth >= 0) { "SVG stroke-width must be nonnegative." }
            color(paint, "stroke")?.takeIf { strokeWidth > 0 }?.let {
                val cap = when (paint["stroke-linecap"]) {
                    null, "butt" -> "Flat"
                    "round" -> "Round"
                    "square" -> "Square"
                    else -> throw IllegalArgumentException("Unsupported SVG stroke-linecap.")
                }
                val join = when (paint["stroke-linejoin"]) {
                    null, "miter" -> "Miter"
                    "round" -> "Round"
                    "bevel" -> "Bevel"
                    else -> throw IllegalArgumentException("Unsupported SVG stroke-linejoin.")
                }
                val miter = paint["stroke-miterlimit"]?.let(::number) ?: 4.0
                require(miter >= 1) { "SVG stroke-miterlimit must be at least 1." }
                append(" Stroke=\"$it\" StrokeThickness=\"$strokeWidth\" StrokeLineCap=\"$cap\"")
                append(" StrokeJoin=\"$join\" StrokeMiterLimit=\"$miter\"")
            }
        }
        if (!children && transform.isIdentity) {
            appendLine(" />")
            return
        }
        appendLine(">")
        if (!transform.isIdentity) {
            val matrix = DoubleArray(6).also(transform::getMatrix)
            require(matrix.all { it.isFinite() }) { "SVG transform is out of range." }
            appendLine("$indent  <$tag.RenderTransform><MatrixTransform Matrix=\"${matrix.joinToString(",")}\" /></$tag.RenderTransform>")
        }
        for (node in graphics) {
            val child = node.localName
            require(node.namespaceURI in listOf(SVG, null)) { "Unsupported SVG element: $child." }
            require(child != "svg" && child in shapeKeys) { "Unsupported SVG element: <$child>." }
            appendGraphics(node, child, attributes(node, child), paint, size, "$indent  ", AffineTransform(), depth + 1)
        }
        appendLine("$indent</$tag>")
    }

    private fun attributes(element: Element, kind: String): Map<String, String> = buildMap {
        val allowed = paintKeys + shapeKeys.getValue(kind) + setOf("transform", "opacity", "style", "id")
        for (index in 0 until element.attributes.length) {
            val attr = element.attributes.item(index)
            if (attr.namespaceURI == XMLConstants.XMLNS_ATTRIBUTE_NS_URI) continue
            require(attr.namespaceURI == null && attr.nodeName in allowed) { "Unsupported SVG attribute: ${attr.nodeName}." }
            put(attr.nodeName, attr.nodeValue.trim())
        }
        remove("style")?.split(';')?.filter(String::isNotBlank)?.forEach { declaration ->
            val key = declaration.substringBefore(':').trim()
            val value = declaration.substringAfter(':', "").trim()
            require(key in paintKeys + "opacity" && value.isNotEmpty()) { "Unsupported SVG style: $key." }
            put(key, value)
        }
    }

    private fun geometry(kind: String, attrs: Map<String, String>): String {
        fun at(name: String) = attrs[name]?.let(::pixels) ?: 0.0
        return when (kind) {
            "path" -> attrs["d"].orEmpty().also {
                require(it.isEmpty() || it.first() in "Mm" && Regex("""[MmZzLlHhVvCcSsQqTtAaEe0-9.,+\-\s]+""").matches(it)) {
                    "Invalid SVG path data."
                }
            }
            "rect" -> {
                val x = at("x")
                val y = at("y")
                val w = at("width")
                val h = at("height")
                val rx = (attrs["rx"]?.let(::pixels) ?: at("ry")).coerceAtMost(w / 2)
                val ry = (attrs["ry"]?.let(::pixels) ?: at("rx")).coerceAtMost(h / 2)
                require(minOf(w, h, rx, ry) >= 0) { "SVG rectangle sizes must be nonnegative." }
                when {
                    w == 0.0 || h == 0.0 -> ""
                    rx == 0.0 || ry == 0.0 -> "M$x,$y H${x + w} V${y + h} H$x Z"
                    else -> "M${x + rx},$y H${x + w - rx} A$rx,$ry 0 0 1 ${x + w},${y + ry} " +
                        "V${y + h - ry} A$rx,$ry 0 0 1 ${x + w - rx},${y + h} H${x + rx} " +
                        "A$rx,$ry 0 0 1 $x,${y + h - ry} V${y + ry} A$rx,$ry 0 0 1 ${x + rx},$y Z"
                }
            }
            "circle", "ellipse" -> {
                val x = at("cx")
                val y = at("cy")
                val rx = at(if (kind == "circle") "r" else "rx")
                val ry = at(if (kind == "circle") "r" else "ry")
                require(rx >= 0 && ry >= 0) { "SVG radii must be nonnegative." }
                if (rx == 0.0 || ry == 0.0) "" else
                    "M${x - rx},$y A$rx,$ry 0 1 0 ${x + rx},$y A$rx,$ry 0 1 0 ${x - rx},$y Z"
            }
            "line" -> "M${at("x1")},${at("y1")} L${at("x2")},${at("y2")}"
            else -> {
                val points = numbers(attrs["points"].orEmpty())
                require(points.size % 2 == 0) { "SVG points must be coordinate pairs." }
                if (points.size < 4) "" else "M" + points.chunked(2).joinToString(" L") { it.joinToString(",") } +
                    if (kind == "polygon") " Z" else ""
            }
        }
    }

    private fun color(paint: Map<String, String>, key: String): String? {
        val value = paint.getValue(key).lowercase().let { if (it == "currentcolor") paint.getValue("color").lowercase() else it }
        if (value == "none") return null
        val opacity = paint["$key-opacity"]?.let(::fraction) ?: 1.0
        if (value in commonColors && opacity == 1.0) return value
        require(Regex("""#(?:[0-9a-f]{3,4}|[0-9a-f]{6}|[0-9a-f]{8})""").matches(value)) {
            "Use a hex SVG color for $key; paint references and named colors with opacity are unsupported."
        }
        val digits = value.drop(1).let { if (it.length < 5) it.map { digit -> "$digit$digit" }.joinToString("") else it }
        val alpha = (if (digits.length == 8) digits.takeLast(2).toInt(16) else 255)
        return "#%02X%s".format(kotlin.math.round(alpha * opacity).toInt(), digits.take(6))
    }

    private fun transform(text: String): AffineTransform = AffineTransform().apply {
        var end = 0
        for (match in transformPattern.findAll(text)) {
            require(separators.matches(text.substring(end, match.range.first))) { "Invalid SVG transform." }
            val args = numbers(match.groupValues[2])
            val name = match.groupValues[1]
            fun size(vararg sizes: Int) = require(args.size in sizes) { "Invalid SVG $name transform." }
            when (name) {
                "matrix" -> { size(6); concatenate(AffineTransform(args.toDoubleArray())) }
                "translate" -> { size(1, 2); translate(args[0], args.getOrElse(1) { 0.0 }) }
                "scale" -> { size(1, 2); scale(args[0], args.getOrElse(1) { args[0] }) }
                "rotate" -> {
                    size(1, 3)
                    rotate(Math.toRadians(args[0]), args.getOrElse(1) { 0.0 }, args.getOrElse(2) { 0.0 })
                }
                "skewX", "skewY" -> {
                    size(1)
                    val factor = kotlin.math.tan(Math.toRadians(args[0]))
                    if (name == "skewX") shear(factor, 0.0) else shear(0.0, factor)
                }
                else -> throw IllegalArgumentException("Unsupported SVG transform: $name.")
            }
            end = match.range.last + 1
        }
        require(separators.matches(text.substring(end))) { "Invalid SVG transform." }
    }

    private fun number(text: String): Double =
        text.toDoubleOrNull()?.takeIf { it.isFinite() && kotlin.math.abs(it) <= 1e8 }
            ?: throw IllegalArgumentException("Unsupported SVG number: $text.")

    private fun pixels(text: String): Double = number(text.removeSuffix("px"))

    private fun fraction(text: String) =
        (if (text.endsWith('%')) number(text.dropLast(1)) / 100 else number(text)).coerceIn(0.0, 1.0)

    private fun numbers(text: String): List<Double> {
        var end = 0
        val result = numberPattern.findAll(text).map { match ->
            require(separators.matches(text.substring(end, match.range.first))) { "Invalid SVG number list." }
            end = match.range.last + 1
            number(match.value)
        }.toList()
        require(separators.matches(text.substring(end))) { "Invalid SVG number list." }
        return result
    }
}
