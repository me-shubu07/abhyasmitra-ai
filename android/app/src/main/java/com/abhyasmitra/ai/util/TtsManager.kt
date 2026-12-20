package com.abhyasmitra.ai.util

import android.content.Context
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import com.abhyasmitra.ai.domain.model.Language
import java.util.Locale

sealed interface TtsState {
    data object Idle : TtsState
    data object Speaking : TtsState
    data class Unavailable(val message: String) : TtsState
    data class Error(val message: String) : TtsState
}

/**
 * Small wrapper around Android TextToSpeech with language checks and long-text
 * chunking. Speech is generated on-device, so it works offline once a voice
 * for the selected language is installed.
 */
class TtsManager(
    context: Context,
    private val onStateChanged: (TtsState) -> Unit,
) : TextToSpeech.OnInitListener {

    private var tts: TextToSpeech? = TextToSpeech(context.applicationContext, this)
    private var ready = false
    private var pending: Pair<String, Language>? = null
    private var chunkCount = 0
    private var spokenChunks = 0
    private var currentLanguage: Language = Language.ENGLISH

    override fun onInit(status: Int) {
        if (status != TextToSpeech.SUCCESS) {
            ready = false
            onStateChanged(TtsState.Unavailable("Text-to-speech is not available on this device."))
            return
        }
        ready = true
        tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) {
                onStateChanged(TtsState.Speaking)
            }

            override fun onDone(utteranceId: String?) {
                spokenChunks++
                if (spokenChunks >= chunkCount) {
                    onStateChanged(TtsState.Idle)
                }
            }

            @Deprecated("Deprecated in the platform, still delivered on older devices")
            override fun onError(utteranceId: String?) {
                onStateChanged(TtsState.Error("Audio playback failed. Please try again."))
            }

            override fun onError(utteranceId: String?, errorCode: Int) {
                onStateChanged(TtsState.Error("Audio playback failed (code $errorCode)."))
            }
        })
        pending?.let { (text, language) ->
            pending = null
            speak(text, language)
        }
    }

    fun speak(text: String, language: Language) {
        val content = text.trim()
        if (content.isBlank()) {
            onStateChanged(TtsState.Error("There is no text to read."))
            return
        }
        if (!ready) {
            pending = content to language
            onStateChanged(TtsState.Speaking)
            return
        }
        val engine = tts ?: run {
            onStateChanged(TtsState.Unavailable("Text-to-speech engine could not be started."))
            return
        }
        currentLanguage = language
        val availability = engine.isLanguageAvailable(language.locale)
        if (availability == TextToSpeech.LANG_MISSING_DATA ||
            availability == TextToSpeech.LANG_NOT_SUPPORTED
        ) {
            onStateChanged(
                TtsState.Unavailable(
                    "${language.displayName} voice is not installed. Install a ${language.displayName} " +
                        "text-to-speech voice from Android Settings → System → Languages & input → Text-to-speech."
                )
            )
            return
        }
        engine.language = language.locale
        val chunks = chunkText(content)
        chunkCount = chunks.size
        spokenChunks = 0
        chunks.forEachIndexed { index, chunk ->
            val mode = if (index == 0) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD
            engine.speak(chunk, mode, null, "abhyasmitra_$index")
        }
        onStateChanged(TtsState.Speaking)
    }

    fun stop() {
        tts?.stop()
        spokenChunks = chunkCount
        onStateChanged(TtsState.Idle)
    }

    fun shutdown() {
        runCatching { tts?.stop() }
        runCatching { tts?.shutdown() }
        tts = null
        ready = false
    }

    private fun chunkText(text: String): List<String> {
        val max = (TextToSpeech.getMaxSpeechInputLength() - 200).coerceAtLeast(500)
        if (text.length <= max) return listOf(text)
        val chunks = mutableListOf<String>()
        val paragraphs = text.split("\n")
        val current = StringBuilder()
        fun flush() {
            if (current.isNotBlank()) {
                chunks += current.toString()
                current.clear()
            }
        }
        for (paragraph in paragraphs) {
            val sentences = paragraph.split(Regex("(?<=[.!?।])\\s+"))
            for (sentence in sentences) {
                if (sentence.isBlank()) continue
                if (current.length + sentence.length + 1 > max) flush()
                if (sentence.length > max) {
                    // Hard split extremely long sentences.
                    var index = 0
                    while (index < sentence.length) {
                        val end = (index + max - 1).coerceAtMost(sentence.length)
                        chunks += sentence.substring(index, end)
                        index = end
                    }
                } else {
                    if (current.isNotEmpty()) current.append(' ')
                    current.append(sentence)
                }
            }
            flush()
        }
        flush()
        return chunks.ifEmpty { listOf(text.take(max)) }
    }

    companion object {
        fun localeFor(language: Language): Locale = language.locale
    }
}
