package com.github.dm17ryk.smartaikeyboard.engine.nlm

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** SentencePiece unigram splitting on a made-up vocabulary (#489); the real ones: [NeuralModelTest]. */
class PieceTokenizerTest {
    // ids:                 0      1      2      3      4     5     6      7     8      9       10
    private val pieces = arrayOf("<pad>", "<unk>", "<s>", "</s>", "▁", "▁c", "at", "▁cat", "s", "▁do", "g")
    private val scores = floatArrayOf(0f, 0f, 0f, 0f, -3f, -2f, -2f, -3f, -1f, -2f, -2f)
    private val types = byteArrayOf(3, 2, 3, 3, 1, 1, 1, 1, 1, 1, 1)
    private val tokenizer = PieceTokenizer(pieces, scores, types)

    @Test
    fun `the split with the best total score wins`() {
        // "▁cat" (-3) beats "▁c" + "at" (-4).
        assertArrayEquals(intArrayOf(7, 8), tokenizer.encode("cats"))
        assertArrayEquals(intArrayOf(7, 9, 10), tokenizer.encode("cat dog"))
    }

    @Test
    fun `a run of letters no piece covers is one unknown piece`() {
        assertArrayEquals(intArrayOf(4, PieceTokenizer.UNK, 6), tokenizer.encode("xyat"))
        assertArrayEquals(intArrayOf(), tokenizer.encode(""))
    }

    @Test
    fun `decoding joins the pieces with spaces between words`() {
        assertEquals("cat dog", tokenizer.decode(intArrayOf(PieceTokenizer.BOS, 7, 9, 10, PieceTokenizer.EOS)))
    }

    @Test
    fun `word starts and continuations are told apart`() {
        assertEquals(listOf(4, 5, 7, 9, PieceTokenizer.EOS), tokenizer.wordStarts.toList())
        assertTrue(tokenizer.continues[6])
        assertFalse(tokenizer.continues[7])
        assertFalse(tokenizer.continues[PieceTokenizer.BOS])
    }
}
