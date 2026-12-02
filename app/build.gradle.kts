import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

// Ключ подписи release-сборок: keystore.properties в корне проекта (не в git).
// Без него release не соберётся: случайно выпустить APK с отладочной подписью нельзя.
val keystoreProps = Properties().apply {
    val f = rootProject.file("keystore.properties")
    if (f.exists()) f.inputStream().use { load(it) }
}

android {
    namespace = "com.opensncf.app"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.opensncf.app"
        minSdk = 26
        targetSdk = 35
        // При каждом релизе на GitHub: увеличить оба значения, тег релиза = "v" + versionName
        versionCode = 7
        versionName = "2.3.2"
    }

    signingConfigs {
        if (keystoreProps.getProperty("storeFile") != null) {
            create("release") {
                storeFile = file(keystoreProps.getProperty("storeFile"))
                storePassword = keystoreProps.getProperty("storePassword")
                keyAlias = keystoreProps.getProperty("keyAlias")
                keyPassword = keystoreProps.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        release {
            // R8 + без debuggable: Compose работает в разы плавнее, чем в debug-сборке
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
            signingConfig = signingConfigs.findByName("release")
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
        buildConfig = true // VERSION_NAME для проверки обновлений
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2024.12.01")
    implementation(composeBom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    debugImplementation("androidx.compose.ui:ui-tooling")

    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("androidx.work:work-runtime-ktx:2.10.0")
    implementation("androidx.profileinstaller:profileinstaller:1.4.1")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")

    testImplementation("junit:junit:4.13.2")
}

// Release без своего ключа не собираем (иначе вышел бы неподписанный APK)
tasks.matching { it.name == "assembleRelease" || it.name == "packageRelease" }.configureEach {
    doFirst {
        if (keystoreProps.getProperty("storeFile") == null) {
            throw GradleException("Нет keystore.properties с ключом подписи: release-сборка невозможна")
        }
    }
}

tasks.withType<Test>().configureEach {
    // Для GtfsRealDataTest: пути к скачанным данным SNCF (тест пропускается, если не заданы)
    System.getenv("GTFS_ZIP")?.let { environment("GTFS_ZIP", it) }
    System.getenv("GTFS_RT")?.let { environment("GTFS_RT", it) }
    System.getenv("GTFS_SIRI")?.let { environment("GTFS_SIRI", it) }
    testLogging { showStandardStreams = true }
}
