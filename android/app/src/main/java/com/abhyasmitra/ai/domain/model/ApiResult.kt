package com.abhyasmitra.ai.domain.model

/** Outcome wrapper used by repositories and view models. */
sealed interface ApiResult<out T> {
    data class Success<T>(val data: T) : ApiResult<T>
    data class Failure(val error: AppError) : ApiResult<Nothing>
}

enum class ErrorKind {
    NETWORK, TIMEOUT, SERVER, VALIDATION, NOT_CONFIGURED, MODEL_UNAVAILABLE,
    TRANSLATION, CANCELLED, NOT_FOUND, UNKNOWN
}

data class AppError(
    val message: String,
    val kind: ErrorKind = ErrorKind.UNKNOWN,
    val technicalMessage: String? = null,
)

inline fun <T, R> ApiResult<T>.map(transform: (T) -> R): ApiResult<R> = when (this) {
    is ApiResult.Success -> ApiResult.Success(transform(data))
    is ApiResult.Failure -> this
}
