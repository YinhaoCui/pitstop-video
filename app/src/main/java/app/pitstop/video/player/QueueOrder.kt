package app.pitstop.video.player

import app.pitstop.video.core.VideoItem

/** Identifies a queue item: the same id on another platform, or another part, is another item. */
internal fun keyOf(item: VideoItem) = "${item.source}:${item.id}:${item.part}"

/**
 * The queue in the order it was given, so shuffle can be turned off again. Pure, so it's unit-tested;
 * the hub keeps it in step with its queue edits. [shuffle] puts items in random order.
 */
internal class QueueOrder(private val shuffle: (List<VideoItem>) -> List<VideoItem> = { it.shuffled() }) {
    /** The queue in the order it was given. */
    var unshuffled: List<VideoItem> = emptyList()
        private set

    /** A new queue: [queue] is its given order. */
    fun reset(queue: List<VideoItem>) {
        unshuffled = queue
    }

    /**
     * A new queue starting at [index]: the queue to play and where. Shuffled, the picked item comes
     * first and the rest follow in random order.
     */
    fun start(queue: List<VideoItem>, index: Int, shuffled: Boolean): QueueOps.Result {
        unshuffled = queue
        if (!shuffled) return QueueOps.Result(queue, index)
        val first = queue[index]
        return QueueOps.Result(listOf(first) + shuffle(queue - first), 0)
    }

    /** [items] were added to the queue. */
    fun added(items: List<VideoItem>) {
        unshuffled = unshuffled + items
    }

    /** [items] left the queue. Returns the order before, for [putBack]. */
    fun removed(items: List<VideoItem>): List<VideoItem> {
        val before = unshuffled
        unshuffled = items.fold(unshuffled) { acc, item -> acc - item }
        return before
    }

    /** [items] are back in the queue, at their places in the order [before] they left (what was added since stays). */
    fun putBack(items: List<VideoItem>, before: List<VideoItem>) {
        val (known, new) = items.partition { it in before }
        val entries = known.distinct().map { IndexedValue(before.indexOf(it), it) }
        unshuffled = QueueOps.putBack(unshuffled, -1, entries).queue + new
    }

    /** Only the items in [kept] remain. */
    fun keepOnly(kept: List<VideoItem>) {
        unshuffled = unshuffled.filter { it in kept }
    }

    /** More items arrived for the end of the queue: how they are appended (random order when [shuffled]). */
    fun more(found: List<VideoItem>, shuffled: Boolean): List<VideoItem> {
        unshuffled = unshuffled + found
        return if (shuffled) shuffle(found) else found
    }

    /** Shuffle on: the tracks after [index] in random order; [queue] is remembered as the given order. */
    fun shuffleOn(queue: List<VideoItem>, index: Int): List<VideoItem> {
        unshuffled = queue
        val rest = shuffle(queue.drop(index + 1))
        return queue.take(index + 1) + rest
    }

    /**
     * Shuffle off: the given order back, at the playing item [current]; null when [current] isn't in it.
     * [queue] stands in when no order was remembered.
     */
    fun shuffleOff(queue: List<VideoItem>, current: VideoItem): QueueOps.Result? {
        val original = unshuffled.ifEmpty { queue }
        val at = original.indexOf(current)
        return if (at < 0) null else QueueOps.Result(original, at)
    }
}
