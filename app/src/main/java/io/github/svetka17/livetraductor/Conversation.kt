package io.github.svetka17.livetraductor

import android.app.Application
import android.net.Uri
import android.os.SystemClock
import androidx.core.content.edit
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import java.io.File
import java.util.concurrent.Executors
import java.util.zip.ZipException

data class CardData(val phrase: Phrase, val time: Long, val translation: String = "",
                    val done: Boolean = false, val truncated: Boolean = false, val failed: Boolean = false,
                    val correction: Phrase? = null, val retry: Boolean = false)

data class Screen(
    val importing: Pack? = null, val importReport: ImportReport? = null,
    val automatic: Boolean = false, val detected: Direction? = null,
    val buffering: Boolean = false, val hasAudio: Boolean = false, val playing: Boolean = false,
    val pair: Direction = Direction(), val packs: Set<Pack> = emptySet(),
    val cards: List<CardData> = emptyList(), val problem: Problem? = null,
    val active: Boolean = false, val listening: Boolean = false, val draining: Boolean = false,
    val translating: Boolean = false, val paused: Boolean = false,
    val managing: Boolean = false, val testing: Boolean = false, val diagnostic: Translation? = null
) {
    val autoReady: Boolean get() = Pack.LID in packs && packs.ready(pair.from) && packs.ready(pair.to)
    val ready: Boolean get() = if (automatic) autoReady else packs.ready(pair.from)
    val idle get() = !playing && !active && !draining && !translating && !managing && !testing
    fun applyMode(preferAuto: Boolean): Screen =
        copy(automatic = preferAuto && autoReady, detected = null)

    fun correct(original: Phrase, input: String): Screen {
        val text = input.trim()
        if (!original.final || text.isEmpty() || Pack.MT !in packs || managing || testing) return this
        val index = cards.indexOfLast { it.phrase == original }
        if (index < 0) return this
        val card = cards[index]
        if ((!card.done && !card.failed) || (card.correction != null && !card.retry)) return this
        val request = original.copy(text = text, revision = (card.correction ?: original).revision + 1)
        return copy(cards = cards.toMutableList().apply {
            set(index, card.copy(correction = request, retry = false))
        })
    }

    fun receive(reply: Reply): Screen {
        val p = reply.phrase
        val index = cards.indexOfLast { it.phrase.key == p.key }
        if (index < 0) return this
        val card = cards[index]
        // Keep the last complete pair until both halves can be replaced together.
        if (card.correction != null) {
            if (card.correction != p || card.retry || (!reply.done && !reply.failed)) return this
            val result = if (reply.failed || reply.text.isBlank()) card.copy(retry = true)
                else CardData(p, card.time, reply.text, done = true, truncated = reply.truncated)
            return copy(cards = cards.toMutableList().apply { set(index, result) })
        }
        if (p.revision != card.phrase.revision || p.final != card.phrase.final ||
            card.done || card.phrase.text != p.text) return this
        val replacement = card.copy(translation = reply.text, done = reply.done && p.final,
            truncated = reply.truncated, failed = reply.failed)
        return copy(cards = cards.toMutableList().apply { set(index, replacement) })
    }
}

class Conversation(app: Application) : AndroidViewModel(app) {
    private val store = PrivateModels(File(app.noBackupFilesDir, "models"))
    private val libs = app.applicationInfo.nativeLibraryDir.orEmpty()
    private val mic = Microphone()
    private val recognizer = Tiny(store)
    private val engine = Vox(store.file(Pack.MT), libs)
    private val speech = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
    private val mt = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
    private val prefs = app.getSharedPreferences("recognition", 0)
    private val preferAuto get() = prefs.getBoolean("auto", true)
    private val mutable = MutableStateFlow(Screen(packs = store.available()).applyMode(preferAuto))
    val state = mutable.asStateFlow()
    private val queue = TranslationQueue(engine, mt.executor, SystemClock::elapsedRealtime,
        { reply -> mutable.update { it.receive(reply) } },
        { busy -> mutable.update { it.copy(translating = busy) } })
    private var current: Session? = null
    private var serial = 0L
    private val gate = Any()
    private var epoch = 0
    private var operation: Job? = null
    private var resumeAfterSwitch = false
    private var foreground = false

    private var recent: RecentAudio? = null
    private var playback: Job? = null

    init {
        // Only app-owned staging. No broad file permission and no background service.
        if (!prefs.getBoolean("checkedStaging", false)) {
            if (state.value.packs.size < Pack.entries.size) {
                @Suppress("DEPRECATION")
                val media = app.externalMediaDirs.firstOrNull()
                val staged = media?.let { stagedModels(File(it, "models")) }.orEmpty()
                if (staged.isNotEmpty()) batch { staged }
            }
            prefs.edit { putBoolean("checkedStaging", true) }
        }
    }

    fun automatic(enabled: Boolean) {
        if (!state.value.idle || !state.value.autoReady) return
        prefs.edit { putBoolean("auto", enabled) }
        mutable.update { it.applyMode(enabled) }
    }

    fun buffer(enabled: Boolean) {
        stopReplay()
        synchronized(gate) {
            recent?.erase()
            recent = if (enabled) RecentAudio() else null
            mutable.update { it.copy(buffering = enabled, hasAudio = false) }
        }
    }

    private fun stopReplay() { playback?.cancel() }

    fun replay() {
        val s = state.value
        if (s.playing) { stopReplay(); return }
        if (!foreground || !s.hasAudio || s.managing || s.testing) return
        if (s.active) stop(true)
        mutable.update { it.copy(playing = true) }
        playback = viewModelScope.launch {
            var samples: ShortArray? = null
            try {
                state.first { !it.draining }
                val clip = recent?.snapshot() ?: return@launch
                samples = clip
                if (clip.isNotEmpty()) playClip(clip)
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { report(Problem.PLAYBACK) }
            finally {
                samples?.fill(0)
                mutable.update { it.copy(playing = false) }
            }
        }
    }

    fun foreground(value: Boolean) {
        foreground = value
        if (!value) {
            stop(true)
            buffer(false)
            if (state.value.testing) cancelOperation()
        }
    }

    fun denied() { mutable.update { it.copy(problem = Problem.PERMISSION) } }

    fun start() {
        val s = state.value
        if (!foreground || current != null || !s.ready || s.playing || s.managing || s.testing) return
        val id = ++serial
        val token = epoch
        val session = Session(recognizer, mic,
            detector = if (s.automatic) ({ TinyLid(store) }) else null,
            direction = { pair ->
                synchronized(gate) {
                    if (token == epoch && s.automatic) mutable.update { it.copy(detected = pair) }
                }
            },
            buffer = { samples, n ->
                synchronized(gate) {
                    if (token == epoch) recent?.let { ring ->
                        ring.append(samples, n)
                        if (!state.value.hasAudio) mutable.update { it.copy(hasAudio = true) }
                    }
                }
            })
        current = session
        mutable.update { it.copy(active = true, detected = null, paused = false, problem = null, draining = false) }
        viewModelScope.launch {
            val failure = try {
                if (!engine.prepared) withContext(mt) { engine.prepare() }
                withContext(speech) {
                    if (session.stop.get()) null
                    else session.run(id, s.pair, {
                        mutable.update { it.copy(listening = it.active && !session.stop.get()) }
                    }) { phrase, backlog ->
                        synchronized(gate) {
                            if (token == epoch) {
                                mutable.update { screen ->
                                    val old = screen.cards.lastOrNull()?.takeIf { it.phrase.key == phrase.key }
                                    val rest = if (old == null) screen.cards else screen.cards.dropLast(1)
                                    val cards = if (phrase.text.isEmpty()) rest else rest +
                                        CardData(phrase, old?.time ?: System.currentTimeMillis(), old?.translation.orEmpty())
                                    screen.copy(cards = cards)
                                }
                                if (!queue.offer(phrase, backlog)) {
                                    session.stop.set(true)
                                    mutable.update { it.copy(problem = Problem.OVERLOAD) }
                                }
                            }
                        }
                    }
                }
            } catch (e: CancellationException) { throw e }
            catch (_: LinkageError) { Problem.INVALID }
            catch (_: Exception) { Problem.MT }
            current = null
            mutable.update { it.copy(active = false, listening = false, draining = false,
                problem = if (token == epoch) failure ?: it.problem else it.problem) }
            val restart = resumeAfterSwitch && failure == null
            resumeAfterSwitch = false
            if (restart) start()
        }
    }

    fun stop(pause: Boolean) {
        resumeAfterSwitch = false
        if (current != null) {
            current?.stop?.set(true)
            mutable.update { it.copy(active = false, draining = true, listening = false, paused = pause) }
        } else if (!pause) mutable.update { it.copy(paused = false) }
    }

    fun change(pair: Direction) {
        val s = state.value
        if (s.pair == pair || s.playing || s.testing || s.managing || s.draining) return
        if (s.active) {
            stop(false)
            resumeAfterSwitch = s.copy(pair = pair).applyMode(preferAuto).ready
        }
        mutable.update { it.copy(pair = pair, problem = null, diagnostic = null).applyMode(preferAuto) }
    }

    fun retranslate(original: Phrase, input: String) {
        synchronized(gate) {
            while (true) {
                val before = mutable.value
                val after = before.correct(original, input)
                if (before === after) return
                if (mutable.compareAndSet(before, after)) {
                    queue.correct(checkNotNull(after.cards.last { it.phrase == original }.correction))
                    return
                }
            }
        }
    }

    fun clear() {
        stop(false)
        stopReplay()
        synchronized(gate) {
            epoch++
            recent?.erase()
            queue.clear()
            mutable.update { it.copy(cards = emptyList(), detected = null, hasAudio = false, problem = null, diagnostic = null) }
        }
    }

    fun importFiles(files: List<Uri>, tree: Uri? = null) = batch {
        getApplication<Application>().contentResolver.selectedModels(files, tree)
    }

    private fun batch(inputs: () -> List<ModelInput>) = manageModels {
        val installed = store.available()
        val report = importMissing(inputs(), installed, { ensureActive() }) { pack, input ->
            install(pack, input)
        }
        mutable.update { it.copy(importReport = report) }
    }

    fun manage(pack: Pack, uri: Uri?) = manageModels {
        if (uri == null) store.remove(pack)
        else checkNotNull(getApplication<Application>().contentResolver.openInputStream(uri)).use {
            install(pack, it)
        }
    }

    private fun CoroutineScope.install(pack: Pack, input: java.io.InputStream) {
        mutable.update { it.copy(importing = pack) }
        store.install(pack, input, { ensureActive() }) { file ->
            if (pack == Pack.MT) Vox(file, libs).use { it.prepare() }
        }
    }

    private fun manageModels(action: CoroutineScope.() -> Unit) {
        if (!state.value.idle) return
        mutable.update { it.copy(managing = true, problem = null, diagnostic = null, importReport = null) }
        operation = viewModelScope.launch {
            try {
                withContext(mt) { engine.close() }
                withContext(speech) { recognizer.close() }
                withContext(Dispatchers.IO) { action() }
            } catch (_: CancellationException) { /* Staging is discarded. */ }
            catch (_: NoSpace) { report(Problem.SPACE) }
            catch (_: InvalidPack) { report(Problem.INVALID) }
            catch (_: ZipException) { report(Problem.INVALID) }
            catch (_: LinkageError) { report(Problem.INVALID) }
            catch (_: Exception) { report(Problem.FILE) }
            finally {
                val available = store.available()
                mutable.update { it.copy(managing = false, importing = null, packs = available).applyMode(preferAuto) }
            }
        }
    }
    private fun report(problem: Problem) { mutable.update { it.copy(problem = problem) } }

    fun diagnose(input: String) {
        val s = state.value
        if (!s.idle || Pack.MT !in s.packs || input.isBlank()) return
        mutable.update { it.copy(testing = true, diagnostic = null, problem = null) }
        operation = viewModelScope.launch {
            try {
                val result = withContext(mt) {
                    engine.prepare()
                    ensureActive()
                    engine.translate(input.trim(), s.pair) { partial ->
                        if (isActive) mutable.update { it.copy(diagnostic = Translation(partial)) }
                        isActive
                    }
                }
                mutable.update { it.copy(diagnostic = result) }
            } catch (_: CancellationException) { mutable.update { it.copy(diagnostic = null) } }
            catch (_: Exception) { if (isActive) report(Problem.MT) }
            catch (_: LinkageError) { report(Problem.INVALID) }
            finally { mutable.update { it.copy(testing = false) } }
        }
    }

    fun cancelOperation() {
        operation?.cancel()
        if (state.value.testing) engine.cancel()
    }

    override fun onCleared() {
        clear()
        cancelOperation()
        // Close in FIFO order after in-flight calls, even when viewModelScope was cancelled.
        speech.executor.execute { recognizer.close() }
        mt.executor.execute { engine.close() }
        speech.close()
        mt.close()
    }
}
