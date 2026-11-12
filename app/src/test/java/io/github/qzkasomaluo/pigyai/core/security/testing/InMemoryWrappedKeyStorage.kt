package io.github.qzkasomaluo.pigyai.core.security.testing

import io.github.qzkasomaluo.pigyai.core.security.vault.WrappedKeyStorage
import java.io.IOException

/** In-memory [WrappedKeyStorage]; can simulate a failing write. */
class InMemoryWrappedKeyStorage : WrappedKeyStorage {
    private var bytes: ByteArray? = null

    /** When true, the next [write] fails as if the disk was full. */
    var failNextWrite = false

    override fun read(): ByteArray? = bytes?.copyOf()

    override fun write(bytes: ByteArray) {
        if (failNextWrite) {
            failNextWrite = false
            throw IOException("Injected write failure")
        }
        this.bytes = bytes.copyOf()
    }

    override fun delete() {
        bytes = null
    }
}
