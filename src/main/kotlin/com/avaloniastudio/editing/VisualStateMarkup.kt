package com.avaloniastudio.editing

import com.avaloniastudio.preview.DesignTarget
import com.avaloniastudio.preview.StateEasing
import com.avaloniastudio.preview.VisualStates
import com.google.gson.Gson
import com.intellij.openapi.util.text.StringUtil
import java.util.Base64
import java.util.Locale

internal object VisualStateMarkup {
    private const val MARKER = "<!-- AvaloniaStudio visual-states "
    private const val VERSION = "v1:"
    const val AVALONIA = "https://github.com/avaloniaui"
    private val gson = Gson()
    private val xmlToken = Regex("""<!--(?s:.*?)-->|<!\[CDATA\[(?s:.*?)\]\]>|<\?(?s:.*?)\?>|</?[\p{L}\p{N}_:.-]+(?:[^<>'"]++|"[^"]*"|'[^']*')*+>""")

    data class Metadata(val graph: VisualStates?, val start: Int, val end: Int)

    fun read(source: String, target: DesignTarget, tag: AxamlStartTag): Metadata? {
        if (target.empty || tag.end > target.end || target.end >= source.length) return null
        if (source.indexOf(MARKER, tag.end) !in tag.end until target.end) return null
        var depth = 0
        for (token in xmlToken.findAll(source, tag.end).takeWhile { it.range.first < target.end }) {
            val value = token.value
            when {
                value.startsWith("<!--") -> if (depth == 0 && value.startsWith(MARKER)) {
                    val payload = value.removePrefix(MARKER).removeSuffix(" -->")
                    val graph = if (payload.startsWith(VERSION)) runCatching {
                        val json = Base64.getDecoder().decode(payload.removePrefix(VERSION)).toString(Charsets.UTF_8)
                        gson.fromJson(json, VisualStates::class.java)?.takeIf { states ->
                            states.valid() && states.states.all { state ->
                                state.values.entries.all { (name, value) -> name.isNotBlank() && value.isNotBlank() }
                            }
                        }
                    }.getOrNull() else null
                    return Metadata(graph, token.range.first, token.range.last + 1)
                }
                value.startsWith("<!") || value.startsWith("<?") -> Unit
                value.startsWith("</") -> depth--
                !value.endsWith("/>") -> depth++
            }
        }
        return null
    }

    fun edit(source: String, target: DesignTarget, tag: AxamlStartTag, graph: VisualStates): AxamlInsertion? {
        val metadata = read(source, target, tag)
        if (metadata != null && metadata.graph == null) return null
        val comment = if (graph.states.isEmpty()) "" else {
            val payload = Base64.getEncoder().encodeToString(gson.toJson(graph).toByteArray(Charsets.UTF_8))
            "$MARKER$VERSION$payload -->"
        }
        return when {
            metadata != null -> AxamlInsertion(metadata.start, metadata.end, comment)
            comment.isEmpty() -> null
            target.empty && source.startsWith("/>", tag.end - 2) ->
                AxamlInsertion(tag.end - 2, tag.end, ">$comment</${target.name}>")
            !target.empty -> AxamlInsertion(tag.end, tag.end, comment)
            else -> null
        }
    }

    fun export(graph: VisualStates, type: String, namespace: String, keyPrefix: String): String = buildString {
        val target = if (namespace == AVALONIA) type else "target:$type"
        fun escaped(text: String) = StringUtil.escapeXmlEntities(text)
        append("<ResourceDictionary xmlns=\"$AVALONIA\" xmlns:x=\"http://schemas.microsoft.com/winfx/2006/xaml\"")
        if (namespace != AVALONIA) append(" xmlns:target=\"${escaped(namespace)}\"")
        appendLine(">")
        fun animation(key: String, duration: Int, easing: StateEasing, from: Map<String, String>, to: Map<String, String>) {
            if (from.isEmpty()) return
            val time = "%02d:%02d:%02d.%03d".format(Locale.ROOT, duration / 3_600_000, duration / 60_000 % 60,
                duration / 1000 % 60, duration % 1000)
            appendLine("  <Animation x:Key=\"${escaped(keyPrefix + key)}\" x:SetterTargetType=\"${escaped(target)}\" Duration=\"$time\" FillMode=\"Forward\">")
            easing.curve?.let { curve ->
                appendLine("    <Animation.Easing>")
                appendLine("      <SplineEasing X1=\"${curve.x1}\" Y1=\"${curve.y1}\" X2=\"${curve.x2}\" Y2=\"${curve.y2}\" />")
                appendLine("    </Animation.Easing>")
            }
            for ((cue, values) in listOf("0%" to from, "100%" to to)) {
                appendLine("    <KeyFrame Cue=\"$cue\">")
                for ((property, value) in values) {
                    appendLine("      <Setter Property=\"${escaped(animationSetterProperty(property))}\" Value=\"${escaped(value)}\" />")
                }
                appendLine("    </KeyFrame>")
            }
            appendLine("  </Animation>")
        }
        graph.states.forEach { animation("State.${it.name}", 1, StateEasing.LINEAR, it.values, it.values) }
        graph.transitions.forEach { edge ->
            val (from, to) = graph.endpoints(edge)
            require(from.values.keys == to.values.keys)
            animation("Transition.${edge.from}.${edge.to}", edge.duration, edge.easing, from.values, to.values)
        }
        appendLine("</ResourceDictionary>")
    }
}
