plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("io.gitlab.arturbosch.detekt")
}

android {
    namespace = "com.tinydictation.android"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.tinydictation.android"
        minSdk = 26
        targetSdk = 34
        versionCode = 384
        versionName = "1.49.0"
        buildConfigField(
            "String",
            "UPDATE_MANIFEST_URL",
            "\"https://pub-bc49d639ec0a4a4382ac076d5e94916c.r2.dev/android-latest/tinydictation-update.json\""
        )
    }

    splits {
        abi {
            isEnable = true
            reset()
            include("arm64-v8a", "armeabi-v7a")
            isUniversalApk = false
        }
    }

    signingConfigs {
        val debugKeystoreFile = file("debug.keystore")
        if (debugKeystoreFile.exists()) {
            getByName("debug") {
                storeFile = debugKeystoreFile
                storePassword = "android"
                keyAlias = "androiddebugkey"
                keyPassword = "android"
            }
        }

        create("release") {
            storeFile = System.getenv("RELEASE_KEYSTORE_FILE")
                ?.takeIf { it.isNotBlank() }?.let { file(it) }
            storePassword = System.getenv("RELEASE_KEYSTORE_PASSWORD")
            keyAlias = System.getenv("RELEASE_KEY_ALIAS")
            keyPassword = System.getenv("RELEASE_KEY_PASSWORD")

            gradle.taskGraph.whenReady {
                if (allTasks.any { it.project == project && it.name.contains("Release") }) {
                    mapOf(
                        "RELEASE_KEYSTORE_FILE" to storeFile?.path,
                        "RELEASE_KEYSTORE_PASSWORD" to storePassword,
                        "RELEASE_KEY_ALIAS" to keyAlias,
                        "RELEASE_KEY_PASSWORD" to keyPassword
                    ).forEach { (name, value) ->
                        check(!value.isNullOrBlank()) { "Missing required release signing variable: $name" }
                    }
                    check(storeFile?.isFile == true) {
                        "RELEASE_KEYSTORE_FILE must point to an existing keystore file"
                    }
                }
            }
        }
    }

    buildTypes {
        debug {
            signingConfig = signingConfigs.getByName("debug")
        }
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("release")
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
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
        buildConfig = true
    }

    testOptions {
        unitTests.all {
            it.useJUnitPlatform()
        }
    }

    lint {
        abortOnError = true
        warningsAsErrors = false
        disable += setOf(
            "MissingTranslation",
            "ExtraTranslation",
            "IconDensities",
            "IconMissingDensityFolder"
        )
    }
}

detekt {
    buildUponDefaultConfig = true
    config.setFrom(files("$rootDir/config/detekt/detekt.yml"))
    ignoreFailures = false
}

tasks.withType<io.gitlab.arturbosch.detekt.Detekt>().configureEach {
    jvmTarget = "17"
    setSource(files("src/main/java", "src/test/java"))
    reports {
        html.required.set(true)
        xml.required.set(true)
        sarif.required.set(true)
        txt.required.set(false)
    }
    exclude(
        "**/service/DictationKeyboardService.kt",
        "**/service/DictationAccessibilityService.kt",
        "**/service/AutocorrectManager.kt",
        "**/service/QwertyDisplayHelper.kt",
        "**/transcription/**",
        "**/audio/**",
        "**/settings/**",
        "**/commands/**",
        "**/util/**",
        "**/vad/**",
        "**/update/**",
        "**/HistoryActivity.kt",
        "**/SettingsActivity.kt"
    )
}

dependencyLocking {
    lockAllConfigurations()
}

dependencies {
    implementation(project(":core"))
    testImplementation("junit:junit:4.13.2")

    implementation("androidx.core:core-ktx:1.12.0")
    implementation("androidx.work:work-runtime-ktx:2.9.0")

    implementation("androidx.appcompat:appcompat:1.6.1")
    implementation("com.google.android.material:material:1.11.0")
    implementation("androidx.activity:activity-ktx:1.8.2")

    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.7.0")

    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.7.3")

    implementation("com.squareup.okhttp3:okhttp:4.12.0")

    implementation("androidx.security:security-crypto:1.1.0-alpha06")

    implementation("com.google.code.gson:gson:2.10.1")

    implementation("androidx.emoji2:emoji2-emojipicker:1.4.0")

    testImplementation("org.junit.jupiter:junit-jupiter:5.10.2")
    testRuntimeOnly("org.junit.vintage:junit-vintage-engine:5.10.2")
    testImplementation("com.google.truth:truth:1.4.2")
}
