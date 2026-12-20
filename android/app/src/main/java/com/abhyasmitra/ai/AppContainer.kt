package com.abhyasmitra.ai

import android.content.Context
import com.abhyasmitra.ai.data.file.FileImporter
import com.abhyasmitra.ai.data.local.AppDatabase
import com.abhyasmitra.ai.data.local.DeviceCapabilityChecker
import com.abhyasmitra.ai.data.local.extract.LocalDocumentExtractor
import com.abhyasmitra.ai.data.local.llm.ModelManager
import com.abhyasmitra.ai.data.local.llm.OnDeviceLlmEngine
import com.abhyasmitra.ai.data.local.llm.OnDeviceStudyGenerator
import com.abhyasmitra.ai.data.prefs.SettingsRepository
import com.abhyasmitra.ai.data.remote.ApiClient
import com.abhyasmitra.ai.data.repository.DefaultDocumentRepository
import com.abhyasmitra.ai.data.repository.DocumentRepository

/**
 * Tiny manual dependency container. Keeping it explicit is easier for a
 * beginner than a DI framework while still separating concerns.
 */
class AppContainer(context: Context) {
    private val appContext = context.applicationContext

    val database: AppDatabase = AppDatabase.get(appContext)
    val settings: SettingsRepository = SettingsRepository(appContext)
    val apiClient: ApiClient = ApiClient(settings)
    val capabilityChecker: DeviceCapabilityChecker = DeviceCapabilityChecker(appContext)
    val modelManager: ModelManager = ModelManager(appContext, capabilityChecker)
    val localExtractor: LocalDocumentExtractor = LocalDocumentExtractor(appContext)
    val llmEngine: OnDeviceLlmEngine = OnDeviceLlmEngine(appContext)
    val studyGenerator: OnDeviceStudyGenerator = OnDeviceStudyGenerator(llmEngine)

    val repository: DocumentRepository = DefaultDocumentRepository(
        dao = database.documentDao(),
        apiClient = apiClient,
        settings = settings,
        localExtractor = localExtractor,
        studyGenerator = studyGenerator,
        modelManager = modelManager,
        capabilityChecker = capabilityChecker,
        clientIdProvider = { settings.clientId() },
    )
    val fileImporter: FileImporter = FileImporter(appContext)
}
