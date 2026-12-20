package com.abhyasmitra.ai.data.local.llm

import android.content.Context
import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.Content
import com.google.ai.edge.litertlm.Contents
import com.google.ai.edge.litertlm.Conversation
import com.google.ai.edge.litertlm.ConversationConfig
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.EngineConfig
import com.google.ai.edge.litertlm.Message
import com.google.ai.edge.litertlm.SamplerConfig
import com.google.ai.edge.litertlm.ThinkingConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.Closeable
import java.io.File

class OnDeviceInferenceException(
    message: String,
    val isHardwareUnsupported: Boolean = false,
    cause: Throwable? = null,
) : Exception(message, cause)

/**
 * Manages LiteRT-LM native Engine lifecycle with GPU -> CPU fallback, single-session
 * mutex serialization, and cooperative cancellation.
 */
class OnDeviceLlmEngine(context: Context) {

    private val cacheDir = File(context.applicationContext.cacheDir, "litertlm_cache").apply { mkdirs() }
    private val mutex = Mutex()

    suspend fun <T> withSession(
        modelFile: File,
        maxTokens: Int = DEFAULT_MAX_TOKENS,
        block: suspend (LlmSession) -> T,
    ): T = mutex.withLock {
        withContext(Dispatchers.IO) {
            if (!modelFile.isFile) {
                throw OnDeviceInferenceException("On-device AI model file was not found.")
            }
            val (engine, activeBackend) = createAndInitializeEngine(modelFile, maxTokens)
            engine.use { initializedEngine ->
                LlmSession(initializedEngine, activeBackend).use { session ->
                    block(session)
                }
            }
        }
    }

    private fun createAndInitializeEngine(modelFile: File, maxTokens: Int): Pair<Engine, String> {
        var gpuFailure: Throwable? = null
        try {
            val gpuEngine = Engine(
                EngineConfig(
                    modelPath = modelFile.absolutePath,
                    backend = Backend.GPU(),
                    maxNumTokens = maxTokens,
                    cacheDir = cacheDir.absolutePath,
                )
            )
            gpuEngine.initialize()
            return gpuEngine to "GPU"
        } catch (ex: Throwable) {
            gpuFailure = ex
        }

        try {
            val cpuEngine = Engine(
                EngineConfig(
                    modelPath = modelFile.absolutePath,
                    backend = Backend.CPU(),
                    maxNumTokens = maxTokens,
                    cacheDir = cacheDir.absolutePath,
                )
            )
            cpuEngine.initialize()
            return cpuEngine to "CPU"
        } catch (cpuEx: Throwable) {
            throw OnDeviceInferenceException(
                message = "Could not initialize the on-device AI engine on this device " +
                    "(GPU: ${gpuFailure?.message ?: "unavailable"}; CPU: ${cpuEx.message ?: "failed"}).",
                isHardwareUnsupported = true,
                cause = cpuEx,
            )
        }
    }

    inner class LlmSession internal constructor(
        private val engine: Engine,
        val activeBackend: String,
    ) : Closeable {

        @Volatile
        private var activeConversation: Conversation? = null

        suspend fun generate(
            systemInstruction: String,
            prompt: String,
            maxOutputTokens: Int = DEFAULT_MAX_OUTPUT_TOKENS,
            temperature: Double = 0.2,
        ): String = withContext(Dispatchers.IO) {
            currentCoroutineContext().ensureActive()
            val config = ConversationConfig(
                systemInstruction = Contents.of(systemInstruction),
                samplerConfig = SamplerConfig(
                    topK = 32,
                    topP = 0.9,
                    temperature = temperature,
                ),
            )
            val conversation = engine.createConversation(config)
            activeConversation = conversation
            val buffer = StringBuilder()
            try {
                conversation.sendMessageAsync(
                    contents = Contents.of(prompt),
                    maxOutputToken = maxOutputTokens,
                    thinkingConfig = ThinkingConfig(enableThinking = false),
                ).collect { chunk ->
                    currentCoroutineContext().ensureActive()
                    val text = extractText(chunk)
                    if (text.isNotEmpty()) {
                        buffer.append(text)
                    }
                }
                val result = buffer.toString().trim()
                if (result.isEmpty()) {
                    throw OnDeviceInferenceException("The on-device model returned an empty response.")
                }
                result
            } catch (cancel: CancellationException) {
                runCatching { conversation.cancelProcess() }
                throw cancel
            } catch (ex: OnDeviceInferenceException) {
                throw ex
            } catch (ex: Throwable) {
                throw OnDeviceInferenceException(
                    message = "On-device generation failed: ${ex.message ?: "runtime error"}",
                    cause = ex,
                )
            } finally {
                activeConversation = null
                runCatching { conversation.close() }
            }
        }

        override fun close() {
            activeConversation?.let { conv ->
                runCatching { conv.cancelProcess() }
                runCatching { conv.close() }
            }
            activeConversation = null
        }

        private fun extractText(message: Message): String {
            val parts = message.contents.contents
                .filterIsInstance<Content.Text>()
                .joinToString(separator = "") { it.text }
            return parts.ifEmpty { message.toString() }
        }
    }

    companion object {
        const val DEFAULT_MAX_TOKENS = 2048
        const val DEFAULT_MAX_OUTPUT_TOKENS = 750
    }
}
