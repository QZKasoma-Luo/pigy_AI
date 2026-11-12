package io.github.qzkasomaluo.pigyai.core.security.testing

import io.github.qzkasomaluo.pigyai.core.security.vault.WrappedKeyStorage
import java.io.IOException

/** In-memory [WrappedKeyStorage]; can simulate failing operations and hooks into read/write. */
class InMemoryWrappedKeyStorage : WrappedKeyStorage {
    private var bytes: ByteArray? = null

    /** When true, the next [write] fails as if the disk was full. */
    var failNextWrite = false

    /** When true, the next [read] fails as if the file could not be opened. */
    var failNextRead = false

    /** When true, the next [delete] fails. */
    var failNextDelete = false

    /** Invoked before each [read]; may throw (e.g. a cancellation) to abort the call. */
    var beforeRead: (() -> Unit)? = null

    /** Invoked before each [write]; may throw or cancel the caller. */
    var beforeWrite: (() -> Unit)? = null

    override fun read(): ByteArray? {
        beforeRead?.invoke()
        if (failNextRead) {
            failNextRead = false
            throw IOException("Injected read failure")
        }
        return bytes?.copyOf()
    }

    override fun write(bytes: ByteArray) {
        beforeWrite?.invoke()
        if (failNextWrite) {
            failNextWrite = false
            throw IOException("Injected write failure")
        }
        this.bytes = bytes.copyOf()
    }

    override fun delete() {
        if (failNextDelete) {
            failNextDelete = false
            throw IOException("Injected delete failure")
        }
        bytes = null
    }
}
