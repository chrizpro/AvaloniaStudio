package com.avaloniastudio.editing

import com.avaloniastudio.preview.DesignTarget
import com.avaloniastudio.preview.ElementRange
import com.intellij.openapi.util.text.StringUtil

internal class LiteralItems private constructor(
    private val source: String,
    private val parent: DesignTarget,
    private val itemName: String,
    private val items: List<Pair<DesignTarget, AxamlStartTag>>,
) {
    val values: List<String> get() = items.map { (_, tag) -> tag.value("Content").orEmpty().removePrefix("{}") }

    fun edits(values: List<String>): List<AxamlInsertion>? {
        val existing = this.values
        val retained = minOf(values.size, existing.size)
        return buildList {
            for (index in 0 until retained) {
                if (existing[index] != values[index]) add(items[index].second.edit("Content", xamlLiteral(values[index])))
            }
            for ((target, tag) in items.drop(retained)) {
                // Use exact element offsets so adjacent comments and inline siblings survive.
                val end = tag.elementEnd(source, ElementRange(target.name, target.start, target.end, target.empty)) ?: return null
                add(AxamlInsertion(target.start, end, ""))
            }
            val appended = values.drop(retained)
            if (appended.isNotEmpty()) {
                val prefix = parent.name.substringBefore(':', "").let { if (it.isEmpty()) "" else "$it:" }
                val markup = appended.map { value ->
                    "<$prefix$itemName Content=\"${StringUtil.escapeXmlEntities(xamlLiteral(value))}\" />"
                }
                add(AxamlInsertion.create(source, ElementRange(parent.name, parent.start, parent.end, parent.empty), markup)
                    ?: return null)
            }
        }
    }

    companion object {
        fun read(source: String, parent: DesignTarget, targets: List<DesignTarget>): LiteralItems? {
            val kind = when (parent.kind) {
                "ComboBox" -> "ComboBoxItem"
                "ListBox" -> "ListBoxItem"
                else -> return null
            }
            val tag = AxamlStartTag.read(source, parent.start, parent.name) ?: return null
            if (tag.value("ItemsSource") != null || tag.value("Items") != null) return null
            var cursor = tag.end
            val items = targets.filter { it.parentStart == parent.start && it.directChild }.sortedBy(DesignTarget::start)
            val entries = items.map { item ->
                if (!emptyMarkup(source.substring(cursor, item.start)) || item.kind != kind) return null
                val itemTag = AxamlStartTag.read(source, item.start, item.name) ?: return null
                val range = ElementRange(item.name, item.start, item.end, item.empty)
                val content = itemTag.value("Content") ?: return null
                if (itemTag.attributeNames().any { it != "Content" } || content.isBlank() || '\n' in content || '\r' in content ||
                    (content.trimStart().startsWith('{') && !content.startsWith("{}")) ||
                    (!item.empty && !source.substring(itemTag.end, item.end).isBlank())) return null
                cursor = itemTag.elementEnd(source, range) ?: return null
                item to itemTag
            }
            if (!parent.empty && !emptyMarkup(source.substring(cursor, parent.end))) return null
            return LiteralItems(source, parent, kind, entries)
        }

        private val comments = Regex("""(?s)<!--.*?-->""")
        private fun emptyMarkup(text: String) = comments.replace(text, "").isBlank()
        private fun xamlLiteral(value: String) = if (value.trimStart().startsWith('{')) "{}$value" else value
    }
}
