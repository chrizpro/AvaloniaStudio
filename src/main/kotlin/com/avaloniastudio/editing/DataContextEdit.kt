package com.avaloniastudio.editing

import com.avaloniastudio.preview.DesignTarget

internal enum class DataContextScope(private val label: String) {
    RUNTIME("Runtime and designer"),
    PREVIEW("Designer only");

    fun property(owner: String): String = if (this == PREVIEW) "Design.DataContext" else "$owner.DataContext"

    override fun toString(): String = label
}

internal class DataContextType private constructor(val name: String, val namespace: String?) {
    companion object {
        private val identifier = """[\p{L}_][\p{L}\p{N}_]*"""
        private val qualifiedType = Regex("$identifier(?:\\.$identifier)+")
        private val axamlType = Regex("($identifier):$identifier")

        fun parse(input: String, boundPrefix: (String) -> Boolean): DataContextType? {
            val type = input.trim()
            val prefix = axamlType.matchEntire(type)?.groupValues?.get(1)
            return when {
                prefix != null && boundPrefix(prefix) -> DataContextType(type, null)
                qualifiedType.matches(type) -> DataContextType(type.substringAfterLast('.'), type.substringBeforeLast('.'))
                else -> null
            }
        }
    }
}

internal fun createDataContextEdit(
    source: String, target: DesignTarget, scope: DataContextScope, type: DataContextType, root: AxamlStartTag,
): List<AxamlInsertion>? {
    val tag = AxamlStartTag.read(source, target.start, target.name) ?: return null
    val prefix = target.name.substringBefore(':', "").let { if (it.isEmpty()) "" else "$it:" }
    val namespaces = root.attributeNames().filter { it == "xmlns" || it.startsWith("xmlns:") }
        .associate { it.substringAfter(':', "") to root.value(it) }.toMutableMap()
    val originalPrefixes = namespaces.keys.toSet()
    fun qualify(name: String, namespace: String, preferredPrefix: String): String {
        val prefix = namespaces.entries.firstOrNull { it.value == namespace }?.key
            ?: generateSequence(1) { it + 1 }.map { if (it == 1) preferredPrefix else "$preferredPrefix$it" }
                .first { it !in namespaces }.also { namespaces[it] = namespace }
        return if (prefix.isEmpty()) name else "$prefix:$name"
    }
    val propertyName = scope.property(target.name.substringAfter(':'))
    val property = if (scope == DataContextScope.PREVIEW) qualify(propertyName, "https://github.com/avaloniaui", "avalonia")
        else prefix + propertyName
    val objectName = type.namespace?.let { qualify(type.name, "using:$it", "vm") } ?: type.name
    val lineStart = source.lastIndexOf('\n', target.start - 1) + 1
    val indent = source.substring(lineStart, target.start).takeWhile { it == ' ' || it == '\t' }
    val childIndent = indent + if ('\t' in indent) "\t" else "  "
    val markup = "\n$childIndent<$property><$objectName /></$property>"
    val propertyEdit = if (target.empty) {
        val slash = tag.end - 2
        if (source.getOrNull(slash) != '/') return null
        val start = if (source.getOrNull(slash - 1) == ' ') slash - 1 else slash
        AxamlInsertion(start, tag.end, ">$markup\n$indent</${target.name}>")
    } else {
        val following = if (source.startsWith("</", tag.end)) "\n$indent" else ""
        AxamlInsertion(tag.end, tag.end, markup + following)
    }
    val declarations = namespaces.filterKeys { it !in originalPrefixes }
    if (declarations.isEmpty()) return listOf(propertyEdit)
    val attributes = declarations.entries.joinToString("") { (prefix, namespace) -> " xmlns:$prefix=\"$namespace\"" }
    return listOf(root.addAttributes(attributes), propertyEdit)
}
