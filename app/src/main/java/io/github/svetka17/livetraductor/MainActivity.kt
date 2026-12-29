package io.github.svetka17.livetraductor

import android.Manifest.permission.RECORD_AUDIO
import android.content.Intent
import android.content.pm.PackageManager.PERMISSION_GRANTED
import androidx.core.net.toUri
import androidx.core.content.edit
import android.os.Bundle
import android.provider.Settings
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.*
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts.*
import androidx.activity.viewModels
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.*
import androidx.compose.ui.res.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.*
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private val vm: Conversation by viewModels()
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        enableEdgeToEdge()
        setContent {
            val state by vm.state.collectAsStateWithLifecycle()
            val permission = rememberLauncherForActivityResult(RequestPermission()) {
                if (it) vm.start() else vm.denied()
            }
            var settings by rememberSaveable { mutableStateOf(state.managing) }
            LiveTheme {
                if (settings) {
                    BackHandler { if (state.idle) settings = false else vm.cancelOperation() }
                    ModelPage(state, vm) { settings = false }
                } else Home(state, vm, { settings = true }) {
                    when {
                        state.active -> vm.stop(true)
                        !state.ready -> settings = true
                        checkSelfPermission(RECORD_AUDIO) == PERMISSION_GRANTED -> vm.start()
                        else -> permission.launch(RECORD_AUDIO)
                    }
                }
            }
        }
    }
    override fun onStart() { super.onStart(); vm.foreground(true) }
    override fun onStop() {
        if (!isChangingConfigurations) vm.foreground(false)
        super.onStop()
    }
}

@Composable internal fun LiveTheme(content: @Composable () -> Unit) {
    val colors = if (isSystemInDarkTheme()) darkColorScheme(
        primary = Color(0xFF79DECA), onPrimary = Color(0xFF00382F),
        background = Color(0xFF0E1718), surface = Color(0xFF172424),
        primaryContainer = Color(0xFF17463F), onPrimaryContainer = Color(0xFFAEF6E5),
        onSurfaceVariant = Color(0xFFB4C7C4), outlineVariant = Color(0xFF374846)
    ) else lightColorScheme(
        primary = Color(0xFF006B60), onPrimary = Color.White,
        background = Color(0xFFF2F6F5), surface = Color.White,
        primaryContainer = Color(0xFFD8F4EB), onPrimaryContainer = Color(0xFF005247),
        onSurface = Color(0xFF142D2A), onBackground = Color(0xFF142D2A),
        onSurfaceVariant = Color(0xFF4A6360), outlineVariant = Color(0xFFD7E1DE)
    )
    MaterialTheme(colorScheme = colors) {
        Surface(Modifier.fillMaxSize(), color = colors.background) {
            Box(Modifier.safeDrawingPadding().imePadding(), contentAlignment = Alignment.TopCenter) {
                content()
            }
        }
    }
}

private val palette @Composable get() = MaterialTheme.colorScheme
private val type @Composable get() = MaterialTheme.typography
private val rounded = RoundedCornerShape(20.dp)

@Composable internal fun Home(s: Screen, vm: Conversation, settings: () -> Unit, start: () -> Unit) {
    var confirm by rememberSaveable { mutableStateOf(false) }
    var options by remember { mutableStateOf(false) }
    var history by rememberSaveable { mutableStateOf(false) }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val archive = remember { Archive(java.io.File(context.noBackupFilesDir, "history")) }
    val prefs = remember { context.getSharedPreferences("readability", 0) }
    var size by remember { mutableIntStateOf(prefs.getInt("size", 17).coerceIn(13, 27)) }
    fun resize(by: Int) {
        size = (size + by).coerceIn(13, 27)
        prefs.edit { putInt("size", size) }
    }
    var saving by remember { mutableStateOf(false) }
    val compact = LocalWindowInfo.current.containerSize.height < with(LocalDensity.current) { 510.dp.roundToPx() }
    val keyboard = WindowInsets.ime.getBottom(LocalDensity.current) > 0
    val autoLabel = stringResource(R.string.auto_switch)
    val current = if (s.automatic && s.active) s.detected ?: s.pair else s.pair
    if (history) {
        History(archive, size) { history = false }
        return
    }
    Column(Modifier.widthIn(max = 760.dp).fillMaxSize().padding(horizontal = 12.dp)) {
        if (!keyboard) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) { Status(s) }
                TextButton({ resize(-2) }, enabled = size > 13, modifier = Modifier.width(48.dp), contentPadding = PaddingValues(0.dp)) {
                    Text("A−", fontSize = 15.sp)
                }
                TextButton({ resize(2) }, enabled = size < 27, modifier = Modifier.width(48.dp), contentPadding = PaddingValues(0.dp)) {
                    Text("A+", fontSize = 19.sp)
                }
                SettingsButton(s, settings)
                Box {
                    IconButton({ options = true }) { Icon(Icons.Default.MoreVert, stringResource(R.string.more)) }
                    DropdownMenu(options, { options = false }) {
                        DropdownMenuItem(text = { Text(stringResource(R.string.history)) }, enabled = s.idle,
                            onClick = { options = false; history = true })
                        DropdownMenuItem(text = { Text(stringResource(if (s.autoReady) R.string.auto else R.string.need_auto)) },
                            enabled = s.idle && (s.autoReady || s.automatic),
                            trailingIcon = { Checkbox(s.automatic, null) },
                            onClick = { vm.automatic(!s.automatic); options = false })
                        DropdownMenuItem(text = { Text(stringResource(R.string.buffer)) },
                            trailingIcon = { Checkbox(s.buffering, null) },
                            onClick = { vm.buffer(!s.buffering); options = false })
                        DropdownMenuItem(text = { Text(stringResource(R.string.stop)) },
                            enabled = s.active || s.paused, onClick = { options = false; vm.stop(false) })
                    }
                }
            }
            Languages(s.copy(pair = current), vm::change)
            if (s.ready && !compact) Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically) {
                val label = when {
                    s.automatic && s.listening && s.detected != null -> stringResource(R.string.detected, current.from.name, current.to.name)
                    s.automatic -> stringResource(R.string.auto)
                    else -> stringResource(R.string.manual, s.pair.from.name)
                }
                Text(label, Modifier.weight(1f), style = type.labelLarge, color = palette.primary)
                if (s.autoReady) Switch(s.automatic, vm::automatic, enabled = s.idle,
                    modifier = Modifier.semantics { contentDescription = autoLabel })
                else TextButton(settings, enabled = s.idle) { Text(stringResource(R.string.setup_auto)) }
            }
        }
        Box(Modifier.weight(1f).fillMaxWidth().padding(top = 6.dp)) {
            if (s.cards.isEmpty()) Empty(s, settings, compact)
            else Feed(s.cards, Pack.MT in s.packs, size, vm::retranslate)
        }
        if (!keyboard && !compact && (s.listening || s.buffering)) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.heightIn(min = 40.dp)) {
                if (s.listening) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                        listOf(7,14,20,10,16,6).forEach {
                            Box(Modifier.width(3.dp).height(it.dp).background(palette.primary, CircleShape))
                        }
                    }
                    Text(stringResource(R.string.ongoing), Modifier.weight(1f).padding(start = 8.dp),
                        style = type.labelMedium, color = palette.primary)
                } else Spacer(Modifier.weight(1f))
                if (s.buffering) ReplayButton(s, vm)
            }
        } else if (s.buffering && !keyboard) ReplayButton(s, vm)
        if (!keyboard || s.active) Row(Modifier.fillMaxWidth().padding(vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Button(start, Modifier.weight(1f).heightIn(min = if (compact || keyboard) 48.dp else 58.dp),
                enabled = !s.draining && s.ready && !s.playing, shape = rounded,
                contentPadding = PaddingValues(6.dp)) {
                if (s.active) Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    repeat(2) { Box(Modifier.size(5.dp, 18.dp).background(palette.onPrimary, RoundedCornerShape(2.dp))) }
                } else Icon(Icons.Default.PlayArrow, null, Modifier.size(24.dp))
                Spacer(Modifier.width(5.dp))
                Text(stringResource(if (s.active) R.string.paused else if (s.paused) R.string.resume else R.string.start),
                    style = type.titleMedium)
            }
            Action(R.string.save, !saving && s.cards.any { it.phrase.final && (it.done || it.failed) }, {
                saving = true
                scope.launch {
                    try {
                        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { archive.save(transcript(s.cards)) }
                        android.widget.Toast.makeText(context, R.string.saved, android.widget.Toast.LENGTH_LONG).show()
                    } catch (_: java.io.IOException) {
                        android.widget.Toast.makeText(context, R.string.file_error, android.widget.Toast.LENGTH_LONG).show()
                    } finally { saving = false }
                }
            }) { Icon(Icons.Default.Star, null) }
            Action(R.string.clear, s.cards.isNotEmpty() || s.hasAudio, { confirm = true }) {
                Icon(Icons.Default.Delete, null)
            }
        }
    }
    if (confirm) Confirm(R.string.clear_title, stringResource(R.string.clear_note), R.string.clear,
        { confirm = false }) { vm.clear() }
}

@Composable private fun ReplayButton(s: Screen, vm: Conversation) {
    TextButton(vm::replay, enabled = s.hasAudio && !s.draining) {
        Text(stringResource(if (s.playing) R.string.stop_replay else R.string.replay))
    }
}

internal val Lang.flag get() = when (this) { Lang.ES -> "🇪🇸"; Lang.RU -> "🇷🇺"; Lang.EN -> "🇬🇧" }

@Composable private fun SettingsButton(s: Screen, open: () -> Unit) {
    IconButton(open, enabled = s.idle) { Icon(Icons.Default.Settings, stringResource(R.string.settings)) }
}

@Composable private fun Action(label: Int, enabled: Boolean, click: () -> Unit, icon: @Composable () -> Unit) {
    TextButton(click, enabled = enabled, contentPadding = PaddingValues(4.dp)) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Box(Modifier.height(24.dp), contentAlignment = Alignment.Center) { icon() }
            Text(stringResource(label), style = type.labelMedium)
        }
    }
}

@Composable private fun Languages(s: Screen, change: (Direction) -> Unit) {
    val pair = s.pair
    val enabled = !s.playing && !(s.automatic && s.active) && !s.draining && !s.managing && !s.testing
    Surface(shape = rounded, color = palette.surface) {
        Row(Modifier.fillMaxWidth().padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
            Choice(pair.from, pair.to, R.string.source, enabled) { change(Direction(it, pair.to)) }
            FilledTonalIconButton({ change(pair.swap()) }, enabled = enabled,
                colors = IconButtonDefaults.filledTonalIconButtonColors(containerColor = palette.primaryContainer)) {
                val swap = stringResource(R.string.swap)
                Text("⇄", Modifier.clearAndSetSemantics { contentDescription = swap },
                    fontSize = 24.sp, color = palette.primary)
            }
            Choice(pair.to, pair.from, R.string.target, enabled) { change(Direction(pair.from, it)) }
        }
    }
}

@Composable private fun RowScope.Choice(lang: Lang, exclude: Lang, label: Int, enabled: Boolean, pick: (Lang) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    val contextLabel = stringResource(label)
    val name = mapOf(Lang.ES to R.string.es, Lang.RU to R.string.ru, Lang.EN to R.string.en)
    Box(Modifier.weight(1f)) {
        Column(Modifier.fillMaxWidth().clickable(enabled = enabled, role = Role.Button) { expanded = true }
            .padding(vertical = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {

            Row(Modifier.semantics { contentDescription = contextLabel }, verticalAlignment = Alignment.CenterVertically) {
                Text(lang.flag, Modifier.padding(end = 4.dp))
                Text(stringResource(when (lang) { Lang.ES -> R.string.spanish; Lang.EN -> R.string.english; Lang.RU -> R.string.ru }), style = type.titleSmall)
                Icon(Icons.Default.ArrowDropDown, null, Modifier.size(18.dp))
            }
        }
        DropdownMenu(expanded, { expanded = false }) {
            Lang.entries.filter { it != exclude }.forEach { option ->
                DropdownMenuItem(text = { Text(stringResource(name.getValue(option))) },
                    onClick = { expanded = false; pick(option) },
                    trailingIcon = { if (option == lang) Icon(Icons.Default.Check, null) })
            }
        }
    }
}

@Composable private fun Status(s: Screen) {
    val context = LocalContext.current
    val label = when {
        s.draining -> R.string.draining
        s.active && !s.listening -> R.string.preparing
        s.playing -> R.string.playing
        s.automatic && s.listening && s.detected == null -> R.string.detecting
        s.listening -> when ((s.detected ?: s.pair).from) {
            Lang.ES -> R.string.escuchando
            Lang.RU -> R.string.listening
            Lang.EN -> R.string.english_listening
        }
        s.translating -> R.string.translating
        !s.ready -> R.string.missing
        s.paused -> R.string.paused
        else -> R.string.ready
    }
    if (s.problem != null) {
        Column {
        ProblemText(s.problem)
        if (s.problem == Problem.PERMISSION) TextButton({
            context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                ("package:" + context.packageName).toUri()))
        }) { Text(stringResource(R.string.app_settings)) }
        }
    } else Row(Modifier.padding(horizontal = 6.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(8.dp).background(if (s.active) palette.primary else palette.outline, CircleShape))
        Text(stringResource(label), Modifier.padding(start = 7.dp).weight(1f), style = type.labelLarge)

    }
}

@Composable private fun ProblemText(problem: Problem) {
    val msg = when (problem) {
        Problem.PLAYBACK -> R.string.playback_error
        Problem.MIC -> R.string.mic_error
        Problem.PERMISSION -> R.string.permission
        Problem.GAP -> R.string.gap_error
        Problem.ASR -> R.string.asr_error
        Problem.MT -> R.string.mt_error
        Problem.OVERLOAD -> R.string.overload
        Problem.FILE -> R.string.file_error
        Problem.SPACE -> R.string.space_error
        Problem.INVALID -> R.string.invalid_error
    }
    Text(stringResource(msg), Modifier.padding(vertical = 8.dp), color = palette.error, style = type.bodyMedium)
}

@Composable private fun Empty(s: Screen, settings: () -> Unit, compact: Boolean) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp),
        verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
        if (!compact) {
            Row(Modifier.size(108.dp).background(palette.primaryContainer, CircleShape),
                horizontalArrangement = Arrangement.spacedBy(5.dp, Alignment.CenterHorizontally),
                verticalAlignment = Alignment.CenterVertically) {
                for (height in listOf(10,24,44,28,54,32,14))
                    Box(Modifier.size(5.dp, height.dp).background(palette.primary, CircleShape))
            }
            Spacer(Modifier.height(20.dp))
        }
        Text(stringResource(when {
            !s.ready -> R.string.setup
            s.active -> R.string.listening
            else -> R.string.empty
        }), style = type.headlineSmall, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
        if (!s.active) Text(stringResource(if (s.ready) R.string.empty_note else R.string.setup_note),
            Modifier.widthIn(max = 360.dp).padding(vertical = 10.dp), style = type.bodyLarge,
            color = palette.onSurfaceVariant, textAlign = TextAlign.Center)
        if (!s.ready) Button(settings, enabled = s.idle) { Text(stringResource(R.string.setup_button)) }
    }
}

@Composable internal fun Feed(cards: List<CardData>, canTranslate: Boolean, size: Int = 17,
                              submit: (Phrase, String) -> Unit) {
    val list = rememberLazyListState()
    val dragging by list.interactionSource.collectIsDraggedAsState()
    var follow by rememberSaveable { mutableStateOf(true) }
    var edit by remember { mutableStateOf<Phrase?>(null) }
    var field by remember { mutableStateOf(androidx.compose.ui.text.input.TextFieldValue()) }
    val scope = rememberCoroutineScope()
    BackHandler(edit != null) { edit = null }
    LaunchedEffect(dragging, list.isScrollInProgress) {
        if (dragging) follow = false
        if (!list.isScrollInProgress && !list.canScrollForward && edit == null) follow = true
    }
    LaunchedEffect(cards.last(), follow, edit) {
        if (edit == null && follow && !dragging) {
            list.scrollToItem(cards.lastIndex)
            list.scrollBy(Float.MAX_VALUE)
        }
    }
    Box(Modifier.fillMaxSize()) {
        LazyColumn(Modifier.fillMaxSize(), state = list, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            itemsIndexed(cards, key = { _, c -> "${c.phrase.key.sessionId}-${c.phrase.key.segmentId}" }) { index, card ->
                val p = card.phrase
                val editing = edit == p
                Surface(shape = RoundedCornerShape(16.dp), color = palette.surface) {
                    Column(Modifier.fillMaxWidth().padding(start = 12.dp, end = 6.dp, bottom = 12.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(remember(card.time) { clockLabel(card.time) }, Modifier.weight(1f),
                                style = type.labelMedium, color = palette.onSurfaceVariant)
                            if (!card.done && !card.failed) Text(stringResource(R.string.draft),
                                Modifier.background(palette.primaryContainer, CircleShape).padding(8.dp,3.dp),
                                color = palette.onPrimaryContainer, style = type.labelMedium)
                            if (edit == null && canTranslate && p.final && (card.done || card.failed) &&
                                (card.correction == null || card.retry)) {
                                IconButton({
                                    val initial = (card.correction ?: p).text
                                    field = androidx.compose.ui.text.input.TextFieldValue(initial, androidx.compose.ui.text.TextRange(initial.length))
                                    edit = p
                                    scope.launch { list.scrollToItem(index) }
                                }) { Icon(Icons.Default.Edit, stringResource(R.string.edit_phrase), Modifier.size(19.dp)) }
                            }
                            CopyButton(if (editing) field.text else p.text, R.string.copy_source)
                        }
                        if (editing) {
                            CorrectionEditor(p, field, { field = it }, { edit = null }, size) {
                                submit(p, field.text)
                                edit = null
                            }
                        } else SpeechLine(p.pair.from, p.text, size, false)
                        Spacer(Modifier.height(8.dp))
                        Row(verticalAlignment = Alignment.Top) {
                            Box(Modifier.weight(1f)) {
                                if (card.failed) Text(stringResource(R.string.failed), color = palette.error)
                                else SpeechLine(p.pair.to, card.translation.ifBlank { "…" }, size + 3, true)
                            }
                            if (!card.failed) CopyButton(card.translation, R.string.copy_target)
                        }
                        if (card.retry) Text(stringResource(R.string.retry_edit), color = palette.error)
                        else if (card.correction != null) Text(stringResource(R.string.retranslating), color = palette.primary)
                        if (card.truncated) Text(stringResource(R.string.truncated), color = palette.error)
                    }
                }
            }
        }
        if (!follow && edit == null) Button({ scope.launch { list.scrollToItem(cards.lastIndex); list.scrollBy(Float.MAX_VALUE); follow = true } },
            Modifier.align(Alignment.BottomCenter).padding(8.dp)) { Text(stringResource(R.string.latest)) }
    }
}

@Composable private fun SpeechLine(lang: Lang, text: String, size: Int, target: Boolean) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(lang.flag, Modifier.clearAndSetSemantics { contentDescription = lang.name }, fontSize = 17.sp,
            lineHeight = (size + 6).sp)
        val dark = isSystemInDarkTheme()
        val annotated = remember(text, dark) {
            androidx.compose.ui.text.buildAnnotatedString {
                append(text)
                val style = androidx.compose.ui.text.SpanStyle(fontWeight = FontWeight.Bold,
                    background = if (dark) Color(0xFF604B16) else Color(0xFFFFEDB1))
                for (range in highlights(text)) addStyle(style, range.first, range.last + 1)
            }
        }
        Text(annotated, Modifier.padding(end = 4.dp), fontSize = size.sp, lineHeight = (size + 6).sp,
            fontWeight = if (target) FontWeight.Medium else FontWeight.Normal,
            color = if (target) palette.primary else palette.onSurface)
    }
}

@Composable private fun ModelPage(s: Screen, vm: Conversation, back: () -> Unit) {
    val folder = rememberLauncherForActivityResult(OpenDocumentTree()) { uri ->
        if (uri != null) vm.importFiles(emptyList(), uri)
    }
    val files = rememberLauncherForActivityResult(OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) vm.importFiles(uris)
    }
    var selected by rememberSaveable { mutableStateOf<Pack?>(null) }
    var removing by remember { mutableStateOf<Pack?>(null) }
    var input by remember { mutableStateOf("") }
    val picker = rememberLauncherForActivityResult(OpenDocument()) { uri ->
        if (uri != null) selected?.let { vm.manage(it, uri) }
        selected = null
    }
    Column(Modifier.widthIn(max = 680.dp).fillMaxSize().padding(horizontal = 16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(back, enabled = s.idle) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.back))
            }
            Text(stringResource(R.string.settings), style = type.titleLarge, fontWeight = FontWeight.Bold)
        }
        s.problem?.let { ProblemText(it) }
        if (s.managing || s.testing) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                Text(s.importing?.filename ?: stringResource(if (s.managing) R.string.importing else R.string.translating),
                    Modifier.padding(start = 8.dp).weight(1f))
                TextButton(vm::cancelOperation) { Text(stringResource(R.string.cancel)) }
            }
        }
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(stringResource(R.string.pack_header), style = type.titleMedium)
            Text(stringResource(R.string.pack_note), style = type.bodyMedium, color = palette.onSurfaceVariant)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button({ folder.launch(null) }, Modifier.weight(1f), enabled = s.idle, contentPadding = PaddingValues(8.dp)) {
                    Text(stringResource(R.string.import_folder))
                }
                OutlinedButton({ files.launch(arrayOf("*/*")) }, Modifier.weight(1f), enabled = s.idle,
                    contentPadding = PaddingValues(8.dp)) { Text(stringResource(R.string.import_files)) }
            }
            s.importReport?.let { report ->
                if (report.added + report.skipped + report.failed.size == 0) {
                    Text(stringResource(R.string.no_files), color = palette.error)
                } else {
                    Text(stringResource(R.string.import_summary, report.added, report.skipped), color = palette.primary)
                    if (report.failed.isNotEmpty()) Text(stringResource(R.string.import_failed,
                        report.failed.joinToString { it.filename }), color = palette.error)
                }
            }
            if (!s.autoReady) {
                val needed = buildList {
                    add(Pack.LID)
                    add(Pack.VAD)
                    if (Lang.ES in listOf(s.pair.from, s.pair.to)) add(Pack.ES)
                    if (Lang.RU in listOf(s.pair.from, s.pair.to)) add(Pack.RU)
                    add(Pack.MT)
                }.filterNot { it in s.packs }
                Text(stringResource(R.string.missing_auto, needed.joinToString { it.filename }), style = type.bodySmall)
            }
            Pack.entries.forEach { pack ->
                val installed = pack in s.packs
                Surface(shape = rounded, color = palette.surface) {
                    Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 12.dp, top = 14.dp)) {
                        Text(stringResource(when (pack) {
                            Pack.LID -> R.string.lid
                            Pack.VAD -> R.string.vad
                            Pack.ES -> R.string.asr_es
                            Pack.RU -> R.string.asr_ru
                            Pack.MT -> R.string.mt
                        }), style = type.titleMedium)
                        Text(pack.filename, color = palette.onSurfaceVariant, style = type.bodyMedium)
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (installed) {
                                Icon(Icons.Default.Check, null, tint = palette.primary, modifier = Modifier.size(18.dp))
                                Text(stringResource(R.string.installed), Modifier.weight(1f).padding(start = 5.dp),
                                    style = type.labelMedium, color = palette.primary)
                                IconButton({ removing = pack }, enabled = s.idle) {
                                    Icon(Icons.Default.Delete, stringResource(R.string.remove))
                                }
                            } else Spacer(Modifier.weight(1f))
                            TextButton({
                                selected = pack
                                picker.launch(arrayOf("*/*"))
                            }, enabled = s.idle) {
                                Text(stringResource(if (installed) R.string.replace else R.string.import_file))
                            }
                        }
                    }
                }
            }
            Text(stringResource(R.string.diagnose), style = type.titleMedium)
            if (Pack.MT !in s.packs) Text(stringResource(R.string.need_mt), color = palette.onSurfaceVariant)
            else {
                Languages(s, vm::change)
                OutlinedTextField(input, { if (it.length <= 320) input = it },
                    Modifier.fillMaxWidth(), enabled = s.idle, label = { Text(stringResource(R.string.input)) })
                Button({ vm.diagnose(input) }, enabled = s.idle && input.isNotBlank()) {
                    Text(stringResource(R.string.run_test))
                }
                s.diagnostic?.let {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(it.text, Modifier.weight(1f), style = type.headlineSmall, color = palette.primary)
                        CopyButton(it.text, R.string.copy_target)
                    }
                    if (it.truncated) Text(stringResource(R.string.truncated), color = palette.error)
                    if (!s.testing) Text(stringResource(R.string.timings, it.firstMs.toLong(), it.totalMs.toLong()))
                }
            }
            Spacer(Modifier.height(20.dp))
        }
    }
    removing?.let { pack ->
        Confirm(R.string.remove_title, pack.filename, R.string.remove, { removing = null }) { vm.manage(pack, null) }
    }
}

@Composable private fun Confirm(title: Int, note: String, action: Int, dismiss: () -> Unit, accept: () -> Unit) {
    AlertDialog(onDismissRequest = dismiss, title = { Text(stringResource(title)) },
        text = { Text(note) },
        confirmButton = { TextButton({ accept(); dismiss() }) { Text(stringResource(action), color = palette.error) } },
        dismissButton = { TextButton(dismiss) { Text(stringResource(R.string.cancel)) } })
}
