package com.macedonga.visor.core.assistant

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaRecorder
import com.macedonga.visor.core.assistant.mcp.ToolAction
import com.macedonga.visor.core.assistant.mcp.ToolResult
import com.macedonga.visor.core.skynet.Meeting
import com.macedonga.visor.core.skynet.Speech as SkynetSpeech
import java.io.BufferedOutputStream
import java.io.Closeable
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.nio.ByteOrder
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import kotlin.concurrent.thread
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.math.abs
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject

/** Skynet: where a meeting is recorded from. */
enum class MeetingMic { GLASSES, PHONE }

/** Skynet: how far a meeting has come. */
enum class MeetingStage { RECORDING, TRANSCRIBING, WRITING, DONE, FAILED }

/**
 * Skynet: one recorded meeting, kept in a folder of its own named by [id], the time it started. [title] comes from the
 * notes, [language] ("bg" or "en") from speech-to-text; [problem] says what did not work.
 */
data class MeetingRecord(
    val id: Long,
    val mic: MeetingMic,
    val stage: MeetingStage,
    val durationMs: Long = 0,
    val title: String = "",
    val language: String = "",
    val problem: String? = null,
    val hasTranscript: Boolean = false,
    val hasNotes: Boolean = false,
) {
    /** It can go on from where it stopped: be transcribed, or given its notes. */
    val canRetry: Boolean get() = stage == MeetingStage.FAILED || (stage == MeetingStage.DONE && !hasNotes)
}

/** Skynet: the recording under way, since [since], on [mic]; [heard] once sound has come, [level] its last loudness, 0 to 1. */
data class MeetingNow(val id: Long, val mic: MeetingMic, val since: Long, val heard: Boolean = false, val level: Float = 0f)

/**
 * Skynet's dictaphone: a meeting recorded with the glasses' microphones (the phone's when the glasses give nothing, or
 * when the wearer chose it), into an AAC file that stays playable up to its last frame. Nothing is transcribed while it
 * records; once it stops, ElevenLabs speech-to-text writes the transcript with the voices told apart, and the model
 * the notes. Each meeting is kept in [dir]; the text of a finished one is also saved in Download/Skynet.
 */
class Dictaphone(
    private val context: Context,
    private val dir: File,
    private val store: AssistantConfigStore,
    private val glassesAddress: () -> String?,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO + CoroutineExceptionHandler { _, e -> say("failed: $e") })

    private val _notes = MutableSharedFlow<String>(extraBufferCapacity = 64, onBufferOverflow = BufferOverflow.DROP_OLDEST)

    /** What it does, for the event log. */
    val notes: SharedFlow<String> = _notes.asSharedFlow()

    private val _now = MutableStateFlow<MeetingNow?>(null)

    /** The recording under way, or null. */
    val now: StateFlow<MeetingNow?> = _now.asStateFlow()

    private val _meetings = MutableStateFlow<List<MeetingRecord>>(emptyList())

    /** Every meeting kept, newest first. */
    val meetings: StateFlow<List<MeetingRecord>> = _meetings.asStateFlow()

    private val prefs = context.getSharedPreferences("skynet_meetings", Context.MODE_PRIVATE)
    private val _mic = MutableStateFlow(MeetingMic.entries.firstOrNull { it.name == prefs.getString(MIC_KEY, null) } ?: MeetingMic.GLASSES)

    /** The microphone a recording starts on. */
    val mic: StateFlow<MeetingMic> = _mic.asStateFlow()

    /** Writes a meeting's notes from its transcript, in "bg" or "en"; the assistant sets it. */
    @Volatile
    var writer: suspend (transcript: String, language: String) -> String = { _, _ -> error("the assistant is not ready") }

    private val lock = Any()
    private var recording: Job? = null
    private val work = ConcurrentHashMap<Long, Job>()

    init {
        scope.launch { load() }
    }

    fun setMic(mic: MeetingMic) {
        prefs.edit().putString(MIC_KEY, mic.name).apply()
        _mic.value = mic
    }

    /**
     * Starts recording after [delayMs] (time for an answer the glasses still speak). Null when it started, else why
     * not, in words the wearer can be told.
     */
    fun start(delayMs: Long = 0): String? {
        synchronized(lock) {
            if (_now.value != null) return "a meeting is already being recorded"
            if (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                return "Skynet is not allowed to use the microphone"
            }
            val id = System.currentTimeMillis()
            val folder = File(dir, id.toString())
            if (!folder.mkdirs()) return "the phone has no room for a recording"
            val wanted = _mic.value
            _now.value = MeetingNow(id, wanted, id)
            put(MeetingRecord(id, wanted, MeetingStage.RECORDING))
            say("recording a meeting on the ${wanted.words} microphone" + if (delayMs > 0) ", from ${delayMs / 1000} s on" else "")
            recording = scope.launch { record(id, folder, wanted, delayMs) }
            return null
        }
    }

    /** Ends the recording, [why] when not asked to; its transcript and notes are made next. False when nothing was recording. */
    fun stop(why: String = ""): Boolean {
        val job = synchronized(lock) { recording } ?: return false
        if (!job.isActive) return false
        say("stopping the recording" + if (why.isEmpty()) "" else ": $why")
        job.cancel()
        return true
    }

    /** Takes a meeting that failed or has no notes on from where it stopped. */
    fun retry(id: Long) {
        val m = meeting(id) ?: return
        if (m.stage != MeetingStage.RECORDING) process(id)
    }

    fun delete(id: Long) {
        if (_now.value?.id == id) return
        work.remove(id)?.cancel()
        _meetings.update { list -> list.filter { it.id != id } }
        scope.launch { File(dir, id.toString()).deleteRecursively() }
    }

    fun meeting(id: Long): MeetingRecord? = _meetings.value.firstOrNull { it.id == id }

    suspend fun transcript(id: Long): String = read(id, TRANSCRIPT)

    suspend fun notesOf(id: Long): String = read(id, NOTES)

    /** The meeting as one text: title, when, notes, transcript. */
    suspend fun document(id: Long): String {
        val m = meeting(id) ?: return ""
        val notes = notesOf(id)
        return Meeting.document(
            m.title, m.id, m.durationMs, ZoneId.systemDefault(), m.language.ifEmpty { "en" }, Meeting.bodyOf(notes), transcript(id),
        )
    }

    /** Saves the meeting's text and its recording in Download/Skynet; the recording's file name, or throws. */
    suspend fun saveAll(id: Long): String = withContext(Dispatchers.IO) {
        keep(id)
        val audio = File(File(dir, id.toString()), AUDIO)
        check(audio.exists() && audio.length() > 0) { "this meeting has no recording" }
        val name = "${fileName(id)}.aac"
        saveToDownloads(context, name, "audio/aac", audio.readBytes())
        name
    }

    /** The newest meetings' notes, up to [count], for the model. */
    fun latestNotes(count: Int): String {
        val done = _meetings.value.filter { it.hasNotes }.take(count)
        if (done.isEmpty()) return "No meeting has notes yet."
        return done.joinToString("\n\n") { m ->
            val notes = File(File(dir, m.id.toString()), NOTES).takeIf { it.exists() }?.readText().orEmpty()
            "${WHEN.format(Instant.ofEpochMilli(m.id).atZone(ZoneId.systemDefault()))}, ${m.durationMs / 60_000} min:\n" + notes.take(NOTES_FOR_MODEL)
        }
    }

    private suspend fun record(id: Long, folder: File, wanted: MeetingMic, delayMs: Long) {
        val samples = AtomicLong()
        val loud = AtomicBoolean()
        var used = wanted
        var aac: AacWriter? = null
        var failure: String? = null
        try {
            if (delayMs > 0) delay(delayMs)
            val out = AacWriter(File(folder, AUDIO))
            aac = out
            val onPcm: (ShortArray) -> Unit = { pcm ->
                out.write(pcm)
                samples.addAndGet(pcm.size.toLong())
                val peak = peakOf(pcm)
                if (peak > 0) loud.set(true)
                _now.update { it?.copy(heard = it.heard || peak > 0, level = peak / 32_768f) }
            }
            // Skynet: no recording runs past the limit. One nobody stopped would hold the glasses' microphones, as a
            // call does, until their battery was flat.
            val why = withTimeoutOrNull(Meeting.MAX_MS) {
                var ended = if (wanted == MeetingMic.GLASSES) fromGlasses(onPcm, loud) else null
                if (ended == null) {
                    if (wanted == MeetingMic.GLASSES) say("recording on the phone's microphone instead")
                    used = MeetingMic.PHONE
                    _now.update { it?.copy(mic = MeetingMic.PHONE) }
                    update(id) { it.copy(mic = MeetingMic.PHONE) }
                    ended = fromPhone(onPcm)
                }
                ended
            }
            // A microphone that gives up ends the recording, as Stop does.
            say(if (why != null) "the microphone stopped: $why" else "stopped by itself at the limit of ${Meeting.MAX_MS / 3_600_000} hours")
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            failure = e.message ?: e.toString()
            say("recording failed: $e")
        } finally {
            withContext(NonCancellable) {
                aac?.let { out -> runCatching { out.close() }.onFailure { say("the recording did not close cleanly: $it") } }
                val ms = samples.get() * 1000 / Meeting.RATE
                synchronized(lock) {
                    _now.value = null
                    recording = null
                }
                say("recorded ${ms / 1000} s on the ${used.words} microphone")
                when {
                    ms < MIN_MS -> update(id) { it.copy(stage = MeetingStage.FAILED, durationMs = ms, mic = used, problem = failure ?: NOTHING_RECORDED) }
                    else -> {
                        update(id) { it.copy(stage = MeetingStage.TRANSCRIBING, durationMs = ms, mic = used) }
                        process(id)
                    }
                }
            }
        }
    }

    /** The glasses' microphone until it stops, and why it did; null when no sound came from it in time, to use the phone's. */
    private suspend fun fromGlasses(onPcm: (ShortArray) -> Unit, loud: AtomicBoolean): String? = coroutineScope {
        val listening = async {
            try {
                headsetListen(context, glassesAddress(), onPcm)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                "the glasses' microphone failed: ${e.message}"
            }
        }
        withTimeoutOrNull(GLASSES_WAIT_MS) {
            while (!loud.get() && listening.isActive) delay(POLL_MS)
        }
        when {
            loud.get() -> listening.await()
            listening.isCompleted -> {
                say("no glasses' microphone: ${listening.await()}")
                null
            }
            else -> {
                listening.cancelAndJoin()
                say("no sound from the glasses' microphone in ${GLASSES_WAIT_MS / 1000} s")
                null
            }
        }
    }

    /** The phone's own microphone until it fails, and why. */
    @SuppressLint("MissingPermission")
    private suspend fun fromPhone(onPcm: (ShortArray) -> Unit): String = withContext(Dispatchers.IO) {
        val min = AudioRecord.getMinBufferSize(Meeting.RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        val rec = try {
            AudioRecord(MediaRecorder.AudioSource.MIC, Meeting.RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, maxOf(min, Meeting.RATE * 2))
        } catch (e: Exception) {
            return@withContext "the phone's microphone would not open: ${e.message}"
        }
        if (rec.state != AudioRecord.STATE_INITIALIZED) {
            rec.release()
            return@withContext "the phone's microphone would not open"
        }
        try {
            val am = context.getSystemService(AudioManager::class.java)
            am.getDevices(AudioManager.GET_DEVICES_INPUTS).firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_MIC }?.let { rec.setPreferredDevice(it) }
            rec.startRecording()
            val chunk = ShortArray(Meeting.RATE / 10)
            var read = 0
            while (read >= 0) {
                ensureActive()
                read = rec.read(chunk, 0, chunk.size)
                if (read > 0) onPcm(chunk.copyOf(read))
            }
            "the phone's microphone failed ($read)"
        } finally {
            runCatching { rec.stop() }
            rec.release()
        }
    }

    private fun process(id: Long) {
        if (work[id]?.isActive == true) return
        work[id] = scope.launch {
            val folder = File(dir, id.toString())
            val transcriptFile = File(folder, TRANSCRIPT)
            try {
                var language = meeting(id)?.language.orEmpty()
                if (!transcriptFile.exists()) {
                    update(id) { it.copy(stage = MeetingStage.TRANSCRIBING, problem = null) }
                    val (text, heard) = transcribe(File(folder, AUDIO))
                    if (text.isBlank()) {
                        update(id) { it.copy(stage = MeetingStage.FAILED, problem = NO_SPEECH) }
                        return@launch
                    }
                    transcriptFile.writeText(text)
                    language = heard
                    update(id) { it.copy(hasTranscript = true, language = heard) }
                    say("transcribed: ${text.length} characters, in $heard")
                }
                update(id) { it.copy(stage = MeetingStage.WRITING, problem = null) }
                val notes = try {
                    val write = writer
                    write(transcriptFile.readText(), language.ifEmpty { "en" }).trim()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    say("no notes: $e")
                    update(id) { it.copy(stage = MeetingStage.DONE, problem = "The notes could not be written: ${e.message ?: e}") }
                    runCatching { keep(id) }
                    return@launch
                }
                check(notes.isNotEmpty()) { "the model wrote no notes" }
                File(folder, NOTES).writeText(notes)
                update(id) { it.copy(stage = MeetingStage.DONE, hasNotes = true, title = Meeting.titleOf(notes).orEmpty(), problem = null) }
                say("notes written")
                runCatching { keep(id) }.onFailure { say("not saved in Downloads: $it") }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                say("no transcript: $e")
                update(id) { it.copy(stage = MeetingStage.FAILED, problem = e.message ?: e.toString()) }
            }
        }
    }

    /** The recording as a transcript in turns of speech, and the meeting's language, "bg" or "en". */
    private suspend fun transcribe(audio: File): Pair<String, String> {
        val c = store.config.value
        check(SkynetSpeech.hears(true, c.ttsBaseUrl, c.ttsApiKey)) { "a transcript needs the ElevenLabs speech key, set in Meta AI settings" }
        check(audio.exists() && audio.length() > 0) { "the recording is empty" }
        val base = c.ttsBaseUrl.trim().trimEnd('/')
        var refused = "no speech-to-text model answered"
        for (model in SkynetSpeech.SCRIBE_MODELS) {
            val answer = try {
                upload(c, base, audio, model)
            } catch (e: ScribeModelMissing) {
                refused = e.message ?: refused
                continue
            }
            say("speech-to-text ($model) answered")
            val list = answer.optJSONArray("words")
            val words = (0 until (list?.length() ?: 0)).mapNotNull { list?.optJSONObject(it) }.map { w ->
                Meeting.Word(
                    w.optString("text"),
                    w.optDouble("start").takeUnless { it.isNaN() },
                    w.optString("speaker_id").takeIf { it.isNotBlank() && it != "null" },
                    w.optString("type", "word"),
                )
            }
            val language = Meeting.language(answer.optString("language_code").takeIf { it != "null" })
            val said = Meeting.turns(words)
            val text = if (said.isNotEmpty()) Meeting.transcript(said, language) else answer.optString("text").trim()
            return text to language
        }
        throw SpeechError(refused)
    }

    private suspend fun upload(c: AssistantConfig, base: String, audio: File, model: String): JSONObject =
        suspendCancellableCoroutine { call ->
            val boundary = "skynet-${UUID.randomUUID()}"
            fun field(name: String, value: String) = "--$boundary\r\nContent-Disposition: form-data; name=\"$name\"\r\n\r\n$value\r\n"
            val head = buildString {
                append(field("model_id", model))
                append(field("diarize", "true"))
                append(field("tag_audio_events", "false"))
                append(field("timestamps_granularity", "word"))
                append("--$boundary\r\nContent-Disposition: form-data; name=\"file\"; filename=\"meeting.aac\"\r\n")
                append("Content-Type: audio/aac\r\n\r\n")
            }.toByteArray()
            val tail = "\r\n--$boundary--\r\n".toByteArray()
            val http = URL(SkynetSpeech.elevenLabsHearUrl(base)).openConnection() as HttpURLConnection
            call.invokeOnCancellation { thread { http.disconnect() } }
            try {
                http.requestMethod = "POST"
                http.doOutput = true
                http.connectTimeout = CONNECT_MS
                // An hour of speech takes a minute or two.
                http.readTimeout = TRANSCRIBE_READ_MS
                // The key goes to the service the wearer typed, never where a redirect points.
                http.instanceFollowRedirects = false
                http.setRequestProperty("Content-Type", "multipart/form-data; boundary=$boundary")
                http.setRequestProperty("xi-api-key", c.ttsApiKey.trim())
                http.setFixedLengthStreamingMode(head.size.toLong() + audio.length() + tail.size)
                http.outputStream.use { out ->
                    out.write(head)
                    audio.inputStream().use { it.copyTo(out) }
                    out.write(tail)
                }
                val code = http.responseCode
                if (code !in 200..299) {
                    val words = http.errorStream?.use { it.readBytes().decodeToString() }.orEmpty()
                    val detail = runCatching { JSONObject(words).get("detail") }.getOrNull()
                    val message = (detail as? JSONObject)?.optString("message")?.ifBlank { null } ?: (detail as? String)
                        ?: words.take(200).ifBlank { "HTTP $code" }
                    if ((code == 400 || code == 422) && message.contains("model", ignoreCase = true)) throw ScribeModelMissing(message)
                    throw SpeechError(message)
                }
                call.resume(JSONObject(http.inputStream.use { it.readBytes().decodeToString() }))
            } catch (error: Exception) {
                call.resumeWithException(error)
            } finally {
                http.disconnect()
            }
        }

    /** Saves the meeting's text in Download/Skynet. */
    private suspend fun keep(id: Long) {
        val text = document(id)
        if (text.isBlank()) return
        withContext(Dispatchers.IO) { saveToDownloads(context, "${fileName(id)}.txt", "text/plain", text.toByteArray()) }
    }

    private fun fileName(id: Long) = "Skynet meeting ${Meeting.stamp(id, ZoneId.systemDefault())}"

    private suspend fun read(id: Long, name: String): String = withContext(Dispatchers.IO) {
        File(File(dir, id.toString()), name).takeIf { it.exists() }?.readText().orEmpty()
    }

    /** The meetings on the phone; one left half-done when Skynet last stopped is marked so, to be taken on by hand. */
    private fun load() {
        val found = dir.listFiles()?.mapNotNull { folder -> folder.name.toLongOrNull()?.let { readMeta(folder, it) } }.orEmpty()
        val fixed = found.map { m ->
            if (m.stage == MeetingStage.DONE || m.stage == MeetingStage.FAILED) m else {
                val audio = File(File(dir, m.id.toString()), AUDIO)
                // At 32 kbit/s, 4,000 bytes a second.
                val ms = if (m.durationMs > 0) m.durationMs else audio.length() * 1000 / (BIT_RATE / 8)
                m.copy(stage = MeetingStage.FAILED, durationMs = ms, problem = if (ms < MIN_MS) NOTHING_RECORDED else CUT_OFF).also(::writeMeta)
            }
        }
        _meetings.update { now -> (now + fixed.filter { f -> now.none { it.id == f.id } }).sortedByDescending { it.id } }
        if (fixed.isNotEmpty()) say("${fixed.size} meetings on the phone")
    }

    private fun readMeta(folder: File, id: Long): MeetingRecord? {
        val file = File(folder, META)
        if (!file.exists()) {
            return if (File(folder, AUDIO).exists()) MeetingRecord(id, MeetingMic.GLASSES, MeetingStage.RECORDING) else null
        }
        return runCatching {
            val o = JSONObject(file.readText())
            MeetingRecord(
                id = id,
                mic = MeetingMic.entries.firstOrNull { it.name == o.optString("mic") } ?: MeetingMic.GLASSES,
                stage = MeetingStage.entries.firstOrNull { it.name == o.optString("stage") } ?: MeetingStage.FAILED,
                durationMs = o.optLong("durationMs"),
                title = o.optString("title"),
                language = o.optString("language"),
                problem = o.optString("problem").ifEmpty { null },
                hasTranscript = File(folder, TRANSCRIPT).exists(),
                hasNotes = File(folder, NOTES).exists(),
            )
        }.getOrNull()
    }

    private fun writeMeta(m: MeetingRecord) {
        val folder = File(dir, m.id.toString())
        if (!folder.isDirectory) return
        val o = JSONObject()
            .put("mic", m.mic.name)
            .put("stage", m.stage.name)
            .put("durationMs", m.durationMs)
            .put("title", m.title)
            .put("language", m.language)
            .put("problem", m.problem.orEmpty())
        runCatching {
            val temp = File(folder, "$META.new")
            temp.writeText(o.toString())
            check(temp.renameTo(File(folder, META))) { "could not replace $META" }
        }.onFailure { say("could not keep the meeting's state: $it") }
    }

    private fun put(m: MeetingRecord) {
        _meetings.update { list -> listOf(m) + list.filter { it.id != m.id } }
        writeMeta(m)
    }

    private fun update(id: Long, change: (MeetingRecord) -> MeetingRecord) {
        var changed: MeetingRecord? = null
        _meetings.update { list -> list.map { if (it.id == id) change(it).also { c -> changed = c } else it } }
        changed?.let(::writeMeta)
    }

    private fun say(text: String) {
        _notes.tryEmit(text)
    }

    private companion object {
        const val AUDIO = "meeting.aac"
        const val TRANSCRIPT = "transcript.txt"
        const val NOTES = "notes.txt"
        const val META = "meeting.json"
        const val MIC_KEY = "mic"
        const val BIT_RATE = 32_000
        // The glasses' headset link takes a second or two to come up; after this, the phone's microphone records.
        const val GLASSES_WAIT_MS = 8_000L
        const val POLL_MS = 200L
        // Less than this is no meeting.
        const val MIN_MS = 2_000L
        const val CONNECT_MS = 15_000
        const val TRANSCRIBE_READ_MS = 15 * 60_000
        const val NOTES_FOR_MODEL = 3_000
        const val NOTHING_RECORDED = "Nothing was recorded."
        const val NO_SPEECH = "Speech-to-text heard no speech in the recording."
        const val CUT_OFF = "Skynet closed before this meeting was finished."
        val WHEN: DateTimeFormatter = DateTimeFormatter.ofPattern("EEEE d MMMM, HH:mm", Locale.ENGLISH)
    }
}

/** "glasses'" or "phone's", for the event log and the model. */
val MeetingMic.words: String get() = if (this == MeetingMic.GLASSES) "glasses'" else "phone's"

// A model the service does not have or refuses; the next one is tried.
private class ScribeModelMissing(message: String) : Exception(message)

private fun peakOf(pcm: ShortArray): Int {
    var peak = 0
    for (s in pcm) peak = maxOf(peak, abs(s.toInt()))
    return peak
}

/**
 * 16 kHz mono PCM to AAC-LC, appended to [file] as ADTS frames as they come out of the encoder: whatever happens to
 * Skynet, the file plays up to its last whole frame. Used from one thread at a time.
 */
private class AacWriter(file: File) : Closeable {
    private val out = BufferedOutputStream(FileOutputStream(file))
    private val codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
    private val info = MediaCodec.BufferInfo()
    private var samples = 0L
    private var ended = false

    init {
        val format = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, Meeting.RATE, 1).apply {
            setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
            setInteger(MediaFormat.KEY_BIT_RATE, 32_000)
            setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 16_384)
        }
        try {
            codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            codec.start()
        } catch (e: Exception) {
            codec.release()
            out.close()
            throw e
        }
    }

    fun write(pcm: ShortArray) {
        var at = 0
        while (at < pcm.size) {
            val index = codec.dequeueInputBuffer(WAIT_US)
            if (index < 0) {
                drain(false)
                continue
            }
            val buffer = checkNotNull(codec.getInputBuffer(index)) { "the encoder gave no input buffer" }
            buffer.clear()
            buffer.order(ByteOrder.LITTLE_ENDIAN)
            val n = minOf(pcm.size - at, buffer.remaining() / 2)
            buffer.asShortBuffer().put(pcm, at, n)
            codec.queueInputBuffer(index, 0, n * 2, samples * 1_000_000 / Meeting.RATE, 0)
            samples += n
            at += n
            drain(false)
        }
    }

    /** Writes what the encoder has ready; to the end of the stream when [toEnd]. */
    private fun drain(toEnd: Boolean) {
        var idle = 0
        while (true) {
            val index = codec.dequeueOutputBuffer(info, if (toEnd) WAIT_US else 0)
            when {
                index == MediaCodec.INFO_TRY_AGAIN_LATER -> if (!toEnd || ++idle > END_TRIES) return
                index < 0 -> Unit
                else -> {
                    val buffer = codec.getOutputBuffer(index)
                    if (buffer != null && info.size > 0 && (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0) {
                        val frame = ByteArray(info.size)
                        buffer.position(info.offset)
                        buffer.get(frame, 0, info.size)
                        out.write(Meeting.adts(info.size))
                        out.write(frame)
                    }
                    codec.releaseOutputBuffer(index, false)
                    if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) return
                }
            }
        }
    }

    override fun close() {
        if (ended) return
        ended = true
        try {
            var tries = 0
            while (tries++ < END_TRIES) {
                val index = codec.dequeueInputBuffer(WAIT_US)
                if (index >= 0) {
                    codec.queueInputBuffer(index, 0, 0, samples * 1_000_000 / Meeting.RATE, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                    break
                }
                drain(false)
            }
            drain(true)
        } finally {
            runCatching { codec.stop() }
            codec.release()
            out.close()
        }
    }

    private companion object {
        const val WAIT_US = 10_000L
        const val END_TRIES = 100
    }
}

/** The dictaphone as tools for the model. */
internal class MeetingTools(private val dictaphone: Dictaphone) {

    /** What the model is told of the tools, with the recording under way when there is one. */
    fun prompt(): String {
        val now = dictaphone.now.value
        return " You can also record a meeting, lecture or conversation as a dictaphone: record_meeting starts recording " +
            "with the glasses' microphones, stop_meeting_recording ends it, and the phone then writes its transcript and " +
            "notes; meeting_notes reads the notes of the latest meetings. These are not the camera's video." +
            (now?.let { " A meeting has been recording since ${TIME.format(Instant.ofEpochMilli(it.since).atZone(ZoneId.systemDefault()))}." } ?: "")
    }

    val tools: List<Triple<String, String, JSONObject>> = listOf(
        Triple(
            "record_meeting",
            "Start recording a meeting, lecture or conversation with the glasses' microphones, for a transcript and notes " +
                "on the phone once it stops. No camera, no video. Use it when the wearer asks to record, take notes of or " +
                "transcribe what is being said.",
            empty(),
        ),
        Triple("stop_meeting_recording", "Stop the meeting recording; its transcript and notes are then made on the phone.", empty()),
        Triple(
            "meeting_notes",
            "The notes of the latest recorded meetings, newest first: summary, decisions, action items. For questions about a meeting.",
            JSONObject().put("type", "object").put(
                "properties",
                JSONObject().put("count", JSONObject().put("type", "integer").put("description", "How many meetings, 1 to 3; 1 when the wearer means the last one.")),
            ),
        ),
    )

    /** Runs [name] when it is one of these tools; null for another. */
    fun run(name: String, input: JSONObject): Pair<ToolResult, ToolAction?>? = when (name) {
        "record_meeting" -> {
            val why = dictaphone.start(delayMs = VOICE_DELAY_MS)
            if (why == null) {
                ToolResult(
                    "Recording starts in a few seconds with the glasses' microphones. It runs until the wearer says stop, taps Stop on " +
                        "the phone or folds the glasses, and ends by itself after ${Meeting.MAX_MS / 3_600_000} hours.",
                    false,
                ) to
                    ToolAction("Dictaphone", "Record meeting", true, kind = "record_meeting")
            } else ToolResult("It did not start: $why.", true) to ToolAction("Dictaphone", "Record meeting", false, kind = "record_meeting")
        }
        "stop_meeting_recording" -> {
            val since = dictaphone.now.value?.since
            if (dictaphone.stop()) {
                val minutes = since?.let { (System.currentTimeMillis() - it) / 60_000 } ?: 0
                ToolResult("Stopped after $minutes minutes. The transcript and notes will be on the phone in a few minutes.", false) to
                    ToolAction("Dictaphone", "Stop meeting", true, kind = "stop_meeting_recording")
            } else ToolResult("No meeting was being recorded.", true) to null
        }
        "meeting_notes" -> ToolResult(dictaphone.latestNotes(input.optInt("count", 1).coerceIn(1, 3)), false) to null
        else -> null
    }

    private companion object {
        // Time for the glasses to finish speaking the answer before their microphone becomes a headset's.
        const val VOICE_DELAY_MS = 5_000L
        val TIME: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm", Locale.ENGLISH)

        fun empty(): JSONObject = JSONObject().put("type", "object").put("properties", JSONObject())
    }
}
