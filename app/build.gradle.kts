import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
    alias(libs.plugins.room)
}

android {
    namespace = "app.hodie"
    compileSdk {
        version = release(37) { minorApiLevel = 2 }
    }

    defaultConfig {
        applicationId = "app.hodie"
        minSdk = 30 // Android 11: SQLite 3.28+ (VACUUM INTO no export)
        targetSdk = 36
        versionCode = 7
        versionName = "202612.4"
    }

    // Chave de release fora do repositório: `hodie.signing=/caminho/keystore.properties` no
    // local.properties (storeFile, storePassword, keyAlias, keyPassword). Sem ela, o release sai sem assinatura.
    fun props(f: File): Properties {
        val p = Properties()
        f.inputStream().use { p.load(it) }
        return p
    }
    val localProps = rootProject.file("local.properties")
    val signingFile = if (localProps.exists()) props(localProps).getProperty("hodie.signing")?.let { file(it) } else null
    val signingProps: Properties? = if (signingFile != null && signingFile.exists()) props(signingFile) else null
    signingConfigs {
        if (signingProps != null) create("release") {
            storeFile = file(signingProps.getProperty("storeFile"))
            storePassword = signingProps.getProperty("storePassword")
            keyAlias = signingProps.getProperty("keyAlias")
            keyPassword = signingProps.getProperty("keyPassword")
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.findByName("release")
        }
    }

    buildFeatures.buildConfig = true

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    testOptions {
        unitTests.isIncludeAndroidResources = true
        // Dois processos no CI; numa máquina com pouca memória, dois ficam mais lentos que um.
        unitTests.all { it.maxParallelForks = if (System.getenv("CI") != null) 2 else 1 }
    }

    buildFeatures {
        compose = true
    }

    packaging {
        resources {
            excludes += setOf(
                "/META-INF/{AL2.0,LGPL2.1}",
                "/META-INF/INDEX.LIST",
                "/META-INF/io.netty.versions.properties",
            )
        }
    }
}

kotlin {
    jvmToolchain(17)
}

room {
    schemaDirectory("$projectDir/schemas")
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.service)
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.material3)
    implementation(libs.compose.ui.tooling.preview)
    debugImplementation(libs.compose.ui.tooling)

    implementation(libs.room.runtime)
    implementation(libs.room.ktx)
    // Banco cifrado no aparelho (TASKS 2.5).
    implementation(libs.sqlcipher.android)
    ksp(libs.room.compiler)

    implementation(libs.ktor.server.core)
    implementation(libs.ktor.server.cio)
    implementation(libs.ktor.server.content.negotiation)
    implementation(libs.ktor.server.status.pages)
    implementation(libs.ktor.serialization.json)
    implementation(libs.kotlinx.serialization.json)
    // Backups criptografados no formato age (abre no PC com `age -d`).
    implementation(libs.kage)
    implementation(libs.kotlinx.coroutines.android)
    // Widgets da tela inicial.
    implementation(libs.glance.appwidget)

    testImplementation(libs.junit)
    testImplementation(libs.ktor.server.test.host)
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.test.core)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.glance.appwidget.testing)
    testImplementation(libs.glance.testing)
    // Telas no Robolectric, sem emulador.
    testImplementation(platform(libs.compose.bom))
    testImplementation(libs.compose.ui.test.junit4)
}
