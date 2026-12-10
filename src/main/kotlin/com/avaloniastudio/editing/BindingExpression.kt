package com.avaloniastudio.editing

internal object BindingExpression {
    enum class Mode(val description: String) {
        Default("Use the target property's default"),
        OneWay("Source → target"),
        TwoWay("Source ↔ target"),
        OneTime("Read once per data context"),
        OneWayToSource("Target → source");

        override fun toString(): String = "$name · $description"
    }

    private val binding = Regex("""^\{(?:Binding|CompiledBinding|ReflectionBinding)(?:\s.*)?}$""", RegexOption.DOT_MATCHES_ALL)
    private val simplePath = Regex("""[\p{L}\p{N}_.$#\[\]!]+""")
    private val extension = Regex("""^\{\w+""")
    private val modeParameter = Regex("""^\s*Mode\s*=\s*""")

    fun isBinding(value: String): Boolean = binding.matches(value.trim())

    fun fromInput(value: String): String? {
        val text = value.trim()
        return when {
            text.isEmpty() || isBinding(text) -> text
            simplePath.matches(text) -> "{ReflectionBinding $text}"
            else -> null
        }
    }

    fun mode(value: String): Mode {
        val parameters = parameters(value) ?: return Mode.Default
        val mode = parameters.firstNotNullOfOrNull { part ->
            modeParameter.find(part)?.let { part.substring(it.range.last + 1).trim().trim('\'', '"') }
        }
        return Mode.entries.firstOrNull { it.name.equals(mode, ignoreCase = true) } ?: Mode.Default
    }

    fun withMode(input: String, mode: Mode): String? {
        val binding = fromInput(input)?.ifEmpty { "{ReflectionBinding}" } ?: return null
        val parameters = parameters(binding)?.toMutableList() ?: return null
        val index = parameters.indexOfFirst { modeParameter.containsMatchIn(it) }
        if (index >= 0) {
            if (mode == Mode.Default) parameters.removeAt(index)
            else parameters[index] = parameters[index].takeWhile(Char::isWhitespace) + "Mode=${mode.name}"
        } else if (mode != Mode.Default) {
            parameters.add(if (parameters.isEmpty()) "Mode=${mode.name}" else " Mode=${mode.name}")
        }
        val head = extension.find(binding)?.value ?: return null
        return if (parameters.isEmpty()) "$head}" else "$head ${parameters.joinToString(",").trimStart()}}"
    }

    private fun parameters(value: String): List<String>? {
        val text = value.trim().takeIf(::isBinding) ?: return null
        val head = extension.find(text)?.value ?: return null
        val body = text.substring(head.length, text.lastIndex).trimStart()
        if (body.isBlank()) return emptyList()
        val parts = mutableListOf<String>()
        val delimiters = ArrayDeque<Char>()
        var quote: Char? = null
        var start = 0
        var escaped = false
        for ((index, char) in body.withIndex()) {
            if (escaped) { escaped = false; continue }
            if (char == '\\') { escaped = true; continue }
            if (quote != null) {
                if (char == quote) quote = null
                continue
            }
            when (char) {
                '\'', '"' -> quote = char
                '{' -> delimiters.addLast('}')
                '[' -> delimiters.addLast(']')
                '(' -> delimiters.addLast(')')
                '}', ']', ')' -> if (delimiters.removeLastOrNull() != char) return null
                ',' -> if (delimiters.isEmpty()) {
                    parts.add(body.substring(start, index))
                    start = index + 1
                }
            }
        }
        if (quote != null || delimiters.isNotEmpty() || escaped) return null
        parts.add(body.substring(start))
        return parts
    }
}
