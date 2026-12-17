import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
    alias(libs.plugins.room)
}

// Versione unica in gradle.properties: il versionCode ne deriva, così ogni release è più nuova della precedente.
val appVersionName: String = providers.gradleProperty("expenses.versionName").get()
val appVersionCode: Int = run {
    val parts = Regex("""(\d+)\.(\d+)\.(\d+)""").matchEntire(appVersionName)?.destructured?.toList()?.map(String::toInt)
        ?: throw GradleException("expenses.versionName deve essere MAJOR.MINOR.PATCH, non \"$appVersionName\"")
    val (major, minor, patch) = parts
    if (minor > 99 || patch > 99) throw GradleException("MINOR e PATCH arrivano al massimo a 99: $appVersionName")
    major * 10_000 + minor * 100 + patch
}
val updateRepo: String = providers.gradleProperty("expenses.updateRepo").get()

/**
 * Chiavi di firma, MAI nel repository. In locale: keystore.properties nella radice del progetto
 * (ignorato da git). In GitHub Actions: variabili d'ambiente riempite dai Secrets. Senza nessuna
 * delle due la build di release resta non firmata (app-release-unsigned.apk), come prima.
 */
val releaseSigning: Map<String, String>? = run {
    val local = Properties()
    providers.fileContents(rootProject.layout.projectDirectory.file("keystore.properties")).asText.orNull
        ?.let { local.load(it.reader()) }
    val sources = linkedMapOf(
        "storeFile" to "EXPENSES_KEYSTORE_FILE",
        "storePassword" to "EXPENSES_KEYSTORE_PASSWORD",
        "keyAlias" to "EXPENSES_KEY_ALIAS",
        "keyPassword" to "EXPENSES_KEY_PASSWORD",
    )
    val values = sources.mapValues { (key, env) ->
        local.getProperty(key)?.takeIf(String::isNotBlank) ?: providers.environmentVariable(env).orNull?.takeIf(String::isNotBlank)
    }
    val missing = values.filterValues { it == null }.keys
    when {
        missing.isEmpty() -> values.mapValues { it.value!! }
        missing.size == values.size -> null
        else -> throw GradleException("Firma di release incompleta, mancano: ${missing.joinToString()} (keystore.properties o variabili EXPENSES_*)")
    }
}

android {
    namespace = "it.alessiobassetto.expenses"
    // Compose 1.13 richiede le API di Android 37.1 o successive per la compilazione.
    compileSdk {
        version = release(37) {
            minorApiLevel = 2
        }
    }

    defaultConfig {
        applicationId = "it.alessiobassetto.expenses"
        minSdk = 26
        targetSdk = 37
        versionCode = appVersionCode
        versionName = appVersionName
        buildConfigField("String", "UPDATE_REPO", "\"$updateRepo\"")

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    signingConfigs {
        if (releaseSigning != null) {
            create("release") {
                storeFile = rootProject.file(releaseSigning.getValue("storeFile"))
                storePassword = releaseSigning.getValue("storePassword")
                keyAlias = releaseSigning.getValue("keyAlias")
                keyPassword = releaseSigning.getValue("keyPassword")
            }
        }
    }

    buildTypes {
        release {
            if (releaseSigning != null) signingConfig = signingConfigs.getByName("release")
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    testOptions {
        unitTests {
            isIncludeAndroidResources = true
            all { it.systemProperty("robolectric.logging.enabled", "false") }
        }
    }
}

kotlin {
    compilerOptions {
        // API Material 3 ancora "sperimentali" ma stabili nell'uso: selettori di data/ora, bottom sheet, top bar.
        optIn.addAll(
            "androidx.compose.material3.ExperimentalMaterial3Api",
            "androidx.compose.foundation.layout.ExperimentalLayoutApi",
        )
    }
}

room {
    // Schemi esportati e versionati in git: base per scrivere e testare le migrazioni.
    schemaDirectory("$projectDir/schemas")
}

dependencies {
    implementation(project(":engine"))

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.process)
    implementation(libs.androidx.navigation3.runtime)
    implementation(libs.androidx.navigation3.ui)
    implementation(libs.androidx.glance.appwidget)
    implementation(libs.androidx.glance.material3)
    implementation(libs.androidx.work.runtime)
    implementation(libs.androidx.biometric)
    implementation(libs.androidx.datastore.preferences)

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.ui.tooling.preview)
    debugImplementation(libs.androidx.compose.ui.tooling)

    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    ksp(libs.androidx.room.compiler)

    implementation(libs.kotlinx.serialization.json)
    implementation(libs.kotlinx.coroutines.android)

    testImplementation(libs.junit4)
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.test.core)
    testImplementation(libs.androidx.test.ext.junit)
    testImplementation(libs.androidx.room.testing)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(kotlin("test-junit"))
}
