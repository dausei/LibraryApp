import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose) // Compose compiler plugin: turns @Composable functions into UI code
    alias(libs.plugins.ksp) // Runs the Room annotation processor
    alias(libs.plugins.kotlin.serialization) // Generates the JSON parsers for @Serializable classes
}

// Address of the backend. Not committed: every developer has their own local.properties.
//   api.baseUrl=http://10.0.2.2:3000/        <- Android emulator (10.0.2.2 = the computer running the emulator)
//   api.baseUrl=http://192.168.1.20:3000/    <- real phone in the same Wi-Fi (the computer's address)
val localProperties = Properties().apply {
    rootProject.file("local.properties").takeIf { it.exists() }?.inputStream()?.use { load(it) }
}
val apiBaseUrl: String = localProperties.getProperty("api.baseUrl", "http://10.0.2.2:3000/")

ksp {
    // Room writes the database structure of every version here; migration tests use these files
    arg("room.schemaLocation", "$projectDir/schemas")
}

android {
    namespace = "kz.kbtu.library"
    compileSdk {
        version = release(37)
    }

    defaultConfig {
        applicationId = "kz.kbtu.library"
        minSdk = 26
        targetSdk = 37
        versionCode = 2
        versionName = "2.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        buildConfigField("String", "API_BASE_URL", "\"$apiBaseUrl\"")
    }

    buildTypes {
        release {
            isMinifyEnabled = false
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
        buildConfig = true // BuildConfig.API_BASE_URL
    }

    sourceSets {
        // Room writes schemas/<version>.json; the instrumented migration test reads them
        getByName("androidTest").assets.directories.add("$projectDir/schemas")
    }

    testOptions {
        unitTests.isReturnDefaultValues = true // android.util.Log etc. return defaults in JVM tests
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.navigation.compose) // NavHost, NavController, routes
    implementation(libs.kotlinx.coroutines.android)

    // Room: local SQLite database (entities, DAOs, Flow queries, coroutines)
    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    ksp(libs.androidx.room.compiler)

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.core) // Icons.Default.Search, Add, Clear...

    // Local JVM unit tests (app/src/test)
    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.okhttp.mockwebserver) // a fake HTTP server for repository tests

    // Background work: WorkManager runs the reminder check and the sync even when the app is closed
    implementation(libs.androidx.work.runtime)

    // REST API: Retrofit describes the requests, OkHttp sends them, kotlinx.serialization reads the JSON
    implementation(libs.retrofit)
    implementation(libs.retrofit.converter.kotlinx.serialization)
    implementation(libs.okhttp)
    implementation(libs.kotlinx.serialization.json)

    // Instrumented tests (app/src/androidTest): run on a device or emulator, use a real in-memory Room database
    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.kotlinx.coroutines.test)
    androidTestImplementation(libs.androidx.test.core)
    androidTestImplementation(libs.okhttp.mockwebserver)
    androidTestImplementation(libs.androidx.room.testing) // MigrationTestHelper
    androidTestImplementation(libs.androidx.work.testing) // run a Worker in a test

    // Only in debug builds: Android Studio @Preview support
    debugImplementation(libs.androidx.compose.ui.tooling)
}
