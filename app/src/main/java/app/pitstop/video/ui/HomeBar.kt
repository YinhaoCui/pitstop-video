package app.pitstop.video.ui

import ui.feice.mochi.basic.MochiProgressBar
import androidx.compose.runtime.CompositionLocalProvider
import ui.feice.mochi.theme.LocalContentColor
import ui.feice.mochi.theme.MochiTheme
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.pitstop.video.AppGraph
import app.pitstop.video.R
import app.pitstop.video.core.S
import kotlinx.collections.immutable.persistentListOf
import ui.feice.mochi.basic.MochiTabBar
import ui.feice.mochi.basic.MochiTabBarDefaults
import ui.feice.mochi.basic.MochiTabBarScrollBehavior
import ui.feice.mochi.basic.MochiTabBarSearch
import ui.feice.mochi.basic.MochiTabItem

/** The pages are switched with the bar at the bottom ([HomeBar]) and not with the header: narrow phones. */
internal val LocalBottomNav = compositionLocalOf { false }

/** What [HomeBar] covers at the bottom of a page; 0 where there is none. */
internal val LocalBottomRoom = compositionLocalOf { 0.dp }

/** Lets the end of a list scroll out from under [HomeBar]. */
@Composable
internal fun bottomRoom(): PaddingValues = PaddingValues(bottom = LocalBottomRoom.current)

/** The room [HomeBar] takes, the system's navigation bar included. */
@Composable
internal fun homeBarRoom(player: Boolean): Dp =
    WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + BAR + EDGE * 2 + if (player) PLAYER else 0.dp

private val BAR = 60.dp
private val EDGE = 8.dp
/** The player strip (48) and the gap under it (8), both set by [MochiTabBar]. */
private val PLAYER = 56.dp

/**
 * Narrow phones: Video / Music / Live / Library at the bottom with the search button beside them, and what
 * plays in a strip above ([MiniPlayerStrip]). Scrolling down folds both into one line.
 */
@Composable
internal fun HomeBar(
    graph: AppGraph, selected: Int, onSelect: (Int) -> Unit, scroll: MochiTabBarScrollBehavior,
    /** Null where there is nothing to search. */
    onSearch: (() -> Unit)?,
    player: Boolean, onOpenPlayer: () -> Unit, modifier: Modifier = Modifier,
) {
    val labels = listOf(S.video, S.music, S.live, S.library)
    val items = remember(labels) {
        persistentListOf(
            tab(labels[0], R.drawable.ic_video), tab(labels[1], R.drawable.ic_music),
            tab(labels[2], R.drawable.ic_live), tab(labels[3], R.drawable.ic_person),
        )
    }
    // The list fades out below the bar, so no cut-off rows show beside and between its parts.
    val ground = MochiTheme.colorScheme.background
    Box(modifier.fillMaxWidth().background(Brush.verticalGradient(0f to ground.copy(alpha = 0f), 0.6f to ground.copy(alpha = 0.85f), 1f to ground)), Alignment.Center) { MochiTabBar(
        selectedIndex = selected, onSelect = onSelect, items = items,
        modifier = Modifier.padding(horizontal = 12.dp, vertical = EDGE),
        scrollBehavior = scroll,
        colors = MochiTabBarDefaults.colors(selectedContent = MochiTheme.colorScheme.primary),
        behavior = MochiTabBarDefaults.behavior(height = BAR),
        // Only the button: the field with the platform's suggestions opens at the top of the page.
        search = onSearch?.let { open ->
            MochiTabBarSearch(active = false, onActiveChange = { if (it) open() }, query = "", onQueryChange = {}, placeholder = S.search)
        },
        accessory = if (player) { { inline -> MiniPlayerStrip(graph, inline, onOpenPlayer) } } else null,
    ) }
}

private fun tab(label: String, icon: Int) = MochiTabItem(label) { tint -> Icon(painterResource(icon), null, Modifier.size(24.dp), tint = tint) }

/** What plays, in the strip of [HomeBar]: tap or swipe up opens the player, sideways skips. [inline]: folded beside the tab, less room. */
@Composable
private fun MiniPlayerStrip(graph: AppGraph, inline: Boolean, onOpen: () -> Unit) {
    val s by graph.hub.state.collectAsStateWithLifecycle()
    val item = s.current ?: return
    val art by produceState(graph.thumbnails.cached(item), item) { value = graph.thumbnails.load(item) }
    CompositionLocalProvider(LocalContentColor provides MochiTheme.colorScheme.onSurface) { Box(Modifier.fillMaxSize().clip(CircleShape).clickable(onClick = onOpen)) {
        Row(
            Modifier.fillMaxSize().swipeMiniPlayer(onOpen, if (s.soloLive) null else graph.hub::skipInList).padding(start = 6.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.size(36.dp).clip(CircleShape).background(MochiTheme.colorScheme.surfaceContainerHighest), contentAlignment = Alignment.Center) {
                art?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
                    ?: Icon(painterResource(if (s.isMusic) R.drawable.ic_music else R.drawable.ic_video), null, Modifier.size(20.dp))
            }
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(item.title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MochiTheme.textStyles.labelLarge)
                val sub = s.error ?: item.author.orEmpty()
                if (sub.isNotEmpty() && (!inline || s.error != null)) Text(
                    sub, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MochiTheme.textStyles.labelSmall,
                    color = if (s.error != null) MochiTheme.colorScheme.error else MochiTheme.colorScheme.onSurfaceVariant,
                )
            }
            IconButton(onClick = graph.hub::togglePause) {
                Icon(painterResource(if (s.wantsToPlay) R.drawable.ic_pause else R.drawable.ic_play), S.playPause)
            }
            // A stream playing on its own has nothing next.
            if (!s.soloLive && !inline) IconButton(onClick = { graph.hub.skipInList(1) }) { Icon(painterResource(R.drawable.ic_skip_next), S.next) }
        }
        if (s.loading || s.buffering) MochiProgressBar(Modifier.align(Alignment.BottomCenter).fillMaxWidth(), height = 2.dp)
    } }
}
