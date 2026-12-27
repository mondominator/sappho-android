plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
    id("com.google.dagger.hilt.android")
    id("com.google.devtools.ksp")
    id("jacoco")
}

android {
    namespace = "com.sappho.audiobooks"
    compileSdk {
        version = release(37) {
            minorApiLevel = 1
        }
    }

    defaultConfig {
        applicationId = "com.sappho.audiobooks"
        minSdk = 26
        targetSdk = 36
        versionCode = 119
        versionName = "0.9.101"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        vectorDrawables {
            useSupportLibrary = true
        }
    }

    signingConfigs {
        create("release") {
            val keystorePath = System.getenv("KEYSTORE_PATH")
            if (keystorePath != null) {
                storeFile = file(keystorePath)
                storePassword = System.getenv("KEYSTORE_PASSWORD")
                keyAlias = System.getenv("KEY_ALIAS")
                keyPassword = System.getenv("KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            // Minification disabled - open source project, not worth the compatibility issues
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            signingConfig = if (System.getenv("KEYSTORE_PATH") != null) {
                signingConfigs.getByName("release")
            } else {
                signingConfigs.getByName("debug")
            }
        }
        debug {
            isMinifyEnabled = false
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


    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }

    lint {
        abortOnError = true
        warningsAsErrors = false
        // Remaining disabled lint checks:
        // - MissingIntentFilterForMediaSearch: Tracked in #56 (Android Auto search support)
        disable += setOf("MissingIntentFilterForMediaSearch")
    }
    
    testOptions {
        unitTests {
            isIncludeAndroidResources = true
            isReturnDefaultValues = true
        }
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

dependencies {
    // Core Android
    implementation("androidx.core:core-ktx:1.20.0")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("androidx.activity:activity-compose:1.9.3")

    // Jetpack Compose
    val composeBom = platform("androidx.compose:compose-bom:2026.12.00")
    implementation(composeBom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material3:material3-window-size-class")
    implementation("androidx.compose.material:material-icons-extended")
    debugImplementation("androidx.compose.ui:ui-tooling")
    debugImplementation("androidx.compose.ui:ui-test-manifest")

    // Navigation
    implementation("androidx.navigation:navigation-compose:2.10.2")
    implementation("androidx.hilt:hilt-navigation-compose:1.4.0")

    // Hilt (Dependency Injection)
    implementation("com.google.dagger:hilt-android:2.60.1")
    ksp("com.google.dagger:hilt-android-compiler:2.60.1")
    // Hilt 2.60.1 ships a metadata reader that stops at Kotlin 2.4; drop these
    // three lines once Hilt reads 2.5 on its own.
    ksp("org.jetbrains.kotlin:kotlin-metadata-jvm:2.5.0")

    // Retrofit (Networking)
    implementation("com.squareup.retrofit2:retrofit:3.0.0")
    implementation("com.squareup.retrofit2:converter-gson:3.0.0")
    implementation("com.squareup.okhttp3:okhttp:5.5.1")
    implementation("com.squareup.okhttp3:logging-interceptor:5.5.1")

    // Media3 (ExoPlayer)
    val media3Version = "1.11.1"
    implementation("androidx.media3:media3-exoplayer:$media3Version")
    implementation("androidx.media3:media3-session:$media3Version")
    implementation("androidx.media3:media3-common:$media3Version")
    // Streams go through the app's OkHttpClient (auth header + token refresh)
    implementation("androidx.media3:media3-datasource-okhttp:$media3Version")
    // HLS for metered networks and data saver (server 0.15+, see StreamSourcePolicy)
    implementation("androidx.media3:media3-exoplayer-hls:$media3Version")

    // Google Cast
    implementation("com.google.android.gms:play-services-cast-framework:23.0.0")

    // In-App Updates
    implementation("com.google.android.play:app-update:2.1.0")
    implementation("com.google.android.play:app-update-ktx:2.1.0")

    // WorkManager (Background tasks)
    implementation("androidx.work:work-runtime-ktx:2.12.0")
    implementation("androidx.hilt:hilt-work:1.4.0")
    ksp("androidx.hilt:hilt-compiler:1.4.0")

    // Coil (Image Loading)
    implementation("io.coil-kt:coil-compose:2.7.0")
    // Palette (Wrap: book-of-the-year card colour from the cover)
    implementation("androidx.palette:palette-ktx:1.1.0")

    // DataStore (Preferences)
    implementation("androidx.datastore:datastore-preferences:1.1.1")
    implementation("androidx.security:security-crypto:1.1.0")

    // Coroutines
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.11.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-play-services:1.11.0")

    // Lifecycle
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")

    // Reorderable (Drag-and-drop for LazyColumn)
    implementation("sh.calvin.reorderable:reorderable:3.1.0")

    // Testing
    testImplementation("junit:junit:4.13.2")
    testImplementation("io.mockk:mockk:1.14.13")
    testImplementation("io.mockk:mockk-android:1.14.13")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.11.0")
    testImplementation("org.robolectric:robolectric:4.18.1")
    testImplementation("androidx.test:core:1.7.0")
    testImplementation("androidx.test.ext:junit-ktx:1.3.0")
    testImplementation("androidx.arch.core:core-testing:2.2.0")
    testImplementation("app.cash.turbine:turbine:1.2.1")
    testImplementation("com.google.truth:truth:1.4.5")
    testImplementation("com.squareup.okhttp3:mockwebserver:5.5.1")
    testImplementation("androidx.work:work-testing:2.12.0")
    testImplementation("androidx.navigation:navigation-testing:2.10.2")
    
    // Compose Testing for unit tests
    testImplementation(composeBom)
    testImplementation("androidx.compose.ui:ui-test-junit4")
    testImplementation("androidx.compose.ui:ui-test-manifest")
    
    // Hilt testing
    testImplementation("com.google.dagger:hilt-android-testing:2.60.1")
    kspTest("com.google.dagger:hilt-android-compiler:2.60.1")
    kspTest("org.jetbrains.kotlin:kotlin-metadata-jvm:2.5.0")
    
    // Android Instrumentation Tests
    androidTestImplementation("androidx.test.ext:junit:1.3.0")
    androidTestImplementation("androidx.test.espresso:espresso-core:3.7.0")
    androidTestImplementation(composeBom)
    androidTestImplementation("androidx.compose.ui:ui-test-junit4")
    androidTestImplementation("androidx.test:runner:1.7.0")
    androidTestImplementation("androidx.test:rules:1.7.0")
    androidTestImplementation("com.google.dagger:hilt-android-testing:2.60.1")
    kspAndroidTest("com.google.dagger:hilt-android-compiler:2.60.1")
    kspAndroidTest("org.jetbrains.kotlin:kotlin-metadata-jvm:2.5.0")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
}

// Robolectric fetches its Android jars itself while the tests run, uncached and without a second
// try, and that kept failing on GitHub. Gradle fetches them instead, and Robolectric runs offline from
// that copy. The versions belong to the robolectric library (4.17) and the tests' sdks: 33 in
// robolectric.properties, 34 in one @Config. A missing one fails the tests by name.
val robolectric33: Configuration by configurations.creating
val robolectric34: Configuration by configurations.creating
dependencies {
    robolectric33("org.robolectric:android-all-instrumented:13-robolectric-9030017-i7")
    robolectric34("org.robolectric:android-all-instrumented:14-robolectric-10818077-i7")
}
val robolectricJarsDir = layout.buildDirectory.dir("robolectric-jars")
val robolectricJars = tasks.register<Sync>("robolectricJars") {
    from(robolectric33, robolectric34)
    into(robolectricJarsDir)
}
tasks.withType<Test>().configureEach {
    dependsOn(robolectricJars)
    inputs.dir(robolectricJarsDir).withPropertyName("robolectricJars").withPathSensitivity(PathSensitivity.NAME_ONLY)
    systemProperty("robolectric.offline", "true")
    systemProperty("robolectric.dependency.dir", robolectricJarsDir.get().asFile.absolutePath)
}

// Jacoco configuration for code coverage
jacoco {
    toolVersion = "0.8.12"
}

tasks.register<JacocoReport>("jacocoTestReport") {
    group = "reporting"
    description = "Generate Jacoco test coverage report"
    dependsOn("testDebugUnitTest", "compileDebugKotlin")

    reports {
        xml.required.set(true)
        html.required.set(true)
        csv.required.set(false)
    }

    val fileFilter = listOf(
        "**/R.class",
        "**/R$*.class",
        "**/BuildConfig.*",
        "**/Manifest*.*",
        "**/*Test*.*",
        "android/**/*.*",
        "**/*\$WhenMappings.*",
        "**/*ComposableSingletons*.*",
        "**/di/**",
        "**/*Module.*",
        "**/*Application.*",
        "**/*Activity.*"
    )

    // AGP 9 built-in Kotlin writes classes here (was tmp/kotlin-classes/debug).
    val kotlinDebugTree = fileTree("${layout.buildDirectory.get()}/intermediates/built_in_kotlinc/debug/compileDebugKotlin/classes") {
        exclude(fileFilter)
    }
    val classDirectoriesTree = files(listOf(kotlinDebugTree))

    classDirectories.setFrom(classDirectoriesTree)
    sourceDirectories.setFrom(files(listOf("${project.projectDir}/src/main/java")))
    executionData.setFrom(fileTree(layout.buildDirectory.get()) {
        include("jacoco/testDebugUnitTest.exec")
    })
}
