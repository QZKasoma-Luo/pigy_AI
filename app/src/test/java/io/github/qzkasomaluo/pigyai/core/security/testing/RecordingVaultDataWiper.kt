package io.github.qzkasomaluo.pigyai.core.security.testing

import io.github.qzkasomaluo.pigyai.core.security.vault.VaultDataWiper
import java.io.IOException

/** Records how often [wipe] ran; can simulate a failing wipe. */
class RecordingVaultDataWiper : VaultDataWiper {
    var wipeCount = 0
        private set

    /** When true, the next [wipe] fails. */
    var failNextWipe = false

    override fun wipe() {
        if (failNextWipe) {
            failNextWipe = false
            throw IOException("Injected wipe failure")
        }
        wipeCount++
    }
}
