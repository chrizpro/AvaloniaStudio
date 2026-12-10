package com.avaloniastudio.editing

import com.avaloniastudio.preview.AnimationKey
import com.avaloniastudio.preview.AnimationTrack
import com.avaloniastudio.preview.DesignTarget
import com.intellij.openapi.util.text.StringUtil
import java.util.Locale

internal object TimelineEdits {
    fun create(
        source: String, target: DesignTarget, tracks: List<AnimationTrack>, generatedName: String,
    ): List<AxamlInsertion>? {
        val timeline = target.timeline?.takeIf { it.editable } ?: return null
        val existing = timeline.style
        val tag = AxamlStartTag.read(source, target.start, target.name) ?: return null
        if (tracks.isEmpty()) {
            val range = existing ?: return emptyList()
            val styleTag = AxamlStartTag.read(source, range.start, range.name) ?: return null
            return styleTag.deletion(source, range)?.let(::listOf)
        }

        val name = target.instanceName ?: generatedName
        if (!Regex("""[\p{L}_][\p{L}\p{N}_]*""").matches(name)) return null
        val prefix = target.name.substringBefore(':', "").let { if (it.isEmpty()) "" else "$it:" }
        val selectorType = if (prefix.isEmpty()) target.kind else prefix.dropLast(1) + "|" + target.kind
        val indent = AxamlInsertion.indentUnit(source)
        val style = formatStyle(prefix, "$selectorType#$name", indent, tracks)
        fun at(markup: String, padding: String) = markup.replace("\n", "\n$padding")

        val edit = when {
            existing != null -> {
                val styleTag = AxamlStartTag.read(source, existing.start, existing.name) ?: return null
                val end = styleTag.elementEnd(source, existing) ?: return null
                AxamlInsertion(existing.start, end, at(style, AxamlInsertion.indentation(source, existing.start)))
            }
            timeline.styles != null -> {
                val padding = AxamlInsertion.indentation(source, timeline.styles.start) + indent
                AxamlInsertion.create(source, timeline.styles, listOf(at(style, padding))) ?: return null
            }
            else -> {
                val padding = AxamlInsertion.indentation(source, target.start) + indent
                val nameOfStyles = "${target.name}.Styles"
                val markup = "<$nameOfStyles>\n$indent${at(style, indent)}\n</$nameOfStyles>"
                val formatted = at(markup, padding)
                if (target.empty) AxamlInsertion.create(source, target, formatted) ?: return null
                else AxamlInsertion(tag.end, tag.end, "\n$padding$formatted")
            }
        }
        if (target.instanceName != null) return listOf(edit)
        val nameEdit = tag.edit("Name", name)
        // Adding an attribute and opening a self-closing element may share the slash offset.
        return if (nameEdit.start == edit.start && nameEdit.end == nameEdit.start) {
            listOf(edit.copy(text = nameEdit.text + edit.text))
        } else listOf(edit, nameEdit)
    }

    private fun formatStyle(prefix: String, selector: String, indent: String, tracks: List<AnimationTrack>): String =
        buildString {
            fun line(level: Int, markup: String) {
                append(indent.repeat(level)).appendLine(markup)
            }
            line(0, "<${prefix}Style Selector=\"$selector\">")
            line(1, "<!-- AvaloniaStudio timeline -->")
            line(1, "<${prefix}Style.Animations>")
            for (track in tracks) {
                fun timeSpan(ms: Int) = "%02d:%02d:%02d.%03d".format(Locale.ROOT, ms / 3_600_000,
                    ms / 60_000 % 60, ms / 1000 % 60, ms % 1000)
                val duration = timeSpan(track.duration)
                line(2, "<${prefix}Animation Duration=\"$duration\" FillMode=\"Forward\">")
                track.curve?.let { curve ->
                    line(3, "<${prefix}Animation.Easing>")
                    line(4, "<${prefix}SplineEasing X1=\"${curve.x1}\" Y1=\"${curve.y1}\" X2=\"${curve.x2}\" Y2=\"${curve.y2}\" />")
                    line(3, "</${prefix}Animation.Easing>")
                }
                fun frame(key: AnimationKey, held: Boolean) {
                    if (held) line(3, "<!-- AvaloniaStudio held value -->")
                    val spline = key.curve?.takeUnless { held }?.let { " KeySpline=\"${it.x1},${it.y1},${it.x2},${it.y2}\"" }.orEmpty()
                    val property = animationSetterProperty(track.property, prefix)
                    line(3, "<${prefix}KeyFrame KeyTime=\"${timeSpan(key.time)}\"$spline>")
                    line(4, "<${prefix}Setter Property=\"$property\" Value=\"${StringUtil.escapeXmlEntities(key.value)}\" />")
                    line(3, "</${prefix}KeyFrame>")
                }
                val keys = track.keys.sortedBy { it.time }
                if (keys.first().time > 0) frame(keys.first().copy(time = 0), true)
                keys.forEach { frame(it, false) }
                if (keys.last().time < track.duration) frame(keys.last().copy(time = track.duration), true)
                line(2, "</${prefix}Animation>")
            }
            line(1, "</${prefix}Style.Animations>")
            append("</${prefix}Style>")
        }
}

internal fun animationSetterProperty(name: String, prefix: String = "") =
    if ('.' in name && !name.substringBefore('.').endsWith("Transform")) "($prefix$name)" else name
