package com.github.dm17ryk.smartaikeyboard.packs

import com.github.dm17ryk.smartaikeyboard.engine.LanguageEntry
import com.github.dm17ryk.smartaikeyboard.engine.pack.CatalogEntry
import com.github.dm17ryk.smartaikeyboard.engine.pack.CatalogResult
import com.github.dm17ryk.smartaikeyboard.engine.pack.LanguageManifest
import com.github.dm17ryk.smartaikeyboard.engine.pack.PackCatalog
import com.github.dm17ryk.smartaikeyboard.engine.pack.PackSource
import com.github.dm17ryk.smartaikeyboard.engine.pack.TestCatalog
import com.github.dm17ryk.smartaikeyboard.llm.catalog.HttpClient
import com.github.dm17ryk.smartaikeyboard.llm.catalog.HttpRequest
import com.github.dm17ryk.smartaikeyboard.llm.catalog.HttpResponse
import com.github.dm17ryk.smartaikeyboard.llm.download.NetworkRule
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.security.MessageDigest
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.concurrent.thread

/** Download, install and removal of language packs (#945), over a fake network. */
class PackStoreTest {

    @get:Rule
    val temp = TemporaryFolder()

    private val address = "https://packs.example/v1/catalog.json"
    private lateinit var dir: File

    /** What each address answers; one that is not here gives no answer. */
    private val server = HashMap<String, () -> HttpResponse>()
    private val requests = ArrayList<HttpRequest>()
    private val reports = ArrayList<String>()
    private var decision = NetworkRule.Decision.GO
    private var free = 1L shl 40

    @Before
    fun setUp() {
        dir = File(temp.root, "langpacks")
    }

    private val client = HttpClient { request ->
        synchronized(requests) { requests += request }
        server[request.url]?.invoke() ?: throw IOException("no answer")
    }

    /** The packs whose words were to be compiled (#993). */
    private val prepared = ArrayList<PackSource>()

    /** What happens while they are compiled. */
    private var compiling: (cancelled: () -> Boolean) -> Unit = {}

    /** The versions the keyboard has no keys for. */
    private val withoutKeys = HashSet<Int>()

    /** A store as after a start of the app: it knows nothing but the folder. */
    private fun store(at: String = address, spare: String = "") = PackStore(
        dir, client, at, { decision }, { free }, { reports += it },
        readCatalog = { catalog, signature, last -> PackCatalog.read(catalog, signature, last, listOf(TestCatalog.publicKey)) },
        canType = { it.manifest.version !in withoutKeys },
        prepare = { pack, cancelled -> prepared += pack; compiling(cancelled) },
        spareAddress = spare,
    )

    private fun serve(url: String, body: ByteArray, code: Int = 200) {
        server[url] = { HttpResponse(code, emptyMap(), body.inputStream()) }
    }

    private fun sha(bytes: ByteArray) = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    private fun zip(files: Map<String, ByteArray>): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { z ->
            for ((name, bytes) in files) {
                z.putNextEntry(ZipEntry(name))
                z.write(bytes)
                z.closeEntry()
            }
        }
        return out.toByteArray()
    }

    private val words = "der\t5\n".toByteArray()

    /** A pack's files, its manifest first; [listed] are what the manifest says of them. */
    private fun files(
        id: String = "de", version: Int = 1, format: Int = 1, files: Map<String, ByteArray> = mapOf("words.tsv" to words),
        listed: Map<String, ByteArray> = files,
    ): Map<String, ByteArray> {
        val list = listed.entries.joinToString { (name, bytes) -> """"$name": {"sha256": "${sha(bytes)}", "bytes": ${bytes.size}}""" }
        val manifest = """{"format": $format, "kind": "language", "id": "$id", "version": $version, "name": "N", "englishName": "E",
            "layouts": ["qwertz"], "files": {$list}}"""
        return mapOf("manifest.json" to manifest.toByteArray()) + files
    }

    /** Puts [zip] on the server and gives its catalogue entry. */
    private fun offer(zip: ByteArray, id: String = "de", version: Int = 1, minFormat: Int = 1): CatalogEntry {
        val url = "https://packs.example/v1/lang-$id-$version.zip"
        serve(url, zip)
        return CatalogEntry(id, version, minFormat, "N", "E", zip.size.toLong(), sha(zip), listOf(url))
    }

    private fun offer(id: String = "de", version: Int = 1, words: ByteArray = this.words) =
        offer(zip(files(id, version, files = mapOf("words.tsv" to words))), id, version)

    private fun assertFailed(failure: PackFailure, answer: InstallAnswer, missing: Long = 0) {
        assertEquals(InstallAnswer.Failed(failure, missing), answer)
        assertFalse("work left behind", File(dir, ".tmp").exists())
    }

    private fun versions(store: PackStore) = store.installed().map { "${it.id} ${it.manifest.version}" }

    private fun onDisk(id: String) = File(dir, id).list().orEmpty().sorted()

    private fun catalog(serial: Int): ByteArray = """{"format": 1, "serial": $serial, "packs": []}""".toByteArray()

    private fun serveCatalog(bytes: ByteArray, signature: ByteArray = TestCatalog.sign(bytes), at: String = address) {
        serve(at, bytes)
        serve("$at.sig", signature)
    }

    // --- off ---

    @Test
    fun `without an address nothing is requested and nothing is written`() {
        val entry = offer()
        val store = store(at = "")
        assertEquals(CatalogAnswer.Off, store.fetchCatalog())
        assertEquals(InstallAnswer.Off, store.install(entry))
        assertEquals(emptyList<String>(), versions(store))
        assertEquals(emptyList<HttpRequest>(), requests)
        assertFalse(dir.exists())
    }

    @Test
    fun `the addresses are the ones the privacy policy names`() {
        // Whoever changes one: see the comment there.
        assertEquals("https://packs.typegrain-sw.com/catalog.json", LanguagePacks.CATALOG_ADDRESS)
        assertEquals("https://github.com/TypeGrain-SW/SmartAIKeyboard/releases/download/language-packs/catalog.json", LanguagePacks.SPARE_CATALOG_ADDRESS)
    }

    // --- the spare address (#1040) ---

    private val spare = "https://spare.example/catalog.json"
    private fun asked() = requests.map { it.url }.also { requests.clear() }

    @Test
    fun `the spare address is asked for both files, only when the main one does not answer`() {
        serveCatalog(catalog(8), at = spare)
        val fromSpare = listOf("$spare.sig", spare)
        assertEquals(8L, (store(spare = spare).fetchCatalog() as CatalogAnswer.Ok).catalog.serial)
        assertEquals(listOf("$address.sig") + fromSpare, asked())

        serveCatalog(catalog(7)) // the signature comes, the catalogue does not: never one file from each
        for (down in listOf<() -> HttpResponse>({ throw IOException("lost") }, { HttpResponse(521, emptyMap(), ByteArray(0).inputStream()) })) {
            server[address] = down
            assertEquals(8L, (store(spare = spare).fetchCatalog() as CatalogAnswer.Ok).catalog.serial)
            assertEquals(listOf("$address.sig", address) + fromSpare, asked())
        }

        serveCatalog(catalog(9))
        assertEquals(9L, (store(spare = spare).fetchCatalog() as CatalogAnswer.Ok).catalog.serial)
        serve(address, ByteArray(0), code = 404)
        assertEquals(CatalogAnswer.Failed(PackFailure.SERVER), store(spare = spare).fetchCatalog())
        serveCatalog(catalog(10), signature = TestCatalog.sign(catalog(9))) // the moment between the two uploads
        assertEquals(CatalogAnswer.Refused(CatalogResult.BadSignature), store(spare = spare).fetchCatalog())
        assertEquals(List(3) { listOf("$address.sig", address) }.flatten(), asked())
    }

    @Test
    fun `the spare address passes the same checks`() {
        serveCatalog(catalog(5))
        store(spare = spare).fetchCatalog()
        server.clear()
        assertEquals(CatalogAnswer.Failed(PackFailure.NETWORK), store(spare = spare).fetchCatalog())
        serveCatalog(catalog(6), signature = TestCatalog.sign(catalog(5)), at = spare)
        assertEquals(CatalogAnswer.Refused(CatalogResult.BadSignature), store(spare = spare).fetchCatalog())
        serveCatalog(catalog(4), at = spare)
        assertEquals(CatalogAnswer.Refused(CatalogResult.Old(4, 5)), store(spare = spare).fetchCatalog())
        serveCatalog(catalog(6), at = spare)
        assertTrue(store(spare = spare).fetchCatalog() is CatalogAnswer.Ok)
        assertEquals("6", File(dir, "serial").readText().trim())
    }

    // --- the catalogue ---

    @Test
    fun `a request is the plain address and nothing else`() {
        serveCatalog(TestCatalog.bytes)
        val entry = offer()
        val store = store()
        assertTrue(store.fetchCatalog() is CatalogAnswer.Ok)
        assertTrue(store.install(entry) is InstallAnswer.Installed)
        assertEquals(listOf("$address.sig", address, entry.urls.single()).map { HttpRequest(it) }, requests)
        for (request in requests) {
            assertEquals(emptyMap<String, String>(), request.headers)
            assertEquals("GET", request.method)
        }
    }

    @Test
    fun `the serial of a good catalogue is kept over a start, and an older one is refused`() {
        serveCatalog(catalog(7))
        assertEquals(7L, (store().fetchCatalog() as CatalogAnswer.Ok).catalog.serial)
        serveCatalog(catalog(6))
        assertEquals(CatalogAnswer.Refused(CatalogResult.Old(6, 7)), store().fetchCatalog())
        serveCatalog(catalog(7))
        assertTrue(store().fetchCatalog() is CatalogAnswer.Ok)
        serveCatalog(catalog(8))
        assertTrue(store().fetchCatalog() is CatalogAnswer.Ok)
        serveCatalog(catalog(7))
        assertEquals(CatalogAnswer.Refused(CatalogResult.Old(7, 8)), store().fetchCatalog())
    }

    @Test
    fun `a catalogue that is refused leaves the serial as it was`() {
        serveCatalog(catalog(5))
        store().fetchCatalog()
        serveCatalog(catalog(9), signature = TestCatalog.sign(catalog(8)))
        assertEquals(CatalogAnswer.Refused(CatalogResult.BadSignature), store().fetchCatalog())
        serveCatalog("""{"format": 1, "serial": 9, "packs": [{}]}""".toByteArray())
        assertTrue((store().fetchCatalog() as CatalogAnswer.Refused).why is CatalogResult.Broken)
        serveCatalog("""{"format": 2, "serial": 9}""".toByteArray())
        assertEquals(CatalogAnswer.Refused(CatalogResult.TooNew(2)), store().fetchCatalog())
        serveCatalog(catalog(6))
        assertTrue(store().fetchCatalog() is CatalogAnswer.Ok)
    }

    @Test
    fun `a serial that cannot be kept gives no catalogue, a damaged one counts as none`() {
        serveCatalog(catalog(5))
        dir.writeText("a file where the folder should be")
        assertEquals(CatalogAnswer.Failed(PackFailure.STORAGE), store().fetchCatalog())
        dir.delete()
        dir.mkdirs()
        File(dir, "serial").writeText("?")
        assertTrue(store().fetchCatalog() is CatalogAnswer.Ok)
        assertEquals("5", File(dir, "serial").readText().trim())
    }

    @Test
    fun `no answer, an error page and an endless file are failures`() {
        assertEquals(CatalogAnswer.Failed(PackFailure.NETWORK), store().fetchCatalog())
        serveCatalog(catalog(1))
        serve("$address.sig", ByteArray(0), code = 404)
        assertEquals(CatalogAnswer.Failed(PackFailure.SERVER), store().fetchCatalog())
        serveCatalog(catalog(1))
        val endless = Endless()
        server[address] = { HttpResponse(200, emptyMap(), endless) }
        assertEquals(CatalogAnswer.Failed(PackFailure.SERVER), store().fetchCatalog())
        assertTrue("${endless.read}", endless.read < PackCatalog.MAX_BYTES + 100_000)
    }

    private class Endless : InputStream() {
        var read = 0L
        override fun read(): Int = 0.also { read++ }
        override fun read(b: ByteArray, off: Int, len: Int): Int = len.also { read += len }
    }

    // --- install ---

    @Test
    fun `a pack is downloaded, installed, found again after a start, and read`() {
        val layout = "<keyboard/>".toByteArray()
        val entry = offer(zip(files(files = mapOf("words.tsv" to words, "layouts/qwertz.xml" to layout))))
        val store = store()
        assertEquals(emptyList<String>(), versions(store))
        val steps = ArrayList<Long>()
        val pack = (store.install(entry, steps::add) as InstallAnswer.Installed).pack
        assertEquals(entry.size, steps.last())
        for (found in listOf(pack, store.installed().single(), store().installed().single())) {
            assertEquals("de", found.id)
            assertEquals("der\t5", found.open(LanguageEntry.WORDS)!!.use { it.readLine() })
            assertNull(found.open(LanguageEntry.NAMES))
            assertEquals("<keyboard/>", found.openLayout("qwertz")!!.use { it.readBytes().decodeToString() })
        }
        assertFalse(File(dir, ".tmp").exists())
        assertEquals(emptyList<String>(), reports)
    }

    @Test
    fun `a version that is there already is not requested again, nor an older one`() {
        store().install(offer(version = 2))
        requests.clear()
        val store = store()
        for (version in listOf(1, 2)) {
            assertEquals(2, (store.install(offer(version = version)) as InstallAnswer.AlreadyThere).pack.manifest.version)
        }
        assertEquals(emptyList<HttpRequest>(), requests)
    }

    @Test
    fun `an update keeps the old files until the next start`() {
        val store = store()
        val old = (store.install(offer(version = 1)) as InstallAnswer.Installed).pack
        assertTrue(store.install(offer(version = 2, words = "die\t6\n".toByteArray())) is InstallAnswer.Installed)
        assertEquals(listOf("de 2"), versions(store))
        assertNotNull(old.open(LanguageEntry.WORDS)?.use { it.readLine() }) // the keyboard may be reading it
        assertEquals(listOf("1", "2"), onDisk("de"))
        assertEquals(listOf("de 2"), versions(store()))
        assertEquals(listOf("2"), onDisk("de"))
    }

    @Test
    fun `an update without a layout the keyboard can use never replaces a version that has one`() {
        store().install(offer(version = 1))
        withoutKeys += 2
        assertFailed(PackFailure.BROKEN, store().install(offer(version = 2)))
        assertEquals(listOf("1"), onDisk("de"))
        assertEquals(listOf("de 1"), versions(store()))

        // It was fine for the app that installed it, and is not for this one.
        withoutKeys.clear()
        val store = store()
        store.install(offer(version = 2))
        withoutKeys += 2
        assertEquals(listOf("de 1"), versions(store()))
        assertEquals(listOf("1", "2"), onDisk("de"))
    }

    @Test
    fun `an update that fails leaves the old pack`() {
        store().install(offer(version = 1))
        val entry = offer(version = 2)
        serve(entry.urls.single(), ByteArray(10), code = 503)
        val store = store()
        assertFailed(PackFailure.SERVER, store.install(entry))
        assertEquals(listOf("de 1"), versions(store))
        assertEquals(listOf("de 1"), versions(store()))
    }

    @Test
    fun `the network rule and a pack for a newer app are asked before any request`() {
        decision = NetworkRule.Decision.entries.first { it != NetworkRule.Decision.GO }
        assertEquals(InstallAnswer.Waiting(decision), store().install(offer()))
        decision = NetworkRule.Decision.GO
        assertEquals(InstallAnswer.TooNew, store().install(offer().copy(minFormat = LanguageManifest.FORMAT + 1)))
        assertEquals(emptyList<HttpRequest>(), requests)
    }

    @Test
    fun `Wi-Fi that goes away in the download stops it, before another address or block`() {
        val wait = NetworkRule.Decision.entries.first { it != NetworkRule.Decision.GO }
        val good = zip(files())
        val entry = offer(good).copy(urls = listOf("https://down.example/a.zip", "https://packs.example/v1/lang-de-1.zip"))
        server["https://down.example/a.zip"] = { decision = wait; throw IOException("lost") }
        assertEquals(InstallAnswer.Waiting(wait), store().install(entry))
        assertEquals(listOf("https://down.example/a.zip"), requests.map { it.url })

        decision = NetworkRule.Decision.GO
        val body = Endless()
        server["https://down.example/a.zip"] = { decision = wait; HttpResponse(200, emptyMap(), body) }
        assertEquals(InstallAnswer.Waiting(wait), store().install(entry))
        assertEquals(0L, body.read)
        assertFalse(File(dir, ".tmp").exists())

        decision = NetworkRule.Decision.GO
        server -= "https://down.example/a.zip"
        assertTrue(store().install(entry) is InstallAnswer.Installed)
    }

    @Test
    fun `a file that is not the listed one is never opened`() {
        val good = zip(files())
        val entry = offer(good)
        val url = entry.urls.single()
        serve(url, good.copyOf().also { it[good.size / 2]++ })
        assertFailed(PackFailure.WRONG_FILE, store().install(entry))
        serve(url, good + 1)
        assertFailed(PackFailure.WRONG_FILE, store().install(entry))
        serve(url, good.copyOf(good.size - 1)) // a connection that ends early
        assertFailed(PackFailure.NETWORK, store().install(entry))
        val endless = Endless()
        server[url] = { HttpResponse(200, emptyMap(), endless) }
        assertFailed(PackFailure.WRONG_FILE, store().install(entry))
        assertEquals(entry.size + 1, endless.read)
        assertEquals(emptyList<String>(), versions(store()))
    }

    @Test
    fun `the next address is tried when one fails`() {
        val good = zip(files())
        val entry = offer(good).copy(urls = listOf("https://down.example/a.zip", "https://bad.example/a.zip", "https://packs.example/v1/lang-de-1.zip"))
        serve("https://bad.example/a.zip", "sorry".toByteArray(), code = 500)
        assertTrue(store().install(entry) is InstallAnswer.Installed)
        assertEquals(entry.urls, requests.map { it.url })
    }

    @Test
    fun `the right file that is no pack of this language and version is refused`() {
        val dex = "dex".toByteArray()
        val bad = listOf(
            "not a zip".toByteArray(),
            zip(emptyMap()),
            zip(files() - "manifest.json"),
            zip(files(id = "fr")),
            zip(files(version = 2)),
            zip(files(format = LanguageManifest.FORMAT + 1)),
            zip(files() - "words.tsv"),
            zip(files(files = mapOf("words.tsv" to "other".toByteArray()), listed = mapOf("words.tsv" to words))),
            zip(files(files = mapOf("words.tsv" to words + words), listed = mapOf("words.tsv" to words))),
            // Code, and names that lead out of the folder: listed or not.
            zip(files() + ("classes.dex" to dex)),
            zip(files() + ("lib/arm64-v8a/libx.so" to dex)),
            zip(files() + ("../../evil" to dex)),
            zip(files(files = mapOf("classes.dex" to dex))),
            zip(files(files = mapOf("../../evil" to dex))),
            zip(mapOf("manifest.json" to ByteArray(LanguageManifest.MAX_BYTES + 1))),
        )
        bad.forEachIndexed { i, zip ->
            assertEquals("$i", InstallAnswer.Failed(PackFailure.BROKEN), store().install(offer(zip)))
        }
        assertEquals(emptyList<String>(), versions(store()))
        assertEquals(listOf("langpacks"), temp.root.list().orEmpty().toList())
        assertEquals(emptyList<String>(), dir.list().orEmpty().toList())
        assertEquals(bad.size, reports.size)
    }

    @Test
    fun `the words are compiled once a pack has its place, and only then`() {
        assertTrue(store().install(offer()) is InstallAnswer.Installed)
        assertEquals(listOf(File(dir, "de/1")), prepared.map { it.dir })
        store().install(offer())
        withoutKeys += 2
        store().install(offer(version = 2))
        assertEquals(1, prepared.size)
        // They go with the pack.
        prepared.single().compiled.writeText("compiled")
        assertTrue(store().remove("de"))
        assertFalse(prepared.single().compiled.exists())
    }

    @Test
    fun `a full disk is said before the download, and before the unpacking`() {
        val large = ByteArray(1_000_000) // packs to almost nothing
        val entry = offer(zip(files(files = mapOf("words.tsv" to large))))
        free = PackStore.SPARE_BYTES + entry.size - 7
        assertFailed(PackFailure.STORAGE, store().install(entry), missing = 7)
        assertEquals(emptyList<HttpRequest>(), requests)
        // The words are compiled on the phone as well (#993).
        val room = large.size + PackLexicons.diskRoom(large.size.toLong())
        free = PackStore.SPARE_BYTES + room - 1
        assertFailed(PackFailure.STORAGE, store().install(entry), missing = 1)
        assertEquals(1, requests.size)
        assertEquals(emptyList<String>(), versions(store()))
        free = PackStore.SPARE_BYTES + room
        assertTrue(store().install(entry) is InstallAnswer.Installed)
    }

    @Test
    fun `a folder that cannot be written is a failure, not a crash`() {
        val entry = offer()
        dir.writeText("a file where the folder should be")
        assertEquals(InstallAnswer.Failed(PackFailure.STORAGE), store().install(entry))
        assertEquals(emptyList<String>(), versions(store()))
    }

    @Test
    fun `a cancelled download leaves nothing`() {
        val entry = offer()
        var asked = 0
        assertFailed(PackFailure.CANCELLED, store().install(entry, cancelled = { asked++ > 0 }))
        assertEquals(emptyList<String>(), versions(store()))
    }

    @Test
    fun `cancelled while the words are compiled, a new pack goes again`() {
        val store = store()
        var cancel = false
        compiling = { cancelled ->
            assertFalse(cancelled())
            cancel = true
            assertTrue("the compiler is told", cancelled())
        }
        assertFailed(PackFailure.CANCELLED, store.install(offer(), cancelled = { cancel }))
        assertEquals(1, prepared.size)
        assertEquals(emptyList<String>(), versions(store))
        assertFalse(File(dir, "de").exists())
        assertEquals(emptyList<String>(), versions(store()))

        cancel = false
        compiling = {}
        assertTrue(store.install(offer(), cancelled = { cancel }) is InstallAnswer.Installed)
        assertEquals(listOf("de 1"), versions(store))
    }

    @Test
    fun `an update cancelled while its words are compiled leaves the version before it, in use all the time`() {
        val store = store()
        store.install(offer(version = 1))
        val before = store.installed().single()
        before.compiled.writeText("compiled")
        var cancel = false
        compiling = {
            assertEquals("not before its words are there", listOf("de 1"), versions(store))
            cancel = true
        }
        assertFailed(PackFailure.CANCELLED, store.install(offer(version = 2), cancelled = { cancel }))
        assertEquals(before.stamp, store.installed().single().stamp)
        assertEquals("compiled", before.compiled.readText())
        assertEquals(listOf("1"), onDisk("de"))
        assertEquals(listOf("de 1"), versions(store()))
    }

    @Test
    fun `an install taken back leaves what was there before it`() {
        val store = store()
        store.install(offer("fr"))
        val first = (store.install(offer(version = 1)) as InstallAnswer.Installed).pack
        val second = (store.install(offer(version = 2)) as InstallAnswer.Installed).pack
        assertEquals(listOf("de 2", "fr 1"), versions(store))
        assertTrue(store.undo(second))
        assertEquals(listOf("de 1", "fr 1"), versions(store))
        assertTrue(store.undo(first))
        assertEquals(listOf("fr 1"), versions(store))
        assertFalse(File(dir, "de").exists())
        assertFalse(File(dir, ".tmp").exists())
    }

    // --- what is found at the start ---

    private class Killed : Error()

    /** The process ends while the words of the pack are compiled, perhaps with a Cancel that it only kept in memory. */
    private fun killedWhileCompiling(store: PackStore, entry: CatalogEntry) {
        compiling = { throw Killed() }
        assertThrows(Killed::class.java) { store.install(entry) }
        compiling = {}
    }

    @Test
    fun `a version that was not finished is removed at the next start, and the old one stays (#1032)`() {
        val store = store()
        store.install(offer(version = 1))
        killedWhileCompiling(store, offer(version = 2))
        killedWhileCompiling(store, offer("fr"))
        assertEquals(listOf("de 1"), versions(store()))
        assertEquals(listOf("1"), onDisk("de"))
        assertFalse(File(dir, "fr").exists())
        assertTrue(store().install(offer(version = 2)) is InstallAnswer.Installed)
        assertEquals(listOf("de 2"), versions(store()))
    }

    @Test
    fun `what a killed process left is cleaned and never taken for a pack`() {
        store().install(offer())
        for (name in listOf(".tmp/pack/manifest.json", ".tmp/pack.zip")) {
            File(dir, name).run { parentFile!!.mkdirs(); writeText("half") }
        }
        File(dir, "fr").mkdirs() // killed just before the rename
        assertEquals(listOf("de 1"), versions(store()))
        assertFalse(File(dir, ".tmp").exists())
        assertTrue(store().install(offer("fr")) is InstallAnswer.Installed)
        assertEquals(listOf("de 1", "fr 1"), versions(store()))
    }

    @Test
    fun `a pack with a file lost or cut is left out and can be installed again`() {
        for (damage in listOf<(File) -> Unit>({ it.delete() }, { it.writeText("d") }, { File(it.parentFile, "manifest.json").writeText("{") })) {
            store().install(offer())
            damage(File(dir, "de/1/words.tsv"))
            reports.clear()
            val store = store()
            assertEquals(emptyList<String>(), versions(store))
            assertEquals(1, reports.size)
            assertTrue(store.install(offer()) is InstallAnswer.Installed)
            assertEquals(listOf("de 1"), versions(store()))
        }
    }

    @Test
    fun `a damaged update gives way to the version before it`() {
        val store = store()
        store.install(offer(version = 1))
        store.install(offer(version = 2))
        File(dir, "de/2/words.tsv").delete()
        assertEquals(listOf("de 1"), versions(store()))
    }

    @Test
    fun `a downgraded app leaves the pack of the newer one, and uses what it can`() {
        store().install(offer(version = 1))
        // As a newer app installed it.
        File(dir, "de/2").mkdirs()
        val newer = files(version = 2, format = LanguageManifest.FORMAT + 1)
        for ((name, bytes) in newer) File(dir, "de/2/$name").writeBytes(bytes)
        assertEquals(listOf("de 1"), versions(store()))
        File(dir, "de/1").deleteRecursively()
        assertEquals(emptyList<String>(), versions(store()))
        assertEquals(listOf("2"), onDisk("de")) // it works again after the update
    }

    @Test
    fun `folders that are no packs are passed over`() {
        store().install(offer())
        for (name in listOf("xyzw/1", "iw/1", "de/01", "de/-1", "de/99999999999", "de/x")) File(dir, name).mkdirs()
        File(dir, "nl").writeText("a file")
        File(dir, "de/3").mkdirs()
        for ((name, bytes) in files(version = 2)) File(dir, "de/3/$name").writeBytes(bytes) // says another version than its folder
        assertEquals(listOf("de 1"), versions(store()))
    }

    @Test
    fun `looking for the packs does not wait for a download, nor disturb it`() {
        val entry = offer()
        val body = zip(files())
        val reading = CountDownLatch(1)
        val goOn = CountDownLatch(1)
        server[entry.urls.single()] = {
            reading.countDown()
            assertTrue(goOn.await(20, TimeUnit.SECONDS))
            HttpResponse(200, emptyMap(), body.inputStream())
        }
        val store = store()
        var answer: InstallAnswer? = null
        val installer = thread { answer = store.install(entry) }
        assertTrue(reading.await(20, TimeUnit.SECONDS))
        assertEquals(emptyList<String>(), versions(store))
        goOn.countDown()
        installer.join(20_000)
        assertTrue("$answer", answer is InstallAnswer.Installed)
        assertEquals(listOf("de 1"), versions(store))
    }

    // --- remove ---

    @Test
    fun `a removed pack is gone, with every version, and the others stay`() {
        val store = store()
        store.install(offer(version = 1))
        store.install(offer(version = 2))
        store.install(offer("fr"))
        assertTrue(store.remove("de"))
        assertEquals(listOf("fr 1"), versions(store))
        assertEquals(listOf("fr 1"), versions(store()))
        assertEquals(listOf("fr"), dir.list().orEmpty().toList())
        assertTrue(store.remove("de")) // nothing to do
        assertTrue(store.install(offer(version = 1)) is InstallAnswer.Installed)
    }

    @Test
    fun `only a language's own folder can be removed`() {
        store().install(offer())
        File(dir, "serial").writeText("7")
        for (id in listOf("", ".", "..", "../langpacks", "serial", "de/1", ".tmp")) assertFalse(id, store().remove(id))
        assertEquals(listOf("de 1"), versions(store()))
        assertTrue(File(dir, "serial").exists())
    }
}
