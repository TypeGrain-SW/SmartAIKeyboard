package com.github.dm17ryk.smartaikeyboard.settings

import android.app.Application
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.Message
import android.os.Messenger
import android.view.View
import android.widget.AdapterView
import android.widget.Button
import android.widget.ScrollView
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import com.github.dm17ryk.smartaikeyboard.BuildConfig
import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.about.InstallSource
import com.github.dm17ryk.smartaikeyboard.about.Installers
import com.github.dm17ryk.smartaikeyboard.engine.Emoticons
import com.github.dm17ryk.smartaikeyboard.engine.WordSource
import com.github.dm17ryk.smartaikeyboard.feedback.CrashCatcher
import com.github.dm17ryk.smartaikeyboard.feedback.CrashInfo
import com.github.dm17ryk.smartaikeyboard.feedback.CrashKind
import com.github.dm17ryk.smartaikeyboard.llm.ChatFormat
import com.github.dm17ryk.smartaikeyboard.llm.LlmFailure
import com.github.dm17ryk.smartaikeyboard.llm.LlmProtocol
import com.github.dm17ryk.smartaikeyboard.llm.LlmService
import com.github.dm17ryk.smartaikeyboard.ime.KeyboardLanguages
import com.github.dm17ryk.smartaikeyboard.llm.ModelEntry
import com.github.dm17ryk.smartaikeyboard.llm.ModelImport
import com.github.dm17ryk.smartaikeyboard.llm.ModelImporter
import com.github.dm17ryk.smartaikeyboard.llm.ModelProblem
import com.github.dm17ryk.smartaikeyboard.llm.ModelRegistry
import com.github.dm17ryk.smartaikeyboard.llm.NativeLlm
import com.github.dm17ryk.smartaikeyboard.llm.Style
import com.github.dm17ryk.smartaikeyboard.llm.catalog.CatalogStore
import com.github.dm17ryk.smartaikeyboard.llm.catalog.FilterDimension
import com.github.dm17ryk.smartaikeyboard.llm.catalog.Source
import com.github.dm17ryk.smartaikeyboard.llm.download.DownloadItem
import com.github.dm17ryk.smartaikeyboard.llm.download.Failure
import com.github.dm17ryk.smartaikeyboard.llm.download.ModelDownloads
import com.github.dm17ryk.smartaikeyboard.screenshots.CatalogScreens
import com.github.dm17ryk.smartaikeyboard.screenshots.CatalogShot
import com.github.dm17ryk.smartaikeyboard.screenshots.LanguagesShot
import com.github.dm17ryk.smartaikeyboard.screenshots.SoundCutShot
import com.github.dm17ryk.smartaikeyboard.screenshots.SoundPartShot
import com.github.dm17ryk.smartaikeyboard.screenshots.descendants
import com.github.dm17ryk.smartaikeyboard.screenshots.idle
import com.github.dm17ryk.smartaikeyboard.screenshots.idleUntil
import com.github.dm17ryk.smartaikeyboard.store.PersonalData
import com.github.dm17ryk.smartaikeyboard.translate.MlKitTranslator
import com.github.dm17ryk.smartaikeyboard.translate.TranslateLogic
import com.github.dm17ryk.smartaikeyboard.ui.theme.FontLicense
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyShape
import com.github.dm17ryk.smartaikeyboard.ui.theme.LegendFont
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.Robolectric
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowDialog
import org.robolectric.shadows.ShadowToast
import org.w3c.dom.Element
import java.io.File
import java.util.Locale
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executor
import java.util.concurrent.TimeUnit
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Before

/**
 * Settings shows no English on a Russian or a Hebrew phone (#775). Each page is opened in that language
 * with made-up data (models, downloads, a crash, an install source, a failed model), and every text it
 * shows is read: views, hints and descriptions, spinner and list items, the dialogs and the toast it
 * opened. A Latin word is fine when the language's own strings have it (values-ru, values-iw, or a
 * string marked not to be translated), when the made-up data has it (a model's name, a file, a crash),
 * or when it is one of the few names in [fixedNames]. Any other is English the code wrote itself.
 *
 * Debug mode's pages, the token guide, What's new and the test guide stay English on purpose (#775).
 * The keyboard beside a page is the keyboard's own and is not read.
 */
@RunWith(ParameterizedRobolectricTestRunner::class)
class SettingsTranslatedTextsTest(private val case: Case) {
    /** Robolectric is no arm64 device: these pages are those of one that can run the model (#1126). */
    @Before
    fun aDeviceThatRunsTheModel() {
        NativeLlm.obstacleSource = { null }
    }

    @After
    fun theRealDevice() {
        NativeLlm.obstacleSource = null
    }


    data class Case(val language: String, val scene: Scene) {
        override fun toString() = "${scene.id}_$language"
    }

    /** A page as opened for the check: [prepare] before it opens, [act] once it shows (a tap, a dialog). */
    data class Scene(
        val id: String,
        val page: SettingsPage?,
        val prepare: (Context) -> Unit = {},
        val act: (SettingsActivity) -> Unit = {},
    )

    private val app = ApplicationProvider.getApplicationContext<Context>()

    @After
    fun tearDown() {
        CatalogScreens.clear()
        LanguagesUi.open = null
        LanguagesUi.work = null
        InstallSource.forTests = null
        PersonalData.resetForTest()
        NameWork.executor = NAME_EXECUTOR
    }

    @Test
    fun `no page shows a word its language does not have`() {
        setLanguage(case.language)
        ShadowToast.reset()
        ShadowDialog.reset()
        case.scene.prepare(app)
        val intent = Intent(app, SettingsActivity::class.java).putExtra(SettingsActivity.EXTRA_PAGE, case.scene.page?.name)
        val problems = Robolectric.buildActivity(SettingsActivity::class.java, intent).use { controller ->
            val activity = controller.setup().get()
            idle()
            case.scene.act(activity)
            idle()
            English(case.language, app).problems(shownTexts(activity))
        }
        assertEquals("${case.scene.id} in ${case.language}: English words the code wrote itself (#775)", emptyList<String>(), problems)
    }

    companion object {
        val LANGUAGES = listOf("ru", "iw")

        /** Out of scope (#775): for testers (Debug mode and its token guide) or written in English on purpose. */
        private val ENGLISH_PAGES = setOf(SettingsPage.DEBUG, SettingsPage.TOKEN_GUIDE, SettingsPage.WHATS_NEW, SettingsPage.TEST_GUIDE)

        /** Pages that need their own data, in [special]. */
        private val OWN_DATA = setOf(
            SettingsPage.MODELS, SettingsPage.MODEL, SettingsPage.DOWNLOADS, SettingsPage.AI, SettingsPage.ABOUT,
            SettingsPage.SOUND_PART, SettingsPage.SOUND_CUT, SettingsPage.LEARNED_WORDS, SettingsPage.DICTIONARY,
        )

        /** The names' thread as the app has it, put back after a page that ran it on the caller's. */
        private val NAME_EXECUTOR = NameWork.executor

        private const val NOW = 1_767_268_800_000L // 2026-01-01 12:00 UTC
        const val ENGINE_DETAIL = "No such device."

        /** A crash as the home's card shows it: made up. Its title and lines are data. */
        val CRASH = CrashInfo(
            kind = CrashKind.NATIVE, time = NOW, version = "1.0.0 (build 10000)", device = "Example phone, Android 15 (API 35)",
            process = "app", title = "IllegalStateException", trace = "java.lang.IllegalStateException\n\tat com.example.Example.run(Example.kt:1)",
            dump = "memory: 120 MB",
        )

        private fun special(): List<Scene> = listOf(
            Scene("home", null, prepare = { CrashCatcher.store(it).save(CRASH) }, act = { a ->
                idleUntil("the crash card") { descendants(a.window.decorView).any { it is TextView && it.isShown && it.text.contains(CRASH.title) } }
            }),
            Scene("models", SettingsPage.MODELS, prepare = { ctx ->
                CatalogScreens.prepare(ctx, CatalogShot.LIST)
                val own = addOwnModel(ctx)
                // The model failed and the keyboard went back to the default: the page's notice says so.
                ModelRegistry(ctx).choose(own.id)
                ModelRegistry(ctx).fallBack(own, LlmFailure.notLoaded(ENGINE_DETAIL))
            }, act = { a ->
                // The sort's dialog.
                val sort = a.getString(R.string.models_sort, CatalogUi.sort.label(a))
                descendants(a.window.decorView).filterIsInstance<Button>().first { it.text.toString() == sort }.performClick()
            }),
            Scene("models_filters", SettingsPage.MODELS, prepare = { CatalogScreens.prepare(it, CatalogShot.FILTERS) }),
            Scene("models_type", SettingsPage.MODELS, prepare = { ctx ->
                CatalogScreens.prepare(ctx, CatalogShot.FILTERS)
                CatalogUi.expanded = FilterDimension.TYPE
            }),
            Scene("models_source", SettingsPage.MODELS, prepare = { ctx ->
                CatalogScreens.prepare(ctx, CatalogShot.FILTERS)
                CatalogUi.expanded = FilterDimension.SOURCE
            }),
            Scene("model", SettingsPage.MODEL, prepare = { CatalogScreens.prepare(it, CatalogShot.MODEL) }, act = { a ->
                // A file already on the phone: its toast.
                val details = (CatalogStore.details(a, CatalogUi.openRepo!!, false) as CatalogStore.Details.Ready).details
                val file = details.files.first()
                addOwnModel(a, sha = file.sha256!!)
                downloadFile(a, CatalogStore.view?.models?.firstOrNull { it.repo == CatalogUi.openRepo }, details, file)
            }),
            Scene("model_not_fit", SettingsPage.MODEL, prepare = { CatalogScreens.prepare(it, CatalogShot.MODEL) }, act = { a ->
                // A phone with no room: the dialog says why the file does not fit.
                ModelImporter.phoneForTests = ModelImport.Phone(freeBytes = 1L shl 30, totalRamBytes = 2L shl 30)
                val details = (CatalogStore.details(a, CatalogUi.openRepo!!, false) as CatalogStore.Details.Ready).details
                downloadFile(a, null, details, details.files.maxBy { it.sizeBytes })
            }),
            Scene("downloads", SettingsPage.DOWNLOADS, prepare = { ctx ->
                CatalogScreens.prepare(ctx, CatalogShot.DOWNLOADS)
                val queue = ModelDownloads.queueForTests!!
                val refused = DownloadItem(
                    id = "dl-9", name = "Tiny Base", fileName = "tiny-base-q8_0.gguf", url = "https://example.org/tiny-base-q8_0.gguf",
                    totalBytes = 700_000_000, quant = "Q8_0", state = DownloadItem.State.FAILED, failure = Failure.REFUSED,
                    problem = ModelProblem.NoTemplate,
                )
                queue.showForTests(queue.items() + refused)
            }),
            Scene("ai", SettingsPage.AI, prepare = { ctx ->
                ModelRegistry(ctx).choose(addOwnModel(ctx).id)
                failingModelService(ctx as Application)
            }, act = { a ->
                // Try it: the model fails to load, the info line says why.
                descendants(a.window.decorView).filterIsInstance<Button>().first { it.text.toString() == a.getString(R.string.ai_run) }.performClick()
            }),
            Scene("about", SettingsPage.ABOUT, prepare = {
                InstallSource.forTests = Installers("com.google.android.packageinstaller", "org.telegram.messenger")
            }),
            Scene("about_obtainium", SettingsPage.ABOUT, prepare = {
                InstallSource.forTests = Installers("dev.imranr.obtainium", "dev.imranr.obtainium")
            }),
            // Words learned in two languages: their names on the language choices and in the summary.
            Scene("learned_words", SettingsPage.LEARNED_WORDS, prepare = ::learnWords, act = ::awaitWords),
            Scene("dictionary", SettingsPage.DICTIONARY, prepare = ::learnWords, act = ::awaitWords),
            // One language's page, which only the list opens: its layouts, the keys drawn, its words.
            Scene("language_english", SettingsPage.LANGUAGES, act = { LanguagesShot.LAYOUTS.show(it) }),
            // The languages to download: an update, one to take, one on its way, one that failed; and before the list came.
            Scene("language_packs", SettingsPage.LANGUAGES, prepare = { LanguagesShot.PACKS.prepare(it) }),
            Scene("language_packs_ask", SettingsPage.LANGUAGES, prepare = { LanguagesShot.PACKS_ASK.prepare(it) }),
            Scene("sound_part", SettingsPage.MY_SOUNDS, act = { SoundPartShot.OPENED.show(it) }),
            Scene("sound_cut", SettingsPage.MY_SOUNDS, act = { SoundCutShot.FOUND.show(it) }),
        )

        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0}")
        fun cases(): List<Case> {
            val plain = SettingsPage.entries.filter { it.available && it !in ENGLISH_PAGES && it !in OWN_DATA }
                .map { Scene(it.name.lowercase(), it) }
            return LANGUAGES.flatMap { language -> (special() + plain).map { Case(language, it) } }
        }

        fun setLanguage(language: String) {
            RuntimeEnvironment.setQualifiers("+$language")
            Locale.setDefault(Locale.forLanguageTag(if (language == "iw") "he-IL" else "ru-RU"))
        }

        /** A small model of the user's own, its file in place (sparse: no disk space taken). */
        fun addOwnModel(ctx: Context, sha: String = "5e".repeat(32)): ModelEntry {
            val registry = ModelRegistry(ctx)
            val entry = ModelEntry(
                id = ModelEntry.userId(sha), name = "Smollm2 360M Instruct", fileName = "${ModelEntry.userId(sha)}.gguf",
                sizeBytes = 16, quantisation = "Q8_0", contextLength = 8192, architecture = "llama",
                source = "https://huggingface.co/HuggingFaceTB/SmolLM2-360M-Instruct-GGUF/resolve/main/smollm2-360m-instruct-q8_0.gguf",
                sha256 = sha, format = ChatFormat.CHATML,
            )
            registry.userDir.mkdirs()
            registry.file(entry).writeBytes(ByteArray(16))
            registry.add(entry)
            return entry
        }

        /** Two made-up words in English and one in Russian, saved through their owner as the keyboard would. */
        private fun learnWords(ctx: Context) {
            PersonalData.resetForTest()
            NameWork.executor = Executor { it.run() } // the page's own thread, here the caller's
            val saved = CountDownLatch(2)
            PersonalData.of(ctx).editWords("en", { w -> listOf("quokka", "zorbly").forEach { w.add(it, WordSource.HAND, NOW) }; true }) {
                saved.countDown()
            }
            PersonalData.of(ctx).editWords("ru", { w -> w.add("квокка", WordSource.HAND, NOW); true }) { saved.countDown() }
            check(saved.await(30, TimeUnit.SECONDS)) { "the owner did not save the words" }
            PersonalData.of(ctx).await()
        }

        /** The page once the owner has answered (the words, then the names asked after them). */
        private fun awaitWords(activity: SettingsActivity) {
            repeat(2) {
                PersonalData.of(activity).await()
                idle()
            }
            val loading = activity.getString(R.string.learned_loading)
            idleUntil("the learned words") { descendants(activity.window.decorView).none { it is TextView && it.text.toString() == loading } }
        }

        /** The model process: it answers status, and every model fails to load in it, as LlmService says it. */
        private fun failingModelService(app: Application) {
            val service = Messenger(Handler(Looper.getMainLooper()) { msg ->
                val reply = when (msg.what) {
                    LlmProtocol.STATUS -> Message.obtain(null, LlmProtocol.STATUS_REPLY, msg.arg1, 0).apply {
                        data = Bundle().apply { putBoolean(LlmProtocol.KEY_AVAILABLE, true) }
                    }
                    LlmProtocol.GENERATE -> Message.obtain(null, LlmProtocol.ERROR, msg.arg1, 0).apply {
                        val failure = LlmFailure.notLoaded(ENGINE_DETAIL)
                        data = Bundle().apply {
                            putString(LlmProtocol.KEY_TEXT, failure.english)
                            putString(LlmProtocol.KEY_REASON, failure.kind.code)
                            putString(LlmProtocol.KEY_DETAIL, failure.detail)
                            putBoolean(LlmProtocol.KEY_MODEL_FAILED, true)
                        }
                    }
                    else -> null
                }
                reply?.let { msg.replyTo.send(it) }
                true
            })
            shadowOf(app).setComponentNameAndServiceForBindService(ComponentName(app, LlmService::class.java), service.binder)
        }

        /**
         * "where: text" of every text [activity] shows: the page and its header (not the keyboard beside
         * them), the dialogs open on it and the last toast.
         */
        fun shownTexts(activity: SettingsActivity): List<String> {
            val root = activity.window.decorView
            val scroll = descendants(root).filterIsInstance<ScrollView>().firstOrNull()
            val back = descendants(root).filterIsInstance<TextView>().firstOrNull { it.contentDescription == activity.getString(R.string.activity_back) }
            val page = listOfNotNull(back?.parent as? View, scroll).ifEmpty { listOf(root) }
            val dialogs = ShadowDialog.getShownDialogs().filter { it.isShowing }.mapNotNull { it.window?.decorView }
            val toast = if (ShadowToast.shownToastCount() > 0) listOf("toast: ${ShadowToast.getTextOfLatestToast()}") else emptyList()
            return page.flatMap { texts(it, "page") } + dialogs.flatMap { texts(it, "dialog") } + toast
        }

        private fun texts(root: View, where: String): List<String> = descendants(root).filter { it.isShown }.flatMap { v ->
            buildList {
                if (v is TextView) {
                    add(v.text?.toString())
                    add(v.hint?.toString())
                }
                add(v.contentDescription?.toString())
                if (v is AdapterView<*>) v.adapter?.let { a -> (0 until a.count).forEach { add(a.getItem(it)?.toString()) } }
            }.filterNotNull().filter { it.isNotBlank() }.map { "$where: $it" }
        }.toList()
    }

    /** The Latin words a text in [language] may hold, and the check of shown texts against them. */
    class English(private val language: String, private val app: Context, extraData: List<String> = emptyList()) {
        private val known: Set<String> = resourceWords(language) + fixedNames(app) + dataWords(app, extraData)

        /** Each shown text with a Latin word [known] does not have, as "text [words]". */
        fun problems(shown: List<String>): List<String> = shown.distinct().mapNotNull { line ->
            val text = line.substringAfter(": ")
            val unknown = words(text).filter { it !in known }
            if (unknown.isEmpty()) null else "$line [${unknown.joinToString()}]"
        }

        companion object {
            private val LATIN = Regex("""\p{IsLatin}{2,}""")

            fun words(text: String): List<String> = LATIN.findAll(text).map { it.value.lowercase(Locale.ROOT) }.toList()

            private val module: File = listOf(File("."), File("app")).first { File(it, "src/main/res").isDirectory }

            /**
             * The words of [language]'s own strings (main and full, values-<language>), and of the strings
             * marked translatable="false", which every language shows as they are.
             */
            fun resourceWords(language: String): Set<String> {
                val texts = listOf("main", "full").flatMap { set ->
                    xmlFiles(File(module, "src/$set/res/values-$language")).flatMap { strings(it, onlyUntranslatable = false) } +
                        xmlFiles(File(module, "src/$set/res/values")).flatMap { strings(it, onlyUntranslatable = true) }
                }
                check(texts.size > 500) { "found too few strings for $language under $module: the scan is broken" }
                return texts.flatMap { words(it.replace(Regex("""\\[ntr'"@?]"""), " ")) }.toSet()
            }

            private fun xmlFiles(dir: File): List<File> = dir.listFiles { f -> f.extension == "xml" }.orEmpty().toList()

            private fun strings(file: File, onlyUntranslatable: Boolean): List<String> {
                val doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file)
                val top = doc.documentElement.childNodes
                return (0 until top.length).mapNotNull { top.item(it) as? Element }.filter { e ->
                    e.tagName in setOf("string", "plurals", "string-array") &&
                        (!onlyUntranslatable || e.getAttribute("translatable") == "false")
                }.map { it.textContent }
            }

            /**
             * Names shown as they are in every language, each for its reason; computed where the code has
             * them, so the list cannot go stale.
             */
            fun fixedNames(app: Context): Set<String> = (
                // A chat format is the name of a model family's format (Gemma, ChatML, Llama 3).
                ChatFormat.entries.filter { it != ChatFormat.CHATML_NO_THINK }.map { it.label } +
                    // A slang keeps the name of its base language's style (#775 decision).
                    Style.entries.filter { it.label(app) == it.label }.map { it.label } +
                    // LM Studio is a product's name.
                    Source.LM_STUDIO.label +
                    // An installer's own name (InstallSource.Origin.Named).
                    listOf("Obtainium", "adb", "Play Store") +
                    // A font's own name (Rubik, Heebo) on its card, and on Open source with its license's name.
                    LegendFont.entries.flatMap { listOf(it.title, it.face) } + FontLicense.entries.map { it.title } +
                    // A keycap profile's name (SA, DSA, MT3), as keyboard makers call it.
                    KeyShape.entries.filter { it.label(app) == it.title }.map { it.title } +
                    // A letter layout's name (QWERTY, Colemak), as keyboard makers call it.
                    KeyboardLanguages(app).layouts("en").mapNotNull { it.layoutName } +
                    // Android's unit of size on the sliders, the same in every language.
                    "dp" +
                    // A language's name in itself (Deutsch, Español) beside its name in the page's language.
                    MlKitTranslator.languages().map { TranslateLogic.nativeName(it) } +
                    // The emoticons Help lists (xD): what the user types, not words.
                    Emoticons.TABLE.flatMap { it.texts } +
                    // Material You, Google's name for the phone's own colors, as a theme and its collection.
                    "Material You"
                ).flatMap(::words).toSet()

            /** The words of the made-up data on the pages: catalogue, models, downloads, crash, build. */
            fun dataWords(app: Context, extra: List<String>): Set<String> {
                val build = BuildConfig::class.java.fields.filter { it.type == String::class.java }.map { it.get(null) as String? }
                val data = listOf(
                    CatalogStore.view, ModelRegistry(app).all(), ModelDownloads.queueForTests?.items(), CRASH, InstallSource.forTests,
                    CatalogUi.openRepo?.let { CatalogStore.details(app, it, false) },
                    android.os.Build.MODEL, android.os.Build.MANUFACTURER, android.os.Build.BRAND, app.packageName,
                    ENGINE_DETAIL, "Holiday.mp4", "Desk taps.m4a", "Desk", "quokka zorbly",
                ) + build + extra
                // A data class names its fields: "name=" is the code's, not the data's.
                return data.flatMap { words(it.toString().replace(Regex("""\b\w+="""), " ")) }.toSet()
            }
        }
    }
}
