package com.github.dm17ryk.smartaikeyboard.settings

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.test.core.app.ApplicationProvider
import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.engine.LearnedCapitals
import com.github.dm17ryk.smartaikeyboard.engine.Languages
import com.github.dm17ryk.smartaikeyboard.engine.WordSource
import com.github.dm17ryk.smartaikeyboard.ime.BuiltInLanguages
import com.github.dm17ryk.smartaikeyboard.ime.KeyboardLanguages
import com.github.dm17ryk.smartaikeyboard.ime.LexiconCopies
import com.github.dm17ryk.smartaikeyboard.ime.installStamp
import com.github.dm17ryk.smartaikeyboard.screenshots.descendants
import com.github.dm17ryk.smartaikeyboard.screenshots.idle
import com.github.dm17ryk.smartaikeyboard.store.PersonalData
import com.github.dm17ryk.smartaikeyboard.store.PersonalStore
import java.io.File
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.shadows.ShadowDialog
import org.robolectric.shadows.ShadowToast

/**
 * The Learned words page on the personal data's owner (#736): it never waits for the owner on the main
 * thread, also with a language of 20,000 words, and a deletion says what it came to.
 */
@RunWith(RobolectricTestRunner::class)
class LearnedWordsPageTest {
    private val app: Context = ApplicationProvider.getApplicationContext()

    private val realExecutor = NameWork.executor
    private val realOpen = NameWork.open

    @Before
    fun setUp() {
        PersonalData.resetForTest()
        FirstRunHelp.step(app).markShown()
        NameWork.executor = Executor { it.run() } // the page's own thread, here the caller's: the checks do not race it
    }

    @After
    fun letGo() {
        NameWork.executor = realExecutor
        NameWork.open = realOpen
        PersonalData.resetForTest()
    }

    @Test
    fun `a language of 20,000 words opens at once, and the main thread never waits for the owner`() {
        val many = (0 until MANY).map(::wordOf)
        writeWords("en", many)
        // The owner is busy: the page must open and say it is loading, not wait.
        val gate = CountDownLatch(1)
        val finished = AtomicBoolean(false)
        PersonalData.of(app).with("ru", { gate.await(GATE_S, TimeUnit.SECONDS); finished.set(true) }) {}
        Robolectric.buildActivity(SettingsActivity::class.java, pageIntent()).use { controller ->
            val activity = controller.setup().get()
            idle()
            assertFalse("the page did not wait for the owner", finished.get())
            assertTrue(texts(activity).contains(activity.getString(R.string.learned_loading)))

            gate.countDown()
            PersonalData.of(app).await()
            idle()
            val texts = texts(activity)
            assertFalse(texts.contains(activity.getString(R.string.learned_loading)))
            assertTrue(texts.toString().take(500), texts.contains(activity.getString(R.string.learned_showing, 200, MANY)))
            assertTrue("the language with words is shown first", texts.any { it.endsWith("($MANY)") })
            assertEquals(200, wordRows(activity).size)
        }
        idle()
    }

    @Test
    fun `a word deleted leaves the list and says so`() {
        writeWords("en", listOf("zorbly", "qwimp"))
        withPage { activity ->
            pickAction(activity, "zorbly", activity.getString(R.string.learned_delete))
            PersonalData.of(app).await()
            idle()
            assertEquals(activity.getString(R.string.learned_deleted), ShadowToast.getTextOfLatestToast())
            assertEquals(listOf("qwimp"), wordRows(activity))
            assertTrue("on the Removed list", texts(activity).contains("zorbly"))
            assertFalse("zorbly" in PersonalData.of(app).getBlocking("en").words)
        }
    }

    @Test
    fun `a deletion the store could not make yet leaves the list and says the rest is cleaned up later`() {
        writeWords("en", listOf("zorbly", "qwimp"))
        withPage { activity ->
            PersonalStore.of(app).failingDeletions = 1 // kept in the pending list, made at the next start
            pickAction(activity, "zorbly", activity.getString(R.string.learned_delete))
            PersonalData.of(app).await()
            idle()
            assertEquals(activity.getString(R.string.learned_deleted_pending), ShadowToast.getTextOfLatestToast())
            assertEquals("durably decided: it leaves the list for Removed", listOf("qwimp"), wordRows(activity))
            assertTrue(texts(activity).contains("zorbly"))
            assertFalse("zorbly" in PersonalData.of(app).getBlocking("en").words)
        }
    }

    @Test
    fun `a deletion neither made nor kept says so, and the word stays in the list`() {
        writeWords("en", listOf("zorbly", "qwimp"))
        withPage { activity ->
            // The pending list cannot be written (a folder stands where it goes), and the store fails the deletion.
            val pending = File(app.noBackupFilesDir, PersonalStore.PENDING_NAME).apply { mkdirs() }
            File(pending, "x").writeText("")
            PersonalStore.of(app).failingDeletions = 1
            pickAction(activity, "zorbly", activity.getString(R.string.learned_delete))
            PersonalData.of(app).await()
            idle()
            assertEquals(activity.getString(R.string.learned_delete_failed), ShadowToast.getTextOfLatestToast())
            assertEquals(listOf("qwimp", "zorbly"), wordRows(activity).sorted())
            assertTrue("zorbly" in PersonalData.of(app).getBlocking("en").words)
            pending.deleteRecursively()
        }
    }

    @Test
    fun `a removed word comes back with Restore`() {
        writeWords("en", listOf("zorbly", "qwimp"))
        withPage { activity ->
            pickAction(activity, "zorbly", activity.getString(R.string.learned_delete))
            PersonalData.of(app).await()
            idle()
            val restore = descendants(activity.window.decorView)
                .first { it.contentDescription?.toString() == activity.getString(R.string.learned_restore_desc, "zorbly") }
            restore.performClick()
            PersonalData.of(app).await()
            idle()
            assertEquals(listOf("qwimp", "zorbly"), wordRows(activity).sorted())
            assertTrue("zorbly" in PersonalData.of(app).getBlocking("en").words)
        }
    }

    @Test
    fun `a word added and a word edited show in the list, and the dialogs close`() {
        writeWords("en", listOf("zorbly"))
        withPage { activity ->
            descendants(activity.window.decorView).filterIsInstance<TextView>()
                .first { it.text.toString() == activity.getString(R.string.learned_add_button) }.performClick()
            idle()
            val add = submit("quokka")
            assertFalse("closed once added", add.isShowing)
            assertEquals(listOf("quokka", "zorbly"), wordRows(activity).sorted())

            pickAction(activity, "zorbly", activity.getString(R.string.learned_edit))
            val edit = submit("zorblix")
            assertFalse("closed once changed", edit.isShowing)
            assertEquals(listOf("quokka", "zorblix"), wordRows(activity).sorted())
            assertTrue("zorblix" in PersonalData.of(app).getBlocking("en").words)
        }
    }

    @Test
    fun `a Hebrew word added on the English tab goes to Hebrew, and its tab is shown (#1086)`() {
        writeWords("en", listOf("zorbly"))
        withPage { activity ->
            assertFalse(add(activity, "שלום").isShowing)
            assertEquals("the Hebrew tab", listOf("שלום"), wordRows(activity))
            assertEquals(WordSource.HAND, PersonalData.of(app).getBlocking("he").words.get("שלום")!!.source)
            assertFalse("שלום" in PersonalData.of(app).getBlocking("en").words)
        }
    }

    @Test
    fun `a Russian word added on the Hebrew tab goes to Russian (#1086)`() {
        writeWords("he", listOf("שלום"))
        withPage { activity ->
            assertFalse(add(activity, "ёжик").isShowing)
            assertEquals(listOf("ёжик"), wordRows(activity))
            assertTrue("ёжик" in PersonalData.of(app).getBlocking("ru").words)
            assertFalse("ёжик" in PersonalData.of(app).getBlocking("he").words)
        }
    }

    @Test
    fun `a word in letters of no language that is on is not added, and the page says so (#1086)`() {
        KeyboardLanguages(app).setOn("he", false)
        writeWords("en", listOf("zorbly"))
        withPage { activity ->
            for (word in listOf("γάτα", "שלום")) {
                val dialog = add(activity, word)
                assertTrue("open, to type another", dialog.isShowing)
                assertEquals(activity.getString(R.string.learned_no_language), fieldOf(dialog).error.toString())
                dialog.dismiss()
            }
            assertEquals(listOf("zorbly"), wordRows(activity))
            assertEquals(0, PersonalData.of(app).getBlocking("he").words.size)
        }
    }

    @Test
    fun `a word edited to other letters moves to their language with its uses (#1086)`() {
        writeWords("en", listOf("zorbly", "qwimp"))
        withPage { activity ->
            val uses = PersonalData.of(app).getBlocking("en").words.get("zorbly")!!.count
            pickAction(activity, "zorbly", activity.getString(R.string.learned_edit))
            assertFalse(submit("שלום").isShowing)
            assertEquals("the Hebrew tab", listOf("שלום"), wordRows(activity))
            assertEquals(uses, PersonalData.of(app).getBlocking("he").words.get("שלום")!!.count)
            val english = PersonalData.of(app).getBlocking("en").words
            assertFalse("zorbly" in english)
            assertTrue("it can be brought back", english.isRemoved("zorbly"))
            // Deleting the Hebrew word could not clear its spelling here.
            assertNull("the English list names the Hebrew word", english.removedList("").single().note)
        }
    }

    @Test
    fun `a word edited into another language stays in the old list too when the new one is not saved (#1086)`() {
        writeWords("en", listOf("zorbly"))
        withPage { activity ->
            pickAction(activity, "zorbly", activity.getString(R.string.learned_edit))
            PersonalStore.of(app).failingSaves = 1
            submit("שלום")
            assertEquals(activity.getString(R.string.learned_change_not_saved), ShadowToast.getTextOfLatestToast())
            assertEquals("the Hebrew tab", listOf("שלום"), wordRows(activity))
            // What a phone that stops now has at its next start: the word is not lost.
            assertTrue("zorbly" in PersonalStore.of(app).loadWords("en")!!)
            assertTrue("zorbly" in PersonalData.of(app).getBlocking("en").words)
        }
    }

    @Test
    fun `a word edited to letters of no language that is on stays as it was (#1086)`() {
        writeWords("en", listOf("zorbly"))
        withPage { activity ->
            pickAction(activity, "zorbly", activity.getString(R.string.learned_edit))
            val dialog = submit("γάτα")
            assertTrue(dialog.isShowing)
            assertEquals(activity.getString(R.string.learned_no_language), fieldOf(dialog).error.toString())
            dialog.dismiss()
            assertEquals(listOf("zorbly"), wordRows(activity))
        }
    }

    /** "alot" learned by use is a known misspelling that is put right; added by hand it is the user's own (#753). */
    @Test
    fun `adding by hand a word learned by use makes it the user's own, saved`() {
        writeWords("en", listOf("alot"))
        withPage { activity ->
            assertEquals(WordSource.UNKNOWN, PersonalData.of(app).getBlocking("en").words.get("alot")!!.source)
            descendants(activity.window.decorView).filterIsInstance<TextView>()
                .first { it.text.toString() == activity.getString(R.string.learned_add_button) }.performClick()
            idle()
            val add = submit("alot")
            assertFalse("closed: not refused as already learned", add.isShowing)
            assertEquals(WordSource.HAND, PersonalData.of(app).getBlocking("en").words.get("alot")!!.source)
            assertEquals("in the store", WordSource.HAND, PersonalStore.of(app).loadWords("en")!!.get("alot")!!.source)
        }
    }

    @Test
    fun `adding by hand a word that is the user's own already keeps that they asked for it, saved (#750)`() {
        writeWords("en", listOf("zorbly"))
        withPage { activity ->
            val words = PersonalData.of(app).getBlocking("en").words
            assertTrue(words.insist("zorbly", WordSource.UNDO, 5L))
            descendants(activity.window.decorView).filterIsInstance<TextView>()
                .first { it.text.toString() == activity.getString(R.string.learned_add_button) }.performClick()
            idle()
            assertTrue("still told that it is there already", submit("zorbly").isShowing)
            assertEquals("its source stays", WordSource.UNDO, words.get("zorbly")!!.source)
            assertTrue(words.get("zorbly")!!.asked > 5L)
            assertEquals("in the store", words.get("zorbly"), PersonalStore.of(app).loadWords("en")!!.get("zorbly"))
        }
    }

    @Test
    fun `the owner's answer after the activity was made again touches nothing of the old one`() {
        writeWords("en", listOf("zorbly"))
        Robolectric.buildActivity(SettingsActivity::class.java, pageIntent()).use { controller ->
            val activity = controller.setup().get()
            idle()
            PersonalData.of(app).await()
            idle()
            descendants(activity.window.decorView).filterIsInstance<TextView>()
                .first { it.text.toString() == activity.getString(R.string.learned_add_button) }.performClick()
            idle()
            // The owner is busy while the word goes in; the phone turns meanwhile.
            val gate = CountDownLatch(1)
            PersonalData.of(app).with("ru", { gate.await(GATE_S, TimeUnit.SECONDS) }) {}
            val dialog = ShadowDialog.getLatestDialog() as AlertDialog
            descendants(dialog.window!!.decorView).filterIsInstance<android.widget.EditText>().first().setText("quokka")
            dialog.getButton(android.content.DialogInterface.BUTTON_POSITIVE).performClick()
            controller.recreate()
            idle()

            // A phone keeps a dialog of a destroyed activity "showing" (its window leaked, not dismissed):
            // dismissing it then throws "not attached to window manager". So the old dialog is left alone.
            val positive = dialog.getButton(android.content.DialogInterface.BUTTON_POSITIVE)
            val showing = dialog.isShowing
            gate.countDown()
            PersonalData.of(app).await()
            idle() // the answer reaches the gone activity's dialog here: nothing may throw
            assertFalse("the old dialog's button is left as it was", positive.isEnabled)
            assertEquals("the old dialog is neither dismissed nor shown again", showing, dialog.isShowing)
            val again = controller.get()
            PersonalData.of(app).await()
            idle()
            assertTrue("quokka" in PersonalData.of(app).getBlocking("en").words)
            assertTrue(again !== activity)
        }
        idle()
    }

    @Test
    fun `a change that fails after the activity was made again still says so, through the app (#751)`() {
        Robolectric.buildActivity(SettingsActivity::class.java, pageIntent()).use { controller ->
            val activity = controller.setup().get()
            idle()
            PersonalData.of(app).await()
            idle()
            // The owner is busy while the change waits; the phone turns meanwhile.
            val gate = CountDownLatch(1)
            PersonalData.of(app).with("ru", { gate.await(GATE_S, TimeUnit.SECONDS) }) {}
            var heard = false
            editLearnedWords(activity, "en", { throw IllegalStateException("made up") }) { heard = true }
            controller.recreate()
            idle()
            gate.countDown()
            PersonalData.of(app).await()
            idle()
            assertEquals(app.getString(R.string.learned_change_failed), ShadowToast.getTextOfLatestToast())
            assertFalse("the gone page is not answered", heard)
        }
        idle()
    }

    @Test
    fun `the Dictionary page shows the counts when it opens, not only when Settings comes back (#751)`() {
        writeWords("en", listOf("zorbly", "qwimp"))
        val intent = Intent(app, SettingsActivity::class.java).putExtra(SettingsActivity.EXTRA_PAGE, SettingsPage.DICTIONARY.name)
        Robolectric.buildActivity(SettingsActivity::class.java, intent).use { controller ->
            val activity = controller.setup().get() // the first start: Settings runs no page's onStart
            idle()
            PersonalData.of(app).await()
            idle()
            val texts = texts(activity)
            assertFalse("the counts came", texts.contains(activity.getString(R.string.learned_loading)))
            assertTrue(texts.toString().take(500), texts.any { it.endsWith(" 2") })
        }
        idle()
    }

    // ------------------------------------------------------------------ names (#811)

    @Test
    fun `a name the keyboard offers is listed with Delete, though no learned word holds it`() {
        keepName("en", "zorbex", "Zorbex")
        makeCopy("en") // with the dictionary read, the page can say that the keyboard offers it
        withPage { activity ->
            val shown = texts(activity)
            assertTrue(shown.toString(), hasNamesSection(activity))
            assertTrue(shown.contains(activity.getString(R.string.learned_names_note)))
            assertTrue(shown.contains("Zorbex"))
            assertTrue(shown.contains(activity.getString(R.string.learned_name_offered)))
            assertTrue("the note says the keyboard offers", activity.getString(R.string.learned_names_note).contains("offers"))
            assertFalse(activity.getString(R.string.learned_names_note).contains("writes"))
        }
    }

    @Test
    fun `Delete takes the name out of the list, the owner and the store, and tells the keyboard`() {
        keepName("en", "zorbex", "Zorbex")
        keepName("en", "zorbal", "Zorbal")
        withPage { activity ->
            assertEquals(0L, TypingPrefs(app).dictionaryChangedAt)
            pickAction(activity, "Zorbex", activity.getString(R.string.learned_delete))
            settle()
            assertEquals(listOf("Zorbal"), wordRows(activity))
            assertNull("gone in memory", PersonalData.of(app).getBlocking("en").capitals.row("zorbex"))
            assertTrue("the keyboard is told", TypingPrefs(app).dictionaryChangedAt > 0L)
        }
        // The store row is gone as well: read the language again, from what was saved.
        PersonalData.of(app).await()
        PersonalData.resetForTest()
        val again = PersonalData.of(app).getBlocking("en").capitals
        assertNull("the row stays in the store: a deleted name would come back at the next start", again.row("zorbex"))
        assertNotNull("the other name is kept", again.row("zorbal"))
    }

    @Test
    fun `a name an undo stopped is listed, and says so`() {
        keepName("en", "zorbex", "Zorbex", uses = 3, undone = true)
        withPage { activity ->
            assertEquals(listOf("Zorbex"), wordRows(activity))
            assertTrue(texts(activity).contains(activity.getString(R.string.learned_name_stopped)))
            assertFalse(texts(activity).contains(activity.getString(R.string.learned_name_offered)))
            pickAction(activity, "Zorbex", activity.getString(R.string.learned_delete))
            settle()
            assertEquals(emptyList<String>(), wordRows(activity))
        }
    }

    @Test
    fun `a name used once is no name yet, and with no names there is no section`() {
        keepName("en", "zorbex", "Zorbex", uses = 1)
        withPage { activity ->
            assertFalse(hasNamesSection(activity))
            assertEquals(emptyList<String>(), wordRows(activity))
        }
    }

    @Test
    fun `a name that is also a learned word shows once, with the words`() {
        writeWords("en", listOf("zorbex", "qwimp"))
        keepName("en", "zorbex", "Zorbex")
        withPage { activity ->
            assertEquals(listOf("Zorbex", "qwimp"), wordRows(activity).sorted())
            assertFalse("no section of its own", hasNamesSection(activity))
        }
    }

    @Test
    fun `the search covers the names`() {
        keepName("en", "zorbex", "Zorbex")
        keepName("en", "quimby", "Quimby")
        withPage { activity ->
            assertEquals(listOf("Quimby", "Zorbex"), wordRows(activity).sorted())
            search(activity, "zorb")
            assertEquals(listOf("Zorbex"), wordRows(activity))
            assertFalse("no \"no learned word\" line while a name matches", texts(activity).any { it.startsWith("No learned word has") })
            search(activity, "nothingmatches")
            assertEquals(emptyList<String>(), wordRows(activity))
            assertFalse("no section when the search leaves none", hasNamesSection(activity))
        }
    }

    @Test
    fun `an ordinary word is listed only while no dictionary can say it is one, then never`() {
        keepName("en", "will", "Will")
        keepName("en", "zorbex", "Zorbex")
        withPage { activity ->
            assertEquals("no copy of the word list to read: the lenient rule", listOf("Will", "Zorbex"), wordRows(activity).sorted())
        }
        makeCopy("en")
        withPage { activity ->
            assertEquals("the dictionary has it as an ordinary word", listOf("Zorbex"), wordRows(activity))
        }
    }

    @Test
    fun `the names of another language are listed under that language, and Forget all takes them away`() {
        keepName("ru", "зорбекс", "Зорбекс")
        withPage { activity ->
            assertEquals("English has none", emptyList<String>(), wordRows(activity))
            val ru = descendants(activity.window.decorView).filterIsInstance<TextView>().first { it.text.startsWith("Russian") }
            ru.performClick()
            idle()
            assertEquals(listOf("Зорбекс"), wordRows(activity))
        }
        val gone = CountDownLatch(1)
        PersonalData.of(app).forgetAll { gone.countDown() }
        assertTrue(gone.await(GATE_S, TimeUnit.SECONDS))
        PersonalData.of(app).await()
        val rows = CompletableFuture<Map<String, LearnedCapitals>>()
        PersonalData.of(app).capitalRows(listOf("ru")) { rows.complete(it.getOrThrow()) }
        assertTrue(rows.get(GATE_S, TimeUnit.SECONDS).isEmpty())
    }

    @Test
    fun `a deleted word leaves no name of it on the page, nor a stale form (#811)`() {
        writeWords("en", listOf("zorbex", "qwimp"))
        keepName("en", "zorbex", "Zorbex")
        withPage { activity ->
            assertEquals("the name shows with the word, once", listOf("Zorbex", "qwimp"), wordRows(activity).sorted())
            pickAction(activity, "Zorbex", activity.getString(R.string.learned_delete))
            settle()
            assertEquals(listOf("qwimp"), wordRows(activity))
            assertFalse("the word is gone, its name with it", hasNamesSection(activity))
            assertNull(PersonalData.of(app).getBlocking("en").capitals.row("zorbex"))
        }
    }

    @Test
    fun `a word deleted and restored shows as it was written, with no stale name (#811)`() {
        writeWords("en", listOf("zorbex", "qwimp"))
        keepName("en", "zorbex", "Zorbex")
        withPage { activity ->
            pickAction(activity, "Zorbex", activity.getString(R.string.learned_delete))
            settle()
            // The word comes back with its Restore; its capitals are gone, so it shows as it was written.
            val restore = descendants(activity.window.decorView)
                .first { it.contentDescription?.toString() == activity.getString(R.string.learned_restore_desc, "zorbex") }
            restore.performClick()
            settle()
            assertEquals(listOf("qwimp", "zorbex"), wordRows(activity).sorted())
            assertFalse(hasNamesSection(activity))
        }
    }

    @Test
    fun `a deleted name goes on the Removed list as a word does, and Restore only lifts the block (#811)`() {
        keepName("en", "zorbex", "Zorbex")
        keepName("en", "zorbal", "Zorbal")
        withPage { activity ->
            pickAction(activity, "Zorbex", activity.getString(R.string.learned_delete))
            settle()
            assertEquals(listOf("Zorbal"), wordRows(activity))
            assertEquals(activity.getString(R.string.learned_deleted), ShadowToast.getTextOfLatestToast())
            val data = PersonalData.of(app).getBlocking("en")
            assertTrue("the owner has it on the Removed list", data.words.isRemoved("zorbex"))
            assertNull("no learned word", data.words.get("zorbex"))
            assertTrue("shown on the Removed list", texts(activity).contains("zorbex"))
            assertTrue("the keyboard is told", TypingPrefs(app).dictionaryChangedAt > 0L)

            val restore = descendants(activity.window.decorView)
                .first { it.contentDescription?.toString() == activity.getString(R.string.learned_restore_desc, "zorbex") }
            restore.performClick()
            settle()
            assertFalse(data.words.isRemoved("zorbex"))
            assertNull("Restore brought back no word", data.words.get("zorbex"))
            assertEquals(listOf("Zorbal"), wordRows(activity))
        }
        // From what the store kept: the name is still on the Removed list, and its row is gone.
        PersonalData.of(app).await()
        PersonalData.resetForTest()
        val again = PersonalData.of(app).getBlocking("en")
        assertNull(again.capitals.row("zorbex"))
        assertNotNull(again.capitals.row("zorbal"))
    }

    @Test
    fun `a name deleted while the store could not make it yet is gone for the page, and made at the next start (#811)`() {
        keepName("en", "zorbex", "Zorbex")
        withPage { activity ->
            PersonalStore.of(app).failingDeletions = 1
            pickAction(activity, "Zorbex", activity.getString(R.string.learned_delete))
            settle()
            assertEquals(activity.getString(R.string.learned_deleted_pending), ShadowToast.getTextOfLatestToast())
            assertEquals(emptyList<String>(), wordRows(activity))
        }
        PersonalData.resetForTest() // the app is gone before the store made it
        val again = PersonalData.of(app).getBlocking("en")
        assertNull(again.capitals.row("zorbex"))
        assertTrue(again.words.isRemoved("zorbex"))
    }

    @Test
    fun `a name the dictionary has as an ordinary word loses only its row when deleted, and no block is set (#811)`() {
        keepName("en", "will", "Will")
        withPage { activity ->
            assertEquals("no copy of the word list yet: the lenient rule lists it", listOf("Will"), wordRows(activity))
            makeCopy("en") // the keyboard loaded the language meanwhile
            pickAction(activity, "Will", activity.getString(R.string.learned_delete))
            settle()
            assertEquals(emptyList<String>(), wordRows(activity))
            val data = PersonalData.of(app).getBlocking("en")
            assertNull(data.capitals.row("will"))
            assertFalse("an ordinary word is no more blocked than before", data.words.isRemoved("will"))
        }
    }

    @Test
    fun `Delete of a name keeps its counts while no dictionary can say what it is, and drops them with one (#811)`() {
        keepName("en", "zorbex", "Zorbex")
        keepName("en", "zorbal", "Zorbal")
        val model = PersonalData.of(app).getBlocking("en").model
        repeat(5) { model.learnWord(null, "zorbex"); model.learnWord(null, "zorbal") }
        withPage { activity ->
            pickAction(activity, "Zorbex", activity.getString(R.string.learned_delete))
            settle()
            assertTrue("no dictionary: the counts stay", model.wordCount("zorbex") > 0.0)
            assertTrue(PersonalData.of(app).getBlocking("en").words.isRemoved("zorbex"))
        }
        makeCopy("en")
        withPage { activity ->
            pickAction(activity, "Zorbal", activity.getString(R.string.learned_delete))
            settle()
            assertEquals("a dictionary: the counts go as a word's", 0.0, model.wordCount("zorbal"), 0.0)
        }
    }

    @Test
    fun `without a dictionary a name says how it is written, not that the keyboard offers it`() {
        keepName("en", "zorbex", "Zorbex")
        keepName("en", "zorbal", "Zorbal", uses = 3, undone = true)
        withPage { activity ->
            val shown = texts(activity)
            assertTrue(shown.contains(activity.getString(R.string.learned_name_written)))
            assertFalse(shown.contains(activity.getString(R.string.learned_name_offered)))
            assertTrue("an undone one is still said to be stopped", shown.contains(activity.getString(R.string.learned_name_stopped)))
        }
        makeCopy("en")
        withPage { activity ->
            val shown = texts(activity)
            assertTrue(shown.contains(activity.getString(R.string.learned_name_offered)))
            assertFalse(shown.contains(activity.getString(R.string.learned_name_written)))
        }
    }

    @Test
    fun `a search that finds only names does not say there are no learned words`() {
        keepName("en", "zorbex", "Zorbex")
        withPage { activity ->
            search(activity, "zorb")
            assertEquals(listOf("Zorbex"), wordRows(activity))
            val shown = texts(activity)
            assertFalse(shown.toString(), shown.contains(activity.getString(R.string.learned_none_in, "English")))
            assertFalse(shown.contains(activity.getString(R.string.learned_no_match, "zorb")))
        }
    }

    @Test
    fun `the search finds yo with ye, in the words and in the names alike`() {
        writeWords("ru", listOf("ёлка", "кот"))
        keepName("ru", "ёжик", "Ёжик")
        withPage { activity ->
            descendants(activity.window.decorView).filterIsInstance<TextView>().first { it.text.startsWith("Russian") }.performClick()
            idle()
            search(activity, "елка")
            assertEquals(listOf("ёлка"), wordRows(activity))
            search(activity, "ежик")
            assertEquals(listOf("Ёжик"), wordRows(activity))
        }
    }

    @Test
    fun `the dictionary's say on names is read on the page's own thread, never on the owner's nor the main one (#811)`() {
        keepName("en", "zorbex", "Zorbex")
        val owner = CompletableFuture<Thread>()
        PersonalData.of(app).with("en", { Thread.currentThread() }) { owner.complete(it.getOrThrow()) }
        val readOn = CompletableFuture<Thread>()
        NameWork.executor = realExecutor
        NameWork.open = { _, _ ->
            readOn.complete(Thread.currentThread())
            null
        }
        withPage { _ ->
            val reader = readOn.get(GATE_S, TimeUnit.SECONDS)
            assertTrue("read at all", reader.name == "learned-names")
            assertTrue("not on the owner's thread", reader !== owner.get(GATE_S, TimeUnit.SECONDS))
            assertTrue("not on the main thread", reader !== Thread.currentThread())
        }
    }

    // ------------------------------------------------------------------ helpers

    /** The owner learns [uses] capital uses of [word] written as [form] (an undo after them when [undone]), saved. */
    private fun keepName(lang: String, word: String, form: String, uses: Int = 2, undone: Boolean = false) {
        val saved = CountDownLatch(1)
        PersonalData.of(app).editCapitals(lang, { c ->
            repeat(uses) { c.noteCapital(word, form) }
            if (undone) c.noteUndone(word)
            true
        }) { saved.countDown() }
        assertTrue(saved.await(GATE_S, TimeUnit.SECONDS))
        PersonalData.of(app).await()
    }

    /** What the keyboard does when [lang] loads: a checked copy of its compiled word list, which the page reads. */
    private fun makeCopy(lang: String) {
        val copies = LexiconCopies(File(app.noBackupFilesDir, "lexicons"), installStamp(app))
        val misspellings = Languages.misspellings(BuiltInLanguages.source(app.assets, lang))
        Languages.lexicon(BuiltInLanguages.source(app.assets, lang, copies), misspellings) { reason, e -> throw AssertionError(reason, e) }!!
    }

    /** Whether the Names section is on the page (section headings are drawn in capitals). */
    private fun hasNamesSection(activity: Activity) = texts(activity).any { it.equals(activity.getString(R.string.learned_names_section), ignoreCase = true) }

    /** Waits for the owner twice: a change, then the page asking for the names again. */
    private fun settle() {
        repeat(2) {
            PersonalData.of(app).await()
            idle()
        }
    }

    private fun search(activity: Activity, text: String) {
        descendants(activity.window.decorView).filterIsInstance<android.widget.EditText>()
            .first { it.hint?.toString() == activity.getString(R.string.learned_search_hint) }.setText(text)
        idle()
    }

    /** Adds [word] with the page's button. */
    private fun add(activity: Activity, word: String): AlertDialog {
        descendants(activity.window.decorView).filterIsInstance<TextView>()
            .first { it.text.toString() == activity.getString(R.string.learned_add_button) }.performClick()
        idle()
        return submit(word)
    }

    private fun fieldOf(dialog: AlertDialog) = descendants(dialog.window!!.decorView).filterIsInstance<android.widget.EditText>().first()

    /** Types [word] in the latest dialog and taps its action, then waits for the owner. */
    private fun submit(word: String): AlertDialog {
        val dialog = ShadowDialog.getLatestDialog() as AlertDialog
        descendants(dialog.window!!.decorView).filterIsInstance<android.widget.EditText>().first().setText(word)
        dialog.getButton(android.content.DialogInterface.BUTTON_POSITIVE).performClick()
        PersonalData.of(app).await()
        idle()
        return dialog
    }

    /** A word list a build before the store wrote: the owner takes it in. */
    private fun writeWords(lang: String, words: List<String>) =
        File(File(app.filesDir, UserWords.DICT_DIR), "$lang.txt").apply {
            parentFile!!.mkdirs()
            writeText("learned-words v1\n" + words.joinToString("") { "w\t$it\tt\t3\t1\t2\t0\n" })
        }

    private fun wordOf(i: Int): String {
        var n = i
        val word = StringBuilder("qx")
        repeat(4) {
            word.append('a' + n % 26)
            n /= 26
        }
        return word.toString()
    }

    private fun pageIntent() =
        Intent(app, SettingsActivity::class.java).putExtra(SettingsActivity.EXTRA_PAGE, SettingsPage.LEARNED_WORDS.name)

    private fun withPage(check: (Activity) -> Unit) {
        Robolectric.buildActivity(SettingsActivity::class.java, pageIntent()).use { controller ->
            val activity = controller.setup().get()
            idle()
            PersonalData.of(app).await()
            idle()
            check(activity)
        }
        idle()
    }

    /** Taps the row of [word] and picks [action] in its list of actions. */
    private fun pickAction(activity: Activity, word: String, action: String) {
        val row = descendants(activity.window.decorView).first { it.contentDescription?.startsWith("$word.") == true }
        row.performClick()
        idle()
        val items = (ShadowDialog.getLatestDialog() as AlertDialog).listView
        val at = (0 until items.adapter.count).single { items.adapter.getItem(it).toString() == action }
        items.performItemClick(items.adapter.getView(at, null, items), at, items.adapter.getItemId(at))
        idle()
    }

    /** The words of the rows shown in the list (a row's description begins with its word). */
    private fun wordRows(activity: Activity): List<String> = descendants(activity.window.decorView)
        .mapNotNull { it.contentDescription?.toString() }
        .filter { it.endsWith(TAP_SUFFIX) }
        .map { it.substringBefore('.') }
        .toList()

    private fun texts(activity: Activity) = descendants(activity.window.decorView).filterIsInstance<TextView>().map { it.text.toString() }.toList()

    private companion object {
        const val MANY = 20_000
        const val GATE_S = 30L
        const val TAP_SUFFIX = "Tap for actions."
    }
}
