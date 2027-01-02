package com.github.dm17ryk.smartaikeyboard.settings

import android.content.Context
import android.content.Intent
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.engine.pack.CatalogEntry
import com.github.dm17ryk.smartaikeyboard.engine.pack.CatalogResult
import com.github.dm17ryk.smartaikeyboard.engine.pack.PackCatalog
import com.github.dm17ryk.smartaikeyboard.llm.catalog.HttpClient
import com.github.dm17ryk.smartaikeyboard.llm.catalog.HttpResponse
import com.github.dm17ryk.smartaikeyboard.llm.download.NetworkRule
import com.github.dm17ryk.smartaikeyboard.engine.pack.PackSource
import com.github.dm17ryk.smartaikeyboard.packs.PackLexicons
import com.github.dm17ryk.smartaikeyboard.packs.PackStore
import com.github.dm17ryk.smartaikeyboard.screenshots.Device
import com.github.dm17ryk.smartaikeyboard.screenshots.Look
import com.github.dm17ryk.smartaikeyboard.screenshots.applyScreen
import com.github.dm17ryk.smartaikeyboard.screenshots.descendants
import com.github.dm17ryk.smartaikeyboard.screenshots.idle
import com.google.android.material.button.MaterialButton
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** Download, update and removal of a language in Settings > Languages (#476), with the real PackStore over a fake network. */
@RunWith(RobolectricTestRunner::class)
class LanguagePacksPageTest {
    @get:Rule
    val temp = TemporaryFolder()

    private val app: Context = ApplicationProvider.getApplicationContext()
    private val server = HashMap<String, ByteArray>()
    private val requests = ArrayList<String>()
    private var offers = emptyList<CatalogEntry>()
    private var decision = NetworkRule.Decision.GO
    private var free = 1L shl 40
    private var code = 200

    /** What compiles the words of a pack (#1022); nothing by default. */
    private var prepare: (PackSource, () -> Boolean) -> Unit = { _, _ -> }

    /** The work waiting for its thread: [run] is that thread. */
    private val tasks = ArrayDeque<Runnable>()

    @Before
    fun phone() {
        applyScreen(Device.PHONE, Look.LIGHT)
        FirstRunHelp.step(app).markShown()
        clean()
        server[ADDRESS] = ByteArray(1)
        server["$ADDRESS.sig"] = ByteArray(1)
        LanguagesUi.work = work(on = true)
    }

    @After
    fun clean() {
        for (file in listOf(TypingPrefs.FILE, HomeCardPrefs.FILE)) app.getSharedPreferences(file, Context.MODE_PRIVATE).edit().clear().commit()
        LanguagesUi.open = null
        LanguagesUi.work = null
    }

    private fun work(on: Boolean) = LanguagePackWork(
        app,
        PackStore(
            File(temp.root, "langpacks"),
            HttpClient { request ->
                requests += request.url
                HttpResponse(code, emptyMap(), (server[request.url] ?: throw IOException("no answer")).inputStream())
            },
            if (on) ADDRESS else "", { decision }, { free },
            readCatalog = { _, _, _ -> CatalogResult.Ok(PackCatalog(1, offers)) },
            prepare = { pack, cancelled -> prepare(pack, cancelled) },
        ),
        on, background = { tasks += it },
    )

    /** The background thread and the main one, until neither has work: an answer may bring the next task. */
    private fun run() {
        do {
            while (tasks.isNotEmpty()) tasks.removeFirst().run()
            idle()
        } while (tasks.isNotEmpty())
    }

    private fun sha(bytes: ByteArray) = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    private fun offer(id: String, name: String, english: String, version: Int = 1): CatalogEntry {
        val words = "wort\t5\n".toByteArray()
        val manifest = """{"format": 1, "kind": "language", "id": "$id", "version": $version, "name": "$name", "englishName": "$english",
            "script": "Latn", "layouts": ["qwertz"], "files": {"words.tsv": {"sha256": "${sha(words)}", "bytes": ${words.size}}}}"""
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            for ((file, bytes) in listOf("manifest.json" to manifest.toByteArray(), "words.tsv" to words)) {
                zip.putNextEntry(ZipEntry(file))
                zip.write(bytes)
                zip.closeEntry()
            }
        }
        val url = "https://packs.example/$id-$version.zip"
        server[url] = out.toByteArray()
        return CatalogEntry(id, version, 1, name, english, out.size().toLong(), sha(out.toByteArray()), listOf(url))
    }

    private fun on() = LanguagesUi.languages(app).enabled().map { it.id }

    @Test
    fun `without a catalogue nothing of the packs shows`() {
        LanguagesUi.work = work(on = false)
        withPage(SettingsPage.LANGUAGES) { activity ->
            assertFalse("MORE LANGUAGES" in texts(activity))
            assertTrue(buttons(activity).isEmpty())
        }
        RuntimeEnvironment.setQualifiers("+de")
        withPage(null) { activity -> assertFalse(texts(activity).any { it == app.getString(R.string.language_packs_card) }) }
        assertEquals(emptyList<String>(), requests)
    }

    @Test
    fun `the list comes after a tap, and a download puts the language on the keyboard`() {
        offers = listOf(offer("de", "Deutsch", "German"))
        withPage(SettingsPage.LANGUAGES) { activity ->
            assertEquals("nothing is asked before a tap", emptyList<String>(), requests)
            press(activity, "Show the languages")
            assertTrue("Reading the list…" in texts(activity))
            run()
            assertTrue("the size comes before the download", texts(activity).any { it.startsWith("German · ") && it.endsWith("KB") })
            press(activity, "Download")
            assertTrue("Downloading…" in texts(activity))
            assertEquals(listOf("Cancel"), buttons(activity).map { it.text.toString() })
            assertEquals(listOf("en", "he", "ru"), on())
            run()
            assertEquals(listOf("en", "he", "ru", "de"), on())
            assertTrue("Every language there is can be typed on this phone." in texts(activity))
        }
    }

    @Test
    fun `a list that is not there is said in plain words, and can be asked for again`() {
        offers = listOf(offer("de", "Deutsch", "German"))
        code = 404
        withPage(SettingsPage.LANGUAGES) { activity ->
            press(activity, "Show the languages")
            run()
            assertTrue("${texts(activity)}", "The languages are not available right now. Try again later." in texts(activity))
            code = 200
            press(activity, "Retry")
            run()
            assertEquals(listOf("Download"), buttons(activity).map { it.text.toString() })
        }
    }

    @Test
    fun `too little room for a language says how much is missing`() {
        offers = listOf(offer("de", "Deutsch", "German"))
        withPage(SettingsPage.LANGUAGES) { activity ->
            press(activity, "Show the languages")
            run()
            free = PackStore.SPARE_BYTES - 99_500_000
            press(activity, "Download")
            run()
            assertTrue("${texts(activity)}", texts(activity).any { Regex("Not enough room on this phone: \\W?100 MB\\W? more is needed.*").matches(it) })
            free = 1L shl 40
            press(activity, "Retry")
            run()
            assertEquals(listOf("en", "he", "ru", "de"), on())
        }
    }

    @Test
    fun `in a Hebrew line a size keeps its order`() {
        applyScreen(Device.PHONE, Look.RTL)
        offers = listOf(offer("de", "Deutsch", "German"))
        LanguagesUi.work!!.check()
        run()
        withPage(SettingsPage.LANGUAGES) { activity ->
            // Marked as left to right: without the marks it is drawn as "KB 1".
            assertTrue("${texts(activity)}", texts(activity).any { Regex("\u202a\\d+ KB\u202c") in it })
        }
    }

    @Test
    fun `a cancelled download leaves nothing`() {
        offers = listOf(offer("de", "Deutsch", "German"))
        withPage(SettingsPage.LANGUAGES) { activity ->
            press(activity, "Show the languages")
            run()
            press(activity, "Download")
            press(activity, "Cancel")
            run()
            assertEquals(listOf("Download"), buttons(activity).map { it.text.toString() })
            assertEquals(listOf("en", "he", "ru"), on())
            assertFalse(requests.any { it.endsWith(".zip") })
        }
    }

    /** The real compiler, with [during] called at the first line it reads of each pack. */
    private fun compile(told: MutableList<String> = ArrayList(), during: (PackSource) -> Unit): PackLexicons {
        val lexicons = PackLexicons("1", { Long.MAX_VALUE }, { Long.MAX_VALUE }, { told += it })
        prepare = { pack, cancelled ->
            var begun = false
            lexicons.prepare(pack) {
                if (!begun) {
                    begun = true
                    during(pack)
                }
                cancelled()
            }
        }
        return lexicons
    }

    @Test
    fun `Cancel while the words are compiled stops that language only`() {
        val german = offer("de", "Deutsch", "German")
        val french = offer("fr", "Français", "French")
        offers = listOf(german, french)
        val told = ArrayList<String>()
        withPage(SettingsPage.LANGUAGES) { activity ->
            press(activity, "Show the languages")
            run()
            val work = LanguagesUi.work!!
            compile(told) { if (it.id == "de") work.cancel("de") }
            work.download(german)
            work.download(french)
            run()
            assertEquals(listOf("fr"), work.packs().map { it.id })
            assertTrue(work.packs().single().compiled.isFile)
            assertEquals("only the words of the other one are compiled: $told", 1, told.size)
            assertEquals(listOf("en", "he", "ru", "fr"), on())
            assertFalse(File(temp.root, "langpacks/de").exists())
            assertEquals("German is offered again, and no failure is shown", listOf("Download"), buttons(activity).map { it.text.toString() })
        }
    }

    @Test
    fun `an update cancelled while its words are compiled leaves the old version mapped`() {
        val told = ArrayList<String>()
        val work = LanguagesUi.work!!
        val lexicons = compile(told) { if (it.manifest.version == 2) work.cancel("de") }
        work.download(offer("de", "Deutsch", "German"))
        run()
        val before = work.packs().single()
        val words = lexicons.open(before, emptySet())!!
        val stored = LanguagesUi.languages(app).stored()
        assertTrue(words.isMapped)

        work.download(offer("de", "Deutsch", "German", version = 2))
        run()
        assertEquals(1, work.packs().single().manifest.version)
        assertEquals("the keyboard has nothing to load again", stored, LanguagesUi.languages(app).stored())
        assertTrue(words.contains("wort"))
        assertTrue(lexicons.open(work.packs().single(), emptySet())!!.isMapped)
        assertEquals("compiled once, the old version: $told", 1, told.size)
        assertEquals(listOf("en", "he", "ru", "de"), on())
        assertEquals(null, work.job("de"))
        assertEquals(null, work.problem("de"))
    }

    /** The background thread has ended the install, and its answer waits for the main thread. */
    private fun installed(work: LanguagePackWork, entry: CatalogEntry) {
        work.download(entry)
        tasks.removeFirst().run()
        assertEquals(entry.version, work.installed(entry.id)?.first)
    }

    @Test
    fun `Cancel after the words are compiled still counts`() {
        val work = LanguagesUi.work!!
        installed(work, offer("de", "Deutsch", "German"))
        work.cancel("de")
        idle()
        assertEquals("never switched on", listOf("en", "he", "ru"), on())
        assertFalse("not while it is taken back", work.remove("de"))
        run()
        assertEquals(null, work.installed("de"))
        assertEquals(null, work.job("de"))
        assertEquals(null, work.problem("de"))
        assertEquals(listOf("en", "he", "ru"), on())

        // An update goes back to the version before it.
        work.download(offer("de", "Deutsch", "German"))
        run()
        installed(work, offer("de", "Deutsch", "German", version = 2))
        work.cancel("de")
        run()
        run()
        assertEquals(1, work.installed("de")?.first)
        assertEquals(null, work.job("de"))
        assertEquals(listOf("en", "he", "ru", "de"), on())
    }

    @Test
    fun `a late Cancel is carried out before the next download starts (#1032)`() {
        val work = LanguagesUi.work!!
        val french = offer("fr", "Français", "French")
        work.download(offer("de", "Deutsch", "German"))
        work.download(french)
        tasks.removeFirst().run()
        work.cancel("de")
        idle()
        tasks.removeFirst().run()
        idle()
        assertEquals("taken back", null, work.installed("de"))
        assertEquals(null, work.job("de"))
        assertFalse("the next one has not begun", requests.contains(french.urls.single()))
        run()
        assertEquals(listOf("fr"), work.packs().map { it.id })
        assertEquals(null, work.job("fr"))
        assertEquals(listOf("en", "he", "ru", "fr"), on())
    }

    @Test
    fun `each thing that goes wrong is said, and Retry works after it`() {
        val good = offer("de", "Deutsch", "German")
        val zip = server.getValue(good.urls.single())
        offers = listOf(good)
        withPage(SettingsPage.LANGUAGES) { activity ->
            server -= ADDRESS
            press(activity, "Show the languages")
            run()
            assertTrue("The connection was lost. Try again." in texts(activity))
            server[ADDRESS] = ByteArray(1)
            press(activity, "Retry")
            run()

            fun fails(text: String, button: String, spoil: () -> Unit) {
                spoil()
                press(activity, button)
                run()
                assertTrue("$text in ${texts(activity)}", text in texts(activity))
                assertEquals(listOf("en", "he", "ru"), on())
                decision = NetworkRule.Decision.GO
                free = 1L shl 40
                server[good.urls.single()] = zip
            }
            fails("The connection was lost. Try again.", "Download") { server -= good.urls.single() }
            fails("There is no connection now. Try again later.", "Retry") { decision = NetworkRule.Decision.OFFLINE }
            fails("Downloads wait for Wi-Fi. To use mobile data, allow it on the Downloads page.", "Retry") { decision = NetworkRule.Decision.WAIT_FOR_WIFI }
            // The 100 MB that are always left free, and the pack.
            fails("Not enough room on this phone: 105 MB more is needed. Free some and try again.", "Retry") { free = 0 }
            fails("The file that came is damaged, so it was not used. Try again.", "Retry") {
                server[good.urls.single()] = zip.copyOf().also { it[it.size / 2] = (it[it.size / 2] + 1).toByte() }
            }
            press(activity, "Retry")
            run()
            assertEquals(listOf("en", "he", "ru", "de"), on())
        }
    }

    @Test
    fun `a download that waits for Wi-Fi leads to the mobile data switch (#1304)`() {
        offers = listOf(offer("de", "Deutsch", "German"))
        withPage(SettingsPage.LANGUAGES) { activity ->
            press(activity, "Show the languages")
            run()
            decision = NetworkRule.Decision.WAIT_FOR_WIFI
            press(activity, "Download")
            run()
            press(activity, "Open Downloads")
            idle()
            val mobile = descendants(activity.window.decorView).filterIsInstance<TextView>().single { it.text.toString() == "Use mobile data" }
            assertTrue("the switch is pointed out", mobile.foreground != null)
        }
    }

    @Test
    fun `an update keeps a language off, and the keyboard sees that something changed`() {
        LanguagesUi.languages(app).setOn("ru", false)
        offers = listOf(offer("ru", "Русский", "Russian"))
        val before = LanguagesUi.languages(app).stored()
        withPage(SettingsPage.LANGUAGES) { activity ->
            press(activity, "Show the languages")
            run()
            assertTrue("UPDATES" in texts(activity))
            press(activity, "Update")
            run()
            assertFalse("UPDATES" in texts(activity))
            assertEquals(listOf("en", "he"), on())
        }
        assertFalse(before == LanguagesUi.languages(app).stored())
    }

    @Test
    fun `a language's open page takes the layouts of its update, and gives them up with it`() {
        val work = LanguagesUi.work!!
        LanguagesUi.open = "ru"
        withPage(SettingsPage.LANGUAGE) { activity ->
            val layouts = { buttons(activity).map { it.text.toString() }.filter { it != "Remove" } }
            assertEquals(emptyList<String>(), layouts())
            // The pack made here says its language is in Latin letters, so it brings those layouts.
            work.download(offer("ru", "Русский", "Russian"))
            run()
            assertTrue("${layouts()}", "QWERTZ" in layouts() && "ЙЦУКЕН" in layouts())
            buttons(activity).single { it.text.toString() == "QWERTZ" }.performClick()
            idle()
            assertTrue(work.remove("ru"))
            run()
            assertEquals(emptyList<String>(), layouts())
            assertTrue("ЙЦУКЕН" in texts(activity))
        }
    }

    @Test
    fun `a removed language leaves the keyboard, and its page gives way to the list`() {
        offers = listOf(offer("de", "Deutsch", "German"))
        val work = LanguagesUi.work!!
        work.download(offers.single())
        run()
        LanguagesUi.open = "de"
        withPage(SettingsPage.LANGUAGE) { activity ->
            assertTrue("DOWNLOAD" in texts(activity))
            assertTrue(buttons(activity).any { it.text.toString() == "Remove" })
            assertTrue(work.remove("de"))
            run()
            assertTrue("ON THE KEYBOARD" in texts(activity))
            assertEquals(listOf("en", "he", "ru"), on())
        }
    }

    @Test
    fun `the only language on the keyboard cannot be removed`() {
        val work = LanguagesUi.work!!
        work.download(offer("de", "Deutsch", "German"))
        run()
        for (id in listOf("en", "he", "ru")) LanguagesUi.languages(app).setOn(id, false)
        assertEquals(listOf("de"), on())
        assertFalse(work.remove("de"))
        LanguagesUi.open = "de"
        withPage(SettingsPage.LANGUAGE) { activity ->
            assertFalse(buttons(activity).single { it.text.toString() == "Remove" }.isEnabled)
        }
    }

    @Test
    fun `the card on the home page comes for a language the keyboard lacks, and once`() {
        val text = "Your phone uses a language that is not on the keyboard yet. More languages can be downloaded."
        assertFalse("the phone speaks English", MoreLanguages.wanted(app, HomeCardPrefs(app)))
        val german = app.createConfigurationContext(
            android.content.res.Configuration(app.resources.configuration).apply { setLocales(android.os.LocaleList.forLanguageTags("en-US,de-DE")) },
        )
        assertTrue(MoreLanguages.wanted(german, HomeCardPrefs(app)))
        HomeCardPrefs(app).closeNews(MoreLanguages.ID)
        assertFalse(MoreLanguages.wanted(german, HomeCardPrefs(app)))
        withPage(null) { activity -> assertFalse(text in texts(activity)) }
        assertEquals(emptyList<String>(), requests)
    }

    private fun withPage(page: SettingsPage?, check: (SettingsActivity) -> Unit) {
        val intent = Intent(app, SettingsActivity::class.java)
        // A language's page is no link: it is opened from the list.
        page?.let { intent.putExtra(SettingsActivity.EXTRA_PAGE, SettingsPage.LANGUAGES.name) }
        Robolectric.buildActivity(SettingsActivity::class.java, intent).use { controller ->
            val activity = controller.setup().get()
            idle()
            if (page == SettingsPage.LANGUAGE) activity.open(page)
            idle()
            check(activity)
        }
        idle()
    }

    private fun shown(activity: SettingsActivity) = descendants(activity.window.decorView).filter { it.isShown }

    private fun texts(activity: SettingsActivity) = shown(activity).filterIsInstance<TextView>().map { it.text.toString() }.toList()

    private fun buttons(activity: SettingsActivity) = shown(activity).filterIsInstance<MaterialButton>().toList()

    private fun press(activity: SettingsActivity, label: String) {
        buttons(activity).single { it.text.toString() == label }.performClick()
        idle()
    }

    private companion object {
        const val ADDRESS = "https://packs.example/catalog.json"
    }
}
