package com.github.dm17ryk.smartaikeyboard.screenshots

import com.github.dm17ryk.smartaikeyboard.settings.SkinCardPictures
import com.github.dm17ryk.smartaikeyboard.ui.theme.skins.DeckDrawable
import org.junit.rules.ExternalResource
import java.util.concurrent.Executor

/**
 * The settings preview's skin deck and the skin cards' decks drawn whole in their first frame (#622, #632): on the
 * phone they are rendered off the main thread, their colors standing in meanwhile; an image shows them as they are
 * once they are ready.
 */
class DecksAtOnce : ExternalResource() {
    private var worker: Executor? = null
    private var cards: Executor? = null

    override fun before() {
        worker = DeckDrawable.worker
        cards = SkinCardPictures.worker
        DeckDrawable.worker = Executor { it.run() }
        SkinCardPictures.worker = Executor { it.run() }
    }

    override fun after() {
        worker?.let { DeckDrawable.worker = it }
        cards?.let { SkinCardPictures.worker = it }
    }
}
