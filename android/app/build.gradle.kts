import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import java.net.Inet4Address
import java.net.NetworkInterface

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("com.google.devtools.ksp")
}

/**
 * Best-effort detection of this PC's Wi-Fi/LAN IPv4 address so the app can
 * reach the backend without a USB cable (the USB tunnel `adb reverse` only
 * exists while the cable is plugged in). Returns "" when nothing is found.
 */
fun detectLanIpv4(): String {
    fun isPrivate(ip: String): Boolean {
        if (ip.startsWith("192.168.") || ip.startsWith("10.")) return true
        if (ip.startsWith("172.")) {
            val second = ip.split(".").getOrNull(1)?.toIntOrNull() ?: -1
            return second in 16..31
        }
        return false
    }
    return runCatching {
        NetworkInterface.getNetworkInterfaces().toList()
            .filter { iface ->
                runCatching { iface.isUp && !iface.isLoopback && !iface.isVirtual }.getOrDefault(false)
            }
            // Prefer real Wi-Fi/Ethernet adapters over virtual ones.
            .sortedBy { iface ->
                val name = iface.name.lowercase()
                when {
                    name.contains("wi-fi") || name.contains("wifi") || name.contains("wlan") -> 0
                    name.contains("ethernet") || name.contains("eth") -> 1
                    else -> 2
                }
            }
            .flatMap { it.inetAddresses.toList().asSequence() }
            .filterIsInstance<Inet4Address>()
            .mapNotNull { it.hostAddress }
            .firstOrNull { isPrivate(it) }
    }.getOrNull().orEmpty()
}

val detectedLanIp = detectLanIpv4()
val detectedLanBaseUrl = if (detectedLanIp.isNotEmpty()) "http://$detectedLanIp:5000/" else ""


android {
    namespace = "com.abhyasmitra.ai"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.abhyasmitra.ai"
        minSdk = 26
        targetSdk = 36
        versionCode = 1
        versionName = "1.0.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        vectorDrawables.useSupportLibrary = true

        // Emulator-friendly default. Physical devices can override this in Settings.
        // Override at build time with: -PabhyasBaseUrl=https://your-service.onrender.com/
        val abhyasBaseUrl = (project.findProperty("abhyasBaseUrl") as String?)
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?: "http://10.0.2.2:5000/"
        buildConfigField("String", "DEFAULT_BASE_URL", "\"$abhyasBaseUrl\"")
        buildConfigField("int", "MAX_UPLOAD_MB", "25")

        // The PC's Wi-Fi address captured at build time. Used as an automatic
        // fallback when the USB `adb reverse` tunnel is unavailable.
        buildConfigField("String", "LAN_BASE_URL", "\"$detectedLanBaseUrl\"")
    }

    buildTypes {
        debug {
            isMinifyEnabled = false
        }
        release {
            isMinifyEnabled = false
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }

    testOptions {
        unitTests.isReturnDefaultValues = true
    }
}

val setupAdbReverse = tasks.register("setupAdbReverse") {
    group = "abhyasmitra"
    description = "Forwards tcp:5000 to connected USB phones via adb reverse without starting the server."
    doLast {
        val localAppData = System.getenv("LOCALAPPDATA")
        val adbFromSdk = localAppData?.let { file("$it/Android/Sdk/platform-tools/adb.exe") }
        val adbCmd = if (adbFromSdk != null && adbFromSdk.exists()) adbFromSdk.absolutePath else "adb"
        runCatching {
            val devicesProc = ProcessBuilder(adbCmd, "devices")
                .redirectErrorStream(true)
                .start()
            val out = devicesProc.inputStream.bufferedReader().readText()
            devicesProc.waitFor()
            out.lineSequence()
                .map { it.trim() }
                .filter { it.endsWith("\tdevice") || it.endsWith(" device") }
                .map { it.substringBefore('\t').substringBefore(' ').trim() }
                .filter { it.isNotEmpty() && !it.startsWith("emulator-") }
                .forEach { serial ->
                    ProcessBuilder(adbCmd, "-s", serial, "reverse", "tcp:5000", "tcp:5000")
                        .redirectErrorStream(true)
                        .start()
                        .waitFor()
                }
        }
    }
}

val ensureBackendServer = tasks.register("ensureBackendServer") {
    group = "abhyasmitra"
    description = "Starts the Flask backend server if it is not already running (Windows)."
    val backendDir = rootProject.projectDir.parentFile.resolve("backend")
    val script = backendDir.resolve("ensure_backend.ps1")
    onlyIf { script.isFile }
    doLast {
        // Never let a backend startup hiccup fail the Android build.
        runCatching {
            val process = ProcessBuilder(
                "powershell.exe",
                "-NoProfile",
                "-ExecutionPolicy", "Bypass",
                "-File", script.absolutePath,
            )
                .directory(backendDir)
                .redirectErrorStream(true)
                .start()
            val output = process.inputStream.bufferedReader().use { it.readText() }
            process.waitFor()
            output.trim().lines().forEach { line -> if (line.isNotBlank()) logger.lifecycle(line) }
        }.onFailure { error ->
            logger.warn("Could not start the backend server automatically: ${error.message}")
        }
    }
}

tasks.matching { it.name == "assembleDebug" || it.name == "installDebug" }.configureEach {
    dependsOn(setupAdbReverse, ensureBackendServer)
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2025.09.00")
    implementation(composeBom)
    androidTestImplementation(composeBom)

    implementation("androidx.core:core-ktx:1.17.0")
    implementation("androidx.core:core-splashscreen:1.2.0")
    implementation("androidx.activity:activity-compose:1.10.1")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.9.3")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.9.3")
    implementation("androidx.navigation:navigation-compose:2.9.8")

    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.animation:animation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")

    // Local history and cache
    implementation("androidx.room:room-runtime:2.8.5")
    implementation("androidx.room:room-ktx:2.8.5")
    ksp("androidx.room:room-compiler:2.8.5")

    implementation("androidx.datastore:datastore-preferences:1.3.0")

    // Networking
    implementation("com.squareup.retrofit2:retrofit:3.0.0")
    implementation("com.squareup.retrofit2:converter-gson:3.0.0")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("com.squareup.okhttp3:logging-interceptor:4.12.0")
    implementation("com.google.code.gson:gson:2.11.0")

    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-play-services:1.10.2")

    // On-device AI (LiteRT-LM), OCR (ML Kit), and local PDF extraction
    implementation("com.google.ai.edge.litertlm:litertlm-android:0.16.1")
    implementation("com.google.mlkit:text-recognition:16.0.1")
    implementation("com.google.mlkit:text-recognition-devanagari:16.0.1")
    implementation("com.tom-roush:pdfbox-android:2.0.27.0")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.10.2")

    androidTestImplementation("androidx.test.ext:junit:1.2.1")
    androidTestImplementation("androidx.test.espresso:espresso-core:3.6.1")
    androidTestImplementation("androidx.compose.ui:ui-test-junit4")
    debugImplementation("androidx.compose.ui:ui-tooling")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
}
