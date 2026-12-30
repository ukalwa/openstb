import org.gradle.api.tasks.testing.TestDescriptor
import org.gradle.api.tasks.testing.TestListener
import org.gradle.api.tasks.testing.TestResult
import org.gradle.api.tasks.testing.logging.TestExceptionFormat
import org.gradle.api.tasks.testing.logging.TestLogEvent
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

val localProps = Properties().apply {
    val file = rootProject.file("local.properties")
    if (file.isFile) {
        file.inputStream().use { load(it) }
    }
}

fun localProp(key: String, default: String = ""): String {
    val value = localProps.getProperty(key)?.trim().orEmpty().ifEmpty { default }
    val escaped = value.replace("\\", "\\\\").replace("\"", "\\\"")
    return "\"$escaped\""
}

fun signingProp(name: String): String? =
    providers.environmentVariable(name).orNull?.trim()?.takeIf { it.isNotEmpty() }
        ?: providers.gradleProperty(name).orNull?.trim()?.takeIf { it.isNotEmpty() }
        ?: localProps.getProperty(name)?.trim()?.takeIf { it.isNotEmpty() }

val releaseStoreFilePath = signingProp("RELEASE_STORE_FILE")
val releaseStorePassword = signingProp("RELEASE_STORE_PASSWORD")
val releaseKeyAlias = signingProp("RELEASE_KEY_ALIAS")
val releaseKeyPassword = signingProp("RELEASE_KEY_PASSWORD")
val hasReleaseSigning = !releaseStoreFilePath.isNullOrEmpty() &&
    !releaseStorePassword.isNullOrEmpty() &&
    !releaseKeyAlias.isNullOrEmpty() &&
    !releaseKeyPassword.isNullOrEmpty()
val releaseKeystoreFile = releaseStoreFilePath?.let { path ->
    val moduleFile = file(path)
    if (moduleFile.isFile) moduleFile else rootProject.file(path)
}

android {
    namespace = "com.stalkerott.firetv"
    compileSdk = 36

    defaultConfig {
        applicationId = "org.openstb.tv"
        minSdk = 24
        targetSdk = 35
        versionCode = 3
        versionName = "2.0.1"

        buildConfigField("String", "MEDIA3_VERSION", "\"1.11.2\"")
        buildConfigField("String", "DEFAULT_STB_MODEL", "\"MAG250\"")
    }

    signingConfigs {
        if (hasReleaseSigning) {
            create("release") {
                storeFile = releaseKeystoreFile
                storePassword = releaseStorePassword
                keyAlias = releaseKeyAlias
                keyPassword = releaseKeyPassword
            }
        }
    }

    buildTypes {
        debug {
            isDebuggable = true
            buildConfigField("String", "DEFAULT_PORTAL_URL", localProp("stalker.portalUrl"))
            buildConfigField("String", "DEFAULT_PORTAL_MAC", localProp("stalker.mac"))
            buildConfigField("String", "DEFAULT_PORTAL_SN", localProp("stalker.sn"))
            buildConfigField("String", "DEFAULT_STB_MODEL", localProp("stalker.stbModel", "MAG250"))
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            // Never embed personal local.properties credentials into distributable release APKs.
            buildConfigField("String", "DEFAULT_PORTAL_URL", "\"\"")
            buildConfigField("String", "DEFAULT_PORTAL_MAC", "\"\"")
            buildConfigField("String", "DEFAULT_PORTAL_SN", "\"\"")
            signingConfig = if (hasReleaseSigning) {
                signingConfigs.getByName("release")
            } else {
                signingConfigs.getByName("debug")
            }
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

    buildFeatures {
        compose = true
        buildConfig = true
    }

    testOptions {
        unitTests {
            isReturnDefaultValues = true
            all { testTask ->
                testTask.testLogging {
                    events(TestLogEvent.PASSED, TestLogEvent.SKIPPED, TestLogEvent.FAILED)
                    exceptionFormat = TestExceptionFormat.FULL
                }
                testTask.addTestListener(object : TestListener {
                    override fun beforeSuite(suite: TestDescriptor) {}
                    override fun beforeTest(testDescriptor: TestDescriptor) {}
                    override fun afterTest(testDescriptor: TestDescriptor, result: TestResult) {}
                    override fun afterSuite(suite: TestDescriptor, result: TestResult) {
                        if (suite.parent == null) {
                            println(
                                "Unit Test Summary: ${result.resultType} " +
                                    "(${result.testCount} tests, ${result.successfulTestCount} passed, " +
                                    "${result.failedTestCount} failed, ${result.skippedTestCount} skipped)"
                            )
                        }
                    }
                })
            }
        }
    }

    packaging {
        resources {
            excludes += setOf(
                "META-INF/LICENSE*",
                "META-INF/NOTICE*"
            )
        }
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2026.06.01")
    val media3Version = "1.11.2"

    implementation("androidx.core:core-ktx:1.17.0")
    implementation("androidx.appcompat:appcompat:1.7.1")
    implementation("androidx.activity:activity-compose:1.12.4")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.9.4")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.9.4")
    implementation("androidx.profileinstaller:profileinstaller:1.4.1")

    // Jetpack Compose + Compose for TV (100% Native Fire TV UI)
    implementation(composeBom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.tv:tv-material:1.1.0")
    debugImplementation("androidx.compose.ui:ui-tooling")

    // Image loading (TMDB JPEGs + Mock Stalker SVG artwork)
    implementation("io.coil-kt:coil-compose:2.7.0")
    implementation("io.coil-kt:coil-svg:2.7.0")

    // AndroidX Media3 / ExoPlayer (HLS, DASH, MPEG-TS, MP4/MKV)
    implementation("androidx.media3:media3-exoplayer:$media3Version")
    implementation("androidx.media3:media3-exoplayer-hls:$media3Version")
    implementation("androidx.media3:media3-exoplayer-dash:$media3Version")
    implementation("androidx.media3:media3-extractor:$media3Version")
    implementation("androidx.media3:media3-ui:$media3Version")
    implementation("androidx.media3:media3-datasource:$media3Version")
    implementation("androidx.media3:media3-datasource-okhttp:$media3Version")
    implementation("androidx.media3:media3-common:$media3Version")

    // Networking & Coroutines
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")

    // JVM Unit Tests
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
    testImplementation("com.squareup.okhttp3:mockwebserver:4.12.0")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.10.2")
}
