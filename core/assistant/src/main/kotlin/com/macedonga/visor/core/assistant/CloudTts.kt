package com.macedonga.visor.core.assistant

import android.util.Base64
import com.macedonga.visor.core.skynet.Speech
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap
import kotlin.concurrent.thread
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/** Why a cloud speech service gave no audio, in its own words where it gave any. */
class SpeechError(message: String) : Exception(message)

// The path is not on this service; the other request shape may be.
private class NotHere : Exception()

// "OpenAI compatible" speech has two shapes: POST audio/speech answers with the audio; some services (MiMo)
// only have chat completions with an audio object, answered base64 in the message.
private enum class SpeechShape { AUDIO_SPEECH, CHAT_AUDIO }

private val shapes = ConcurrentHashMap<String, SpeechShape>()

/**
 * [text] spoken by the cloud speech service. The first call to an address finds out which shape it answers.
 * [language]: the ISO 639-1 code the answer is in, for services that take one (ElevenLabs).
 */
suspend fun cloudSpeech(config: AssistantConfig, text: String, language: String? = null): SpeechPcm = withContext(Dispatchers.IO) {
    val base = config.ttsBaseUrl.trim().trimEnd('/')
    if (base.isEmpty()) throw SpeechError("no speech service is set")
    if (config.ttsModel.isBlank()) throw SpeechError("no speech model is chosen")
    if (isElevenLabs(base)) return@withContext elevenLabs(config, base, text, language)
    val known = shapes[base]
    for (shape in known?.let(::listOf) ?: SpeechShape.entries) {
        try {
            val wav = request(config, base, text, shape)
            shapes[base] = shape
            return@withContext parseWav(wav)
        } catch (_: NotHere) {
        }
    }
    throw SpeechError(if (known != null) "the service answered 404" else "the service has neither audio/speech nor audio in chat completions")
}

/**
 * The voices the speech service lists for its model on GET audio/voices, an extension some services have (#154):
 * `{"voices": ["alba", ...]}`, or LocalAI's `{"data": [{"model": ..., "voices": [...]}]}` (from #155). Empty when it
 * has no list, and the voice is then typed in.
 */
suspend fun speechVoices(config: AssistantConfig): List<Speech.Voice> = withContext(Dispatchers.IO) {
    val base = config.ttsBaseUrl.trim().trimEnd('/')
    if (base.isEmpty()) return@withContext emptyList()
    if (isElevenLabs(base)) return@withContext elevenLabsVoices(config, base)
    val model = config.ttsModel.takeIf { it.isNotBlank() }?.let { "?model=" + URLEncoder.encode(it, "UTF-8") }.orEmpty()
    val http = URL("$base/audio/voices$model").openConnection() as HttpURLConnection
    try {
        http.connectTimeout = 8_000
        http.readTimeout = 10_000
        // The key goes to the service the wearer typed, never where a redirect points.
        http.instanceFollowRedirects = false
        if (config.ttsApiKey.isNotBlank()) http.setRequestProperty("Authorization", "Bearer ${config.ttsApiKey.trim()}")
        if (http.responseCode !in 200..299) return@withContext emptyList()
        val answer = JSONObject(http.inputStream.use { it.readBytes().decodeToString() })
        val data = answer.optJSONArray("data")
        val groups = data?.let { d -> (0 until d.length()).mapNotNull { d.optJSONObject(it)?.takeIf { g -> g.has("voices") } } }.orEmpty()
        val list = answer.optJSONArray("voices")
            ?: (groups.firstOrNull { it.optString("model") == config.ttsModel.trim() } ?: groups.singleOrNull())?.optJSONArray("voices")
            ?: data?.takeIf { groups.isEmpty() }
            ?: return@withContext emptyList()
        (0 until list.length()).mapNotNull { i ->
            when (val v = list.opt(i)) {
                is String -> v
                is JSONObject -> v.optString("id").ifBlank { v.optString("voice_id") }.ifBlank { v.optString("name") }
                else -> null
            }?.takeIf { it.isNotBlank() }
        }.distinct().map { Speech.Voice(it, it) }
    } catch (_: java.io.IOException) {
        emptyList()
    } catch (_: org.json.JSONException) {
        emptyList()
    } finally {
        http.disconnect()
    }
}

/** Says [line] in the cloud voice on this phone's speaker: no model and no glasses. [language] as for [cloudSpeech]. */
suspend fun previewSpeech(config: AssistantConfig, line: String, language: String? = null) = playAloud(cloudSpeech(config, line, language))

// WAV, not raw PCM: its header carries the rate, whatever the service samples at.
private fun body(config: AssistantConfig, text: String, shape: SpeechShape): JSONObject = when (shape) {
    SpeechShape.AUDIO_SPEECH -> JSONObject().put("model", config.ttsModel).put("input", text)
        .put("voice", config.ttsVoice.ifBlank { "alloy" }).put("response_format", "wav")
    // The text to say goes in the assistant's message; the user's would be a style instruction.
    SpeechShape.CHAT_AUDIO -> JSONObject().put("model", config.ttsModel)
        .put("messages", JSONArray().put(JSONObject().put("role", "assistant").put("content", text)))
        .put("audio", JSONObject().put("format", "wav").apply { if (config.ttsVoice.isNotBlank()) put("voice", config.ttsVoice) })
}

/** Cancelled with its turn: a blocking read ignores cancellation, so the connection is closed under it. */
private suspend fun request(config: AssistantConfig, base: String, text: String, shape: SpeechShape): ByteArray =
    suspendCancellableCoroutine { call ->
        val chat = shape == SpeechShape.CHAT_AUDIO
        val http = URL(if (chat) "$base/chat/completions" else "$base/audio/speech").openConnection() as HttpURLConnection
        call.invokeOnCancellation { thread { http.disconnect() } }
        try {
            http.requestMethod = "POST"
            http.doOutput = true
            http.connectTimeout = 8_000
            http.readTimeout = 20_000
            http.setRequestProperty("Content-Type", "application/json")
            if (config.ttsApiKey.isNotBlank()) http.setRequestProperty("Authorization", "Bearer ${config.ttsApiKey.trim()}")
            http.outputStream.use { it.write(body(config, text, shape).toString().toByteArray()) }
            val code = http.responseCode
            if (code !in 200..299) {
                val words = http.errorStream?.use { it.readBytes().decodeToString() }.orEmpty()
                val message = runCatching { JSONObject(words).getJSONObject("error").getString("message") }.getOrNull()
                // A 404 with the API's own error is an answer (an unknown model); a bare one is a missing path.
                if (code == 404 && message == null) throw NotHere()
                throw SpeechError(message ?: words.take(200).ifBlank { "HTTP $code" })
            }
            val answer = http.inputStream.use { it.readBytes() }
            call.resume(
                if (!chat) answer
                else {
                    val data = runCatching {
                        JSONObject(answer.decodeToString()).getJSONArray("choices").getJSONObject(0)
                            .getJSONObject("message").getJSONObject("audio").getString("data")
                    }.getOrElse { throw SpeechError("the service sent no audio in its answer") }
                    Base64.decode(data, Base64.DEFAULT)
                },
            )
        } catch (error: Exception) {
            call.resumeWithException(error)
        } finally {
            http.disconnect()
        }
    }

// --- Skynet: ElevenLabs --------------------------------------------------------------------------------------

/** ElevenLabs has its own API, not OpenAI's: base URL https://api.elevenlabs.io/v1, the voice is a voice id. */
fun isElevenLabs(base: String): Boolean = Speech.isElevenLabs(base)

/** POST text-to-speech/{voice} as raw 16-bit mono PCM, so no decoder is needed. Cancelled with its turn. */
private suspend fun elevenLabs(config: AssistantConfig, base: String, text: String, language: String?): SpeechPcm {
    val voice = config.ttsVoice.trim().ifEmpty { throw SpeechError("no ElevenLabs voice id is set") }
    val url = Speech.elevenLabsSpeechUrl(base, voice)
    val body = JSONObject().put("text", text).put("model_id", config.ttsModel.trim())
    if (language != null && Speech.takesLanguageCode(config.ttsModel)) body.put("language_code", language)
    val bytes = suspendCancellableCoroutine<ByteArray> { call ->
        val http = URL(url).openConnection() as HttpURLConnection
        call.invokeOnCancellation { thread { http.disconnect() } }
        try {
            http.requestMethod = "POST"
            http.doOutput = true
            http.connectTimeout = 8_000
            http.readTimeout = 20_000
            // The key goes to the service the wearer typed, never where a redirect points.
            http.instanceFollowRedirects = false
            http.setRequestProperty("Content-Type", "application/json")
            http.setRequestProperty("Accept", "audio/pcm")
            if (config.ttsApiKey.isNotBlank()) http.setRequestProperty("xi-api-key", config.ttsApiKey.trim())
            http.outputStream.use { it.write(body.toString().toByteArray()) }
            val code = http.responseCode
            if (code !in 200..299) {
                val words = http.errorStream?.use { it.readBytes().decodeToString() }.orEmpty()
                val detail = runCatching { JSONObject(words).get("detail") }.getOrNull()
                val message = (detail as? JSONObject)?.optString("message")?.ifBlank { null } ?: (detail as? String)
                throw SpeechError(message ?: words.take(200).ifBlank { "HTTP $code" })
            }
            call.resume(http.inputStream.use { it.readBytes() })
        } catch (error: Exception) {
            call.resumeWithException(error)
        } finally {
            http.disconnect()
        }
    }
    if (bytes.size < 2) throw SpeechError("ElevenLabs sent no audio")
    return SpeechPcm(Speech.pcm16le(bytes), Speech.ELEVENLABS_RATE)
}

/**
 * The account's voices (its own, and those added from the Voice Library), by name, Bulgarian speakers first; empty
 * when the key cannot list them, and the voice id is then typed in.
 */
private fun elevenLabsVoices(config: AssistantConfig, base: String): List<Speech.Voice> {
    val voices = ArrayList<Speech.Voice>()
    var token: String? = null
    repeat(Speech.VOICE_PAGES) {
        val http = URL(Speech.elevenLabsVoicesUrl(base, token)).openConnection() as HttpURLConnection
        try {
            http.connectTimeout = 8_000
            http.readTimeout = 10_000
            http.instanceFollowRedirects = false
            if (config.ttsApiKey.isNotBlank()) http.setRequestProperty("xi-api-key", config.ttsApiKey.trim())
            if (http.responseCode !in 200..299) return Speech.voiceOrder(voices)
            val page = JSONObject(http.inputStream.use { it.readBytes().decodeToString() })
            val list = page.optJSONArray("voices") ?: return Speech.voiceOrder(voices)
            for (i in 0 until list.length()) list.optJSONObject(i)?.let { voices += elevenLabsVoice(it) }
            token = page.optString("next_page_token").takeIf { page.optBoolean("has_more") && it.isNotBlank() && it != "null" }
                ?: return Speech.voiceOrder(voices)
        } catch (_: java.io.IOException) {
            return Speech.voiceOrder(voices)
        } catch (_: org.json.JSONException) {
            return Speech.voiceOrder(voices)
        } finally {
            http.disconnect()
        }
    }
    return Speech.voiceOrder(voices)
}

private fun elevenLabsVoice(v: JSONObject): Speech.Voice {
    val labels = v.optJSONObject("labels")
    fun label(key: String) = labels?.optString(key)?.takeIf { it.isNotBlank() && it != "null" }
    val verified = v.optJSONArray("verified_languages")
    val languages = buildSet<String> {
        for (i in 0 until (verified?.length() ?: 0)) {
            val l = verified?.optJSONObject(i) ?: continue
            Speech.languageCode(l.optString("language"), l.optString("locale"))?.let { add(it) }
        }
        Speech.languageCode(label("language"))?.let { add(it) }
    }
    val id = v.optString("voice_id")
    return Speech.Voice(
        id = id,
        name = v.optString("name").takeIf { it.isNotBlank() && it != "null" } ?: id,
        languages = languages,
        traits = listOfNotNull(label("accent"), label("gender"), v.optString("category").takeIf { it.isNotBlank() && it != "null" }),
    )
}

/**
 * The ElevenLabs speech models that speak Bulgarian, fastest-listed first, from GET models; asking also proves the key.
 * Throws [ModelsError] like [listModels], so the settings show a refused key the same way.
 */
suspend fun elevenLabsModels(config: AssistantConfig): List<ModelInfo> = withContext(Dispatchers.IO) {
    val base = config.ttsBaseUrl.trim().trimEnd('/')
    val http = URL("$base/models").openConnection() as HttpURLConnection
    try {
        http.connectTimeout = 8_000
        http.readTimeout = 10_000
        http.instanceFollowRedirects = false
        http.setRequestProperty("xi-api-key", config.ttsApiKey.trim())
        val code = http.responseCode
        if (code == 401 || code == 403) throw ModelsError(true, "ElevenLabs refused the key")
        if (code !in 200..299) throw ModelsError(false, "ElevenLabs answered HTTP $code")
        val list = JSONArray(http.inputStream.use { it.readBytes().decodeToString() })
        (0 until list.length()).mapNotNull { list.optJSONObject(it) }
            .filter { it.optBoolean("can_do_text_to_speech", true) }
            .filter { m -> m.optJSONArray("languages")?.let { l -> (0 until l.length()).any { l.optJSONObject(it)?.optString("language_id") == "bg" } } ?: true }
            .map { ModelInfo(it.optString("model_id"), it.optString("name").ifBlank { it.optString("model_id") }, 0) }
            .filter { it.id.isNotBlank() }
    } catch (e: java.io.IOException) {
        throw ModelsError(false, e.message ?: "ElevenLabs could not be reached")
    } catch (e: org.json.JSONException) {
        throw ModelsError(false, "ElevenLabs sent a model list this app cannot read")
    } finally {
        http.disconnect()
    }
}
