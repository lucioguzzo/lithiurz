import java.util.Properties

/**
 * Credenziali della chiave di firma: da keystore.properties nella radice del
 * progetto, o da variabili d'ambiente (utili in CI, dove la chiave arriva da un
 * segreto invece che dal repository).
 */
val keystoreProperties = Properties().apply {
    val file = rootProject.file("keystore.properties")
    if (file.exists()) file.inputStream().use { load(it) }
}

fun signingValue(key: String, variable: String): String? =
    (System.getenv(variable) ?: keystoreProperties.getProperty(key))?.takeIf { it.isNotBlank() }

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
}

android {
    namespace = "com.lucio.guzzobot"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.lucio.guzzobot"
        minSdk = 26
        targetSdk = 35
        versionCode = 64
        versionName = "7.8.5"
        manifestPlaceholders["appLabel"] = "@string/app_name"
        buildConfigField("boolean", "NEXUS_ONLY", "false")
        buildConfigField("String", "APP_SCHEME", "\"guzzobot\"")
        manifestPlaceholders["appScheme"] = "guzzobot"
        // -Pstandalone: una copia a parte, con dati suoi, che si installa
        // accanto a quella normale senza toccarla. Serve a provare una
        // versione senza rischiare chat e chiavi di quella di tutti i giorni.
        if (project.hasProperty("standalone")) {
            applicationId = "com.lucio.guzzobot.standalone"
            manifestPlaceholders["appLabel"] = "GUZZOBOT bis"
        }
    }

    // Due app dallo stesso codice: GUZZOBOT intero, e NEXUS da solo (pacchetto,
    // nome e icona suoi) da dare a chi deve provare l'agente senza la chat.
    flavorDimensions += "app"
    productFlavors {
        create("guzzobot") {
            dimension = "app"
        }
        create("nexus") {
            dimension = "app"
            applicationId = "com.lucio.nexus"
            versionCode = 1
            versionName = "1.0"
            manifestPlaceholders["appLabel"] = "NEXUS"
            buildConfigField("boolean", "NEXUS_ONLY", "true")
            // Il ritorno dal browser con uno schema suo: con GUZZOBOT installato accanto non si confondono.
            buildConfigField("String", "APP_SCHEME", "\"nexusapp\"")
            manifestPlaceholders["appScheme"] = "nexusapp"
        }
    }

    signingConfigs {
        create("release") {
            val path = signingValue("storeFile", "GUZZOBOT_STORE_FILE")
                ?: "keystore/guzzobot-release.jks"
            val keystore = rootProject.file(path)
            if (keystore.exists()) {
                storeFile = keystore
                storePassword = signingValue("storePassword", "GUZZOBOT_STORE_PASSWORD").orEmpty()
                keyAlias = signingValue("keyAlias", "GUZZOBOT_KEY_ALIAS") ?: "guzzobot"
                keyPassword = signingValue("keyPassword", "GUZZOBOT_KEY_PASSWORD").orEmpty()
            }
            enableV2Signing = true
            enableV3Signing = true
        }
    }

    buildTypes {
        release {
            // R8 resta spento: PDFBox, Room e kotlinx.serialization usano la
            // reflection e qui non c'e' un dispositivo su cui verificare lo
            // shrinking. Meglio un APK piu' grande che una sorpresa a runtime.
            isMinifyEnabled = false
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            // Chiave di release se disponibile, altrimenti quella di debug: cosi'
            // il progetto compila anche per chi clona senza la chiave.
            val release = signingConfigs.getByName("release")
            signingConfig = if (release.storeFile != null) release else signingConfigs.getByName("debug")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    testOptions {
        unitTests.isIncludeAndroidResources = true
        unitTests.all { test ->
            // Le prove d'interfaccia girano una volta sola, in debug: è lì che
            // c'è l'activity vuota che le ospita, e ripeterle in release non
            // proverebbe niente di diverso.
            if (test.name.endsWith("ReleaseUnitTest")) test.exclude("**/stress/**")
        }
    }
    packaging {
        resources.excludes += "/META-INF/{AL2.0,LGPL2.1}"
        // Le librerie del riconoscitore di «Nexus» pesano: compresse nell'APK, estratte all'installazione.
        jniLibs.useLegacyPackaging = true
    }
}

dependencies {
    // sherpa-onnx 2.0.4 (Apache 2.0), dalla release ufficiale, solo arm64-v8a: «Nexus» riconosciuto sul telefono.
    implementation(files("libs/sherpa-onnx-2.0.4-arm64.aar"))
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.extended)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    ksp(libs.androidx.room.compiler)
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.androidx.security.crypto)
    implementation(libs.okhttp)
    implementation(libs.zxing.core)
    // NEXUS: sbloccare l'accessibilità dal telefono, tramite Shizuku, dove il sistema non offre la voce.
    implementation(libs.shizuku.api)
    implementation(libs.shizuku.provider)
    implementation(libs.androidx.exifinterface)
    implementation(libs.androidx.documentfile)
    implementation(libs.androidx.work)
    implementation(libs.pdfbox.android)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.jsoup)
    implementation(libs.androidx.browser)
    debugImplementation(libs.androidx.compose.ui.tooling)
    testImplementation(libs.junit)
    testImplementation(libs.okhttp.mockwebserver)
    testImplementation(libs.kotlinx.coroutines.test)
    // Robolectric fa girare le schermate vere sulla JVM: qui non c'è un
    // emulatore, e i crash di navigazione si vedono solo avviandole.
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.work.testing)
    testImplementation(platform(libs.androidx.compose.bom))
    testImplementation(libs.androidx.compose.ui.test.junit4)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
}
