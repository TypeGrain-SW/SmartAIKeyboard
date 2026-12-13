package com.github.dm17ryk.smartaikeyboard.screenshots

import com.github.dm17ryk.smartaikeyboard.update.ReleaseUpdates
import org.junit.rules.ExternalResource

/**
 * The screenshots show About as a release build has it, with its Updates (#335): test builds are
 * development builds, where release updates are off. Nothing is asked of GitHub: a check runs only
 * from a tap. Cleared after each image, so no other test sees it.
 */
class UpdatesShown : ExternalResource() {
    override fun before() {
        ReleaseUpdates.enabledForTests = true
    }

    override fun after() {
        ReleaseUpdates.enabledForTests = null
    }
}
