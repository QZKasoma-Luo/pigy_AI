package io.github.qzkasomaluo.pigyai.core.security.storage

import androidx.sqlite.SQLiteDriver
import io.github.qzkasomaluo.pigyai.core.security.crypto.SecretBytes
import net.zetetic.database.sqlcipher.driver.SQLCipherDriver

/**
 * A SQLCipher driver bound to one session's database key. Register it as a session resource so
 * locking closes it and wipes its passphrase.
 *
 * SQLCipher keeps the passphrase array by reference and reuses it for every [SQLiteDriver.open],
 * so this class holds on to the same array and overwrites it in [close]. The array is built by
 * [SqlCipherKey.rawKeySpec] and never goes through a String.
 */
class SessionDatabaseDriver(databaseKey: SecretBytes) : AutoCloseable {

    private val passphrase: ByteArray = SqlCipherKey.rawKeySpec(databaseKey)

    val driver: SQLiteDriver = SQLCipherDriver(passphrase, null, null)

    /** Overwrites the passphrase array that was handed to SQLCipher. Safe to call more than once. */
    override fun close() {
        passphrase.fill(0)
    }

    /** For instrumented tests: whether the passphrase handed to SQLCipher has been wiped. */
    internal fun passphraseWiped(): Boolean = passphrase.all { it.toInt() == 0 }

    companion object {
        private val loadLock = Any()

        @Volatile
        private var libraryLoaded = false

        /** The native library must be loaded before the driver is used; only ever once. */
        fun ensureLibraryLoaded() {
            if (libraryLoaded) return
            synchronized(loadLock) {
                if (!libraryLoaded) {
                    System.loadLibrary("sqlcipher")
                    libraryLoaded = true
                }
            }
        }
    }

    init {
        ensureLibraryLoaded()
    }
}
