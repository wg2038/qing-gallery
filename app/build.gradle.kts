import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
    alias(libs.plugins.room)
}

// Release versions are derived from the git release tag instead of being hardcoded.
// Priority for versionName: -PqingVersionName, QING_VERSION_NAME, latest vMAJOR.MINOR.PATCH tag,
// then an untagged development fallback of 0.1.<commit-count>.
// Priority for versionCode: -PqingVersionCode, QING_VERSION_CODE, then
// MAJOR * 10000 + MINOR * 100 + PATCH derived from versionName (v1.0.0 -> 10000),
// so every release automatically gets a higher versionCode than the previous one.
fun runGitCommand(vararg arguments: String): String = try {
    val process = ProcessBuilder("git", *arguments)
        .directory(rootDir)
        .redirectErrorStream(true)
        .start()
    val output = process.inputStream.bufferedReader().use { it.readText() }.trim()
    process.waitFor()
    if (process.exitValue() == 0) output else ""
} catch (e: Exception) {
    ""
}

fun versionCodeForVersionName(versionName: String): Int {
    val core = versionName.removePrefix("v").substringBefore("-")
    val parts = core.split(".")
    require(parts.size == 3) { "versionName must use MAJOR.MINOR.PATCH, got: $versionName" }
    val major = parts[0].toInt()
    val minor = parts[1].toInt()
    val patch = parts[2].toInt()
    require(minor in 0..99 && patch in 0..99) {
        "versionName minor and patch must be below 100 to derive versionCode, got: $versionName"
    }
    return major * 10_000 + minor * 100 + patch
}

val gitCommitCount = runGitCommand("rev-list", "--count", "HEAD").toIntOrNull()?.coerceAtLeast(1) ?: 1
val gitReleaseTagVersion = runGitCommand(
    "describe",
    "--tags",
    "--abbrev=0",
    "--match",
    "v[0-9]*.[0-9]*.[0-9]*",
).removePrefix("v").takeIf { it.isNotBlank() }
val explicitVersionName = providers.gradleProperty("qingVersionName").getOrNull()?.trim()?.removePrefix("v")
    ?.takeIf { it.isNotBlank() }
    ?: System.getenv("QING_VERSION_NAME")?.trim()?.removePrefix("v")?.takeIf { it.isNotBlank() }
val qingVersionName = explicitVersionName ?: gitReleaseTagVersion ?: "0.1.$gitCommitCount"
val explicitVersionCode = providers.gradleProperty("qingVersionCode").getOrNull()?.toIntOrNull()
    ?: System.getenv("QING_VERSION_CODE")?.toIntOrNull()
val qingVersionCode = explicitVersionCode
    ?: if (explicitVersionName != null || gitReleaseTagVersion != null) {
        versionCodeForVersionName(qingVersionName)
    } else {
        gitCommitCount
    }

android {
    namespace = "io.github.wg2038.qinggallery"
    compileSdk = 37
    compileSdkMinor = 2

    defaultConfig {
        applicationId = "io.github.wg2038.qinggallery"
        minSdk = 33
        targetSdk = 37
        versionCode = qingVersionCode
        versionName = qingVersionName

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    androidResources {
        // Keep only English and Simplified/Traditional Chinese matching res/xml/locales_config.xml,
        // plus zh-rTW/zh-rHK for AndroidX/Biometric/Media3 regional strings on Traditional Chinese devices.
        localeFilters += listOf("en", "zh-rCN", "b+zh+Hant", "zh-rTW", "zh-rHK")
    }

    val keystorePropsFile = rootProject.file("keystore.properties")
    val keystoreProps = Properties().apply {
        if (keystorePropsFile.isFile) {
            keystorePropsFile.inputStream().use(::load)
        }
    }
    val releaseStoreFilePath = keystoreProps.getProperty("storeFile")
        ?: System.getenv("QING_KEYSTORE_PATH")
    val releaseStorePassword = keystoreProps.getProperty("storePassword")
        ?: System.getenv("QING_KEYSTORE_PASSWORD")
    val releaseKeyAlias = keystoreProps.getProperty("keyAlias")
        ?: System.getenv("QING_KEY_ALIAS")
    val releaseKeyPassword = keystoreProps.getProperty("keyPassword")
        ?: System.getenv("QING_KEY_PASSWORD")
    val hasReleaseSigning = !releaseStoreFilePath.isNullOrBlank() &&
        !releaseStorePassword.isNullOrBlank() &&
        !releaseKeyAlias.isNullOrBlank() &&
        !releaseKeyPassword.isNullOrBlank()

    signingConfigs {
        if (hasReleaseSigning) {
            create("release") {
                storeFile = rootProject.file(releaseStoreFilePath!!)
                storePassword = releaseStorePassword
                keyAlias = releaseKeyAlias
                keyPassword = releaseKeyPassword
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            if (hasReleaseSigning) {
                signingConfig = signingConfigs.getByName("release")
            }
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
        }
        debug {
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
        }
        // Release-optimized binary that keeps the debug application id and signing key, so it can be
        // installed over the debug build on the same device and profile the real R8 runtime.
        create("optimizedDebug") {
            initWith(getByName("release"))
            matchingFallbacks += listOf("release")
            signingConfig = signingConfigs.getByName("debug")
            applicationIdSuffix = ".debug"
            isDebuggable = false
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

    testOptions {
        unitTests.isReturnDefaultValues = true
        unitTests.isIncludeAndroidResources = true
    }

    sourceSets {
        getByName("debug").assets.directories.add("$projectDir/schemas")
    }
}

room {
    schemaDirectory("$projectDir/schemas")
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.bundles.compose)
    implementation(libs.androidx.graphics.shapes)
    implementation(libs.material.kolor) {
        exclude(group = "org.jetbrains.compose.animation")
        exclude(group = "org.jetbrains.compose.annotation-internal")
        exclude(group = "org.jetbrains.compose.collection-internal")
        exclude(group = "org.jetbrains.compose.foundation")
        exclude(group = "org.jetbrains.compose.material")
        exclude(group = "org.jetbrains.compose.material3")
        exclude(group = "org.jetbrains.compose.runtime")
        exclude(group = "org.jetbrains.compose.ui")
        exclude(group = "org.jetbrains.androidx.lifecycle")
    }
    implementation(libs.androidx.navigation.compose)

    implementation(libs.bundles.coil)
    implementation(libs.bundles.media3)
    implementation(libs.bundles.room)
    ksp(libs.androidx.room.compiler)

    implementation(libs.androidx.datastore.preferences)
    implementation(libs.androidx.work.runtime.ktx)
    implementation(libs.androidx.exifinterface)
    implementation(libs.androidx.biometric)
    implementation(libs.androidx.profileinstaller)
    implementation(libs.kotlinx.coroutines.android)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.androidx.room.testing)
    testImplementation(libs.androidx.test.core)
    testImplementation(libs.robolectric)

}
