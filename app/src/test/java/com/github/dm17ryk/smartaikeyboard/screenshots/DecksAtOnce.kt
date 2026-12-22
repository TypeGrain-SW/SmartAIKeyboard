package com.github.dm17ryk.smartaikeyboard.screenshots

import com.github.dm17ryk.smartaikeyboard.ui.theme.skins.DeckDrawable
import org.junit.rules.ExternalResource
import java.util.concurrent.Executor

/**
 * The settings preview's skin deck drawn whole in its first frame (#622): on the phone it is rendered off the
 * main thread, its colors standing in meanwhile; an image shows it as the keyboard does once it is ready.
 */
class DecksAtOnce : ExternalResource() {
    private var worker: Executor? = null

    override fun before() {
        worker = DeckDrawable.worker
        DeckDrawable.worker = Executor { it.run() }
    }

    override fun after() {
        worker?.let { DeckDrawable.worker = it }
    }
}
