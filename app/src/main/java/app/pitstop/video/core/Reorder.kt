package app.pitstop.video.core

/** Drag to reorder (pure, unit-tested): moving one entry of a list, and where a marked entry ends up. */
object Reorder {
    /** [list] with the entry at [from] moved to [to]; unchanged when either is out of range. */
    fun <T> move(list: List<T>, from: Int, to: Int): List<T> {
        if (from !in list.indices || to !in list.indices || from == to) return list
        return list.toMutableList().apply { add(to, removeAt(from)) }
    }

    /** Where the entry at [index] (the playing item, say) is after moving [from] to [to]. */
    fun follow(index: Int, from: Int, to: Int): Int = when {
        index == from -> to
        from < index && to >= index -> index - 1
        from > index && to <= index -> index + 1
        else -> index
    }
}
