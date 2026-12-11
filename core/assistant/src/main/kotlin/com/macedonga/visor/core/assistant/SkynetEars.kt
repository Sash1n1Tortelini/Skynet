package com.macedonga.visor.core.assistant

import com.macedonga.visor.core.skynet.Speech
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlin.concurrent.thread
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import org.json.JSONObject

/**
 * Skynet: what the wearer said, and in which of its languages, "bg" or "en"; [detected] is what speech-to-text first
 * took it for when that was another language, so it was transcribed again in [language].
 */
class Heard(val text: String, val language: String, val detected: String? = null)

// The speech-to-text model that last answered, by address.
private val hearModels = ConcurrentHashMap<String, String>()

// A model the service does not have or refuses; the next one is tried.
private class ModelNotHere(message: String) : Exception(message)

private class Scribed(val text: String, val language: String?)

/**
 * Skynet: [wav], a question's audio from the glasses, as words, by ElevenLabs speech-to-text with the speech key. It
 * also says the language: anything taken for neither Bulgarian nor English is transcribed again in the one its words
 * are written in. Null when nothing was said; throws [SpeechError] when the service refuses. Cancelled with its turn.
 */
suspend fun hearBgEn(config: AssistantConfig, wav: ByteArray, note: (String) -> Unit = {}): Heard? = withContext(Dispatchers.IO) {
    val base = config.ttsBaseUrl.trim().trimEnd('/')
    val first = scribe(config, base, wav, null)
    // What speech-to-text made of it, word for word, for the event log.
    note("speech-to-text (${hearModels[base] ?: "?"}) heard \"${first.text.trim().take(160)}\" as ${first.language ?: "no language"}")
    if (first.text.isBlank()) return@withContext null
    Speech.heardLanguage(first.language)?.let { return@withContext Heard(first.text.trim(), it) }
    val again = Speech.retryLanguage(first.language, first.text)
    scribe(config, base, wav, again).text.trim().takeIf { it.isNotEmpty() }?.let { Heard(it, again, first.language ?: "unknown") }
}

private suspend fun scribe(config: AssistantConfig, base: String, wav: ByteArray, language: String?): Scribed {
    val known = hearModels[base]
    var refused = "no speech-to-text model answered"
    for (model in known?.let(::listOf) ?: Speech.SCRIBE_MODELS) {
        try {
            return request(config, base, wav, language, model).also { hearModels[base] = model }
        } catch (e: ModelNotHere) {
            refused = e.message ?: refused
        }
    }
    throw SpeechError(refused)
}

private suspend fun request(config: AssistantConfig, base: String, wav: ByteArray, language: String?, model: String): Scribed =
    suspendCancellableCoroutine { call ->
        val boundary = "skynet-${UUID.randomUUID()}"
        fun field(name: String, value: String) = "--$boundary\r\nContent-Disposition: form-data; name=\"$name\"\r\n\r\n$value\r\n"
        val head = buildString {
            append(field("model_id", model))
            if (language != null) append(field("language_code", language))
            append(field("tag_audio_events", "false"))
            append("--$boundary\r\nContent-Disposition: form-data; name=\"file\"; filename=\"question.wav\"\r\n")
            append("Content-Type: audio/wav\r\n\r\n")
        }.toByteArray()
        val tail = "\r\n--$boundary--\r\n".toByteArray()
        val http = URL(Speech.elevenLabsHearUrl(base)).openConnection() as HttpURLConnection
        call.invokeOnCancellation { thread { http.disconnect() } }
        try {
            http.requestMethod = "POST"
            http.doOutput = true
            http.connectTimeout = 8_000
            http.readTimeout = 15_000
            // The key goes to the service the wearer typed, never where a redirect points.
            http.instanceFollowRedirects = false
            http.setRequestProperty("Content-Type", "multipart/form-data; boundary=$boundary")
            http.setRequestProperty("xi-api-key", config.ttsApiKey.trim())
            http.setFixedLengthStreamingMode(head.size + wav.size + tail.size)
            http.outputStream.use { out ->
                out.write(head)
                out.write(wav)
                out.write(tail)
            }
            val code = http.responseCode
            if (code !in 200..299) {
                val words = http.errorStream?.use { it.readBytes().decodeToString() }.orEmpty()
                val detail = runCatching { JSONObject(words).get("detail") }.getOrNull()
                val message = (detail as? JSONObject)?.optString("message")?.ifBlank { null } ?: (detail as? String)
                    ?: words.take(200).ifBlank { "HTTP $code" }
                if ((code == 400 || code == 422) && message.contains("model", ignoreCase = true)) throw ModelNotHere(message)
                throw SpeechError(message)
            }
            val answer = JSONObject(http.inputStream.use { it.readBytes().decodeToString() })
            call.resume(Scribed(answer.optString("text"), answer.optString("language_code").takeIf { it.isNotBlank() && it != "null" }))
        } catch (error: Exception) {
            call.resumeWithException(error)
        } finally {
            http.disconnect()
        }
    }
