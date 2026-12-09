import java.security.MessageDigest
import java.util.Properties
import org.gradle.api.artifacts.component.ModuleComponentIdentifier

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

// Private signing material is never checked in. CI/debug builds do not need it.
val releaseSigningFile = providers.environmentVariable("TERMINAL_SIGNING_PROPERTIES")
    .map { rootProject.file(it) }
    .orElse(rootProject.file(".secrets/signing.properties"))
    .get()
val releaseSigning = Properties().apply {
    if (releaseSigningFile.isFile) releaseSigningFile.inputStream().use(::load)
}
val releaseSigningKeys = listOf("storeFile", "storePassword", "keyAlias", "keyPassword")
val releaseSigningReady = releaseSigningKeys.all { !releaseSigning.getProperty(it).isNullOrBlank() }
val releaseKeyStore = releaseSigning.getProperty("storeFile")?.let {
    releaseSigningFile.parentFile.resolve(it).normalize()
}

val validateTerminalReleaseSigning = tasks.register("validateTerminalReleaseSigning") {
    group = "verification"
    description = "Require explicit private signing configuration for distributable releases."
    doLast {
        check(releaseSigningReady && releaseKeyStore?.isFile == true) {
            "Release signing is missing or incomplete. Configure TERMINAL_SIGNING_PROPERTIES " +
                "or run python3 scripts/release/release.py init-signing."
        }
    }
}

val runtimeAssetsRoot = providers.environmentVariable("TERMINAL_RUNTIME_ASSETS")
    .orElse(rootProject.file(".tools/runtime-assets").absolutePath)
val terminalAbi = providers.gradleProperty("terminalAbi").orElse("arm64-v8a").get().also {
    require(it in listOf("arm64-v8a", "x86_64")) { "terminalAbi must be arm64-v8a or x86_64" }
}
val validateReleaseRuntime = tasks.register("validateReleaseRuntime") {
    group = "verification"
    description = "Require verified app-specific command environments in a release APK."
    doLast {
        val directory = file("${runtimeAssetsRoot.get()}/release/$terminalAbi/runtime")
        val manifest = Properties().apply {
            val source = directory.resolve("bootstrap.properties")
            check(source.isFile) { "Release runtime assets are missing. Download and merge runtime-release-* from the command-environment workflow first." }
            source.inputStream().use(::load)
        }
        check(manifest.getProperty("applicationId") == "io.github.axoineo.terminal" && manifest.getProperty("format") == "1") { "Release assets belong to a different application" }
        for (abi in listOf(terminalAbi)) {
            val archive = directory.resolve("bootstrap-$abi.zip")
            check(archive.isFile) { "Missing release runtime for $abi" }
            val digest = MessageDigest.getInstance("SHA-256")
            archive.inputStream().use { input ->
                val buffer = ByteArray(65536)
                while (true) { val count = input.read(buffer); if (count < 0) break; digest.update(buffer, 0, count) }
            }
            check(digest.digest().joinToString("") { "%02x".format(it.toInt() and 255) } == manifest.getProperty("sha256.$abi")) { "Release runtime checksum mismatch for $abi" }
        }
    }
}

android {
    namespace = "dev.terminalworkspace"
    // Build a separately signed test APK for exact release-UID runtime checks when requested.
    testBuildType = providers.gradleProperty("terminalTestBuildType").orElse("debug").get().also {
        require(it == "debug" || it == "release") { "terminalTestBuildType must be debug or release" }
    }
    compileSdk {
        version = release(37) { minorApiLevel = 1 }
    }

    defaultConfig {
        applicationId = "io.github.axoineo.terminal"
        minSdk = 26
        targetSdk = 37
        versionCode = 8
        versionName = "0.2.1-design.1"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures { compose = true; buildConfig = true }
    signingConfigs {
        if (releaseSigningReady) {
            create("terminalRelease") {
                storeFile = releaseKeyStore
                storePassword = releaseSigning.getProperty("storePassword")
                keyAlias = releaseSigning.getProperty("keyAlias")
                keyPassword = releaseSigning.getProperty("keyPassword")
            }
        }
    }
    buildTypes {
        getByName("debug") {
            // Development snapshots must never replace the permanently signed app.
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
        }
        getByName("release") {
            // Only publish architectures for which this candidate includes a real tool runtime.
            ndk { abiFilters.add(terminalAbi) }
            isDebuggable = false
            // Keep reviewed JNI names and behavior unchanged while the release path settles.
            isMinifyEnabled = false
            if (releaseSigningReady) signingConfig = signingConfigs.getByName("terminalRelease")
        }
    }

    // Bootstrap artifacts are built for each application ID, not fetched from Termux's repository.
    val runtimeAssets = runtimeAssetsRoot.get()
    sourceSets.getByName("debug").assets.directories.add("$runtimeAssets/debug")
    sourceSets.getByName("release").assets.directories.add("$runtimeAssets/release/$terminalAbi")
    // Legacy package fixtures belong only to instrumentation, never to the distributed APK.
    sourceSets.getByName("androidTest").assets.directories.add("$runtimeAssets/test/$testBuildType")
}

// An unsigned assembleRelease must fail rather than quietly produce a distributable-looking APK.
tasks.configureEach {
    if (name == "preReleaseBuild") dependsOn(validateTerminalReleaseSigning, validateReleaseRuntime)
}

kotlin { jvmToolchain(17) }

dependencies {
    implementation(project(":core:domain"))
    implementation(project(":core:data"))
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.connectbot.termlib)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation("androidx.compose.ui:ui-test-junit4")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.androidx.test.runner)
}

/** Reports resolved artifacts themselves, including AARs/JARs, without local cache paths. */
abstract class ExportRuntimeArtifacts : DefaultTask() {
    @get:InputFiles
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val artifactFiles: ConfigurableFileCollection

    @get:Input
    abstract val componentsByFile: MapProperty<String, String>

    @get:OutputFile
    abstract val reportFile: RegularFileProperty

    @TaskAction
    fun export() {
        val components = componentsByFile.get()
        val rows = artifactFiles.files.map { file ->
            val digest = MessageDigest.getInstance("SHA-256")
            file.inputStream().use { input ->
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    digest.update(buffer, 0, count)
                }
            }
            val coordinate = components.getValue(file.absolutePath)
            listOf(coordinate, file.name, digest.digest().joinToString("") {
                "%02x".format(it.toInt() and 0xff)
            }).joinToString("\t") { it.replace('\t', ' ').replace('\r', ' ').replace('\n', ' ') }
        }.sorted()
        val destination = reportFile.get().asFile
        destination.parentFile.mkdirs()
        destination.writeText("coordinate\tfile\tsha256\n" + rows.joinToString("\n", postfix = "\n"))
    }
}

configurations.all {
    if (name == "debugRuntimeClasspath" || name == "releaseRuntimeClasspath") {
        val releaseInventory = name == "releaseRuntimeClasspath"
        // Local Android projects publish multiple artifact types. Inventory the third-party
        // artifacts only, retaining all of those projects' transitive external dependencies.
        val resolved = incoming.artifactView {
            componentFilter { it is ModuleComponentIdentifier }
        }.artifacts.resolvedArtifacts
        tasks.register<ExportRuntimeArtifacts>(if (releaseInventory) "exportReleaseRuntimeArtifacts" else "exportRuntimeArtifacts") {
            group = "verification"
            description = "Export resolved runtime artifact coordinates, names and SHA-256 hashes."
            artifactFiles.from(resolved.map { results -> results.map { it.file } })
            componentsByFile.set(resolved.map { results ->
                results.associate { artifact ->
                    val component = artifact.id.componentIdentifier
                    artifact.file.absolutePath to when (component) {
                        is ModuleComponentIdentifier -> "${component.group}:${component.module}:${component.version}"
                        else -> component.displayName
                    }
                }
            })
            reportFile.set(layout.buildDirectory.file(if (releaseInventory) "reports/release-runtime-artifacts.tsv" else "reports/runtime-artifacts.tsv"))
        }
    }
}
