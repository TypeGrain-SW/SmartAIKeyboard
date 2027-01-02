package com.github.dm17ryk.smartaikeyboard.packs

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.github.dm17ryk.smartaikeyboard.engine.pack.CatalogResult
import com.github.dm17ryk.smartaikeyboard.engine.pack.PackCatalog
import com.github.dm17ryk.smartaikeyboard.engine.pack.TestCatalog
import com.github.dm17ryk.smartaikeyboard.llm.catalog.HttpClient
import com.github.dm17ryk.smartaikeyboard.llm.catalog.HttpRequest
import com.github.dm17ryk.smartaikeyboard.llm.catalog.HttpResponse
import com.github.dm17ryk.smartaikeyboard.llm.download.NetworkRule
import com.github.dm17ryk.smartaikeyboard.voice.FakeSpeechService
import com.github.dm17ryk.smartaikeyboard.voice.Recognizer
import com.github.dm17ryk.smartaikeyboard.voice.SpeechSource
import com.github.dm17ryk.smartaikeyboard.voice.VoicePrefs
import com.github.dm17ryk.smartaikeyboard.voice.own.Hints
import com.github.dm17ryk.smartaikeyboard.voice.own.ModelFiles
import com.github.dm17ryk.smartaikeyboard.voice.own.OwnSpeech
import com.github.dm17ryk.smartaikeyboard.voice.own.OwnVoice
import com.github.dm17ryk.smartaikeyboard.voice.own.PhoneSpeechModels
import com.github.dm17ryk.smartaikeyboard.voice.own.SpeechModel
import com.github.dm17ryk.smartaikeyboard.voice.own.SpeechModels.Problem
import com.github.dm17ryk.smartaikeyboard.voice.own.SpeechModels.State
import com.github.dm17ryk.smartaikeyboard.voice.own.of
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.security.MessageDigest
import java.util.concurrent.Executor
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Download, install and removal of speech models (#997), over a fake network, with small files for the real ones. */
@RunWith(RobolectricTestRunner::class)
class SpeechStoreTest {

    @get:Rule
    val temp = TemporaryFolder()

    private val address = "https://packs.example/v1/catalog.json"
    private val url = "https://packs.example/v1/speech-tinyasr-he-1.zip"
    private val id = ModelFiles.TINY_HEBREW
    private lateinit var root: File

    private val server = HashMap<String, (HttpRequest) -> HttpResponse>()
    private val requests = ArrayList<HttpRequest>()
    private var decision = NetworkRule.Decision.GO
    private var free = 1L shl 40
    private var installs = 0
    private var emptied = 0

    /** How often Android was asked about the network. */
    private var asked = 0
    private val removals = ArrayList<() -> Unit>()

    private val client = HttpClient { request ->
        requests += request
        server[request.url]?.invoke(request) ?: throw IOException("no answer")
    }

    private val files = mapOf(
        "he.tzf" to ByteArray(200_000).also { java.util.Random(1).nextBytes(it) }, // does not compress
        "silero_vad.onnx" to "detector".toByteArray(),
        "LICENSE.txt" to "Apache License 2.0".toByteArray(),
    )
    private val zip = zip(files + ("model.json" to "{}".toByteArray()))

    @Before
    fun setUp() {
        root = File(temp.root, "own_speech")
    }

    /** The models as after a start of the app: they know nothing but the folders. */
    private fun models(downloads: Executor = Executor { it.run() }) = PhoneSpeechModels(
        root, ModelFiles(), { null }, { OwnSpeech.Memory(total = 7_400, free = 3_000) }, { removals += it }, { it() },
        store = SpeechStore(
            root,
            PackStore(
                File(temp.root, "langpacks"), client, address, { asked++; decision }, { free },
                readCatalog = { catalog, signature, last -> PackCatalog.read(catalog, signature, last, listOf(TestCatalog.publicKey)) },
            ),
        ),
        online = true,
        installed = { installs++ },
        emptied = { emptied++ },
        downloads = downloads,
        lists = Executor { it.run() },
    )

    private fun sha(bytes: ByteArray) = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    private fun zip(entries: Map<String, ByteArray>): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { z ->
            for ((name, bytes) in entries) {
                z.putNextEntry(ZipEntry(name))
                z.write(bytes)
                z.closeEntry()
            }
        }
        return out.toByteArray()
    }

    private fun entry(
        id: String = this.id, engine: String = "tinyasr", content: ByteArray = zip, language: String = "he", version: Int = 1, files: Map<String, ByteArray> = this.files,
    ): JSONObject {
        val listed = JSONObject()
        files.forEach { (name, bytes) -> listed.put(name, JSONObject().put("bytes", bytes.size).put("sha256", sha(bytes))) }
        return JSONObject()
            .put("kind", "speech").put("id", id).put("version", version).put("engine", engine)
            .put("languages", JSONArray(listOf(language))).put("name", "TinyASR Hebrew").put("license", "Apache-2.0")
            .put("author", "The TinyASR authors").put("memoryMb", 125).put("phoneMb", 1500)
            .put("live", true).put("punctuation", false).put("sparing", true)
            .put("size", content.size).put("sha256", sha(content)).put("urls", JSONArray(listOf(url))).put("files", listed)
    }

    private var serial = 1

    private fun catalog(vararg entries: JSONObject) =
        JSONObject().put("format", 1).put("serial", serial).put("packs", JSONArray(entries.toList())).toString().toByteArray()

    private fun publish(vararg entries: JSONObject = arrayOf(entry())) {
        val bytes = catalog(*entries)
        val signature = TestCatalog.sign(bytes)
        server[address] = { HttpResponse(200, emptyMap(), bytes.inputStream()) }
        server["$address.sig"] = { HttpResponse(200, emptyMap(), signature.inputStream()) }
    }

    /** The server takes ranges, and the connection ends after [upTo] bytes of the file. */
    private fun serve(content: ByteArray = zip, upTo: Int = content.size) {
        server[url] = { request ->
            val from = request.headers["Range"]?.removePrefix("bytes=")?.removeSuffix("-")?.toInt()
            val body = content.copyOfRange(from ?: 0, maxOf(from ?: 0, upTo)).inputStream()
            if (from == null) HttpResponse(200, emptyMap(), body)
            else HttpResponse(206, mapOf("content-range" to "bytes $from-${content.size - 1}/${content.size}"), body)
        }
    }

    private fun listed() = models().also { it.check() }

    @Test
    fun `nothing is asked for before a tap, and a downloaded model is ready, also after a restart`() {
        publish()
        serve()
        val models = models()
        assertNull(models.offer(SpeechModel.HEBREW))
        assertEquals(emptyList<HttpRequest>(), requests)
        models.check()
        assertEquals(zip.size.toLong(), models.offer(SpeechModel.HEBREW))
        models.download(SpeechModel.HEBREW)
        assertEquals(State.Installed(), models.state(models.of("he").single()))
        assertEquals(1, installs)
        assertEquals(setOf("he.tzf", "silero_vad.onnx", "LICENSE.txt", "model.json"), File(root, id).list()!!.toSet())
        assertFalse(File(root, ".tmp").exists())
        assertEquals(emptyList<String>(), File(root, ".download").list().orEmpty().toList())
        requests.clear()
        val again = models()
        assertEquals(State.Installed(), again.state(again.of("he").single()))
        assertEquals(emptyList<HttpRequest>(), requests)
    }

    @Test
    fun `a broken download goes on where it stopped`() {
        publish()
        serve(upTo = 70_000)
        val models = listed()
        models.download(SpeechModel.HEBREW)
        assertEquals(State.Absent(Problem.NETWORK, partial = 70_000), models.state(SpeechModel.HEBREW))
        serve()
        models.download(SpeechModel.HEBREW)
        assertEquals("bytes=70000-", requests.last().headers["Range"])
        assertEquals(State.Installed(), models.state(models.of("he").single()))
    }

    @Test
    fun `a busy server keeps what came, and a range the file does not have starts again`() {
        publish()
        serve(upTo = 70_000)
        val models = listed()
        models.download(SpeechModel.HEBREW)
        for (code in listOf(429, 503)) {
            server[url] = { HttpResponse(code, emptyMap(), ByteArray(0).inputStream()) }
            models.download(SpeechModel.HEBREW)
            assertEquals(State.Absent(Problem.SERVER, partial = 70_000), models.state(SpeechModel.HEBREW))
        }
        server[url] = { HttpResponse(416, emptyMap(), ByteArray(0).inputStream()) }
        models.download(SpeechModel.HEBREW)
        assertEquals(State.Absent(Problem.SERVER), models.state(SpeechModel.HEBREW))
    }

    @Test
    fun `a server that takes no range gives the file from its start`() {
        publish()
        serve(upTo = 70_000)
        val models = listed()
        models.download(SpeechModel.HEBREW)
        server[url] = { HttpResponse(200, emptyMap(), zip.inputStream()) }
        models.download(SpeechModel.HEBREW)
        assertEquals(State.Installed(), models.state(models.of("he").single()))
    }

    @Test
    fun `a file with another hash is refused and not kept`() {
        publish()
        serve(zip.copyOf().also { it[100] = (it[100] + 1).toByte() })
        val models = listed()
        models.download(SpeechModel.HEBREW)
        assertEquals(State.Absent(Problem.BROKEN), models.state(SpeechModel.HEBREW))
        assertFalse(File(root, id).exists())
        assertEquals(0, installs)
    }

    @Test
    fun `without room for the zip, the model and 100 MB the file is not asked for`() {
        publish()
        serve()
        val models = listed()
        free = PackStore.SPARE_BYTES + zip.size + files.values.sumOf { it.size } - 1
        requests.clear()
        models.download(SpeechModel.HEBREW)
        assertEquals(State.Absent(Problem.NO_SPACE, missing = 1), models.state(SpeechModel.HEBREW))
        assertEquals(emptyList<HttpRequest>(), requests)
        // What lacks is counted anew each time, and is gone with the next download.
        free -= 120_000_000
        models.download(SpeechModel.HEBREW)
        assertEquals(State.Absent(Problem.NO_SPACE, missing = 120_000_001), models.state(SpeechModel.HEBREW))
        free += 120_000_001
        models.download(SpeechModel.HEBREW)
        assertEquals(State.Installed(), models.state(models.of("he").single()))
    }

    @Test
    fun `a list that is not there, or has no model, is said to be unavailable and can be asked for again`() {
        val models = models()
        for (code in listOf(404, 503)) {
            server["$address.sig"] = { HttpResponse(code, emptyMap(), ByteArray(0).inputStream()) }
            models.check()
            assertEquals("$code", Problem.UNAVAILABLE, models.listProblem)
        }
        publish(*emptyArray())
        models.check()
        assertEquals("no model in it", Problem.UNAVAILABLE, models.listProblem)
        server.clear()
        models.check()
        assertEquals("no connection", Problem.NETWORK, models.listProblem)
        publish()
        models.check()
        assertNull(models.listProblem)
        assertEquals(zip.size.toLong(), models.offer(SpeechModel.HEBREW))
    }

    @Test
    fun `a stopped download leaves nothing`() {
        publish()
        val models = listed()
        server[url] = {
            HttpResponse(200, emptyMap(), object : InputStream() {
                val from = zip.inputStream()
                override fun read() = from.read()
                override fun read(b: ByteArray, off: Int, len: Int): Int {
                    models.cancel(SpeechModel.HEBREW) // the tap, while the file comes
                    return from.read(b, off, minOf(len, 1000))
                }
            })
        }
        models.download(SpeechModel.HEBREW)
        assertEquals(State.Absent(), models.state(SpeechModel.HEBREW))
        assertEquals(emptyList<String>(), File(root, ".download").list().orEmpty().toList())
    }

    @Test
    fun `the Wi-Fi rule keeps what came, and it can be removed`() {
        publish()
        serve(upTo = 70_000)
        val models = listed()
        models.download(SpeechModel.HEBREW)
        decision = NetworkRule.Decision.WAIT_FOR_WIFI
        requests.clear()
        models.download(SpeechModel.HEBREW)
        assertEquals(State.Absent(Problem.WIFI, partial = 70_000), models.state(SpeechModel.HEBREW))
        assertEquals(emptyList<HttpRequest>(), requests)
        models.remove(SpeechModel.HEBREW)
        assertEquals(State.Absent(), models.state(SpeechModel.HEBREW))
    }

    @Test
    fun `the part of a model the catalogue took back goes with the next list`() {
        publish(entry(id = "newer-he"))
        serve(upTo = 70_000)
        val models = listed()
        models.download(models.of("he").last())
        assertEquals(1, File(root, ".download").list()!!.size)
        publish()
        models.check()
        assertEquals(emptyList<String>(), File(root, ".download").list().orEmpty().toList())
    }

    @Test
    fun `removing also deletes what a killed process left of unpacking`() {
        publish()
        serve(upTo = 70_000)
        listed().download(SpeechModel.HEBREW)
        File(root, ".tmp/$id").mkdirs()
        File(root, ".tmp/$id/he.tzf").writeText("half")
        models().remove(SpeechModel.HEBREW)
        assertFalse(File(root, ".tmp/$id").exists())
        assertEquals(emptyList<String>(), File(root, ".download").list().orEmpty().toList())
    }

    /** The file in reads of [step] bytes, as a connection gives it; [at] hears how much was given. */
    private fun serveInSteps(step: Int, content: ByteArray = zip, at: (Int) -> Unit = {}) {
        server[url] = {
            HttpResponse(200, emptyMap(), object : InputStream() {
                val from = content.inputStream()
                var given = 0
                override fun read() = from.read()
                override fun read(b: ByteArray, off: Int, len: Int): Int = from.read(b, off, minOf(len, step)).also {
                    if (it > 0) given += it
                    at(given)
                }
            })
        }
    }

    @Test
    fun `small reads do not ask Android about the network each time`() {
        publish()
        serveInSteps(1_000)
        val models = listed()
        models.download(SpeechModel.HEBREW)
        assertEquals(State.Installed(), models.state(models.of("he").single()))
        assertTrue("$asked times for ${zip.size} bytes", asked <= 6)
    }

    @Test
    fun `a download stops when Wi-Fi gives way to mobile data, and keeps what came`() {
        val large = ByteArray(600_000)
        publish(entry(content = large))
        serveInSteps(1_000, large) { if (it == 50_000) decision = NetworkRule.Decision.WAIT_FOR_WIFI }
        val models = listed()
        models.download(SpeechModel.HEBREW)
        assertEquals(State.Absent(Problem.WIFI, partial = 263_000), models.state(SpeechModel.HEBREW))
    }

    @Test
    fun `only with the last model gone the phone's recognizer is chosen again`() {
        publish(entry(), entry(id = "newer-he"))
        serve()
        val models = listed()
        models.of("he").forEach(models::download)
        for ((left, model) in models.of("he").withIndex()) {
            models.remove(model)
            removals[left].invoke()
            assertEquals(left, emptied)
        }
    }

    /** Version 1 is here, and the catalogue has version 2 with other files. */
    private fun withUpdate(): PhoneSpeechModels {
        publish()
        serve()
        listed().download(SpeechModel.HEBREW)
        val newer = files + ("he.tzf" to "better".toByteArray())
        val content = zip(newer)
        serial = 2
        publish(entry(content = content, version = 2, files = newer))
        serve(content)
        val models = models()
        assertNull("not before the list was asked for", models.update(models.of("he").single()))
        models.check()
        assertEquals(content.size.toLong(), models.update(models.of("he").single()))
        return models
    }

    @Test
    fun `a model being updated is here when another one is removed`() {
        publish(entry(), entry(id = "newer-he"))
        serve()
        listed().run { of("he").forEach(::download) }
        serial = 2
        publish(entry(version = 2), entry(id = "newer-he"))
        val models = models { } // the download waits
        models.check()
        models.download(models.all.first { it.id == id })
        assertTrue((models.state(models.all.first { it.id == id }) as State.Downloading).isUpdate)
        models.remove(models.all.first { it.id == "newer-he" })
        removals.single()()
        assertFalse(File(root, "newer-he").exists())
        assertEquals("own recognition stays on", 0, emptied)
    }

    private fun version() = JSONObject(File(root, "$id/model.json").readText()).getInt("version")

    @Test
    fun `an installed model is updated, once the engine let go of the files it reads`() {
        val queue = ArrayList<Runnable>()
        withUpdate()
        val models = models { queue += it }
        val model = models.of("he").single()
        models.download(model)
        assertTrue((models.state(model) as State.Downloading).isUpdate)
        val work = Thread { queue.single().run() }.apply { start() }
        val until = System.nanoTime() + 30_000_000_000
        while (removals.isEmpty() && System.nanoTime() < until) Thread.sleep(5)
        assertEquals("the old one stays until then", 1, version())
        removals.single()()
        work.join(30_000)
        assertEquals(2, version())
        val now = models.of("he").single()
        assertEquals(State.Installed(), models.state(now))
        assertNull(models.update(now))
        assertEquals("the choice of the engine stays as it is", 1, installs)
        assertFalse(File(root, ".tmp").exists())
    }

    @Test
    fun `an update that breaks off or is stopped leaves the model as it was`() {
        val models = withUpdate()
        val model = models.of("he").single()
        server[url] = { HttpResponse(503, emptyMap(), ByteArray(0).inputStream()) }
        models.download(model)
        assertEquals(State.Installed(Problem.SERVER), models.state(models.of("he").single()))
        assertEquals(1, version())
        assertTrue("it can be tried again", models.update(model) != null)
        assertEquals(0, removals.size)
    }

    /** As Android leaves the folders when it ends the app between the two renames of an update. */
    private fun killedInUpdate() {
        val tmp = File(root, ".tmp").apply { mkdirs() }
        assertTrue(File(root, id).renameTo(File(tmp, "$id.old")))
        File(tmp, id).mkdirs()
        File(tmp, "$id/he.tzf").writeText("half")
    }

    @Test
    fun `a model whose update was killed between its renames is still installed, and is updated later`() {
        withUpdate()
        killedInUpdate()
        models().run {
            assertEquals(State.Installed(), state(of("he").single()))
            assertEquals(1, version())
            check()
            assertTrue("the update is still offered", update(of("he").single()) != null)
        }
        killedInUpdate()
        val queue = ArrayList<Runnable>()
        val models = models { queue += it }
        models.check()
        assertEquals(1, version())
        models.download(models.of("he").single())
        val work = Thread { queue.single().run() }.apply { start() }
        val until = System.nanoTime() + 30_000_000_000
        while (removals.isEmpty() && System.nanoTime() < until) Thread.sleep(5)
        removals.single()()
        work.join(30_000)
        assertEquals(2, version())
        assertFalse(File(root, ".tmp").exists())
    }

    @Test
    fun `the version before an update that was killed once it was in does not come back`() {
        withUpdate()
        File(root, id).copyRecursively(File(root, ".tmp/$id.old"))
        val models = models()
        val model = models.of("he").single()
        assertEquals(State.Installed(), models.state(model))
        models.remove(model)
        removals.single()()
        assertEquals(State.Absent(), models().run { state(of("he").single()) })
        assertFalse(File(root, id).exists())
    }

    @Test
    fun `while the list of models is read anew an installed one is never without its files' description`() {
        publish(entry(id = "newer-he"))
        serve()
        val models = listed()
        models.download(models.of("he").last())
        val described = object : java.util.concurrent.ConcurrentHashMap<String, Any>() {
            var removed = 0
            override fun remove(key: String): Any? = super.remove(key).also { if (it != null) removed++ }
        }
        val files = PhoneSpeechModels::class.java.getDeclaredField("files").apply { isAccessible = true }.get(models)
        ModelFiles::class.java.getDeclaredField("described").apply { isAccessible = true }.set(files, described)
        models.all // the description of this list
        models.check()
        models.all
        models.check()
        assertEquals(State.Installed(), models.state(models.of("he").last()))
        assertTrue("newer-he" in described.keys)
        assertEquals(0, described.removed)
    }

    @Test
    fun `a model in use is removed only once the engine let go of it`() {
        publish()
        serve()
        val models = listed()
        models.download(SpeechModel.HEBREW)
        val model = models.of("he").single()
        models.remove(model)
        assertEquals(State.Removing, models.state(model))
        assertTrue(File(root, "$id/he.tzf").exists())
        removals.single()()
        assertFalse(File(root, id).exists())
        assertEquals(State.Absent(), models.state(model))
    }

    @Test
    fun `a model the app does not know is offered, and an engine or a kind it does not know is skipped`() {
        publish(
            entry(id = "newer-he"),
            entry(id = "zipformer2-he", engine = "zipformer2"),
            JSONObject().put("kind", "voice-of-the-future").put("id", "x").put("anything", true),
        )
        val models = listed()
        val all = models.of("he").map { it.toString() }
        assertEquals(listOf("HEBREW", "newer-he"), all)
        assertEquals(zip.size.toLong(), models.offer(models.of("he").last()))
    }

    @Test
    fun `a model for a language the app has none for is asked for it, and after Remove the phone is`() {
        publish(entry(id = "tinyasr-de", language = "de"))
        serve()
        val app = ApplicationProvider.getApplicationContext<Context>()
        val models = listed()
        OwnVoice.use(models)
        VoicePrefs(app).ownEngine = true
        try {
            val own = OwnVoice.service(app, FakeSpeechService(), { Hints() })
            val before = own.setup
            assertFalse(own.available(SpeechSource.ON_DEVICE))
            val model = models.of("de").single()
            models.download(model)
            assertTrue(own.available(SpeechSource.ON_DEVICE))
            assertEquals(Recognizer.Own, own.recognizer(SpeechSource.ON_DEVICE, "de-DE"))
            val installed = own.setup
            assertFalse("voice typing asks again", before == installed)
            models.remove(model)
            removals.single()()
            assertFalse(own.available(SpeechSource.ON_DEVICE))
            assertFalse(own.recognizer(SpeechSource.ON_DEVICE, "de-DE") == Recognizer.Own)
            assertFalse("voice typing asks again", installed == own.setup)
        } finally {
            OwnVoice.use(null)
            VoicePrefs(app).ownEngine = false
        }
    }

    @Test
    fun `a waiting download leaves the queue at once when it is cancelled, and can be asked for again`() {
        publish(entry(), entry(id = "newer-he"))
        serve()
        val queue = ArrayList<Runnable>()
        val models = models { queue += it }.also { it.check() }
        val waiting = models.of("he").last()
        models.download(SpeechModel.HEBREW)
        models.download(waiting)
        var told = 0
        models.listener = { told++ }
        models.cancel(waiting)
        assertEquals(State.Absent(), models.state(waiting))
        assertEquals(1, told)
        models.download(waiting)
        assertEquals(State.Downloading(0, zip.size.toLong()), models.state(waiting))
        requests.clear()
        queue[0].run()
        queue[1].run()
        assertEquals("the cancelled one does nothing", State.Downloading(0, zip.size.toLong()), models.state(waiting))
        queue[2].run()
        assertEquals(listOf(url, url), requests.map { it.url })
        assertEquals(List(2) { State.Installed() }, models.of("he").map(models::state))
    }

    @Test
    fun `speech entries leave the language packs of a catalogue as they are`() {
        val language = JSONObject().put("kind", "language").put("id", "de").put("version", 1).put("minFormat", 1)
            .put("name", "Deutsch").put("englishName", "German").put("size", 10).put("sha256", "0".repeat(64))
            .put("urls", JSONArray(listOf(url)))
        val bytes = catalog(language, entry())
        val result = PackCatalog.read(bytes.inputStream(), TestCatalog.sign(bytes).inputStream(), 0, listOf(TestCatalog.publicKey))
        val read = (result as CatalogResult.Ok).catalog
        assertEquals(listOf("de"), read.languages.map { it.id })
        assertEquals(listOf(id), read.speech.map { it.id })
    }
}
