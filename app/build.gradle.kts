import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.secrets)
}

android {
    namespace = "com.example.myapplication"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.cna.logbook"
        minSdk = 24
        targetSdk = 36
        val ciVersionCode = (providers.gradleProperty("versionCode").orNull
            ?: System.getenv("APP_VERSION_CODE"))
            ?.toIntOrNull()
            ?.takeIf { it > 0 }
        val ciVersionName = (providers.gradleProperty("versionName").orNull
            ?: System.getenv("APP_VERSION_NAME"))
            ?.trim()
            ?.takeIf { it.isNotEmpty() }

        versionCode = ciVersionCode ?: 1
        versionName = ciVersionName ?: "1.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        buildConfigField("String", "TURNSTILE_BASE_URL", "\"https://localhost/\"")

        fun readPropsIfPresent(file: java.io.File): Properties = Properties().apply {
            if (file.isFile) {
                file.inputStream().use { load(it) }
            }
        }
        fun cleanConfigValue(raw: String?): String =
            raw?.trim()?.trim('"', '\'')?.trim().orEmpty()
        fun escapeBuildConfigString(value: String): String =
            value.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "").replace("\r", "")

        val envFileProps = readPropsIfPresent(rootProject.file(".env"))
        val localFileProps = readPropsIfPresent(rootProject.file("local.properties"))

        fun resolvePublicConfig(vararg keys: String): String {
            for (key in keys) {
                val fromEnv = cleanConfigValue(System.getenv(key))
                if (fromEnv.isNotEmpty()) return fromEnv
            }
            for (key in keys) {
                val fromGradle = cleanConfigValue(providers.gradleProperty(key).orNull)
                if (fromGradle.isNotEmpty()) return fromGradle
            }
            for (key in keys) {
                val fromEnvFile = cleanConfigValue(envFileProps.getProperty(key))
                if (fromEnvFile.isNotEmpty()) return fromEnvFile
            }
            for (key in keys) {
                val fromLocal = cleanConfigValue(localFileProps.getProperty(key))
                if (fromLocal.isNotEmpty()) return fromLocal
            }
            return ""
        }

        val arianetUrl = resolvePublicConfig("ARIANET_URL")
        val arianetAnonKey = resolvePublicConfig("ARIANET_ANON_KEY", "ARIANET_KEY")
        buildConfigField("String", "ARIANET_URL", "\"${escapeBuildConfigString(arianetUrl)}\"")
        buildConfigField("String", "ARIANET_ANON_KEY", "\"${escapeBuildConfigString(arianetAnonKey)}\"")
    }

    val keystorePropertiesFile = rootProject.file("keystore.properties")
    val keystoreProperties = Properties().apply {
        if (keystorePropertiesFile.isFile) {
            keystorePropertiesFile.inputStream().use { load(it) }
        }
    }

    val releaseStorePath = (System.getenv("RELEASE_STORE_FILE")?.takeIf { it.isNotBlank() }
        ?: keystoreProperties.getProperty("storeFile")?.takeIf { it.isNotBlank() })
        ?.trim()
    val releaseStorePassword = System.getenv("RELEASE_STORE_PASSWORD")?.takeIf { it.isNotEmpty() }
        ?: keystoreProperties.getProperty("storePassword")?.takeIf { it.isNotEmpty() }
    val releaseKeyAlias = (System.getenv("RELEASE_KEY_ALIAS")?.takeIf { it.isNotBlank() }
        ?: keystoreProperties.getProperty("keyAlias")?.takeIf { it.isNotBlank() })
        ?.trim()
    val releaseKeyPassword = System.getenv("RELEASE_KEY_PASSWORD")?.takeIf { it.isNotEmpty() }
        ?: keystoreProperties.getProperty("keyPassword")?.takeIf { it.isNotEmpty() }

    val hasAnyReleaseSigningInput = !releaseStorePath.isNullOrBlank() ||
        !releaseStorePassword.isNullOrEmpty() ||
        !releaseKeyAlias.isNullOrBlank() ||
        !releaseKeyPassword.isNullOrEmpty()

    val hasReleaseSigning = if (hasAnyReleaseSigningInput) {
        val missing = mutableListOf<String>()
        if (releaseStorePath.isNullOrBlank()) missing += "RELEASE_STORE_FILE / storeFile"
        if (releaseStorePassword.isNullOrEmpty()) missing += "RELEASE_STORE_PASSWORD / storePassword"
        if (releaseKeyAlias.isNullOrBlank()) missing += "RELEASE_KEY_ALIAS / keyAlias"
        if (releaseKeyPassword.isNullOrEmpty()) missing += "RELEASE_KEY_PASSWORD / keyPassword"
        if (missing.isNotEmpty()) {
            throw GradleException("Incomplete release signing configuration. Missing: ${missing.joinToString(", ")}")
        }
        val keystoreFile = rootProject.file(releaseStorePath!!)
        if (!keystoreFile.isFile) {
            throw GradleException("Release keystore file not found at: ${keystoreFile.absolutePath}")
        }
        true
    } else {
        false
    }

    signingConfigs {
        create("debugConfig") {
            storeFile = file("${rootDir}/debug.keystore")
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
        if (hasReleaseSigning) {
            create("release") {
                storeFile = rootProject.file(releaseStorePath!!)
                storePassword = releaseStorePassword
                keyAlias = releaseKeyAlias
                keyPassword = releaseKeyPassword
            }
        }
    }

    buildTypes {
        debug {
            signingConfig = signingConfigs.getByName("debugConfig")
        }
        release {
            if (hasReleaseSigning) {
                signingConfig = signingConfigs.getByName("release")
            }
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    val enableAbiSplits = providers.gradleProperty("enableAbiSplits").orNull?.toBoolean() == true
    if (enableAbiSplits) {
        splits {
            abi {
                isEnable = true
                reset()
                include("arm64-v8a", "armeabi-v7a")
                isUniversalApk = true
            }
        }
    }

    packaging {
        jniLibs {
            useLegacyPackaging = true
        }
    }
}

secrets {
    propertiesFileName = ".env"
    defaultPropertiesFileName = ".env.example"
    ignoreList.add("ARIANET_URL")
    ignoreList.add("ARIANET_ANON_KEY")
    ignoreList.add("ARIANET_KEY")
}

dependencies {
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.extended)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.navigation.compose)
    
    // Room
    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    ksp(libs.androidx.room.compiler)

    // Gson
    implementation(libs.gson)

    // Ktor Server
    implementation(libs.ktor.server.core)
    implementation(libs.ktor.server.cio)
    implementation(libs.ktor.server.content.negotiation)
    implementation(libs.ktor.server.sessions)
    implementation(libs.ktor.server.sse)
    implementation(libs.ktor.serialization.kotlinx.json)

    // Turso / libSQL (Removed)

    // DataStore
    implementation(libs.androidx.datastore.preferences)

    // Supabase & Ktor Client
    implementation(platform(libs.supabase.bom))
    implementation(libs.supabase.postgrest)
    implementation(libs.ktor.client.okhttp)

    // BCrypt
    implementation(libs.jbcrypt)

    testImplementation(libs.junit)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(libs.androidx.junit)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
    debugImplementation(libs.androidx.compose.ui.tooling)
}