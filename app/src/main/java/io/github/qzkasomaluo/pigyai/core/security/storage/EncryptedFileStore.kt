package io.github.qzkasomaluo.pigyai.core.security.storage

import com.google.crypto.tink.subtle.AesGcmHkdfStreaming
import io.github.qzkasomaluo.pigyai.core.security.crypto.SecretBytes
import io.github.qzkasomaluo.pigyai.core.security.vault.VaultLockedException
import java.io.File
import java.io.FileInputStream
import java.io.FileNotFoundException
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/**
 * Named blobs encrypted with the session's file key. All calls block; run them on an IO dispatcher.
 *
 * Encryption is Tink's AES-256-GCM-HKDF streaming construction (4 KiB segments, every segment
 * authenticated, see docs/SECURITY_DESIGN.md). The file name is the associated data, so ciphertext
 * cannot be passed off under another name.
 *
 * [write] encrypts to a sibling `<name>.tmp`, syncs it to disk and atomically renames it over the
 * target, so a failed write leaves the previous content untouched. After [close] every call throws
 * [VaultLockedException].
 */
class EncryptedFileStore(private val directory: File, fileKey: SecretBytes) : AutoCloseable {

    private val lock = Any()

    /**
     * Tink copies the ikm internally, so the construction is the only access the key gets. The
     * field is null once the store is closed: the Tink instance still holds its own copy of the
     * key (we cannot wipe that), so [close] drops the reference and lets it be collected.
     */
    private var cipher: AesGcmHkdfStreaming? = fileKey.use { bytes ->
        AesGcmHkdfStreaming(bytes, HKDF_ALGORITHM, KEY_SIZE_BYTES, SEGMENT_SIZE, FIRST_SEGMENT_OFFSET)
    }

    /**
     * Encrypts and replaces [name]. [block] writes the plaintext to the stream it receives.
     *
     * @throws IllegalArgumentException if [name] does not match the name rules
     * @throws VaultLockedException if this store is closed
     */
    fun write(name: String, block: (OutputStream) -> Unit) {
        validateName(name)
        val cipher = synchronized(lock) { openCipher() }
        val target = File(directory, name)
        val tmp = File(directory, "$name.tmp")
        directory.mkdirs()
        // The Tink stream must not close the raw stream: the fd is needed for sync() after the
        // final segment is written, before the atomic rename.
        val rawOut = FileOutputStream(tmp)
        try {
            val encrypted = cipher.newEncryptingStream(NoCloseOutputStream(rawOut), aad(name))
            try {
                block(encrypted)
                encrypted.flush()
            } finally {
                // Writes the final segment and flushes the raw stream through the wrapper.
                encrypted.close()
            }
            rawOut.flush()
            rawOut.fd.sync()
            Files.move(
                tmp.toPath(),
                target.toPath(),
                StandardCopyOption.ATOMIC_MOVE,
                StandardCopyOption.REPLACE_EXISTING,
            )
        } catch (t: Throwable) {
            // Also on cancellation: the tmp must never survive, the previous content must stay.
            tmp.delete()
            throw t
        } finally {
            try {
                rawOut.close()
            } catch (_: IOException) {
                // Closing after a successful move must not hide the success.
            }
        }
    }

    /**
     * Reads [name] and gives the decrypted stream to [block].
     *
     * @throws FileNotFoundException if [name] does not exist
     * @throws IOException if the ciphertext was tampered with, truncated, encrypted under another
     *         key, or moved under another name (Tink's authentication failure)
     * @throws IllegalArgumentException if [name] does not match the name rules
     * @throws VaultLockedException if this store is closed
     */
    fun <T> read(name: String, block: (InputStream) -> T): T {
        validateName(name)
        val cipher = synchronized(lock) { openCipher() }
        val file = File(directory, name)
        if (!file.isFile) throw FileNotFoundException("No such file: $name")
        // The raw stream is owned by the decrypting stream, but the decrypting stream's
        // constructor can throw before it takes ownership, so both are closed through use{}.
        return FileInputStream(file).use { raw ->
            cipher.newDecryptingStream(raw, aad(name)).use { decrypted ->
                block(decrypted)
            }
        }
    }

    fun exists(name: String): Boolean {
        validateName(name)
        synchronized(lock) { openCipher() }
        return File(directory, name).isFile
    }

    fun delete(name: String): Boolean {
        validateName(name)
        synchronized(lock) { openCipher() }
        return File(directory, name).delete()
    }

    /** The stored names, sorted, without the temporary files of interrupted writes. */
    fun list(): List<String> {
        synchronized(lock) { openCipher() }
        if (!directory.isDirectory) return emptyList()
        return directory.listFiles { file ->
            file.isFile && !file.name.endsWith(TMP_SUFFIX)
        }?.map { it.name }?.sorted() ?: emptyList()
    }

    /** Drops the Tink instance so its internal key copy can be collected. Safe to call more than once. */
    override fun close() {
        synchronized(lock) { cipher = null }
    }

    /** @throws VaultLockedException when this store is closed */
    private fun openCipher(): AesGcmHkdfStreaming =
        cipher ?: throw VaultLockedException()

    private fun aad(name: String): ByteArray = name.toByteArray(StandardCharsets.UTF_8)

    private fun validateName(name: String) {
        if (!NAME_REGEX.matches(name) || name.endsWith(TMP_SUFFIX)) {
            throw IllegalArgumentException("Illegal file name")
        }
    }

    /** Forwards everything except close(): close() only flushes so the caller can sync the fd. */
    private class NoCloseOutputStream(private val delegate: OutputStream) : OutputStream() {
        override fun write(b: Int) = delegate.write(b)

        override fun write(b: ByteArray, off: Int, len: Int) = delegate.write(b, off, len)

        override fun flush() = delegate.flush()

        override fun close() = delegate.flush()
    }

    private companion object {
        // Hard rule against path traversal: a single component, not .tmp (which write() itself uses).
        val NAME_REGEX = Regex("^[A-Za-z0-9][A-Za-z0-9._-]{0,127}$")
        const val TMP_SUFFIX = ".tmp"
        const val HKDF_ALGORITHM = "HmacSha256"
        const val KEY_SIZE_BYTES = 32
        const val SEGMENT_SIZE = 4096
        const val FIRST_SEGMENT_OFFSET = 0
    }
}
