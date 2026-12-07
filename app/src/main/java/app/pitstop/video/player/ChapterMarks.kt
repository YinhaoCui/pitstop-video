package app.pitstop.video.player

import app.pitstop.video.core.Chapter
import app.pitstop.video.core.SourceId
import app.pitstop.video.core.VideoItem

/** Chapters on a progress bar: a mark where each chapter after the first starts. */
object ChapterMarks {
    /** Chapters are looked up for videos (and podcasts), never for songs, radio or live streams. */
    fun wanted(item: VideoItem): Boolean = !item.source.live && (!item.source.music || item.source == SourceId.PODCASTS)

    /** Start times (ms) of the marks: every chapter's start except one at the very beginning. */
    fun times(chapters: List<Chapter>): LongArray = chapters.map { it.startMs }.filter { it > 0 }.toLongArray()

    /** The marks as fractions of [durationMs] (0..1, exclusive); none while the length is unknown. */
    fun fractions(chapters: List<Chapter>, durationMs: Long): FloatArray =
        if (durationMs <= 0) FloatArray(0)
        else times(chapters).filter { it < durationMs }.map { it.toFloat() / durationMs }.toFloatArray()
}
