package com.github.dm17ryk.smartaikeyboard.packs

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.github.dm17ryk.smartaikeyboard.engine.TestData
import com.github.dm17ryk.smartaikeyboard.ime.KeyboardLanguages
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File
import java.io.IOException

/** The app's own pack store (#945): the keyboard's languages come from it, and it asks no server by itself. */
@RunWith(RobolectricTestRunner::class)
class LanguagePacksTest {

    private val ctx = ApplicationProvider.getApplicationContext<Context>()

    @Before
    @After
    fun reset() = LanguagePacks.reset()

    @Test
    fun `an installed pack is a language of the keyboard until it is removed`() {
        val languages = KeyboardLanguages(ctx)
        assertTrue(languages.available().none { it.id == "de" })
        val before = languages.stored()

        // As an install leaves it; found at the next start.
        File(TestData.resourceDir, "langpacks/de").copyRecursively(File(ctx.noBackupFilesDir, "langpacks/de/3"))
        LanguagePacks.reset()
        assertNotEquals("the keyboard would not read its languages again", before, languages.stored())
        assertTrue(languages.setOn("de", true))
        val german = languages.enabled().last()
        assertEquals("de", german.id)
        assertEquals("qwertz", german.layout)

        val with = languages.stored()
        assertTrue(LanguagePacks.store(ctx).remove("de"))
        assertNotEquals(with, languages.stored())
        assertEquals(listOf("en", "he", "ru"), languages.enabled().map { it.id })
    }

    @Test
    fun `the app's store asks nothing by itself, then the main address and, without an answer, the spare one`() {
        val asked = ArrayList<String>()
        val store = LanguagePacks.newStore(ctx) { request ->
            asked += request.url
            throw IOException("no answer")
        }
        store.installed()
        assertEquals(emptyList<String>(), asked)
        assertEquals(CatalogAnswer.Failed(PackFailure.NETWORK), store.fetchCatalog())
        assertEquals(listOf(LanguagePacks.CATALOG_ADDRESS, LanguagePacks.SPARE_CATALOG_ADDRESS).map { "$it.sig" }, asked)
        assertTrue(!File(ctx.noBackupFilesDir, "langpacks").exists())
    }
}
