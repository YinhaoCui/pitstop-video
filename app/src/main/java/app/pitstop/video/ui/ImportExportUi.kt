package app.pitstop.video.ui

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.runtime.mutableStateMapOf
import app.pitstop.video.core.Blocklist
import app.pitstop.video.importer.Backup
import app.pitstop.video.importer.BackupFile
import app.pitstop.video.importer.BackupMerge
import app.pitstop.video.importer.BackupSection
import app.pitstop.video.importer.RestoreMode
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import app.pitstop.video.AppGraph
import app.pitstop.video.R
import app.pitstop.video.core.Playlist
import app.pitstop.video.core.S
import app.pitstop.video.core.Settings
import app.pitstop.video.core.SourceId
import app.pitstop.video.core.VideoItem
import app.pitstop.video.importer.ImportRead
import app.pitstop.video.importer.MatchOutcome
import app.pitstop.video.importer.PlaylistFiles
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

/** Platforms songs / videos can be matched on, in the default search order. */
private val MUSIC_MATCH = listOf(SourceId.NETEASE, SourceId.YT_MUSIC, SourceId.BILI_MUSIC, SourceId.SOUNDCLOUD, SourceId.BANDCAMP)
private val VIDEO_MATCH = listOf(SourceId.YOUTUBE, SourceId.BILIBILI)

/**
 * Import: paste a link or song list, or open a file → read → find each track on the chosen platforms
 * (several at a time) → name and save. Pitstop files are restored as they are.
 */
private sealed interface ImportPhase {
    data object Input : ImportPhase
    data object Reading : ImportPhase
    data class Matching(val read: ImportRead) : ImportPhase
    data class Restore(val backup: Backup) : ImportPhase
}

private data class ImportNotice(val text: String, val isError: Boolean)

@Composable
fun ImportDialog(graph: AppGraph, onDismiss: () -> Unit, onSaved: (String) -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var input by remember { mutableStateOf("") }
    var music by remember { mutableStateOf(true) }
    val hidden by Settings.hiddenSources.collectAsState()
    var matchOn by remember(music) { mutableStateOf((if (music) MUSIC_MATCH else VIDEO_MATCH).filter { it !in hidden }) }
    var phase by remember { mutableStateOf<ImportPhase>(ImportPhase.Input) }
    var notice by remember { mutableStateOf<ImportNotice?>(null) }
    val outcomes = remember { mutableStateListOf<MatchOutcome?>() }
    var name by remember { mutableStateOf("") }
    var importJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }

    fun start(text: String) {
        importJob?.cancel()
        notice = null
        phase = ImportPhase.Reading
        importJob = scope.launch {
            try {
                // A Pitstop file restores whole playlists, no matching; a full backup asks per section first.
                withContext(Dispatchers.Default) { BackupFile.decode(text) }?.let { b ->
                    if (b.hasExtras) {
                        phase = ImportPhase.Restore(b)
                        return@launch
                    }
                    b.playlists.forEach { graph.playlists.create(it.name, it.items) }
                    notice = ImportNotice(app.pitstop.video.core.I18n.s.importedPlaylists(b.playlists.size), isError = false)
                    phase = ImportPhase.Input
                    return@launch
                }
                if (BackupFile.claimsFormat(text)) {
                    notice = ImportNotice(app.pitstop.video.core.I18n.s.backupDamaged, isError = true)
                    phase = ImportPhase.Input
                    return@launch
                }
                val r = withContext(Dispatchers.IO) { graph.importer.read(text, music) }
                name = r.name
                outcomes.clear()
                repeat(r.toMatch.size) { outcomes.add(null) }
                phase = ImportPhase.Matching(r)
                val gate = Semaphore(4)
                r.toMatch.mapIndexed { i, t ->
                    async(Dispatchers.IO) {
                        val result = gate.withPermit { graph.importer.match(t, matchOn) }
                        withContext(Dispatchers.Main) { outcomes[i] = result }
                    }
                }.awaitAll()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                notice = ImportNotice(e.message ?: e.javaClass.simpleName, isError = true)
                phase = ImportPhase.Input
            }
        }
    }

    val openFile = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) {
            importJob?.cancel()
            phase = ImportPhase.Reading
            notice = null
            importJob = scope.launch {
                val text = withContext(Dispatchers.IO) {
                    runCatching {
                        ctx.contentResolver.openInputStream(uri)?.use { it.readBytes().toString(Charsets.UTF_8) }
                    }.getOrNull()
                }
                if (text != null) start(text) else phase = ImportPhase.Input
            }
        }
    }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxWidth(0.94f).fillMaxHeight(0.9f), shape = MaterialTheme.shapes.extraLarge, color = MaterialTheme.colorScheme.surfaceContainerHigh) {
            Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(S.importTitle, Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                    IconButton(onClick = onDismiss) { Icon(painterResource(R.drawable.ic_close), S.close) }
                }
                notice?.let { n ->
                    Text(
                        n.text,
                        color = if (n.isError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
                when (val cur = phase) {
                    ImportPhase.Input -> {
                        Text(S.importHint, style = MaterialTheme.typography.bodySmall)
                        OutlinedTextField(input, { input = it }, Modifier.fillMaxWidth().heightIn(min = 120.dp, max = 220.dp))
                        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                            listOf(true to S.importAsMusic, false to S.importAsVideo).forEachIndexed { i, (m, label) ->
                                SegmentedButton(selected = music == m, onClick = { music = m }, shape = SegmentedButtonDefaults.itemShape(i, 2), icon = {}) { Text(label) }
                            }
                        }
                        Text(S.importMatchOn, style = MaterialTheme.typography.labelLarge)
                        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            (if (music) MUSIC_MATCH else VIDEO_MATCH).forEach { id ->
                                FilterChip(
                                    selected = id in matchOn,
                                    onClick = { matchOn = if (id in matchOn) matchOn - id else (matchOn + id).sortedBy { (if (music) MUSIC_MATCH else VIDEO_MATCH).indexOf(it) } },
                                    label = { Text(S.sourceName(id)) },
                                )
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(onClick = { start(input) }, enabled = input.isNotBlank() && matchOn.isNotEmpty()) { Text(S.importStart) }
                            OutlinedButton(onClick = { openFile.launch(arrayOf("text/*", "application/json", "application/octet-stream")) }) { Text(S.importOpenFile) }
                        }
                    }
                    ImportPhase.Reading -> {
                        Text(S.importReading)
                        LinearProgressIndicator(Modifier.fillMaxWidth())
                    }
                    is ImportPhase.Restore -> {
                        val b = cur.backup
                        RestoreChoices(b, Modifier.weight(1f)) { modes, applySettings ->
                            scope.launch {
                                withContext(Dispatchers.Default) { restoreBackup(graph, b, modes, applySettings) }
                                notice = ImportNotice(app.pitstop.video.core.I18n.s.restoreDone, isError = false)
                                phase = ImportPhase.Input
                            }
                        }
                    }
                    is ImportPhase.Matching -> {
                        val r = cur.read
                        val done = outcomes.count { it != null }
                        val found = outcomes.count { it?.item != null }
                        Text(S.importFrom(r.from), style = MaterialTheme.typography.labelLarge)
                        if (r.toMatch.isNotEmpty()) {
                            Text(if (done < r.toMatch.size) S.importMatching(done, r.toMatch.size) else S.importSummary(found, r.toMatch.size))
                            LinearProgressIndicator(progress = { if (r.toMatch.isEmpty()) 1f else done.toFloat() / r.toMatch.size }, modifier = Modifier.fillMaxWidth())
                        }
                        OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth(), singleLine = true, label = { Text(S.importName) })
                        LazyColumn(Modifier.weight(1f)) {
                            itemsIndexed(r.ready) { _, v -> ImportRow(v.title, v.author, S.sourceName(v.source), ok = true) }
                            itemsIndexed(r.toMatch) { i, t ->
                                val o = outcomes.getOrNull(i)
                                ImportRow(
                                    title = (t.artists.firstOrNull()?.let { "$it - " } ?: "") + t.title,
                                    sub = o?.item?.let { "→ ${it.title}" } ?: if (o != null) S.importNotMatched else "…",
                                    badge = o?.item?.source?.let(S::sourceName),
                                    ok = o?.item != null,
                                )
                            }
                        }
                        val items = r.ready + outcomes.mapNotNull { it?.item }
                        Button(
                            onClick = {
                                val p = graph.playlists.create(name.ifBlank { r.from }, items)
                                onSaved(p.id)
                            },
                            enabled = items.isNotEmpty() && done == r.toMatch.size,
                            modifier = Modifier.fillMaxWidth(),
                        ) { Text(S.importSave) }
                    }
                }
            }
        }
    }
}

/** Composables can't read S outside composition; the count text for a restored Pitstop file. */
private fun toastSaveFailed(ctx: android.content.Context) =
    android.widget.Toast.makeText(ctx, app.pitstop.video.core.I18n.s.saveFailed, android.widget.Toast.LENGTH_LONG).show()

/** Writes [text] to the file the user picked off the main thread, and says so when that failed. */
private fun saveText(
    scope: kotlinx.coroutines.CoroutineScope,
    ctx: android.content.Context,
    uri: android.net.Uri,
    text: () -> String,
) {
    val appCtx = ctx.applicationContext
    scope.launch(Dispatchers.IO) {
        val ok = runCatching {
            val out = appCtx.contentResolver.openOutputStream(uri) ?: throw java.io.IOException("no stream")
            out.use { it.write(text().toByteArray()) }
        }.isSuccess
        if (!ok) {
            // An empty or half-written file would be taken for a backup later.
            runCatching { android.provider.DocumentsContract.deleteDocument(appCtx.contentResolver, uri) }
            withContext(Dispatchers.Main) { toastSaveFailed(appCtx) }
        }
    }
}

/** Per section of a full backup: merge (default) or replace; settings are applied or not. */
@Composable
private fun RestoreChoices(b: Backup, modifier: Modifier, onRestore: (Map<BackupSection, RestoreMode>, Boolean) -> Unit) {
    val modes = remember { mutableStateMapOf<BackupSection, RestoreMode>() }
    var applySettings by remember { mutableStateOf(true) }
    Text(S.restoreTitle, style = MaterialTheme.typography.labelLarge)
    Column(modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        val row: @Composable (BackupSection, String) -> Unit = { section, label ->
            ModeRow(label, modes[section] ?: RestoreMode.MERGE) { modes[section] = it }
        }
        if (b.playlists.isNotEmpty()) row(BackupSection.PLAYLISTS, S.backupPlaylists(b.playlists.size))
        b.follows?.let { row(BackupSection.FOLLOWS, S.backupFollows(it.size)) }
        b.blocklist?.let { row(BackupSection.BLOCKLIST, S.backupBlocklist(it.creators.size + it.videos.size + it.categories.size)) }
        b.later?.let { row(BackupSection.LATER, S.backupLater(it.watch.size + it.listen.size)) }
        b.history?.let { row(BackupSection.HISTORY, S.backupHistory(it.size)) }
        if (b.settings != null) CheckRow(S.restoreApplySettings, applySettings) { applySettings = it }
    }
    Button(onClick = { onRestore(modes.toMap(), applySettings) }, modifier = Modifier.fillMaxWidth()) { Text(S.restoreStart) }
}

@Composable
private fun ModeRow(label: String, mode: RestoreMode, onMode: (RestoreMode) -> Unit) {
    Text(label, style = MaterialTheme.typography.bodyMedium)
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
        listOf(RestoreMode.MERGE to S.restoreMerge, RestoreMode.REPLACE to S.restoreReplace).forEachIndexed { i, (m, name) ->
            SegmentedButton(selected = mode == m, onClick = { onMode(m) }, shape = SegmentedButtonDefaults.itemShape(i, 2), icon = {}) { Text(name) }
        }
    }
}

@Composable
internal fun CheckRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().clickable { onChange(!checked) }, verticalAlignment = Alignment.CenterVertically) {
        Checkbox(checked = checked, onCheckedChange = onChange)
        Text(label, style = MaterialTheme.typography.bodyMedium)
    }
}

/** Puts a backup's sections in place, each merged or replaced as chosen. */
private fun restoreBackup(graph: AppGraph, b: Backup, modes: Map<BackupSection, RestoreMode>, applySettings: Boolean) {
    fun mode(s: BackupSection) = modes[s] ?: RestoreMode.MERGE
    if (b.playlists.isNotEmpty()) {
        graph.playlists.replaceAll(BackupMerge.playlists(graph.playlists.playlists.value, b.playlists, mode(BackupSection.PLAYLISTS)))
    }
    b.follows?.let { graph.creators.replaceAll(BackupMerge.follows(graph.creators.creators.value, it, mode(BackupSection.FOLLOWS))) }
    b.blocklist?.let { Blocklist.replaceAll(BackupMerge.blocklist(Blocklist.rules.value, it, mode(BackupSection.BLOCKLIST))) }
    b.later?.let { graph.later.replaceAll(BackupMerge.later(graph.later.items.value, it, mode(BackupSection.LATER))) }
    b.history?.let { graph.history.replaceAll(BackupMerge.history(graph.history.entries.value, it, mode(BackupSection.HISTORY))) }
    if (applySettings) b.settings?.let(Settings::importJson)
}

/** A backup of the chosen sections of everything on this phone. */
private fun backupOf(graph: AppGraph, chosen: Set<BackupSection>) = Backup(
    playlists = if (BackupSection.PLAYLISTS in chosen) graph.playlists.playlists.value else emptyList(),
    settings = if (BackupSection.SETTINGS in chosen) Settings.exportJson() else null,
    follows = if (BackupSection.FOLLOWS in chosen) graph.creators.creators.value else null,
    blocklist = if (BackupSection.BLOCKLIST in chosen) Blocklist.rules.value else null,
    later = if (BackupSection.LATER in chosen) graph.later.items.value else null,
    history = if (BackupSection.HISTORY in chosen) graph.history.entries.value else null,
)

/** Full backup: a checkbox per section, then the system file picker. */
@Composable
private fun BackupDialog(graph: AppGraph, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val chosen = remember { mutableStateMapOf<BackupSection, Boolean>() }
    fun on(s: BackupSection) = chosen[s] ?: true
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) {
            val snap = backupOf(graph, BackupSection.entries.filter(::on).toSet())
            saveText(scope, ctx, uri) { BackupFile.encode(snap) }
        }
        onDismiss()
    }
    val blocked by Blocklist.rules.collectAsStateWithLifecycle()
    val later by graph.later.items.collectAsStateWithLifecycle()
    val playlists by graph.playlists.playlists.collectAsStateWithLifecycle()
    val creators by graph.creators.creators.collectAsStateWithLifecycle()
    val history by graph.history.entries.collectAsStateWithLifecycle()
    val labels = listOf(
        BackupSection.PLAYLISTS to S.backupPlaylists(playlists.size),
        BackupSection.SETTINGS to S.backupSettings,
        BackupSection.FOLLOWS to S.backupFollows(creators.size),
        BackupSection.BLOCKLIST to S.backupBlocklist(blocked.creators.size + blocked.videos.size + blocked.categories.size),
        BackupSection.LATER to S.backupLater(later.watch.size + later.listen.size),
        BackupSection.HISTORY to S.backupHistory(history.size),
    )
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(S.backupTitle) },
        text = {
            Column {
                Text(S.backupHint, style = MaterialTheme.typography.bodySmall)
                labels.forEach { (s, label) -> CheckRow(label, on(s)) { chosen[s] = it } }
            }
        },
        confirmButton = {
            TextButton(onClick = { save.launch("pitstop-backup.pitstop.json") }, enabled = BackupSection.entries.any(::on)) { Text(S.backupSave) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(S.cancel) } },
    )
}

@Composable
private fun ImportRow(title: String, sub: String?, badge: String?, ok: Boolean) {
    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(if (ok) "✓" else "·", Modifier.size(20.dp), color = if (ok) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
        Column(Modifier.weight(1f)) {
            Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
            sub?.let { Text(it, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
        badge?.let { PlatformBadge(it) }
    }
}

/** Small platform label for rows that mix platforms (playlists, import results, search everywhere). */
@Composable
fun PlatformBadge(name: String) {
    Box(
        Modifier.padding(start = 6.dp)
            .clip(MaterialTheme.shapes.small)
            .background(MaterialTheme.colorScheme.secondaryContainer)
            .padding(horizontal = 6.dp, vertical = 2.dp),
    ) {
        Text(name, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSecondaryContainer, maxLines = 1)
    }
}

/**
 * Export menu for one playlist (or all, when [p] is null): Pitstop file saved with the system file
 * picker; CSV and text through the share sheet.
 */
@Composable
fun ExportMenu(graph: AppGraph, p: Playlist?, expanded: Boolean, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val all by graph.playlists.playlists.collectAsStateWithLifecycle()
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) {
            val list = p?.let(::listOf) ?: all
            saveText(scope, ctx, uri) { PlaylistFiles.toPitstop(list) }
        }
    }
    fun share(text: String, mime: String) {
        val send = Intent(Intent.ACTION_SEND).setType(mime).putExtra(Intent.EXTRA_TEXT, text)
            .putExtra(Intent.EXTRA_SUBJECT, p?.name ?: "Pitstop")
        // A very long list is more than one share can carry.
        runCatching { ctx.startActivity(Intent.createChooser(send, null)) }.onFailure { toastSaveFailed(ctx) }
    }
    var full by remember { mutableStateOf(false) }
    if (full) BackupDialog(graph) { full = false }
    DropdownMenu(expanded = expanded, onDismissRequest = onDismiss) {
        DropdownMenuItem(text = { Text(S.exportPitstop) }, onClick = { onDismiss(); save.launch("${p?.name ?: "pitstop-playlists"}.pitstop.json") })
        if (p == null) DropdownMenuItem(text = { Text(S.backupEverything) }, onClick = { onDismiss(); full = true })
        if (p != null) {
            DropdownMenuItem(text = { Text(S.exportCsv) }, onClick = { onDismiss(); share(PlaylistFiles.toCsv(p, app.pitstop.video.core.SourceLinks::webUrl), "text/csv") })
            DropdownMenuItem(text = { Text(S.exportText) }, onClick = { onDismiss(); share(PlaylistFiles.toText(p), "text/plain") })
        }
    }
}
