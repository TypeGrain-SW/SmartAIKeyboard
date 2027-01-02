import java.security.MessageDigest
import java.time.Instant
import java.time.format.DateTimeParseException

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.roborazzi)
}

// Release signing comes from the environment (CI secrets); without it the release APK is unsigned. The
// release and play builds share one key, ours, also given to Play App Signing (#454,
// tools/make_signing_key.ps1), so a GitHub release and a Play install update each other.
val releaseKeystore: String? = System.getenv("SIGNING_KEYSTORE_FILE")
// Dev builds from CI (.github/workflows/dev-build.yml) are signed with the same debug key as the builds
// already on testers' phones, so they install as updates; without it Gradle uses this machine's debug key.
val devKeystore: String? = System.getenv("DEV_KEYSTORE_FILE")

val llmNativeDir = layout.buildDirectory.dir("llm-native")
val tinyAsrNativeDir = layout.buildDirectory.dir("tinyasr-native")

// Build info for About (#223): when it was built, where (CI or a local PC; never which PC or who),
// and from which commit. git runs through providers.exec, so a missing git only gives "unknown".
fun git(vararg args: String): String = try {
    providers.exec {
        commandLine("git", *args)
        isIgnoreExitValue = true
    }.standardOutput.asText.get().trim()
} catch (e: Exception) {
    ""
}
fun envSet(name: String) = providers.environmentVariable(name).orNull.let { !it.isNullOrEmpty() && it != "false" }
val buildOnCi = envSet("CI") || envSet("GITHUB_ACTIONS")
val gitSha = git("rev-parse", "--short=7", "HEAD").ifEmpty { "unknown" }
// CI checks out a detached commit: the branch comes from GitHub's variables (a PR's head branch first).
val gitBranch = listOf("GITHUB_HEAD_REF", "GITHUB_REF_NAME")
    .firstNotNullOfOrNull { providers.environmentVariable(it).orNull?.takeIf(String::isNotEmpty) }
    ?: git("rev-parse", "--abbrev-ref", "HEAD").takeIf { it.isNotEmpty() && it != "HEAD" }
    ?: "unknown"
// Uncommitted changes to tracked files: a local build of work in progress.
val gitDirty = git("status", "--porcelain", "--untracked-files=no").isNotEmpty()

// The screenshot tests take minutes, so they run only with a Roborazzi task (record, verify, compare)
// or -Pscreenshots; those runs take nothing else. Plain unit test runs leave them out.
val screenshotRun = providers.gradleProperty("screenshots").isPresent ||
    gradle.startParameter.taskNames.any { it.contains("Roborazzi") }
val screenshotTests = "com.github.dm17ryk.smartaikeyboard.screenshots.*"

// The crash relay's address (#248), from -PcrashRelayUrl only, never from the tasks run (the screenshot
// tests turn the relay's parts on themselves, RelayShown). Only an https address with no quotes,
// backslashes or spaces is taken, so it is safe inside the generated Java string.
val crashRelayUrl = ((findProperty("crashRelayUrl") as String?) ?: "").trim().also { url ->
    if (url.isNotEmpty() && !Regex("https://[^\\s\"\\\\]+").matches(url)) {
        throw GradleException("crashRelayUrl must be an https:// address without spaces or quotes, got: $url")
    }
}

// Release builds look for, check and install newer releases themselves (#335); -PreleaseUpdates=false
// makes a release build without that. The Play build (the play build type below, #180) has no updater
// compiled in at all, whatever this says.
val releaseUpdates = ((findProperty("releaseUpdates") as String?) ?: "true").let { value ->
    value.toBooleanStrictOrNull() ?: throw GradleException("releaseUpdates must be true or false, got: $value")
}

// The move to the new application id (#454, #456). The old id's last release, the bridge, is this
// code built with -PlegacyAppId: it installs as an update of the old app and moves the words and
// settings to the new one (AppMove, src/full). Never a Play build: such a build has no play variant.
val oldAppId = "com.github.dm17ryk.smartaikeyboard"
val newAppId = "com.typegrain.keyboard"
val legacyAppId = (findProperty("legacyAppId") as String?)?.let { it != "false" } ?: false

// The signing certificates the move trusts, each its SHA-256 in hex (colons and case do not matter),
// comma separated: -PmoveFromCerts in the new app (which old app may hand it a backup), -PmoveToCerts
// in the bridge (which new app it installs and hands the backup to). Public values, not secrets: the
// release workflows take them from the repository variables MOVE_FROM_CERTS and MOVE_TO_CERTS, the dev
// builds from the dev keystore. Without them the move refuses to run (AppMove, NO_PINS).
fun certPins(name: String): String = ((findProperty(name) as String?) ?: "").split(',')
    .map { it.trim().replace(":", "").lowercase() }
    .filter { it.isNotEmpty() }
    .onEach { if (!Regex("[0-9a-f]{64}").matches(it)) throw GradleException("$name: '$it' is not a SHA-256 in hex") }
    .joinToString(",")

android {
    namespace = "com.github.dm17ryk.smartaikeyboard"
    compileSdk = 37

    defaultConfig {
        // The installed id (#454): Play fixes it at the first upload. The namespace and the Kotlin
        // packages keep the old name; only what Android installs the app as changed. -PlegacyAppId
        // builds the bridge under the old id (#456).
        applicationId = if (legacyAppId) oldAppId else newAppId
        minSdk = 24
        targetSdk = 36
        // CI passes -PversionName=1.2.3 -PversionCode=10203 from the release tag.
        versionCode = (findProperty("versionCode") as String?)?.toInt() ?: 1
        versionName = (findProperty("versionName") as String?) ?: "0.1.0-dev"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        buildConfigField("long", "BUILD_TIME", "${System.currentTimeMillis()}L")
        buildConfigField("String", "BUILD_SOURCE", "\"${if (buildOnCi) "CI" else "local"}\"")
        buildConfigField("String", "GIT_SHA", "\"$gitSha\"")
        buildConfigField("String", "GIT_BRANCH", "\"${gitBranch.replace("\\", "/").replace("\"", "")}\"")
        buildConfigField("boolean", "GIT_DIRTY", "$gitDirty")
        // The crash relay (#248): -PcrashRelayUrl=https://.../v1/crash. Empty by default: the app then
        // offers only GitHub's form, and no relay choice shows anywhere.
        buildConfigField("String", "CRASH_RELAY_URL", "\"$crashRelayUrl\"")
        // Updates from this repository's Releases (#335): on in release builds only (below). Development
        // builds update through Debug mode instead.
        buildConfigField("boolean", "RELEASE_UPDATES", "false")
        // The move from the old id to the new one (#456): both ids, and the certificates each side trusts.
        buildConfigField("String", "OLD_APP_ID", "\"$oldAppId\"")
        buildConfigField("String", "NEW_APP_ID", "\"$newAppId\"")
        buildConfigField("String", "MOVE_FROM_CERTS", "\"${certPins("moveFromCerts")}\"")
        buildConfigField("String", "MOVE_TO_CERTS", "\"${certPins("moveToCerts")}\"")
        // The other side of the move, which the full builds' manifest asks to see (<queries>).
        manifestPlaceholders["movePeerId"] = if (legacyAppId) newAppId else oldAppId
    }

    signingConfigs {
        if (releaseKeystore != null) {
            create("release") {
                storeFile = file(releaseKeystore)
                storePassword = System.getenv("SIGNING_STORE_PASSWORD")
                keyAlias = System.getenv("SIGNING_KEY_ALIAS")
                keyPassword = System.getenv("SIGNING_KEY_PASSWORD")
            }
        }
        if (devKeystore != null) {
            create("dev") {
                storeFile = file(devKeystore)
                // The Android debug keystore's standard passwords and alias, unless the environment says otherwise.
                storePassword = System.getenv("DEV_STORE_PASSWORD") ?: "android"
                keyAlias = System.getenv("DEV_KEY_ALIAS") ?: "androiddebugkey"
                keyPassword = System.getenv("DEV_KEY_PASSWORD") ?: "android"
            }
        }
    }

    buildTypes {
        debug {
            signingConfigs.findByName("dev")?.let { signingConfig = it }
        }
        release {
            signingConfig = signingConfigs.findByName("release")
            buildConfigField("boolean", "RELEASE_UPDATES", "$releaseUpdates")
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
        // The Google Play build (#180): the release build without Debug mode, the dev self-update (#338),
        // the release updater (#335) and the two install permissions. Not hidden: their code is in
        // src/full, which this build does not compile; src/play holds its stand-in (Distribution) and
        // the manifest that removes the permissions. ./gradlew :app:bundlePlay makes the bundle Play
        // takes; CI checks the APK (tools/check_play_build.py).
        create("play") {
            initWith(getByName("release"))
            buildConfigField("boolean", "RELEASE_UPDATES", "false")
            matchingFallbacks += listOf("release")
        }
    }
    // Debug mode and the self-updates, with their tests: only in the dev (debug) and GitHub (release)
    // builds, with the 18+ sound pack (src/full/assets). The play build type has its own source set, src/play, and src/testPlay for its tests.
    listOf("debug", "release").forEach { type ->
        sourceSets.getByName(type) {
            kotlin.directories += "src/full/java"
            // The 18+ sound pack stays out of the Play build (#695): its recordings are only here.
            assets.directories += "src/full/assets"
            // ...and so is its name and description (src/full/res); src/play/res has an empty stand-in.
            res.directories += "src/full/res"
            manifest.srcFile("src/full/AndroidManifest.xml")
        }
        sourceSets.getByName("test${type.replaceFirstChar(Char::uppercase)}").kotlin.directories += "src/testFull/java"
    }
    // Own speech recognition can be tried in debug builds only (#998): src/debug has the choice and what uses the
    // engine, src/notDebug an empty stand-in for the two builds that are published.
    listOf("release", "play").forEach { type -> sourceSets.getByName(type).kotlin.directories += "src/notDebug/java" }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures {
        viewBinding = true
        buildConfig = true
    }
    testOptions {
        // Robolectric reads the app's resources and manifest (screenshot tests, #261).
        unitTests.isIncludeAndroidResources = true
    }
    packaging {
        // The NPU loads its half of the model engine (libggml-htp-v*.so) by file path, so the
        // libraries must be extracted on install rather than read from inside the APK (#131).
        jniLibs.useLegacyPackaging = true
        // Own speech recognition is for arm64 only (#996): the other processors keep the phone's recognizer.
        // tools/check_speech_library.py checks it in the APKs and the bundle.
        jniLibs.excludes += listOf("armeabi-v7a", "x86", "x86_64")
            .flatMap { listOf("lib/$it/libsherpa-onnx-jni.so", "lib/$it/libonnxruntime.so") }
    }
    bundle {
        // Google Play would send a phone only the texts of its own languages, but the lens speaks the names of the
        // keys in the keyboard's language (ime/LensSpeech.kt): every phone gets all texts, as from GitHub (#1249).
        // tools/check_play_build.py checks it in the bundle.
        language { enableSplit = false }
    }
    lint {
        // Lint fails on errors (CI runs it, #94); app/lint.xml holds the few scoped exceptions, each with its reason.
        lintConfig = file("lint.xml")
        // The app only: with the tests, lint resolves their whole class path and downloads Robolectric's
        // large native jar on every run in CI (#826).
        ignoreTestSources = true
    }
    sourceSets["main"].jniLibs.srcDir(llmNativeDir.get().dir("jniLibs").asFile)
    sourceSets["main"].jniLibs.srcDir(tinyAsrNativeDir.get().dir("jniLibs").asFile)
}

// The on-device model's native libraries (native/llm, #131): built by native/llm/build.sh in Qualcomm's
// toolchain image and published as a release asset, so no binaries live in git. The build downloads
// the pinned zip and checks its SHA-256; -PllmNativeZip=<path> uses a local build instead (same check
// unless it is a new build: then pass -PllmNativeSha256=<its hash>). A local build must be version 5
// (#645): NativeLlm.nativeGenerate's arguments changed in it, and an older library would most likely
// crash the :llm process on the first run.
val llmVersion = rootProject.file("native/llm/VERSION").readText().trim()
val llmZipName = "typegrain-llm-$llmVersion.zip"
val llmZipUrl = "https://github.com/TypeGrain-SW/SmartAIKeyboard/releases/download/native-llm-$llmVersion/$llmZipName"
val llmSha256 = (findProperty("llmNativeSha256") as String?)
    ?: rootProject.file("native/llm/release.sha256").readText().trim().substringBefore(' ')
val llmLocalZip = findProperty("llmNativeZip") as String?

val fetchLlmNative by tasks.registering {
    description = "Downloads and unpacks the on-device model's native libraries."
    val outDir = llmNativeDir
    inputs.property("sha256", llmSha256)
    inputs.property("source", llmLocalZip ?: llmZipUrl)
    outputs.dir(outDir)
    doLast {
        val dir = outDir.get().asFile
        val zip = File(dir, llmZipName)
        dir.mkdirs()
        if (llmLocalZip != null) {
            file(llmLocalZip).copyTo(zip, overwrite = true)
        } else {
            uri(llmZipUrl).toURL().openStream().use { input -> zip.outputStream().use { input.copyTo(it) } }
        }
        val actual = MessageDigest.getInstance("SHA-256")
            .digest(zip.readBytes()).joinToString("") { "%02x".format(it) }
        if (actual != llmSha256) {
            zip.delete()
            throw GradleException("$llmZipName has SHA-256 $actual, expected $llmSha256")
        }
        val jniLibs = File(dir, "jniLibs")
        jniLibs.deleteRecursively()
        copy {
            from(zipTree(zip))
            into(jniLibs)
            eachFile { path = path.removePrefix("lib/") }
            includeEmptyDirs = false
        }
    }
}
tasks.named("preBuild") { dependsOn(fetchLlmNative) }

// The speech library for light models (native/tinyasr, #1198), built by native/tinyasr/build.py and published as a
// release asset in the same way. -PtinyAsrNativeZip=<path> with -PtinyAsrNativeSha256=<its hash> uses a local build.
// Until native/tinyasr/release.sha256 is there, nothing is published: then what build.py left in native/tinyasr/out is
// used, and without that the app has no such library and says that these models do not run. Gradle needs no Rust.
val tinyAsrVersion = rootProject.file("native/tinyasr/VERSION").readText().trim()
val tinyAsrZipName = "typegrain-tinyasr-$tinyAsrVersion.zip"
val tinyAsrRelease = rootProject.file("native/tinyasr/release.sha256")
val tinyAsrBuilt = rootProject.file("native/tinyasr/out/$tinyAsrZipName").takeIf { it.isFile && !tinyAsrRelease.isFile }
val tinyAsrLocalZip = findProperty("tinyAsrNativeZip") as String? ?: tinyAsrBuilt?.path
val tinyAsrSha256 = (findProperty("tinyAsrNativeSha256") as String?)
    ?: (tinyAsrBuilt?.let { File("${it.path}.sha256") } ?: tinyAsrRelease).takeIf { it.isFile }?.readText()?.trim()?.substringBefore(' ')

val fetchTinyAsrNative by tasks.registering {
    description = "Downloads and unpacks the speech library for light models."
    val outDir = tinyAsrNativeDir
    val name = tinyAsrZipName
    val sha256 = tinyAsrSha256
    val local = tinyAsrLocalZip
    val url = "https://github.com/TypeGrain-SW/SmartAIKeyboard/releases/download/native-tinyasr-$tinyAsrVersion/$tinyAsrZipName"
    inputs.property("sha256", sha256.orEmpty())
    inputs.property("source", local ?: url)
    outputs.dir(outDir)
    doLast {
        val dir = outDir.get().asFile
        val jniLibs = File(dir, "jniLibs")
        jniLibs.deleteRecursively()
        if (sha256 == null) {
            if (local != null) throw GradleException("-PtinyAsrNativeZip needs -PtinyAsrNativeSha256 as well")
            logger.warn("The speech library for light models is not published yet: this build is without it (native/tinyasr).")
            return@doLast
        }
        val zip = File(dir, name)
        dir.mkdirs()
        if (local != null) {
            File(local).copyTo(zip, overwrite = true)
        } else {
            uri(url).toURL().openStream().use { input -> zip.outputStream().use { input.copyTo(it) } }
        }
        val actual = MessageDigest.getInstance("SHA-256").digest(zip.readBytes()).joinToString("") { "%02x".format(it) }
        if (actual != sha256) {
            zip.delete()
            throw GradleException("$name has SHA-256 $actual, expected $sha256")
        }
        copy {
            from(zipTree(zip))
            into(jniLibs)
            eachFile { path = path.removePrefix("lib/") }
            includeEmptyDirs = false
        }
    }
}
tasks.named("preBuild") { dependsOn(fetchTinyAsrNative) }

// The PC typing simulator (#250): tools in the unit tests (sim/SimTools.kt), run on their own with
// their settings passed as system properties; the normal test run skips them.
//   ./gradlew :app:fitTypist -PsimLogs=<folder of Debug-mode *.jsonl> [-PsimFitOut=<file>] [-PsimFitReport=<file>] [-PsimOlderLogs=true]
//   ./gradlew :app:simulate [-PsimLangs=uk,de] [-PsimProfile=compare] [-PsimSeed=98] [-PsimSentences=300]
//     [-PsimShapes=all] [-PsimFit=<file>] [-PsimTexts=<folder of tools/talk>] [-PsimThreads=1]
fun registerSimTool(name: String, testMethod: String, what: String, paths: List<String>, settings: List<String>) =
    tasks.register<Test>(name) {
        group = "verification"
        description = what
        val unitTest = tasks.named<Test>("testDebugUnitTest").get()
        testClassesDirs = unitTest.testClassesDirs
        classpath = unitTest.classpath
        useJUnit()
        filter.includeTestsMatching("com.github.dm17ryk.smartaikeyboard.sim.SimTools.$testMethod")
        maxHeapSize = "2g"
        testLogging.showStandardStreams = true
        outputs.upToDateWhen { false }
        paths.forEach { p -> (findProperty(p) as String?)?.let { systemProperty(p, rootProject.file(it).absolutePath) } }
        settings.forEach { p -> (findProperty(p) as String?)?.let { systemProperty(p, it) } }
        if (testMethod == "simulate") systemProperty("simRun", "true")
    }
registerSimTool("fitTypist", "fitTypist", "Fits the simulated typist to Debug-mode logs (-PsimLogs=<dir>).", listOf("simLogs", "simFitOut", "simFitReport"), listOf("simOlderLogs"))
registerSimTool("simulate", "simulate", "Runs the typing simulator (-PsimLangs, -PsimProfile, -PsimSeed, -PsimSentences, -PsimShapes, -PsimFit, -PsimTexts, -PsimThreads).", listOf("simFit", "simTexts"), listOf("simLangs", "simProfile", "simSeed", "simSentences", "simShapes", "simThreads"))

/**
 * Collects the change notes (changes/ *.md at the repository root, #223) into the asset
 * changes/changes.json for About's changelog and test guide: each note's text and its time. The time
 * is the note's own `merged:` header when it has one (notes written after their change was merged),
 * else the time of the commit that last touched it (its merge: PRs are squashed), else the file's own
 * time while it is not committed. The app parses the notes (ChangeNotes); a unit test checks every
 * one. Local git only.
 */
abstract class CollectChangeNotes : DefaultTask() {
    @get:InputDirectory
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val notes: DirectoryProperty

    /** The commit built: a merge dates a note anew without changing its text. */
    @get:Input
    abstract val commit: Property<String>

    @get:OutputDirectory
    abstract val output: DirectoryProperty

    @TaskAction
    fun collect() {
        val dir = notes.get().asFile
        val files = dir.listFiles().orEmpty()
            .filter { it.isFile && it.name.endsWith(".md") && it.name != "README.md" }
            .sortedBy { it.name }
        val json = files.joinToString(",\n", "{\"notes\": [\n", "\n]}\n") { f ->
            val text = f.readText()
            val time = mergedHeader(f.name, text) ?: committedAt(f) ?: f.lastModified()
            "  {\"id\": ${quote(f.name.removeSuffix(".md"))}, \"time\": $time, \"text\": ${quote(text)}}"
        }
        val out = File(output.get().asFile, "changes")
        out.deleteRecursively()
        out.mkdirs()
        File(out, "changes.json").writeText(json)
    }

    /**
     * Milliseconds of the note's `merged:` header (a UTC time such as 2026-12-07T20:33:23Z), or null
     * without one. The header ends at the first `---` line. A malformed time fails the build.
     */
    private fun mergedHeader(name: String, text: String): Long? {
        val value = text.lineSequence().map { it.trim() }.takeWhile { it != "---" }
            .firstOrNull { it.startsWith("merged:") }?.substringAfter(':')?.trim() ?: return null
        return try {
            Instant.parse(value).toEpochMilli()
        } catch (e: DateTimeParseException) {
            throw GradleException("changes/$name: merged: '$value' is not a UTC time (YYYY-MM-DDTHH:MM:SSZ)", e)
        }
    }

    /** Milliseconds of the last commit that touched [file], or null (not committed, or no git). */
    private fun committedAt(file: File): Long? = try {
        val process = ProcessBuilder("git", "log", "-1", "--format=%ct", "--", file.name)
            .directory(file.parentFile)
            .redirectError(ProcessBuilder.Redirect.DISCARD)
            .start()
        val out = process.inputStream.bufferedReader().readText().trim()
        process.waitFor()
        out.toLongOrNull()?.times(1000)
    } catch (e: java.io.IOException) {
        null
    }

    private fun quote(s: String): String = buildString {
        append('"')
        for (c in s) when {
            c == '"' -> append("\\\"")
            c == '\\' -> append("\\\\")
            c == '\n' -> append("\\n")
            c == '\r' -> Unit
            c == '\t' -> append("\\t")
            c < ' ' -> append("\\u%04x".format(c.code))
            else -> append(c)
        }
        append('"')
    }
}

val collectChangeNotes by tasks.registering(CollectChangeNotes::class) {
    description = "Collects the change notes into an asset for About's changelog and test guide."
    notes.set(rootProject.layout.projectDirectory.dir("changes"))
    commit.set(gitSha + if (gitDirty) "-dirty" else "")
}

// The word lists compiled for mapping (#644 stage 1, buildSrc/src/main/kotlin/BuildLexicons.kt): each
// assets/dict/<lang>.txt, without its misspellings, becomes dict/<lang>.lex among the generated assets.
// Build outputs only: the text stays the source, in git. The APK carries the compiled files only
// (#698, DropWordListText below); the app never reads a bundled language's text.
// Only a run of nothing but Roborazzi tasks leaves them out: its tests read no word list (a keyboard
// that loads one there reads the text, as the app does without the file). Any other task named (an
// abbreviation too) builds them.
val lexiconsWanted = !screenshotRun || gradle.startParameter.taskNames.any { !it.startsWith("-") && "Roborazzi" !in it }
val buildLexicons = tasks.register<BuildLexicons>("buildLexicons") {
    description = "Compiles the bundled word lists into the files the app maps into memory."
    // The word lists and their word pairs (<lang>.bigrams.txt, #644 stage 2), compiled into one file.
    wordLists.from(fileTree("src/main/assets/dict") { include("*.txt") })
    misspellings.set(layout.projectDirectory.dir("src/main/assets/misspell"))
}
// And no app or bundle is ever packaged without them: a run that left them out fails here, before it
// builds anything, if it would package one after all.
// The tasks that make an APK or a bundle of a build type (packageDebug, bundlePlay, installRelease, ...),
// not the class jars of the tests (bundleDebugClassesToCompileJar).
val packagesApp by lazy {
    val variant = android.buildTypes.names.joinToString("|") { it.replaceFirstChar(Char::uppercaseChar) }
    Regex("assemble|bundle|(assemble|bundle|install|package)($variant)|(package|sign)($variant)Bundle")
}
gradle.taskGraph.whenReady {
    if (lexiconsWanted) return@whenReady
    val packaging = allTasks.filter { it.project == project && packagesApp.matches(it.name) }
    if (packaging.isNotEmpty()) {
        throw GradleException("${packaging.first().path} would package the app without the compiled word lists (#644)")
    }
}

// Screenshot tests (#261, docs/screenshot-tests.md): the golden images live in src/test/screenshots,
// the differences of a failed verify go to build/outputs/screenshots_comparison.
roborazzi {
    outputDir.set(file("src/test/screenshots"))
    compare {
        outputDir.set(layout.buildDirectory.dir("outputs/screenshots_comparison"))
    }
}

// One part of the unit tests, for CI (#966): -PtestPart=2/3 runs the second of three. Every class belongs to
// exactly one part, a new one too: the slowest classes to the part that test-parts.txt names, for the
// balance, every other one by the hash of its name (String.hashCode is the same on every machine).
// CI checks that its parts ran every test once (tools/check_test_parts.py).
val testPart: Pair<Int, Int>? = providers.gradleProperty("testPart").orNull?.let { text ->
    val (part, parts) = text.split("/").map { it.toIntOrNull() ?: 0 }.takeIf { it.size == 2 } ?: listOf(0, 0)
    if (part !in 1..parts) throw GradleException("-PtestPart=$text: not a part like 2/3")
    part to parts
}

// ChangeNotesTest checks every note: a changed note must run the unit tests again.
tasks.withType<Test>().configureEach {
    inputs.dir(rootProject.layout.projectDirectory.dir("changes")).withPathSensitivity(PathSensitivity.RELATIVE)
    // The engine tests map the compiled word lists as the app does (TestData, #644); the screenshot
    // tests never do, so a screenshot run does not build them.
    if (lexiconsWanted) {
        val lexicons = buildLexicons.flatMap { it.output }
        inputs.dir(lexicons).withPathSensitivity(PathSensitivity.RELATIVE).withPropertyName("lexicons")
        jvmArgumentProviders.add(CommandLineArgumentProvider {
            listOf("-Dtypegrain.lexicons=${lexicons.get().asFile.resolve("dict").absolutePath}")
        })
    }
    inputs.property("screenshotRun", screenshotRun)
    if (screenshotRun) {
        filter.includeTestsMatching(screenshotTests)
        maxHeapSize = "3g"
        // A picture that differs prints one line with its count and box (ExactCompare.kt, #681); the
        // console gets that line with the name of the test, which holds the picture's path. A picture
        // of another size never reaches the comparator: Roborazzi says so in its own line, repeated too.
        // The listener holds its own logger, not the task's (a task captured by it would not suit the
        // configuration cache), and the mark is ExactImageComparator.DIFF_MARK (ExactCompare.kt): keep both equal.
        val diffLog = org.gradle.api.logging.Logging.getLogger("screenshots")
        addTestOutputListener(
            org.gradle.api.tasks.testing.TestOutputListener { test, event ->
                if (event.message.startsWith("SCREENSHOT DIFF: ") || event.message.contains("The image size is changed")) {
                    diffLog.lifecycle("${test.className}.${test.name}: ${event.message.trim()}")
                }
            },
        )
    } else {
        filter.excludeTestsMatching(screenshotTests)
        // Over 2000 tests, many on Robolectric, outgrew Gradle's default 512 MB test heap on CI
        // (#379: OutOfMemoryError in ShadowArscApkAssets9). A larger heap, and a fresh test JVM every
        // 100 test classes so Robolectric's per-class state does not pile up in one heap.
        maxHeapSize = "2g"
        forkEvery = 100
        // A failed test's message in the log, not only the line it failed at: a second attempt on CI replaces the
        // report of the first (#1183).
        testLogging.exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
        testPart?.let { (part, parts) ->
            val pinned = file("test-parts.txt").readLines().filter { it.isNotBlank() && !it.startsWith("#") }
                .associate { line -> line.substringAfter(" ").trim() to line.substringBefore(" ").toInt() }
            inputs.property("testPart", "$part/$parts")
            inputs.property("testPartsPinned", pinned)
            // Class files, not a name filter: a class goes with its nested ones.
            exclude(Spec<FileTreeElement> { element ->
                val name = element.path.removeSuffix(".class").substringBefore('$').replace('/', '.')
                !element.isDirectory && Math.floorMod(pinned[name]?.minus(1) ?: name.hashCode(), parts) != part - 1
            })
        }
    }
}
// The bundled language manifests (assets/langpacks, #476) are read through the class loader, which on a
// phone sees the APK's assets/ folder (BundledPacks). The JVM tests get the same paths from this copy on
// their class path (a dependency of the tests, below), so the rules come from the very files the app ships.
// A jar: the Android plugin puts local jars on the tests' class path, but not plain folders.
val testLangpacks = tasks.register<Jar>("testLangpacks") {
    description = "Puts the bundled language manifests on the unit tests' class path."
    from("src/main/assets/langpacks") { into("assets/langpacks") }
    archiveFileName.set("test-langpacks.jar")
    destinationDirectory.set(layout.buildDirectory.dir("test-langpacks"))
}
// A screenshot run keeps its own reports, so one after the unit tests (CI) leaves theirs in place.
// After evaluation: the Android plugin sets the test tasks' report folders when it makes them.
afterEvaluate {
    if (screenshotRun) tasks.withType<Test>().configureEach {
        reports.junitXml.outputLocation.set(layout.buildDirectory.dir("test-results/screenshots"))
        reports.html.outputLocation.set(layout.buildDirectory.dir("reports/screenshots"))
    }
}

androidComponents {
    // The Play build's unit tests (#180): AGP makes them for the tested build type (debug) only.
    // testPlayUnitTest runs src/test and src/testPlay against the Play build's code.
    beforeVariants(selector().withBuildType("play")) { variant ->
        (variant as com.android.build.api.variant.HasUnitTestBuilder).enableUnitTest = true
        // The bridge (-PlegacyAppId, #456) is never a Play build: its play tasks do not exist.
        if (legacyAppId) variant.enable = false
    }
    onVariants { variant ->
        variant.sources.assets?.addGeneratedSourceDirectory(collectChangeNotes, CollectChangeNotes::output)
        if (lexiconsWanted) {
            variant.sources.assets?.addGeneratedSourceDirectory(buildLexicons, BuildLexicons::output)
            // The word lists' text stays out of what is packaged (#698): the compiled files replace it.
            // Only with the compiled files: a run without them keeps the text it would read.
            val dropText = tasks.register<DropWordListText>("drop${variant.name.replaceFirstChar(Char::uppercaseChar)}WordListText")
            variant.artifacts.use(dropText)
                .wiredWithDirectories(DropWordListText::input, DropWordListText::output)
                .toTransform(com.android.build.api.artifact.SingleArtifact.ASSETS)
        }
    }
}

dependencies {

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.appcompat)
    implementation(libs.material)
    // Custom Tabs: the wiki opens inside the app (#172).
    implementation(libs.androidx.browser)
    implementation(libs.mlkit.translate)
    implementation(libs.mlkit.language.id)
    // Own speech recognition (#996), from the maker's GitHub release (settings.gradle.kts). "static-link": ONNX
    // Runtime is inside the one library. Loaded only by voice/SpeechLibrary.
    implementation("com.k2fsa.sherpa.onnx:sherpa-onnx-static-link-onnxruntime:2.0.4@aar")
    testImplementation(libs.junit)
    // The bundled language manifests at their APK paths (assets/langpacks/..., testLangpacks above).
    testImplementation(files(testLangpacks))
    testImplementation(libs.robolectric)
    testImplementation(libs.roborazzi)
    testImplementation(libs.androidx.test.core)
    testImplementation(libs.androidx.test.ext.junit.jvm)
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.espresso.core)
}