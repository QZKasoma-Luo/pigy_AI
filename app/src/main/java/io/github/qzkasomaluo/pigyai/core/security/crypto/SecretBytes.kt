package io.github.qzkasomaluo.pigyai.core.security.crypto

import java.security.SecureRandom

/**
 * Owns a private copy of secret key material.
 *
 * The content never leaves this class except through [use] and [copyBytes]. All access is
 * serialised by one lock so that [destroy] can never zero the array in the middle of a [use].
 */
class SecretBytes(source: ByteArray) {
    private val lock = Any()
    private val content: ByteArray = source.copyOf()
    private var destroyed = false

    val size: Int
        get() = content.size

    val isDestroyed: Boolean
        get() = synchronized(lock) { destroyed }

    /**
     * Runs [block] with the internal array. The block must not keep or modify it.
     *
     * @throws IllegalStateException if this instance is destroyed
     */
    fun <T> use(block: (ByteArray) -> T): T = synchronized(lock) {
        checkOpen()
        block(content)
    }

    /**
     * A copy the caller owns and must overwrite when done.
     *
     * @throws IllegalStateException if this instance is destroyed
     */
    fun copyBytes(): ByteArray = synchronized(lock) {
        checkOpen()
        content.copyOf()
    }

    /** Overwrites the content with zeros. Safe to call more than once. */
    fun destroy() {
        synchronized(lock) {
            if (destroyed) return
            destroyed = true
            content.fill(0)
        }
    }

    private fun checkOpen() {
        if (destroyed) throw IllegalStateException("SecretBytes is destroyed")
    }

    override fun toString(): String = "SecretBytes(size=$size)"

    companion object {
        /** A new secret of [size] random bytes. The temporary array is zeroed before returning. */
        fun random(size: Int, random: SecureRandom): SecretBytes {
            val bytes = ByteArray(size)
            try {
                random.nextBytes(bytes)
                return SecretBytes(bytes)
            } finally {
                bytes.fill(0)
            }
        }
    }
}
