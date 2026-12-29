package io.github.svetka17.livetraductor

import android.Manifest.permission.RECORD_AUDIO
import android.content.Intent
import android.content.pm.PackageManager.PERMISSION_GRANTED
import androidx.core.net.toUri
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
import java.text.SimpleDateFormat
import java.util.*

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
            var settings by rememberSaveable { mutableStateOf(false) }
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
    var editing by remember { mutableStateOf<CardData?>(null) }
    var confirm by rememberSaveable { mutableStateOf(false) }
    val compact = LocalWindowInfo.current.containerSize.height < with(LocalDensity.current) { 510.dp.roundToPx() }
    Column(Modifier.widthIn(max = 760.dp).fillMaxSize().padding(horizontal = 16.dp)) {
        if (!compact) Row(Modifier.fillMaxWidth().padding(vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Image(painterResource(R.drawable.ic_launcher), null, Modifier.size(32.dp))
            Text(stringResource(R.string.app_name), Modifier.padding(start = 9.dp).weight(1f),
                style = type.titleLarge, fontWeight = FontWeight.Bold)
            SettingsButton(s, settings)
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) { Languages(s, vm::change) }
            if (compact) SettingsButton(s, settings)
        }
        Status(s)
        Box(Modifier.weight(1f).fillMaxWidth()) {
            if (s.cards.isEmpty()) Empty(s, settings, compact) else Feed(s.cards, Pack.MT in s.packs) { editing = it }
        }
        Row(Modifier.fillMaxWidth().padding(vertical = if (compact) 4.dp else 12.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Button(start, Modifier.weight(1f).heightIn(min = if (compact) 50.dp else 64.dp),
                enabled = !s.draining && s.ready, shape = rounded,
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 10.dp)) {
                if (s.active) Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    repeat(2) { Box(Modifier.size(5.dp, 18.dp).background(palette.onPrimary, RoundedCornerShape(2.dp))) }
                } else Icon(Icons.Default.PlayArrow, null, Modifier.size(26.dp))
                Spacer(Modifier.width(6.dp))
                Text(stringResource(if (s.active) R.string.paused else if (s.paused) R.string.resume else R.string.start),
                    style = type.titleMedium)
            }
            Action(R.string.stop, s.active || s.paused, { vm.stop(false) }) {
                Box(Modifier.size(15.dp).background(LocalContentColor.current, RoundedCornerShape(3.dp)))
            }
            Action(R.string.clear, s.cards.isNotEmpty(), { confirm = true }) {
                Icon(Icons.Default.Delete, null)
            }
        }
    }
    editing?.let { CorrectionEditor(it, { editing = null }, s.active, { vm.stop(true) }, vm::retranslate) }
    if (confirm) Confirm(R.string.clear_title, stringResource(R.string.clear_note), R.string.clear,
        { confirm = false }) { vm.clear() }
}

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
    val enabled = !s.draining && !s.managing && !s.testing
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
    val name = mapOf(Lang.ES to R.string.es, Lang.RU to R.string.ru, Lang.EN to R.string.en)
    Box(Modifier.weight(1f)) {
        Column(Modifier.fillMaxWidth().clickable(enabled = enabled, role = Role.Button) { expanded = true }
            .padding(vertical = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(stringResource(label), style = type.labelMedium, color = palette.onSurfaceVariant)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(name.getValue(lang)), style = type.titleSmall)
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
        s.translating -> R.string.translating
        s.listening -> R.string.listening
        !s.ready -> R.string.missing
        s.paused -> R.string.paused
        else -> R.string.ready
    }
    if (s.problem != null) {
        ProblemText(s.problem)
        if (s.problem == Problem.PERMISSION) TextButton({
            context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                ("package:" + context.packageName).toUri()))
        }) { Text(stringResource(R.string.app_settings)) }
    } else Row(Modifier.padding(horizontal = 6.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(8.dp).background(if (s.active) palette.primary else palette.outline, CircleShape))
        Text(stringResource(label), Modifier.padding(start = 7.dp).weight(1f), style = type.labelLarge)
        Text(stringResource(R.string.local), style = type.labelMedium, color = palette.onSurfaceVariant)
    }
}

@Composable private fun ProblemText(problem: Problem) {
    val msg = when (problem) {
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

@Composable internal fun Feed(cards: List<CardData>, canTranslate: Boolean, edit: (CardData) -> Unit) {
    val list = rememberLazyListState()
    val dragging by list.interactionSource.collectIsDraggedAsState()
    var follow by rememberSaveable { mutableStateOf(true) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(dragging, list.isScrollInProgress) {
        if (dragging) follow = false
        if (!list.isScrollInProgress && !list.canScrollForward) follow = true
    }
    LaunchedEffect(cards.last(), follow) {
        if (follow && !dragging) {
            list.scrollToItem(cards.lastIndex)
            list.scrollBy(Float.MAX_VALUE)
        }
    }
    Box(Modifier.fillMaxSize()) {
        LazyColumn(Modifier.fillMaxSize(), state = list, verticalArrangement = Arrangement.spacedBy(12.dp)) {
            items(cards, key = { "${it.phrase.key.sessionId}-${it.phrase.key.segmentId}" }) { card ->
                val p = card.phrase
                Surface(shape = rounded, color = palette.surface) {
                    Column(Modifier.fillMaxWidth().padding(18.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(p.pair.from.name, color = palette.onSurfaceVariant, style = type.labelLarge)
                            Text(remember(card.time) { SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(card.time)) },
                                Modifier.weight(1f).padding(start = 10.dp), style = type.labelMedium, color = palette.onSurfaceVariant)
                            if (!card.done && !card.failed) Text(stringResource(R.string.draft),
                                Modifier.background(palette.primaryContainer, CircleShape).padding(10.dp,4.dp),
                                color = palette.onPrimaryContainer, style = type.labelMedium)
                            if (canTranslate && p.final && (card.done || card.failed) &&
                                (card.correction == null || card.retry)) {
                                IconButton({ edit(card) }) {
                                    Icon(Icons.Default.Edit, stringResource(R.string.edit_phrase))
                                }
                            }
                            CopyButton(p.text, R.string.copy_source)
                        }
                        Text(p.text, Modifier.padding(top = 5.dp), style = type.bodyLarge, fontSize = 18.sp)
                        HorizontalDivider(Modifier.padding(vertical = 12.dp), color = palette.outlineVariant)
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(p.pair.to.name, Modifier.weight(1f), color = palette.primary, style = type.labelLarge)
                            if (!card.failed) CopyButton(card.translation, R.string.copy_target)
                        }
                        if (card.failed) Text(stringResource(R.string.failed), color = palette.error)
                        else Text(card.translation.ifBlank { "…" }, Modifier.padding(top = 4.dp),
                            style = type.headlineSmall, fontWeight = FontWeight.Medium, color = palette.primary)
                        if (card.retry) Text(stringResource(R.string.retry_edit), color = palette.error)
                        else if (card.correction != null) Text(stringResource(R.string.retranslating), color = palette.primary)
                        if (card.truncated) Text(stringResource(R.string.truncated), color = palette.error)
                    }
                }
            }
        }
        if (!follow) Button({ scope.launch { list.scrollToItem(cards.lastIndex); list.scrollBy(Float.MAX_VALUE); follow = true } },
            Modifier.align(Alignment.BottomCenter).padding(8.dp)) { Text(stringResource(R.string.latest)) }
    }
}

@Composable private fun ModelPage(s: Screen, vm: Conversation, back: () -> Unit) {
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
                Text(stringResource(if (s.managing) R.string.importing else R.string.translating),
                    Modifier.padding(start = 8.dp).weight(1f))
                TextButton(vm::cancelOperation) { Text(stringResource(R.string.cancel)) }
            }
        }
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(stringResource(R.string.pack_header), style = type.titleMedium)
            Text(stringResource(R.string.pack_note), style = type.bodyMedium, color = palette.onSurfaceVariant)
            Pack.entries.forEach { pack ->
                val installed = pack in s.packs
                Surface(shape = rounded, color = palette.surface) {
                    Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 12.dp, top = 14.dp)) {
                        Text(stringResource(when (pack) {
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
