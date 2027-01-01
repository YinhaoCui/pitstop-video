package app.pitstop.video.ui

import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.listSaver
import app.pitstop.video.core.LengthFilter
import app.pitstop.video.core.ListSort
import app.pitstop.video.core.ListView
import app.pitstop.video.core.Picked
import app.pitstop.video.core.SourceId
import app.pitstop.video.core.VideoItem

/** The options picked on the platform (Sort & filter), as key, value, key, value ... */
internal val PickedSaver: Saver<Picked, Any> = listSaver(
    save = { it.flatMap { (group, option) -> listOf(group, option) } },
    restore = { saved -> saved.chunked(2).associate { it[0] to it[1] } },
)

/** How a list is sorted and filtered in the app. */
internal val ListViewSaver: Saver<ListView, Any> = listSaver(
    save = { v -> listOf(v.sort.name, v.length.name, v.text) + v.platforms.map { it.name } },
    restore = { ListView(ListSort.valueOf(it[0]), LengthFilter.valueOf(it[1]), it[2], it.drop(3).mapTo(LinkedHashSet(), SourceId::valueOf)) },
)

private const val FOLDER_FIELDS = 6

/** The opened folders, outermost first: what a row and [app.pitstop.video.core.VideoSource.browse] need of each. */
internal val FoldersSaver: Saver<List<VideoItem>, Any> = listSaver<List<VideoItem>, String?>(
    save = { l -> l.flatMap { listOf(it.source.name, it.id, it.title, it.author, it.thumbnailUrl, it.extra) } },
    restore = { saved ->
        saved.chunked(FOLDER_FIELDS).map { VideoItem(SourceId.valueOf(it[0]!!), it[1]!!, it[2]!!, author = it[3], thumbnailUrl = it[4], extra = it[5]) }
    },
)
