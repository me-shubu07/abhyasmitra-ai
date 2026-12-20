package com.abhyasmitra.ai

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.abhyasmitra.ai.domain.model.AppSettings
import com.abhyasmitra.ai.ui.navigation.AppNavHost
import com.abhyasmitra.ai.ui.theme.AbhyasMitraTheme

class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        val container = (application as AbhyasMitraApp).container

        setContent {
            val settings by container.settings.settings.collectAsStateWithLifecycle(
                initialValue = AppSettings.DEFAULT.copy(baseUrl = BuildConfig.DEFAULT_BASE_URL),
            )
            AbhyasMitraTheme(themeMode = settings.themeMode) {
                AppNavHost(container = container, settings = settings)
            }
        }
    }
}
