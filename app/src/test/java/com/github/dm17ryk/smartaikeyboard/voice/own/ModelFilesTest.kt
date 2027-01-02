package com.github.dm17ryk.smartaikeyboard.voice.own

import java.io.File
import java.security.MessageDigest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ModelFilesTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val names = listOf("encoder.int8.onnx", "decoder.onnx", "joiner.onnx", "tokens.txt", "silero_vad.int8.onnx")
    private fun sum(text: String) = MessageDigest.getInstance("SHA-256").digest(text.toByteArray()).joinToString("") { "%02x".format(it) }
    private val files = ModelFiles(mapOf(ModelFiles.GIGAAM to names.map { ModelFiles.Expected(it, it.length.toLong(), sum(it)) }))
    private val model get() = OwnModel.gigaAm(folder.root)

    private fun put(name: String, text: String = name) = File(folder.root, name).writeText(text)

    @Test
    fun `the right files are right`() {
        names.forEach { put(it) }
        assertNull(files.look(model).refusal)
    }

    @Test
    fun `a missing file is named`() {
        assertEquals(names, files.look(model).missing)
        names.drop(1).forEach { put(it) }
        assertEquals(ModelFiles.Found(listOf(names[0]), emptyList()), files.look(model))
        assertEquals(Refusal.NO_MODEL, files.look(model).refusal)
    }

    @Test
    fun `a file of another size, or of the same size with another content, is wrong`() {
        names.forEach { put(it) }
        put("tokens.txt", "tokens.tx")
        assertEquals(listOf("tokens.txt"), files.look(model).wrong)
        put("tokens.txt", "tokens.txT")
        assertEquals(listOf("tokens.txt"), files.look(model).wrong)
        assertEquals(Refusal.WRONG_FILES, files.look(model).refusal)
    }

    @Test
    fun `a file changed after it was found right is read again`() {
        names.forEach { put(it) }
        assertNull(files.look(model).refusal)
        put("tokens.txt", "tokens.txT")
        File(folder.root, "tokens.txt").setLastModified(1_000_000)
        assertEquals(listOf("tokens.txt"), files.look(model).wrong)
    }

    @Test
    fun `a model that is not in the list is never right`() {
        names.forEach { put(it) }
        assertEquals(Refusal.WRONG_FILES, files.look(model.copy(name = "other")).refusal)
    }

    @Test
    fun `the list has every file of each model`() {
        val list = ModelFiles.KNOWN
        val dir = File("x")
        for (model in listOf(OwnModel.gigaAm(dir), OwnModel.tiny(dir), OwnModel.tinyHebrew(dir))) {
            assertEquals(model.files.map { it.name }.toSet(), list.getValue(model.name).map { it.name }.toSet())
        }
        assertTrue(list.values.flatten().all { it.sha256.length == 64 && it.size > 0 })
    }
}
