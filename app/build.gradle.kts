import com.android.build.api.artifact.SingleArtifact
import java.security.MessageDigest
import org.gradle.process.CommandLineArgumentProvider
import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
}

// Release signing: app/keystore.properties (git-ignored, see keystore.properties.example). Without it the release
// build still assembles, just unsigned, so CI and other machines do not break.
val keystoreProps = Properties().apply {
    val f = file("keystore.properties")
    if (f.exists()) f.inputStream().use { load(it) }
}

// The menu site whose day pages the app reads for every choice of a dish: MENU_SOURCE_2 from the environment or the
// git-ignored scripts/sources.local (see scripts/fetch_menus.py), so the address stays out of the repository.
// Without it the app reads only the menus on GitHub.
val menuSite: String = (
    System.getenv("MENU_SOURCE_2")?.takeIf { it.isNotBlank() }
        ?: rootProject.file("scripts/sources.local").takeIf { it.isFile }?.readLines()
            ?.map { it.trim() }?.firstOrNull { it.startsWith("MENU_SOURCE_2=") }?.substringAfter("=")
    ).orEmpty().trim().trimEnd('/').also {
    require(it.isEmpty() || Regex("https://[A-Za-z0-9.-]+").matches(it)) { "MENU_SOURCE_2 must be https://host" }
}

android {
    namespace = "io.github.yyusufak.yurtnet"
    compileSdk = 36

    defaultConfig {
        applicationId = "io.github.yyusufak.yurtnet"
        minSdk = 26
        targetSdk = 36
        versionCode = 10
        versionName = "1.0.8"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        buildConfigField("String", "MENU_SITE", "\"$menuSite\"")
    }

    signingConfigs {
        if (keystoreProps.isNotEmpty()) {
            fun prop(name: String): String = requireNotNull(keystoreProps.getProperty(name)) {
                "app/keystore.properties: missing key '$name' (see keystore.properties.example)"
            }
            create("release") {
                storeFile = file(prop("storeFile"))
                storePassword = prop("storePassword")
                keyAlias = prop("keyAlias")
                keyPassword = prop("keyPassword")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfigs.findByName("release")?.let { signingConfig = it }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlin {
        jvmToolchain(17)
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
}

/**
 * Fails when the MERGED manifest (ours plus every library's) asks for a location permission. The Wi-Fi one-tap connect
 * deliberately needs none (a suggestion for a fixed SSID is not a scan), so a library that starts pulling one in
 * must be noticed. Wired into assemble/bundle/package/install<Variant>, test<Variant>UnitTest and check; the debug unit
 * tests also read the same merged manifest (MergedManifestTest).
 */
abstract class CheckNoLocationPermission : DefaultTask() {
    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val manifest: RegularFileProperty

    @TaskAction
    fun verify() {
        val text = manifest.get().asFile.readText()
        val names = Regex("<uses-permission[^>]*android:name=\"([^\"]+)\"").findAll(text).map { it.groupValues[1] }.toList()
        if (names.isEmpty()) throw GradleException("No <uses-permission> found in ${manifest.get().asFile}: the check would pass vacuously.")
        // Exactly the device-location permissions (not ACCESS_MEDIA_LOCATION, a photo-metadata permission).
        val locationPermissions = setOf(
            "android.permission.ACCESS_FINE_LOCATION",
            "android.permission.ACCESS_COARSE_LOCATION",
            "android.permission.ACCESS_BACKGROUND_LOCATION",
        )
        val location = names.filter { it in locationPermissions }
        if (location.isNotEmpty()) throw GradleException("The merged manifest requests location permission(s): $location")
    }
}

androidComponents {
    onVariants { variant ->
        val suffix = variant.name.replaceFirstChar { it.uppercase() }
        val guard = tasks.register<CheckNoLocationPermission>("checkNoLocationPermission$suffix") {
            manifest.set(variant.artifacts.get(SingleArtifact.MERGED_MANIFEST))
        }
        val guarded = setOf("assemble$suffix", "bundle$suffix", "package$suffix", "install$suffix", "test${suffix}UnitTest", "check")
        tasks.configureEach {
            if (name in guarded) dependsOn(guard)
            if (name == "test${suffix}UnitTest" && this is Test) {
                val merged = variant.artifacts.get(SingleArtifact.MERGED_MANIFEST)
                jvmArgumentProviders.add(CommandLineArgumentProvider { listOf("-Dyurtnet.mergedManifest=${merged.get().asFile.path}") })
            }
        }
    }
}

/**
 * `./gradlew :app:packageGithubRelease` builds the signed release and lays out what the in-app updater expects from
 * a GitHub Release, in `app/build/dist/`:
 *  - `yurtnet-<versionName>.apk` (the signed release APK, renamed), and
 *  - `SHA256SUMS` with the line `<sha256 hex>  yurtnet-<versionName>.apk` (the `sha256sum` format that
 *    `ReleaseParser` reads; `ReleaseAssetsTest` pins the two together).
 * It fails when the release is unsigned (no `keystore.properties`, or `apksigner verify` rejects the APK).
 * Attach both files to the release of tag `v<versionName>` (not a draft, not a pre-release).
 */
val packageGithubRelease by tasks.registering {
    group = "distribution"
    description = "Signed release APK as yurtnet-<version>.apk plus SHA256SUMS in app/build/dist, as the updater expects."
    dependsOn("assembleRelease")
    val versionName = android.defaultConfig.versionName ?: error("versionName is not set")
    val signed = android.signingConfigs.findByName("release") != null
    val apkDir = layout.buildDirectory.dir("outputs/apk/release")
    val distDir = layout.buildDirectory.dir("dist")
    val sdkDir = androidComponents.sdkComponents.sdkDirectory
    doLast {
        if (!signed) {
            throw GradleException("The release build is unsigned (app/keystore.properties is missing): refusing to package it.")
        }
        val apk = apkDir.get().asFile.resolve("app-release.apk")
        if (!apk.isFile) {
            throw GradleException("No signed release APK at ${apk.path} (an unsigned build is named app-release-unsigned.apk).")
        }
        // The signature must really be in the file, not just configured.
        val windows = System.getProperty("os.name").lowercase().contains("win")
        val apksigner = sdkDir.get().asFile.resolve("build-tools").listFiles { f -> f.isDirectory }.orEmpty()
            .sortedByDescending { it.name }
            .map { it.resolve(if (windows) "apksigner.bat" else "apksigner") }
            .firstOrNull { it.isFile }
            ?: throw GradleException("apksigner not found in the Android SDK build-tools: cannot verify the signature.")
        val verify = ProcessBuilder(apksigner.path, "verify", "--min-sdk-version", "26", apk.path)
            .redirectErrorStream(true)
            .start()
        val verifyOutput = verify.inputStream.bufferedReader().readText()
        if (verify.waitFor() != 0) throw GradleException("apksigner verify failed for ${apk.name}: $verifyOutput")

        val dist = distDir.get().asFile.apply { deleteRecursively(); mkdirs() }
        val name = "yurtnet-$versionName.apk"
        val target = dist.resolve(name)
        apk.copyTo(target, overwrite = true)
        val digest = MessageDigest.getInstance("SHA-256")
        target.inputStream().use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val n = input.read(buffer)
                if (n < 0) break
                digest.update(buffer, 0, n)
            }
        }
        val hex = digest.digest().joinToString("") { "%02x".format(it) }
        dist.resolve("SHA256SUMS").writeText("$hex  $name\n")
        logger.lifecycle("Release assets for tag v$versionName in ${dist.path}: $name, SHA256SUMS")
    }
}

dependencies {
    implementation(project(":core"))
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.androidx.work.runtime.ktx)
    implementation(libs.androidx.glance.appwidget)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.ui.tooling.preview)
    debugImplementation(libs.androidx.compose.ui.tooling)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.org.json)
    testImplementation(libs.okhttp.mockwebserver)
    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.junit)
}
