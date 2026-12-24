package com.github.dm17ryk.smartaikeyboard.backup

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.github.dm17ryk.smartaikeyboard.emoji.Emoji
import com.github.dm17ryk.smartaikeyboard.emoji.EmojiPrefs
import com.github.dm17ryk.smartaikeyboard.ime.AppLanguages
import com.github.dm17ryk.smartaikeyboard.ime.ArtChoices
import com.github.dm17ryk.smartaikeyboard.ime.LlmKeyboardService
import com.github.dm17ryk.smartaikeyboard.ime.StylePanelController
import com.github.dm17ryk.smartaikeyboard.ime.TranslatePanelController
import com.github.dm17ryk.smartaikeyboard.debug.DebugPrefs
import com.github.dm17ryk.smartaikeyboard.debug.InstallId
import com.github.dm17ryk.smartaikeyboard.feedback.RelayPrefs
import com.github.dm17ryk.smartaikeyboard.llm.ModelStore
import com.github.dm17ryk.smartaikeyboard.settings.FirstRunPrefs
import com.github.dm17ryk.smartaikeyboard.settings.NeverSuggest
import com.github.dm17ryk.smartaikeyboard.settings.SettingsReset
import com.github.dm17ryk.smartaikeyboard.settings.SoundPrefs
import com.github.dm17ryk.smartaikeyboard.settings.TypingPrefs
import com.github.dm17ryk.smartaikeyboard.store.PersonalData
import com.github.dm17ryk.smartaikeyboard.store.PersonalStore
import com.github.dm17ryk.smartaikeyboard.translate.MlKitStart
import com.github.dm17ryk.smartaikeyboard.ui.theme.Backdrop
import com.github.dm17ryk.smartaikeyboard.ui.theme.BackdropPhoto
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyShape
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyboardStyle
import com.github.dm17ryk.smartaikeyboard.ui.theme.RimColor
import com.github.dm17ryk.smartaikeyboard.ui.theme.RimFinish
import com.github.dm17ryk.smartaikeyboard.ui.theme.StylePrefs
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.ConscryptMode
import com.github.dm17ryk.smartaikeyboard.engine.LearnedCapitals
import com.github.dm17ryk.smartaikeyboard.engine.WordSource
import java.io.File
import java.io.IOException
import java.lang.reflect.Modifier

/**
 * What a backup holds and what a restore does (#58): every settings file classified, a round trip
 * that brings back exactly what is included, leaves the rest alone, and changes nothing on failure.
 */
@RunWith(RobolectricTestRunner::class)
@ConscryptMode(ConscryptMode.Mode.OFF) // the JVM's JCE for AES-GCM, see BackupFileTest
class BackupContentsTest {

    private val ctx: Context = ApplicationProvider.getApplicationContext()

    @Before
    fun clean() = wipe()

    @After
    fun cleanUp() = wipe()

    @Test
    fun `every SharedPreferences file is classified, the same files as Restore defaults`() {
        assertEquals(SettingsReset.files.keys, BackupContents.files.keys)
    }

    @Test
    fun `every key constant of the included files is in the backup or stays, never both`() {
        BackupContents.files.values.filterIsInstance<Include>().forEach { policy ->
            assertTrue(policy.keys.keys.intersect(policy.stays.keys).isEmpty())
        }
        fun classified(file: String) = (BackupContents.files.getValue(file) as Include).let { it.keys.keys + it.stays.keys }
        assertEquals(keyConstants(TypingPrefs::class.java), classified(TypingPrefs.FILE))
        assertEquals(keyConstants(SoundPrefs::class.java), classified(SoundPrefs.FILE))
        assertEquals(keyConstants(LlmKeyboardService::class.java), classified(LlmKeyboardService.TOOL_PREFS))
        // The panel's own instructions are another file (#328), left out.
        assertEquals(keyConstants(StylePanelController::class.java) - StylePanelController.KEY_OWN_RECENT, classified(StylePanelController.PREFS))
        assertEquals(keyConstants(TranslatePanelController::class.java) + MlKitStart.KEY_EVER, classified(TranslatePanelController.PREFS))
        assertEquals(KeyboardStyle().toMap().keys, classified(StylePrefs.FILE))
        assertEquals(keyConstants(NeverSuggest::class.java), classified(NeverSuggest.FILE))
    }

    @Test
    fun `an app has words of its own once it saved, learned or blocked any (#456)`() {
        val store = AppBackupStore(ctx)
        // A fresh install: settings of its first start, no word.
        TypingPrefs(ctx).markDictionaryChanged()
        assertFalse(BackupContents.hasOwnWords(store))

        putText("en", PersonalStore.WORDS, "learned-words v1\nw\thello\tt\t3\t1\t2\t0\n")
        assertTrue("a saved word", BackupContents.hasOwnWords(store))
        wipe()

        putText("en", PersonalStore.MODEL, "personal-model v1\nb\t1.0\nw\thello\t2.0\n")
        assertTrue("a learned word", BackupContents.hasOwnWords(store))
        wipe()

        NeverSuggest(ctx).add("literally")
        assertTrue("a Never suggest word", BackupContents.hasOwnWords(store))
    }

    @Test
    fun `the Never suggest words go into a backup and come back whole (#45)`() {
        listOf("literally", "Типа", "כאילו").forEach { NeverSuggest(ctx).add(it) }
        val before = NeverSuggest(ctx).blocked()
        val bytes = BackupFile.write(AppBackupStore.collect(ctx), null)
        NeverSuggest(ctx).apply { remove("literally"); add("other") }

        AppBackupStore.restore(ctx, BackupContents.plan(BackupFile.read(bytes, null, BackupContents.schema)))

        assertEquals(before, NeverSuggest(ctx).blocked())
        assertEquals(setOf("literally", "типа", "כאילו"), NeverSuggest(ctx).words().toSet())
    }

    @Test
    fun `the capitals go through the app's own store into a backup and come back as they were (#679)`() {
        val data = PersonalData.of(ctx)
        val t = System.currentTimeMillis() // a row idle for long is dropped when its language loads
        val ru = data.getBlocking("ru").capitals
        ru.restore("зорбекс", LearnedCapitals.Row(mapOf("Зорбекс" to 3, "ЗОРБЕКС" to 1), 4, 2, t - 500L, 1, t - 100L))
        ru.restore("марк", LearnedCapitals.Row(mapOf("Марк" to 5), 5, 0, 0L, 0, t - 200L))
        data.getBlocking("en").capitals.restore("zorbex", LearnedCapitals.Row(mapOf("Zorbex" to 2), 2, 0, 0L, 0, t - 300L))
        val before = mapOf("ru" to ru.snapshot(), "en" to data.getBlocking("en").capitals.snapshot())

        val store = AppBackupStore(ctx)
        val texts = store.wordTexts()
        val plan = BackupContents.plan(BackupData(1, "x", 1L, emptyMap(), texts.words, texts.learned))
        assertTrue(plan.learned.getValue("ru").lines().any { it.startsWith("k\tзорбекс\t") })

        ru.forget("зорбекс")
        ru.noteCapital("лишнее", "Лишнее")
        data.editCapitals("ru", { true }) { }
        store.replaceWordTexts(WordTexts(plan.words, plan.learned))

        assertEquals(before, mapOf("ru" to data.getBlocking("ru").capitals.snapshot(), "en" to data.getBlocking("en").capitals.snapshot()))
    }

    @Test
    fun `an older app's model reader, as it was, takes a model text with capitals lines and ignores them (#679)`() {
        // The tags the model's text had before the capitals: the reader of that time knew these and skipped any other.
        val oldTags = setOf('b', 'w', 'p', 'f', 'r', 'c', 's', 't', 'T')
        val model = com.github.dm17ryk.smartaikeyboard.engine.PersonalModel("ru").apply { learnWord(null, "кот") }
        val text = StringBuilder().also(model::save).also {
            LearnedCapitals().apply { noteCapital("марк", "Марк") }.save(it)
        }.toString()
        val lines = text.lines().filter { it.isNotEmpty() && !it.startsWith("personal-model") }
        val unknown = lines.filter { it[0] !in oldTags }
        assertEquals(listOf("k"), unknown.map { it.substringBefore('\t') }.distinct())
        // The old reader's rule: a line it does not know is skipped, so the text it reads is the model's own.
        val understood = lines.filter { it[0] in oldTags }
        assertEquals(StringBuilder().also(model::save).lines().filter { it.isNotEmpty() && !it.startsWith("personal-model") }, understood)
    }

    @Test
    fun `manual backup and device move omit pictures and old backups leave pictures alone`() {
        val original = AppBackupStore.collect(ctx, now = 1000)
        val move = AppBackupStore.collect(ctx, now = 1000, move = true)
        val file = File(ctx.filesDir, "clips/example.png")
        file.parentFile!!.mkdirs()
        file.writeText("private image fixture")
        try {
            assertEquals(original, AppBackupStore.collect(ctx, now = 1000))
            assertEquals(move, AppBackupStore.collect(ctx, now = 1000, move = true))
            val backup = BackupFile.write(original, null)
            AppBackupStore.restore(ctx, BackupContents.plan(BackupFile.read(backup, null, BackupContents.schema)))
            assertEquals("private image fixture", file.readText())
        } finally {
            file.delete()
        }
    }

    @Test
    fun `the round keys' corner, height, rim color and rim finish are in the backup (#434, #435)`() {
        val keys = (BackupContents.files.getValue(StylePrefs.FILE) as Include).keys.keys
        for (k in listOf(KeyboardStyle.CORNER, KeyboardStyle.DEPTH, KeyboardStyle.RIM_COLOR, KeyboardStyle.RIM_FINISH)) {
            assertTrue(k, k in keys)
        }
    }

    @Test
    fun `the key letters style is in the backup (#487)`() {
        val keys = (BackupContents.files.getValue(StylePrefs.FILE) as Include).keys.keys
        assertTrue(KeyboardStyle.LETTER_STYLE in keys)
    }

    @Test
    fun `tokens, ids, logs and per-app data are never in a backup`() {
        listOf(DebugPrefs.FILE, ModelStore.PREFS, AppLanguages.FILE, ArtChoices.FILE, StylePanelController.OWN_PREFS).forEach {
            assertTrue(it, BackupContents.files.getValue(it) is Leave)
        }
        fillPhone()
        val data = AppBackupStore.collect(ctx)
        assertEquals(INCLUDED_FILES, data.settings.keys)
        val text = String(BackupFile.write(data, null), Charsets.ISO_8859_1) + data.toString()
        listOf("ghp_secret_token", "com.chat.app", "copied secret", "make it shorter").forEach {
            assertTrue("$it leaked", it !in text)
        }
    }

    @Test
    fun `the move's extras are files a backup leaves out, with no token (#456)`() {
        BackupContents.moveExtras.keys.forEach { assertTrue(it, BackupContents.files.getValue(it) is Leave) }
        // The switches go along; not the time of the next upload, and not the consents to send words or
        // Debug mode's full log, which the new app asks for again.
        assertEquals(
            keyConstants(RelayPrefs::class.java) - setOf("logs_next_upload", RelayPrefs.KEY_LOGS_WORDS_CONSENT, RelayPrefs.KEY_LOGS_FULL_CONSENT),
            BackupContents.moveExtras.getValue(RelayPrefs.FILE).keys.keys,
        )
        assertEquals(setOf(DebugPrefs.KEY_ENABLED), BackupContents.moveExtras.getValue(DebugPrefs.FILE).keys.keys)
        // Every first-run step's answer goes along (#260, #455): a friend who moves in is not asked again.
        assertEquals(keyConstants(FirstRunPrefs::class.java), BackupContents.moveExtras.getValue(FirstRunPrefs.FILE).keys.keys)
        listOf(ModelStore.PREFS, SettingsReset.APP_MOVE_FILE).forEach { assertFalse(it, it in BackupContents.moveExtras) }
    }

    @Test
    fun `a file restore skips the move's extras, the move restores them (#456)`() {
        fillPhone()
        prefs(DebugPrefs.FILE).edit().putBoolean(DebugPrefs.KEY_ENABLED, true).commit()
        prefs(RelayPrefs.FILE).edit().putBoolean(RelayPrefs.KEY_CONSENT, true).putLong("logs_next_upload", 5L).commit()
        val id = InstallId.of(ctx).getOrCreate()
        val file = BackupFile.write(AppBackupStore.collect(ctx), null)
        val move = BackupFile.write(AppBackupStore.collect(ctx, move = true), null)
        // A backup file does not carry them, and a move's backup read as a file restores none of them.
        assertTrue(BackupFile.read(file, null, BackupContents.moveSchema).settings.keys.none { it in BackupContents.moveExtras })
        wipe()
        AppBackupStore.restore(ctx, BackupContents.plan(BackupFile.read(move, null, BackupContents.schema)))
        assertEquals(null, InstallId.of(ctx).current())
        assertEquals(false, prefs(DebugPrefs.FILE).getBoolean(DebugPrefs.KEY_ENABLED, false))

        wipe()
        AppBackupStore.restore(ctx, BackupContents.plan(BackupFile.read(move, null, BackupContents.moveSchema), move = true))
        assertEquals(id, InstallId.of(ctx).current())
        assertEquals(true, prefs(DebugPrefs.FILE).getBoolean(DebugPrefs.KEY_ENABLED, false))
        assertEquals(true, prefs(RelayPrefs.FILE).getBoolean(RelayPrefs.KEY_CONSENT, false))
        assertFalse(prefs(RelayPrefs.FILE).contains("logs_next_upload"))
        assertEquals(null, prefs(DebugPrefs.FILE).getString("token", null))
        assertEquals(setOf("literally", "блин"), NeverSuggest(ctx).words().toSet())
    }

    @Test
    fun `a round trip without a password restores exactly the included state and leaves the rest`() = roundTrip(null)

    @Test
    fun `a round trip with a password restores exactly the included state and leaves the rest`() = roundTrip("пароль-סיסמה".toCharArray())

    private fun roundTrip(password: CharArray?) {
        fillPhone()
        val included = includedState()
        val bytes = BackupFile.write(AppBackupStore.collect(ctx), password?.copyOf())

        changePhone()
        val excludedBefore = excludedState()
        val stampBefore = TypingPrefs(ctx).dictionaryChangedAt

        val plan = BackupContents.plan(BackupFile.read(bytes, password, BackupContents.schema))
        AppBackupStore.restore(ctx, plan)

        assertEquals(included, includedState())
        assertEquals(excludedBefore, excludedState())
        assertNotEquals("the keyboard is told to read the words again", stampBefore, TypingPrefs(ctx).dictionaryChangedAt)
        assertEquals(2, plan.wordCount)
    }

    @Test
    fun `a keyboard that read its emoji before a restore sees the restored ones and never writes the old back`() {
        emojiPrefs().edit().putString(EmojiPrefs.RECENT, "😀 👋").putString(EmojiPrefs.TONES, "👍\t👍🏽").commit()
        val bytes = BackupFile.write(AppBackupStore.collect(ctx), null)
        emojiPrefs().edit().putString(EmojiPrefs.RECENT, "🔥").remove(EmojiPrefs.TONES).commit()
        val live = EmojiPrefs(ctx) // the keyboard's instance, made before the restore
        val thumb = Emoji("👍", "thumbs up", listOf("👍🏻", "👍🏽", "👍🏿"))
        assertEquals(listOf("🔥"), live.recent)
        assertEquals("👍", live.toned(thumb))

        AppBackupStore.restore(ctx, BackupContents.plan(BackupFile.read(bytes, null, BackupContents.schema)))

        assertEquals(listOf("😀", "👋"), live.recent)
        assertEquals("👍🏽", live.toned(thumb))
        live.use("🎉")
        live.chooseTone("👋", "👋🏿")
        assertEquals("🎉 😀 👋", emojiPrefs().getString(EmojiPrefs.RECENT, null))
        assertEquals(mapOf("👍" to "👍🏽", "👋" to "👋🏿"), EmojiPrefs.decodeTones(emojiPrefs().getString(EmojiPrefs.TONES, null)))
    }

    private fun emojiPrefs() = prefs(EmojiPrefs.FILE)

    @Test
    fun `a failing write puts everything back`() {
        fillPhone()
        val plan = BackupContents.plan(AppBackupStore.collect(ctx))
        changePhone()
        val before = includedState() to excludedState()
        for (failAt in 1..4) {
            val store = FailingStore(AppBackupStore(ctx), failAt)
            try {
                BackupContents.apply(store, plan)
                fail("no failure at write $failAt")
            } catch (e: BackupException) {
                assertEquals(BackupProblem.NOT_WRITTEN, e.problem)
            }
            assertEquals("after a failure at write $failAt", before, includedState() to excludedState())
        }
    }

    @Test
    fun `a personal store that does not take the words puts everything back (#736)`() {
        fillPhone()
        val plan = BackupContents.plan(AppBackupStore.collect(ctx))
        changePhone()
        val before = includedState() to excludedState()
        var refused = false
        val refusing = AppBackupStore(ctx) { words, models, capitals ->
            if (!refused) {
                refused = true
                false
            } else {
                PersonalData.of(ctx).importAll(words, models, capitals)
            }
        }
        try {
            BackupContents.apply(refusing, plan)
            fail("restored")
        } catch (e: BackupException) {
            assertEquals(BackupProblem.NOT_WRITTEN, e.problem)
        }
        assertTrue(refused)
        assertEquals(before, includedState() to excludedState())
    }

    @Test
    fun `a restore sweeps staging and temporary files an earlier build left behind`() {
        fillPhone()
        val plan = BackupContents.plan(AppBackupStore.collect(ctx))
        listOf("userdict/de.restore.tmp", "personal/en.restore.tmp", "userdict/en.txt.tmp", "personal/en.tmp")
            .forEach { File(ctx.filesDir, it).apply { parentFile!!.mkdirs() }.writeText("half a fi") }
        AppBackupStore.restore(ctx, plan)
        assertEquals(emptyList<String>(), textFolderFiles())
    }

    private fun textFolderFiles() = listOf("userdict", "personal").flatMap { dir ->
        File(ctx.filesDir, dir).listFiles().orEmpty().map { "$dir/${it.name}" }
    }

    @Test
    fun `a restore is one step of the owner - a word learned while it runs is not undone by its rollback (#736)`() {
        fillPhone()
        val plan = BackupContents.plan(AppBackupStore.collect(ctx))
        val inner = AppBackupStore(ctx)
        var first = true
        val store = object : BackupStore by inner {
            override fun replaceWordTexts(texts: WordTexts) {
                if (!first) return inner.replaceWordTexts(texts)
                first = false
                // The keyboard learns a word now, between the read of what to put back and the rollback.
                PersonalData.of(ctx).editWords("en", { it.add("meanwhile", WordSource.HAND, 1L) }) {}
                throw java.io.IOException("not written")
            }
        }
        try {
            BackupContents.apply(store, plan)
            fail("restored")
        } catch (e: BackupException) {
            assertEquals(BackupProblem.NOT_WRITTEN, e.problem)
        }
        PersonalData.of(ctx).await()
        assertTrue("meanwhile" in PersonalData.of(ctx).getBlocking("en").words)
    }

    @Test
    fun `a text file that could not be taken in blocks no restore - it goes once the restore is written, and stays after a rollback (#751)`() {
        PersonalData.of(ctx).editWords("en", { it.add("backed", WordSource.HAND, 1L) }) {}
        val plan = BackupContents.plan(AppBackupStore.collect(ctx))
        wipe()

        // The first start after the update, the disk nearly full: the safety copy cannot be kept (a file
        // stands where the folder of the words' copy goes, in a copy made now, so its time does not expire
        // it), so the words file stays, and its language loads all the same.
        fun noRoom() = File(ctx.noBackupFilesDir, PersonalStore.TEXT_COPY_DIR).let { copy ->
            File(copy, PersonalStore.WORDS).apply { parentFile!!.mkdirs(); writeText("in the way") }
            File(copy, "made-at").writeText(System.currentTimeMillis().toString())
        }
        noRoom()
        val stuck = putText("ru", PersonalStore.WORDS, "learned-words v1\nw\tфайл\tt\t2\t1\t2\t0\n")
        PersonalData.of(ctx).getBlocking("ru")
        PersonalData.of(ctx).editWords("en", { it.add("mine", WordSource.HAND, 2L) }) {}
        PersonalData.of(ctx).await()
        assertTrue(stuck.exists())

        // A backup refuses, in words of its own.
        val refused = runCatching { AppBackupStore.collect(ctx) }.exceptionOrNull() as BackupException
        assertEquals(BackupProblem.WORDS_UNREADABLE, refused.problem)

        // A restore whose settings fail is rolled back to the store's words; the file is still there.
        try {
            BackupContents.apply(FailingStore(AppBackupStore(ctx), failAt = 2), plan)
            fail("restored")
        } catch (e: BackupException) {
            assertEquals(BackupProblem.NOT_WRITTEN, e.problem)
        }
        // The rollback took the store's words in again, and an import deletes the copy: the next load
        // queues the file again behind it. No room for the copy before that load, so it stays (#786).
        noRoom()
        assertTrue("the file stays after the rollback", stuck.exists())
        val rolledBack = PersonalData.of(ctx).getBlocking("en").words
        assertTrue("mine" in rolledBack)
        assertFalse("backed" in rolledBack)
        PersonalData.of(ctx).await() // what that load queued behind it has run: nothing races the restore
        assertTrue("still no room for the copy: the file stays", stuck.exists())

        // The restore goes through, still without room for the copy: the backup's words in, the file it
        // replaced gone.
        AppBackupStore.restore(ctx, plan)
        assertFalse(stuck.exists())
        val restored = PersonalData.of(ctx).getBlocking("en").words
        assertTrue("backed" in restored)
        assertFalse("mine" in restored)
        assertEquals(0, PersonalData.of(ctx).getBlocking("ru").words.size)
    }

    @Test
    fun `a backup or a restore over a store that cannot be used this run fails before anything changes, also in a cold process (#751)`() {
        NeverSuggest(ctx).add("backed")
        val plan = BackupContents.plan(AppBackupStore.collect(ctx))
        wipe()
        ctx.getDatabasePath(PersonalStore.NAME).apply { parentFile!!.mkdirs() }.let { db ->
            android.database.sqlite.SQLiteDatabase.openOrCreateDatabase(db, null).use { it.version = 99 }
        }
        // Nothing has opened the store yet: the backup is the first to find out it cannot be used.
        val backup = runCatching { AppBackupStore.collect(ctx) }.exceptionOrNull() as BackupException
        assertEquals(BackupProblem.WORDS_UNREADABLE, backup.problem)

        PersonalData.resetForTest() // a new process
        val restore = runCatching { AppBackupStore.restore(ctx, plan) }.exceptionOrNull() as BackupException
        assertEquals(BackupProblem.WORDS_UNREADABLE, restore.problem)
        assertTrue(NeverSuggest(ctx).words().isEmpty())
    }

    @Test
    fun `a damaged or wrong-password file changes nothing`() {
        fillPhone()
        val bytes = BackupFile.write(AppBackupStore.collect(ctx), "right".toCharArray())
        changePhone()
        val before = includedState() to excludedState()
        listOf(
            { BackupFile.read(bytes, "wrong".toCharArray(), BackupContents.schema) },
            { BackupFile.read(bytes.copyOf(bytes.size - 3), "right".toCharArray(), BackupContents.schema) },
        ).forEach { read ->
            try {
                AppBackupStore.restore(ctx, BackupContents.plan(read()))
                fail("restored")
            } catch (e: BackupException) {
                assertEquals(BackupProblem.WRONG_PASSWORD, e.problem)
            }
            assertEquals(before, includedState() to excludedState())
        }
    }

    @Test
    fun `settings the backup does not have go back to their defaults, unknown keys stay`() {
        prefs(TypingPrefs.FILE).edit().putString(TypingPrefs.KEY_AUTOCORRECT, "STRONG").putString("legacy_key", "x").commit()
        val empty = BackupData(1, "x", 0L, emptyMap(), emptyMap(), emptyMap())
        AppBackupStore.restore(ctx, BackupContents.plan(empty))
        assertEquals(null, prefs(TypingPrefs.FILE).getString(TypingPrefs.KEY_AUTOCORRECT, null))
        assertEquals("x", prefs(TypingPrefs.FILE).getString("legacy_key", null))
    }

    @Test
    fun `words are read with the keyboard's own readers, broken lines dropped and old lists migrated`() {
        val data = BackupData(
            1, "x", 0L, emptyMap(),
            words = mapOf("en" to "learned-words v1\nw\thello\tt\t3\t1\t2\t0\ngarbage line\nw\t\tt\t1\t1\t1\t0\n", "ru" to "кот\nпёс\n"),
            learned = mapOf("ru" to "personal-model v1\nb\t0.5\nw\tкот\t4.0\nnot a line\n"),
        )
        AppBackupStore.restore(ctx, BackupContents.plan(data))
        val en = PersonalData.of(ctx).getBlocking("en")
        assertEquals(listOf("hello"), en.words.list().map { it.word })
        val ru = PersonalData.of(ctx).getBlocking("ru")
        assertEquals(setOf("кот", "пёс"), ru.words.list().map { it.word }.toSet())
        assertEquals(4, ru.words.get("кот")?.count)
        assertEquals(4.0, ru.model.wordCount("кот"), 0.0)
        assertTrue("not a line" !in StringBuilder().also(ru.model::save).toString())
    }

    @Test
    fun `a style with the photo keeps this phone's photo, or goes back to no background without one`() {
        val withPhoto = KeyboardStyle(heightPct = 120).withNewPhoto(0xFF112233.toInt(), 5L)
        StylePrefs.save(ctx, withPhoto)
        BackdropPhoto.file(ctx).apply { parentFile?.mkdirs(); writeBytes(byteArrayOf(1, 2, 3)) }
        val plan = BackupContents.plan(AppBackupStore.collect(ctx))

        // Another phone with its own photo: the photo stays behind the keys, its color and version are that phone's.
        StylePrefs.save(ctx, KeyboardStyle().withNewPhoto(0xFF445566.toInt(), 9L).withBackdrop(Backdrop.NONE))
        AppBackupStore.restore(ctx, plan)
        val kept = StylePrefs.load(ctx)
        assertEquals(Backdrop.PHOTO, kept.backdrop)
        assertEquals(120, kept.heightPct)
        assertEquals(0xFF445566.toInt(), kept.photoTint)
        assertEquals(9L, kept.photoRev)

        // A phone without a photo: no background, and plain keys instead of the photo's.
        BackdropPhoto.file(ctx).delete()
        AppBackupStore.restore(ctx, plan)
        val none = StylePrefs.load(ctx)
        assertEquals(Backdrop.NONE, none.backdrop)
        assertEquals(120, none.heightPct)
        assertTrue(none.theme.id, !none.theme.id.startsWith("backdrop_"))
    }

    // ------------------------------------------------------------------ the phone's state

    /** Settings in every kind of file, words, what was learned, and private data that must not travel. */
    private fun fillPhone() {
        StylePrefs.save(ctx, KeyboardStyle(shape = KeyShape.entries.first { it != KeyboardStyle().shape }, heightPct = 130, hapticPct = 15,
            cornerPct = 30, depthPct = 80, rimColor = RimColor.COPPER, rimFinish = RimFinish.WORN))
        prefs(SoundPrefs.FILE).edit().putString(SoundPrefs.KEY_PROFILE, "TYPEWRITER").putInt(SoundPrefs.KEY_VOLUME, 30)
            .putBoolean(SoundPrefs.KEY_MUTE_SILENT, false).commit()
        prefs(LlmKeyboardService.TOOL_PREFS).edit().putString(LlmKeyboardService.KEY_PINNED, "STYLE,TRANSLATE")
            .putInt(LlmKeyboardService.KEY_PINS_VERSION, 2).commit()
        prefs(TypingPrefs.FILE).edit()
            .putString(TypingPrefs.KEY_AUTOCORRECT, "STRONG").putBoolean(TypingPrefs.KEY_LEARN, false)
            .putBoolean(TypingPrefs.KEY_EMOJI, false).putString(TypingPrefs.KEY_FIXED_LANGUAGE, "he")
            .putString(TypingPrefs.KEY_CURRENCY_KEY, "₪")
            .putBoolean(TypingPrefs.KEY_CLIP_CHIP, false).putString(TypingPrefs.KEY_CLIP_TIME, "MIN_5")
            .putString(TypingPrefs.KEY_CLIP_PASTES, "THREE")
            .putString(TypingPrefs.KEY_CLIPBOARD_KEEP, "MIN_15").putBoolean(TypingPrefs.KEY_INCOGNITO, true)
            .putLong(TypingPrefs.KEY_INCOGNITO_ENDED_AT, 11L)
            .putBoolean(TypingPrefs.KEY_SPACE_AFTER_PERIOD, true).putBoolean(TypingPrefs.KEY_SPACE_AFTER_PICK, false).commit()
        prefs(StylePanelController.PREFS).edit().putString(StylePanelController.KEY_TARGET, "ru").commit()
        prefs(TranslatePanelController.PREFS).edit().putString(TranslatePanelController.KEY_PAIR, "en>he")
            .putBoolean(TranslatePanelController.KEY_WIFI_ONLY, false).putBoolean(MlKitStart.KEY_EVER, true).commit()
        prefs(EmojiPrefs.FILE).edit().putString(EmojiPrefs.RECENT, "🙂 👍").commit()
        listOf("literally", "блин").forEach { NeverSuggest(ctx).add(it) }
        // Never in a backup.
        prefs(DebugPrefs.FILE).edit().putString("token", "ghp_secret_token").commit()
        prefs(AppLanguages.FILE).edit().putString("app:com.chat.app", "he").commit()
        prefs(StylePanelController.OWN_PREFS).edit().putString(StylePanelController.KEY_OWN_RECENT, "make it shorter").commit()
        File(ctx.filesDir, "clipboard").mkdirs()
        File(ctx.filesDir, "clipboard/history").writeText("copied secret")
        // The words and what was learned.
        // As a build before the store left them: the personal data takes them in (#736).
        putText("en", PersonalStore.WORDS, "learned-words v1\nw\thello\tt\t3\t1\t2\t0\n")
        putText("he", PersonalStore.WORDS, "learned-words v1\nw\tשלום\tt\t1\t1\t1\t1\n")
        putText("en", PersonalStore.MODEL, "personal-model v1\nb\t0.3\nw\thello\t3.0\n")
    }

    /** Another phone, or this one later: other settings, other words, its own private state. */
    private fun changePhone() {
        StylePrefs.save(ctx, KeyboardStyle(heightPct = 80, mechanical = true))
        prefs(SoundPrefs.FILE).edit().clear().putInt(SoundPrefs.KEY_VOLUME, 90).commit()
        prefs(TypingPrefs.FILE).edit().clear().putString(TypingPrefs.KEY_ONE_HANDED, "left")
            .putBoolean(TypingPrefs.KEY_INCOGNITO, false).putLong(TypingPrefs.KEY_INCOGNITO_ENDED_AT, 99L).commit()
        prefs(TranslatePanelController.PREFS).edit().clear().putBoolean(MlKitStart.KEY_EVER, false).commit()
        prefs(NeverSuggest.FILE).edit().clear().commit()
        NeverSuggest(ctx).add("other")
        prefs(DebugPrefs.FILE).edit().putString("token", "ghp_other").commit()
        prefs(AppLanguages.FILE).edit().clear().putString("app:org.other", "ru").commit()
        File(ctx.filesDir, "clipboard/history").writeText("other copy")
        var forgot = false
        PersonalData.of(ctx).forgetAll { forgot = it }
        PersonalData.of(ctx).await()
        assertTrue(forgot)
        putText("ru", PersonalStore.WORDS, "learned-words v1\nw\tкот\tt\t1\t1\t1\t0\n")
        putText("ru", PersonalStore.MODEL, "personal-model v1\nb\t0.0\n")
    }

    /** What a backup carries: the included keys of each file, the words and the learned models as the keyboard reads them. */
    private fun includedState(): Map<String, Any?> {
        val settings = BackupContents.files.mapNotNull { (file, policy) ->
            (policy as? Include)?.let { file to prefs(file).all.filterKeys { it in policy.keys.keys } }
        }.toMap()
        val (words, models) = PersonalData.of(ctx).exportTexts()
        val learned = models.mapValues { (_, text) -> text.lines().filter { it.isNotEmpty() }.sorted() }
        return mapOf("settings" to settings, "words" to words, "learned" to learned)
    }

    /** What a restore never touches: the left-out files, the keys that stay, the clipboard. */
    /** What a restore leaves alone; the dictionary stamp is not in it, a restore renews it on purpose. */
    private fun excludedState(): Map<String, Any?> {
        val left = BackupContents.files.filterValues { it is Leave }.keys.associateWith { prefs(it).all }
        val stays = BackupContents.files.mapNotNull { (file, policy) ->
            (policy as? Include)?.let {
                file to prefs(file).all.filterKeys { it in policy.stays.keys && it != TypingPrefs.KEY_DICTIONARY_CHANGED_AT }
            }
        }.toMap()
        return mapOf("left" to left, "stays" to stays, "clipboard" to File(ctx.filesDir, "clipboard/history").takeIf { it.isFile }?.readText())
    }

    private fun prefs(file: String) = ctx.getSharedPreferences(file, Context.MODE_PRIVATE)

    /** A text file of [lang] as a build before the store wrote it (files/userdict, files/personal). */
    private fun putText(lang: String, what: String, text: String) =
        PersonalData.textFileOf(ctx.filesDir, lang, what).apply { parentFile!!.mkdirs(); writeText(text) }

    private fun wipe() {
        BackupContents.files.keys.forEach { prefs(it).edit().clear().commit() }
        // "clips" holds the clipboard pictures (ClipPictures.DIR).
        PersonalData.wipeForTest(ctx) // the store, its text files and the owner holding them
        listOf("clipboard", "clips", BackdropPhoto.DIR)
            .forEach { File(ctx.filesDir, it).deleteRecursively() }
    }

    private fun keyConstants(owner: Class<*>): Set<String> = owner.declaredFields
        .filter { Modifier.isStatic(it.modifiers) && it.type == String::class.java && it.name.startsWith("KEY_") }
        .map { it.isAccessible = true; it.get(null) as String }
        .toSet()

    /** [store], failing at its [failAt]-th write. */
    private class FailingStore(private val store: BackupStore, private val failAt: Int) : BackupStore by store {
        private var writes = 0
        private fun count() { if (++writes == failAt) throw IOException("disk full") }
        override fun editPrefs(file: String, remove: Set<String>, put: Map<String, Any>) { count(); store.editPrefs(file, remove, put) }
        override fun replaceWordTexts(texts: WordTexts) { count(); store.replaceWordTexts(texts) }
    }

    private companion object {
        val INCLUDED_FILES = setOf(
            StylePrefs.FILE, SoundPrefs.FILE, LlmKeyboardService.TOOL_PREFS, TypingPrefs.FILE,
            StylePanelController.PREFS, TranslatePanelController.PREFS, EmojiPrefs.FILE, NeverSuggest.FILE,
        )
    }
}
