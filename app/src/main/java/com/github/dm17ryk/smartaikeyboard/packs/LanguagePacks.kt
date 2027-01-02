package com.github.dm17ryk.smartaikeyboard.packs

import android.annotation.SuppressLint
import android.content.Context
import androidx.annotation.VisibleForTesting
import com.github.dm17ryk.smartaikeyboard.debug.DebugLog
import com.github.dm17ryk.smartaikeyboard.engine.WordMarks
import com.github.dm17ryk.smartaikeyboard.ime.KeyboardLanguages
import com.github.dm17ryk.smartaikeyboard.ime.heapHeadroom
import com.github.dm17ryk.smartaikeyboard.ime.installStamp
import com.github.dm17ryk.smartaikeyboard.llm.catalog.HttpClient
import com.github.dm17ryk.smartaikeyboard.llm.catalog.Https
import com.github.dm17ryk.smartaikeyboard.llm.catalog.HttpsClient
import com.github.dm17ryk.smartaikeyboard.llm.download.DownloadPrefs
import java.io.File

/** The app's one [PackStore] (#945). Packs are data only (word lists, rules, layouts), never code. */
object LanguagePacks {
    /**
     * Where the signed catalogue is: an https address of catalog.json, with catalog.json.sig beside it.
     *
     * The owner's Cloudflare R2 bucket (#1040); tools/packs/README.md says how packs get there. Were it empty, no
     * catalogue and no pack would ever be requested ([CatalogAnswer.Off], [InstallAnswer.Off]). Another
     * address also needs row N17 of docs/legal/data-inventory.md and the privacy policy brought up to date.
     */
    const val CATALOG_ADDRESS = "https://packs.typegrain-sw.com/catalog.json"

    /** The files of the GitHub Release that holds the same catalogue and packs, for when the main address does not answer. */
    private const val SPARE_FOLDER = "https://github.com/TypeGrain-SW/SmartAIKeyboard/releases/download/language-packs/"
    const val SPARE_CATALOG_ADDRESS = SPARE_FOLDER + "catalog.json"

    /** GitHub sends every download of a release on to its storage: the one redirect to another host that is followed. */
    internal val SPARE_REDIRECT = Https.Redirect(SPARE_FOLDER, "release-assets.githubusercontent.com")

    /** The packs' folder in no_backup: never in a backup or on another phone, which downloads its own. */
    private const val DIR = "langpacks"

    @Volatile private var store: PackStore? = null

    fun store(context: Context): PackStore = store ?: synchronized(this) {
        store ?: newStore(context).also { store = it }
    }

    /** The app's store over [client]; tests give one that reaches no network. */
    @VisibleForTesting
    @SuppressLint("UsableSpace") // what this app can really write now, without asking the system to clear caches
    internal fun newStore(
        context: Context,
        client: HttpClient = HttpsClient(sameHostOnly = true, exception = SPARE_REDIRECT),
    ): PackStore = context.applicationContext.let { app ->
        PackStore(
            dir = File(app.noBackupFilesDir, DIR),
            client = client,
            catalogAddress = CATALOG_ADDRESS,
            spareAddress = SPARE_CATALOG_ADDRESS,
            network = { DownloadPrefs.decide(app) },
            freeBytes = { app.noBackupFilesDir.usableSpace },
            // Not a field LogMask leaves whole: the text may quote what a broken pack says.
            report = ::report,
            changed = { packs -> WordMarks.use(packs.map { it.rules }) },
            canType = { KeyboardLanguages(app).canType(it) },
            prepare = { pack, cancelled -> lexicons(app).prepare(pack, cancelled) },
        )
    }

    /** The compiled words of the packs (#993); [freeHeap]: how many bytes the heap can still grow by. */
    internal fun lexicons(context: Context, freeHeap: () -> Long = ::heapHeadroom): PackLexicons =
        PackLexicons(installStamp(context), freeHeap, report = ::report)

    private fun report(detail: String) = DebugLog.event("language_pack", "detail" to detail)

    /** Forgets the store (tests: each has its own folder). */
    @VisibleForTesting
    fun reset() {
        store = null
        WordMarks.use(emptyList())
    }
}
