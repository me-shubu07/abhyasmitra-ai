package com.abhyasmitra.ai.ui.navigation

object Routes {
    const val HOME = "home"
    const val DOCUMENTS = "documents"
    const val HISTORY = "history"
    const val SETTINGS = "settings"
    const val UPLOAD = "upload?mode={mode}"
    const val PROCESSING = "processing/{jobId}"
    const val RESULT = "result/{jobId}"

    fun upload(mode: String = "any"): String = "upload?mode=$mode"
    fun processing(jobId: String): String = "processing/$jobId"
    fun result(jobId: String): String = "result/$jobId"

    val topLevel = setOf(HOME, DOCUMENTS, HISTORY, SETTINGS)
}
