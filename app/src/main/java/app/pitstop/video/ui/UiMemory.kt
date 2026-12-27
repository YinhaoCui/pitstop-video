package app.pitstop.video.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.LocalSaveableStateRegistry
import androidx.compose.runtime.saveable.SaveableStateRegistry
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect

/**
 * Where the user was in the app (page, platform, feed, open player ...), kept for as long as the app runs.
 * Swiping the app out of the recent apps while something plays ends the screen but not the app; opened again
 * from the notification it is a new screen, for which Android has no saved state, and it started on the first page.
 */
internal object UiMemory {
    var state: Map<String, List<Any?>>? = null
}

private const val KEY = "ui-memory"

/** Everything `rememberSaveable` in [content] also survives in [UiMemory]; Android's own saved state goes first. */
@Composable
internal fun KeepWhileRunning(content: @Composable () -> Unit) {
    val parent = LocalSaveableStateRegistry.current
    val registry = remember {
        @Suppress("UNCHECKED_CAST")
        val saved = parent?.consumeRestored(KEY) as? Map<String, List<Any?>>
        SaveableStateRegistry(saved ?: UiMemory.state) { parent?.canBeSaved(it) ?: true }
    }
    CompositionLocalProvider(LocalSaveableStateRegistry provides registry, content = content)
    // After the content, so on leaving this runs before what is in it is forgotten.
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { UiMemory.state = registry.performSave() }
    DisposableEffect(registry) {
        val entry = parent?.registerProvider(KEY) { registry.performSave() }
        onDispose {
            UiMemory.state = registry.performSave()
            entry?.unregister()
        }
    }
}
