package com.github.dm17ryk.smartaikeyboard.packs

import com.github.dm17ryk.smartaikeyboard.engine.pack.CatalogResult
import com.github.dm17ryk.smartaikeyboard.engine.pack.PackCatalog
import com.github.dm17ryk.smartaikeyboard.engine.pack.TestCatalog
import com.github.dm17ryk.smartaikeyboard.llm.catalog.HttpClient
import com.github.dm17ryk.smartaikeyboard.llm.catalog.HttpRequest
import com.github.dm17ryk.smartaikeyboard.llm.catalog.HttpResponse
import com.github.dm17ryk.smartaikeyboard.llm.download.NetworkRule
import com.github.dm17ryk.smartaikeyboard.voice.own.ModelFiles
import com.github.dm17ryk.smartaikeyboard.voice.own.OwnSpeech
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
    private fun models() = PhoneSpeechModels(
        root, ModelFiles(), { null }, { OwnSpeech.Memory(total = 7_400, free = 3_000) }, { removals += it }, { it() },
        store = SpeechStore(
            root,
            PackStore(
                File(temp.root, "langpacks"), client, address, { decision }, { free },
                readCatalog = { catalog, signature, last -> PackCatalog.read(catalog, signature, last, listOf(TestCatalog.publicKey)) },
            ),
        ),
        online = true,
        installed = { installs++ },
        downloads = Executor { it.run() },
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

    private fun entry(id: String = this.id, engine: String = "tinyasr", content: ByteArray = zip): JSONObject {
        val listed = JSONObject()
        files.forEach { (name, bytes) -> listed.put(name, JSONObject().put("bytes", bytes.size).put("sha256", sha(bytes))) }
        return JSONObject()
            .put("kind", "speech").put("id", id).put("version", 1).put("engine", engine)
            .put("languages", JSONArray(listOf("he"))).put("name", "TinyASR Hebrew").put("license", "Apache-2.0")
            .put("author", "The TinyASR authors").put("memoryMb", 125).put("phoneMb", 1500)
            .put("live", true).put("punctuation", false).put("sparing", true)
            .put("size", content.size).put("sha256", sha(content)).put("urls", JSONArray(listOf(url))).put("files", listed)
    }

    private fun catalog(vararg entries: JSONObject) =
        JSONObject().put("format", 1).put("serial", 1).put("packs", JSONArray(entries.toList())).toString().toByteArray()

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
        assertEquals(State.Absent(Problem.NETWORK, partial = true), models.state(SpeechModel.HEBREW))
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
            assertEquals(State.Absent(Problem.SERVER, partial = true), models.state(SpeechModel.HEBREW))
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
        assertEquals(State.Absent(Problem.NO_SPACE), models.state(SpeechModel.HEBREW))
        assertEquals(emptyList<HttpRequest>(), requests)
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
        assertEquals(State.Absent(Problem.WIFI, partial = true), models.state(SpeechModel.HEBREW))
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
