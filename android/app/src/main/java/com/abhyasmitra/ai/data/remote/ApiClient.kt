package com.abhyasmitra.ai.data.remote

import com.abhyasmitra.ai.BuildConfig
import com.abhyasmitra.ai.data.prefs.SettingsRepository
import com.abhyasmitra.ai.domain.model.AppError
import com.abhyasmitra.ai.domain.model.ErrorKind
import com.google.gson.Gson
import com.google.gson.GsonBuilder
import com.google.gson.JsonSyntaxException
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Response
import okhttp3.logging.HttpLoggingInterceptor
import retrofit2.HttpException
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory
import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLException

/**
 * Owns Retrofit instances. The backend URL can change at runtime from Settings,
 * so instances are cached per normalised base URL.
 */
class ApiClient(
    private val settings: SettingsRepository,
    private val gson: Gson = GsonBuilder().create(),
) {
    private val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        // Translation of a full study pack can take a few minutes on the free
        // providers, so allow a long read window while an overall call timeout
        // stays disabled for large uploads.
        .readTimeout(600, TimeUnit.SECONDS)
        .writeTimeout(300, TimeUnit.SECONDS)
        .callTimeout(0, TimeUnit.SECONDS)
        .retryOnConnectionFailure(retryOnConnectionFailure = true)
        .addInterceptor(LocalHostFailoverInterceptor())
        .apply {
            if (BuildConfig.DEBUG) {
                addInterceptor(
                    HttpLoggingInterceptor().apply { level = HttpLoggingInterceptor.Level.BASIC },
                )
            }
        }
        .build()

    private val lock = Any()
    @Volatile private var cachedUrl: String? = null
    @Volatile private var cachedService: ApiService? = null

    fun serviceFor(baseUrl: String): ApiService {
        val normalized = normalizeBaseUrl(baseUrl)
        cachedService?.let { if (cachedUrl == normalized) return it }
        synchronized(lock) {
            cachedService?.let { if (cachedUrl == normalized) return it }
            val created = Retrofit.Builder()
                .baseUrl(normalized)
                .client(httpClient)
                .addConverterFactory(GsonConverterFactory.create(gson))
                .build()
                .create(ApiService::class.java)
            cachedUrl = normalized
            cachedService = created
            return created
        }
    }

    suspend fun currentBaseUrl(): String = normalizeBaseUrl(settings.currentBaseUrl())

    fun toJson(value: Any): String = gson.toJson(value)
    fun <T> fromJson(json: String, type: Class<T>): T? = runCatching {
        gson.fromJson(json, type)
    }.getOrNull()

    companion object {
        fun normalizeBaseUrl(raw: String): String {
            val trimmed = raw.trim().ifBlank { BuildConfig.DEFAULT_BASE_URL }
            val withScheme = if (trimmed.startsWith("http://") || trimmed.startsWith("https://")) {
                trimmed
            } else {
                "http://$trimmed"
            }
            return if (withScheme.endsWith("/")) withScheme else "$withScheme/"
        }

        fun validateBaseUrl(raw: String): String? {
            val value = raw.trim()
            if (value.isBlank()) return "Server address cannot be empty."
            if (!value.startsWith("http://") && !value.startsWith("https://")) {
                return "Server address must start with http:// or https://"
            }
            return runCatching {
                val uri = java.net.URI(if (value.endsWith("/")) value else "$value/")
                if ((uri.scheme !in listOf("http", "https")) || uri.host.isNullOrBlank()) {
                    "That does not look like a valid server address."
                } else {
                    null
                }
            }.getOrElse { "That does not look like a valid server address." }
        }
    }
}

/**
 * The backend may be reachable through more than one local address:
 * `10.0.2.2` (emulator alias), `127.0.0.1` (USB `adb reverse` tunnel) or the
 * laptop's Wi-Fi IP. If the first attempt fails with a connection error,
 * transparently retry the same request against the other known addresses so
 * unplugging the USB cable does not break the app.
 */
private class LocalHostFailoverInterceptor : Interceptor {

    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val originalUrl = request.url
        if (!isKnownLocalBackend(originalUrl.host)) return chain.proceed(request)

        // A local backend either answers in milliseconds or not at all. Cap the
        // connect phase so a dead USB tunnel (`adb reverse` removed) or a stale
        // Wi-Fi IP does not stall the app for the full 20-second timeout before
        // falling over to the next known address.
        val localChain = chain.withConnectTimeout(5, TimeUnit.SECONDS)

        var lastFailure: IOException? = null
        for (candidate in candidateUrls(originalUrl)) {
            val target = originalUrl.newBuilder()
                .scheme(candidate.scheme)
                .host(candidate.host)
                .port(candidate.port)
                .build()
            val attempt = request.newBuilder().url(target).build()
            val body = attempt.body
            if (candidate != originalUrl && body != null && body.isOneShot()) {
                // Cannot replay a streaming body safely; stop here.
                continue
            }
            try {
                return localChain.proceed(attempt)
            } catch (error: IOException) {
                lastFailure = error
            }
        }
        throw lastFailure
            ?: IOException("Could not reach the backend at any known local address.")
    }

    private fun isKnownLocalBackend(host: String): Boolean {
        if (host == "10.0.2.2" || host == "127.0.0.1" || host == "localhost") return true
        val lanHost = BuildConfig.LAN_BASE_URL.toHttpUrlOrNull()?.host ?: return false
        return host == lanHost
    }

    private fun candidateUrls(original: HttpUrl): List<HttpUrl> {
        val urls = mutableListOf(original)
        listOf(
            BuildConfig.LAN_BASE_URL,
            SettingsRepository.USB_PHONE_DEFAULT_URL,
            "http://10.0.2.2:5000/",
        ).mapNotNull { it.toHttpUrlOrNull() }
            .filter { it.host != original.host || it.port != original.port }
            .forEach { urls.add(it) }
        return urls
    }
}

object NetworkErrorMapper {

    fun map(throwable: Throwable, baseUrl: String): AppError = when (throwable) {
        is HttpException -> mapHttp(throwable)
        is SocketTimeoutException -> AppError(
            message = "The backend took too long to respond. AI processing may still be running — try checking the job again.",
            kind = ErrorKind.TIMEOUT,
            technicalMessage = throwable.message,
        )
        is UnknownHostException, is ConnectException -> {
            val isLocalhost = baseUrl.contains("127.0.0.1") || baseUrl.contains("localhost")
            val msg = if (isLocalhost) {
                "Could not reach the backend at $baseUrl. Start the server (backend/start_backend.bat) " +
                    "with USB forwarding (adb reverse tcp:5000 tcp:5000), or enter your PC's Wi-Fi IP (e.g. http://<PC-IP>:5000/)."
            } else {
                "Could not reach the backend at $baseUrl. Make sure the Flask server is running, " +
                    "both devices are on the same Wi-Fi, and the address in Settings is correct."
            }
            AppError(
                message = msg,
                kind = ErrorKind.NETWORK,
                technicalMessage = throwable.message,
            )
        }
        is SSLException -> AppError(
            message = "Secure connection failed. If you are using a local server, use http:// in debug builds.",
            kind = ErrorKind.NETWORK,
            technicalMessage = throwable.message,
        )
        is JsonSyntaxException -> AppError(
            message = "The backend sent an unexpected response. Check that the Android app and backend versions match.",
            kind = ErrorKind.SERVER,
            technicalMessage = throwable.message,
        )
        is IOException -> AppError(
            message = "Network error. Check your internet connection and the backend address.",
            kind = ErrorKind.NETWORK,
            technicalMessage = throwable.message,
        )
        else -> AppError(
            message = "Something went wrong while talking to the backend.",
            kind = ErrorKind.UNKNOWN,
            technicalMessage = throwable.message,
        )
    }

    private fun mapHttp(exception: HttpException): AppError {
        val body = runCatching { exception.response()?.errorBody()?.string() }.getOrNull()
        val parsed = parseErrorBody(body)
        val code = parsed?.first
        val message = parsed?.second
        val kind = when {
            exception.code() == 404 -> ErrorKind.NOT_FOUND
            exception.code() == 408 -> ErrorKind.TIMEOUT
            exception.code() == 413 -> ErrorKind.VALIDATION
            (exception.code() == 422) || (exception.code() == 400) -> ErrorKind.VALIDATION
            (exception.code() == 503) && (code?.contains("MODEL") == true) -> ErrorKind.MODEL_UNAVAILABLE
            exception.code() == 503 -> ErrorKind.NOT_CONFIGURED
            (exception.code() == 502) && (code?.contains("TRANSL") == true) -> ErrorKind.TRANSLATION
            exception.code() >= 500 -> ErrorKind.SERVER
            else -> ErrorKind.SERVER
        }
        val friendly = when {
            !message.isNullOrBlank() -> message
            exception.code() == 404 -> "The requested document or job was not found on the server."
            exception.code() == 413 -> "That file is too large for the backend."
            else -> "Backend error ${exception.code()} (${exception.message()})."
        }
        return AppError(message = friendly, kind = kind, technicalMessage = body)
    }

    private fun parseErrorBody(body: String?): Pair<String?, String?>? {
        if (body.isNullOrBlank()) return null
        return runCatching {
            val root = com.google.gson.JsonParser.parseString(body)
            if (!root.isJsonObject) return null
            val error = root.asJsonObject["error"]
            when {
                error == null -> null
                error.isJsonObject -> {
                    val obj = error.asJsonObject
                    val code = obj["code"]?.takeIf { !it.isJsonNull }?.asString
                    val message = obj["message"]?.takeIf { !it.isJsonNull }?.asString
                    code to message
                }
                error.isJsonPrimitive -> null to error.asString
                else -> null
            }
        }.getOrNull()
    }
}
