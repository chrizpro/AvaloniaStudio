package com.avaloniastudio.preview

internal data class VisualState(val name: String, val values: Map<String, String> = emptyMap()) {
    override fun toString() = name
}

internal enum class StateEasing(private val title: String, val curve: AnimationCurve? = null) {
    LINEAR("Linear"),
    EASE_IN("Ease in", AnimationCurve(0.42, 0.0, 1.0, 1.0)),
    EASE_OUT("Ease out", AnimationCurve(0.0, 0.0, 0.58, 1.0)),
    EASE_IN_OUT("Ease in and out", AnimationCurve(0.42, 0.0, 0.58, 1.0));

    override fun toString() = title
}

internal data class StateTransition(
    val from: String, val to: String, val duration: Int, val easing: StateEasing,
) {
    override fun toString() = "$from → $to"
}

internal data class VisualStates(
    val states: List<VisualState> = emptyList(),
    val transitions: List<StateTransition> = emptyList(),
) {
    fun valid(): Boolean {
        val names = states.map { it.name }.toSet()
        return names.size == states.size && names.all(STATE_NAME::matches) &&
            transitions.map { it.from to it.to }.distinct().size == transitions.size &&
            transitions.all { it.from in names && it.to in names && it.from != it.to &&
                it.duration > 0 && it.easing in StateEasing.entries }
    }

    fun rename(old: String, name: String) = copy(
        states = states.map { if (it.name == old) it.copy(name = name) else it },
        transitions = transitions.map { it.copy(from = if (it.from == old) name else it.from,
            to = if (it.to == old) name else it.to) },
    )

    fun remove(name: String) = copy(
        states = states.filterNot { it.name == name },
        transitions = transitions.filterNot { it.from == name || it.to == name },
    )

    fun endpoints(edge: StateTransition): Pair<VisualState, VisualState> =
        states.first { it.name == edge.from } to states.first { it.name == edge.to }

    fun sample(edge: StateTransition, progress: Double, properties: List<TimelineProperty>): Map<String, String> {
        val (from, to) = endpoints(edge)
        val eased = edge.easing.curve?.map(progress) ?: progress
        return properties.filter { it.editable && it.attribute in from.values && it.attribute in to.values }
            .associate { property ->
                property.attribute to property.interpolate(from.values.getValue(property.attribute),
                    to.values.getValue(property.attribute), eased)
            }
    }

    companion object {
        val STATE_NAME = Regex("[A-Za-z_][A-Za-z0-9_]*")
    }
}
