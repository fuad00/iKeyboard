package net.matasar.keyboard.ime

import android.Manifest
import android.content.Context
import android.content.res.AssetManager
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

internal object SpeechEngine {
    init { System.loadLibrary("hcvoice") }
    external fun open(assets: AssetManager): Boolean
    external fun begin(language: String, terms: ByteArray): Boolean
    external fun push(samples: FloatArray): ByteArray?
    external fun finish(): ByteArray?
    external fun close()
}

internal data class VoiceRequest(
    val locale: VoiceLocale,
    val live: Boolean,
    val developer: Boolean,
    val vocabularyHelp: Boolean,
)

internal val Context.micGranted get() =
    checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

enum class DictationState { IDLE, PREPARING, LISTENING, DECODING }

/** Each job belongs to one editor. Cancellation discards even a pending native result. */
internal class Dictation(
    private val context: Context,
    private val scope: CoroutineScope,
    private val state: (DictationState) -> Unit,
    private val preview: (Int, String) -> Unit,
    private val result: (Boolean) -> Unit,
) {
    private var boundary = AtomicInteger()
    fun splitAt(index: Int) = boundary.set(index)

    private var job: Job? = null
    private var stop = CompletableDeferred<Unit>()

    fun cancel() {
        job?.cancel()
        job = null
        state(DictationState.IDLE)
    }

    fun stopRecording() {
        if (job != null) {
            state(DictationState.DECODING)
            stop.complete(Unit)
        }
    }

    fun start(request: VoiceRequest) {
        if (job != null) return
        val end = CompletableDeferred<Unit>()
        val cuts = AtomicInteger()
        boundary = cuts
        stop = end
        job = scope.launch {
            val success = try {
                recognize(end, request, cuts)
                true
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                false
            } catch (_: LinkageError) {
                false
            }
            ensureActive()
            job = null
            state(DictationState.IDLE)
            result(success)
        }
    }

    private suspend fun recognize(end: Deferred<Unit>, request: VoiceRequest, cuts: AtomicInteger): Unit = coroutineScope {
        val russian = request.locale == VoiceLocale.RU
        val live = request.live
        val queue = Channel<SpeechWindow>(80)
        launch(Dispatchers.IO) {
            try {
                capture(end, queue, cuts)
            } finally {
                queue.close()
            }
        }
        withContext(Dispatchers.Default) {
            engine.withLock {
                var transcript = SpeechTranscript(russian = russian)
                var segment = 0
                val custom = try {
                    VoiceTerms.load(context.noBackupFilesDir)
                } catch (_: java.io.IOException) {
                    emptyList()
                } catch (_: IllegalArgumentException) {
                    emptyList()
                }
                val vocabulary = Vocabulary(custom, request.developer)
                val terms = if (request.vocabularyHelp)
                    vocabulary.entries.joinToString("\n") { it.term }.encodeToByteArray() else byteArrayOf()
                var session: TinyEvents? = null
                val ending = if (russian) RussianEnding() else null
                var lastPreview = ""
                try {
                    check(SpeechEngine.open(context.assets))
                    for (window in queue) {
                        ensureActive()
                        if (window.segment != segment) {
                            segment = window.segment
                            transcript = SpeechTranscript(russian = russian)
                            lastPreview = ""
                        }
                        val events = session ?: TinyEvents().also {
                            check(SpeechEngine.begin(request.locale.code, terms))
                            session = it
                        }
                        if (window.audio.isNotEmpty()) {
                            ending?.add(window.audio)
                            events.accept(checkNotNull(SpeechEngine.push(window.audio)))
                        }
                        if (window.final) {
                            events.accept(checkNotNull(SpeechEngine.finish()))
                            session = null
                        } else if (!live || end.isCompleted) continue
                        val raw = events.text(window.final)
                        val decoded = if (russian) cleanRussianWindow(raw) else raw
                        if (!window.final && decoded == lastPreview) continue
                        lastPreview = if (window.final) "" else decoded
                        ensureActive()
                        val explicitPeriod = window.final && ending?.finish(decoded) { tail ->
                            check(SpeechEngine.begin("ru", byteArrayOf()))
                            TinyEvents().apply {
                                accept(checkNotNull(SpeechEngine.push(tail)))
                                accept(checkNotNull(SpeechEngine.finish()))
                            }.text(true)
                        } == true
                        val text = transcript.update(vocabulary.correct(decoded), window.final, explicitPeriod)
                        if (window.final || (live && !end.isCompleted)) {
                            withContext(Dispatchers.Main) { preview(segment, text) }
                        }
                    }
                } finally {
                    SpeechEngine.close()
                }
            }
        }
    }

    private suspend fun capture(
        end: Deferred<Unit>,
        queue: Channel<SpeechWindow>,
        cuts: AtomicInteger,
    ) {
        check(context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED)
        val channel = AudioFormat.CHANNEL_IN_MONO
        val format = AudioFormat.ENCODING_PCM_FLOAT
        val minimum = AudioRecord.getMinBufferSize(AUDIO_RATE, channel, format)
        check(minimum > 0)
        val recorder = AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION,
            AUDIO_RATE, channel, format, maxOf(minimum, AUDIO_RATE * 4))
        try {
            currentCoroutineContext().ensureActive()
            recorder.startRecording()
            check(recorder.recordingState == AudioRecord.RECORDSTATE_RECORDING)
            withContext(Dispatchers.Main) { if (!end.isCompleted) state(DictationState.LISTENING) }
            val blocks = StreamingBlocks()
            val frame = FloatArray(FRAME)
            var segment = 0
            suspend fun flush() {
                blocks.finish()?.let { queue.send(it.copy(segment = segment)) }
            }
            while (!end.isCompleted) {
                currentCoroutineContext().ensureActive()
                val n = recorder.read(frame, 0, FRAME, AudioRecord.READ_BLOCKING)
                check(n > 0)
                val next = cuts.get()
                if (next != segment) {
                    // The audio before the keystroke must be finalized before
                    // later speech, even if the decoder is several blocks behind.
                    flush()
                    segment = next
                }
                blocks.add(frame, n)?.let { queue.send(it.copy(segment = segment)) }
            }
            recorder.stop()
            flush()
        } finally {
            recorder.release()
        }
    }

    private companion object { val engine = Mutex() }
}
