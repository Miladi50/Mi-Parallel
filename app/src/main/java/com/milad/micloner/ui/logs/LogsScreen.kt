package com.milad.micloner.ui.logs

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.milad.micloner.MiParallelApp
import com.milad.micloner.R
import com.milad.micloner.core.CrashReport
import com.milad.micloner.core.LogEvent
import com.milad.micloner.core.LogStore
import com.milad.micloner.ui.LogsTarget
import com.milad.micloner.ui.components.EmptyHint
import com.milad.micloner.ui.components.navClearance
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

private data class LogsData(val events: List<LogEvent>, val crashes: List<CrashReport>)

/**
 * Settings → Logs: the parallel space's event log (every process: Mi Parallel, the space server and the apps in the
 * space), crash reports and a shareable report. Filters by app, space and level, plus a text search.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LogsScreen(target: LogsTarget) {
    val context = LocalContext.current
    val c = MaterialTheme.colorScheme
    val scope = rememberCoroutineScope()
    val store = (context.applicationContext as MiParallelApp).space
    var reload by remember { mutableIntStateOf(0) }
    val data by produceState<LogsData?>(null, reload) {
        value = withContext(Dispatchers.IO) { LogsData(LogStore.events(context).asReversed(), LogStore.crashes(context)) }
    }
    var query by remember { mutableStateOf("") }
    var pkg by remember(target) { mutableStateOf(target.pkg) }
    var space by remember { mutableStateOf<Int?>(null) }
    var minLevel by remember { mutableIntStateOf(0) }
    var openCrash by remember { mutableStateOf<File?>(null) }
    var openEvent by remember { mutableStateOf<LogEvent?>(null) }
    var confirmClear by remember { mutableStateOf(false) }
    var sharing by remember { mutableStateOf(false) }
    LaunchedEffect(target) {
        val f = target.file ?: return@LaunchedEffect
        val file = File(File(LogStore.root(context), "crashes"), f)
        if (file.isFile) openCrash = file
    }

    val d = data
    val packages = remember(d) { d?.events?.mapNotNull { it.pkg }?.plus(d.crashes.map { it.pkg })?.filter { it != "host" }?.distinct()?.sorted().orEmpty() }
    val spaces = remember(d) { d?.events?.map { it.userId }?.filter { it >= 0 }?.distinct()?.sorted().orEmpty() }
    val events = remember(d, query, pkg, space, minLevel) {
        d?.events.orEmpty().filter { e ->
            (pkg == null || e.pkg == pkg) && (space == null || e.userId == space) && e.levelRank >= minLevel &&
                (query.isBlank() || e.message.contains(query, true) || e.type.contains(query, true) || (e.pkg?.contains(query, true) == true))
        }
    }
    val crashes = remember(d, pkg, space) { d?.crashes.orEmpty().filter { (pkg == null || it.pkg == pkg) && (space == null || it.userId == space) } }

    Column(Modifier.fillMaxSize().background(c.background).windowInsetsPadding(WindowInsets.statusBars)) {
        Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.logs_title), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
                Text(stringResource(R.string.logs_sub), style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
            }
            IconButton(onClick = { reload++ }) { Icon(painterResource(R.drawable.ms_refresh), stringResource(R.string.logs_refresh)) }
            IconButton(onClick = { confirmClear = true }) { Icon(painterResource(R.drawable.ms_delete), stringResource(R.string.logs_clear)) }
        }
        Column(Modifier.padding(horizontal = 16.dp)) {
            Spacer(Modifier.height(10.dp))
            OutlinedTextField(
                value = query, onValueChange = { query = it }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                placeholder = { Text(stringResource(R.string.logs_search)) },
                leadingIcon = { Icon(painterResource(R.drawable.ms_search), null) },
                trailingIcon = { if (query.isNotEmpty()) IconButton(onClick = { query = "" }) { Icon(painterResource(R.drawable.ms_close), null) } },
                shape = CircleShape,
            )
            Spacer(Modifier.height(8.dp))
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Picker(
                    label = pkg?.let { store?.find(it, space ?: 0)?.title ?: it } ?: stringResource(R.string.logs_all_apps),
                    selected = pkg != null,
                    options = listOf<Pair<String?, String>>(null to stringResource(R.string.logs_all_apps)) + packages.map { it to it },
                    onPick = { pkg = it },
                )
                Picker(
                    label = space?.let { stringResource(R.string.space_default_name, it + 1) } ?: stringResource(R.string.logs_all_spaces),
                    selected = space != null,
                    options = listOf<Pair<Int?, String>>(null to stringResource(R.string.logs_all_spaces)) + spaces.map { it to (store?.spaceName(it) ?: context.getString(R.string.space_default_name, it + 1)) },
                    onPick = { space = it },
                )
                listOf(0 to R.string.logs_level_all, 2 to R.string.logs_level_info, 3 to R.string.logs_level_warn, 4 to R.string.logs_level_error).forEach { (lv, label) ->
                    FilterChip(selected = minLevel == lv, onClick = { minLevel = lv }, label = { Text(stringResource(label)) })
                }
            }
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    enabled = !sharing,
                    onClick = {
                        sharing = true
                        scope.launch {
                            val f = withContext(Dispatchers.IO) { runCatching { LogStore.buildReport(context, summary(store)) }.getOrNull() }
                            sharing = false
                            if (f == null) Toast.makeText(context, R.string.logs_share_failed, Toast.LENGTH_LONG).show()
                            else runCatching { LogStore.share(context, f, context.getString(R.string.logs_share)) }
                        }
                    },
                    shape = CircleShape,
                ) {
                    Icon(painterResource(R.drawable.ms_share), null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp))
                    Text(stringResource(if (sharing) R.string.logs_preparing else R.string.logs_share))
                }
            }
        }
        if (d == null) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { androidx.compose.material3.CircularProgressIndicator() }
            return@Column
        }
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = navClearance()),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (crashes.isNotEmpty()) {
                item(key = "ch") { SectionLabel(stringResource(R.string.logs_crashes, crashes.size)) }
                items(crashes.take(20), key = { "c" + it.file.name }) { cr -> CrashRow(cr, store) { openCrash = cr.file } }
                item(key = "eh") { SectionLabel(stringResource(R.string.logs_events, events.size)) }
            }
            if (events.isEmpty()) item(key = "empty") { EmptyHint(R.drawable.ms_description, stringResource(R.string.logs_empty)) }
            items(events.take(1500), key = null) { e -> EventRow(e) { openEvent = e } }
        }
    }

    openCrash?.let { f ->
        TextSheet(f.name, remember(f) { runCatching { f.readText() }.getOrDefault("") }, onDismiss = { openCrash = null }, onShare = {
            runCatching { LogStore.share(context, LogStore.shareable(context, f), context.getString(R.string.logs_share)) }
        })
    }
    openEvent?.let { e ->
        TextSheet("${e.type} · ${e.pkg ?: "Mi Parallel"}", "${e.time}  ${e.level}  ${e.process} (${e.pid})  user ${e.userId}\n\n${e.message}", onDismiss = { openEvent = null }, onShare = null)
    }
    if (confirmClear) AlertDialog(
        onDismissRequest = { confirmClear = false },
        title = { Text(stringResource(R.string.logs_clear)) },
        text = { Text(stringResource(R.string.logs_clear_confirm)) },
        confirmButton = { TextButton(onClick = { confirmClear = false; scope.launch { withContext(Dispatchers.IO) { LogStore.clear(context) }; reload++ } }) { Text(stringResource(R.string.logs_clear), color = c.error) } },
        dismissButton = { TextButton(onClick = { confirmClear = false }) { Text(stringResource(R.string.cancel)) } },
    )
}

private fun summary(store: com.milad.micloner.space.SpaceStore?): String = buildString {
    append("Spaces and apps:\n")
    val apps = store?.apps?.value.orEmpty()
    store?.spaces?.value.orEmpty().forEach { s ->
        append("  space ").append(s.id).append(if (s.name.isNotBlank()) " (" + s.name + ")" else "").append(":\n")
        apps[s.id].orEmpty().forEach { a -> append("    ").append(a.packageName).append(' ').append(a.versionName ?: "").append(if (a.fakeLocation != null) " [fake location]" else "").append('\n') }
    }
}

@Composable
private fun <T> Picker(label: String, selected: Boolean, options: List<Pair<T, String>>, onPick: (T) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        FilterChip(
            selected = selected, onClick = { open = true },
            label = { Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.width(IntrinsicWidthCap)) },
            trailingIcon = { Icon(painterResource(R.drawable.ms_arrow_down), null, Modifier.size(18.dp)) },
        )
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            options.forEach { (v, l) -> DropdownMenuItem(text = { Text(l, maxLines = 1, overflow = TextOverflow.Ellipsis) }, onClick = { open = false; onPick(v) }) }
        }
    }
}

private val IntrinsicWidthCap = 140.dp

@Composable
private fun SectionLabel(text: String) {
    Text(text, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(top = 8.dp, bottom = 4.dp, start = 4.dp))
}

@Composable
private fun levelColor(l: Char): Color {
    val c = MaterialTheme.colorScheme
    return when (l) { 'E' -> c.error; 'W' -> Color(0xFFE0A100); 'I' -> c.primary; else -> c.outline }
}

@Composable
private fun EventRow(e: LogEvent, onClick: () -> Unit) {
    val c = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(c.surfaceContainerLow).clickable(onClick = onClick).padding(horizontal = 12.dp, vertical = 9.dp)) {
        Box(Modifier.padding(top = 5.dp).size(8.dp).clip(CircleShape).background(levelColor(e.level)))
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(e.type, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold, color = c.onSurface, maxLines = 1)
                Spacer(Modifier.width(8.dp))
                Text(e.time.substringAfter(' ').take(8), style = MaterialTheme.typography.labelSmall, color = c.onSurfaceVariant)
                Spacer(Modifier.weight(1f))
                if (e.userId >= 0) Text("#${e.userId}", style = MaterialTheme.typography.labelSmall, color = c.onSurfaceVariant)
            }
            if (e.pkg != null) Text(e.pkg, style = MaterialTheme.typography.labelSmall.copy(textDirection = TextDirection.Ltr), color = c.tertiary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                e.message.lineSequence().firstOrNull().orEmpty(),
                style = MaterialTheme.typography.bodySmall.copy(textDirection = TextDirection.Ltr, fontFamily = FontFamily.Monospace, fontSize = 11.sp),
                color = c.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun CrashRow(cr: CrashReport, store: com.milad.micloner.space.SpaceStore?, onClick: () -> Unit) {
    val c = MaterialTheme.colorScheme
    val title = store?.find(cr.pkg, cr.userId)?.title ?: cr.pkg
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(c.errorContainer.copy(alpha = 0.55f)).clickable(onClick = onClick).padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(painterResource(R.drawable.ms_bug_report), null, tint = c.onErrorContainer)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(if (cr.pkg == "host") stringResource(R.string.app_name) else title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium, color = c.onErrorContainer, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                android.text.format.DateUtils.getRelativeTimeSpanString(cr.time).toString() + " · " + cr.kind + if (cr.userId >= 0) " · #${cr.userId}" else "",
                style = MaterialTheme.typography.bodySmall, color = c.onErrorContainer.copy(alpha = 0.8f),
            )
        }
        Icon(painterResource(R.drawable.ms_chevron_right), null, tint = c.onErrorContainer)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TextSheet(title: String, body: String, onDismiss: () -> Unit, onShare: (() -> Unit)?) {
    val c = MaterialTheme.colorScheme
    val context = LocalContext.current
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxHeight(0.9f).padding(horizontal = 20.dp).navigationBarsPadding()) {
            Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.fillMaxWidth())
            Spacer(Modifier.height(10.dp))
            Box(Modifier.weight(1f).fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(c.surfaceContainerHigh)) {
                SelectionContainer {
                    Text(
                        body,
                        style = MaterialTheme.typography.bodySmall.copy(textDirection = TextDirection.Ltr, fontFamily = FontFamily.Monospace, fontSize = 11.sp),
                        modifier = Modifier.verticalScroll(rememberScrollState()).horizontalScroll(rememberScrollState()).padding(12.dp),
                    )
                }
            }
            Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = {
                    val cm = context.getSystemService(android.content.ClipboardManager::class.java)
                    cm?.setPrimaryClip(android.content.ClipData.newPlainText("Mi Parallel log", body))
                    Toast.makeText(context, R.string.logs_copied, Toast.LENGTH_SHORT).show()
                }) { Text(stringResource(R.string.logs_copy)) }
                if (onShare != null) {
                    Spacer(Modifier.width(8.dp))
                    OutlinedButton(onClick = onShare, shape = CircleShape) { Text(stringResource(R.string.logs_share)) }
                }
            }
        }
    }
}
