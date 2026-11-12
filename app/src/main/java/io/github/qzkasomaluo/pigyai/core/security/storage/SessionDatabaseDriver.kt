package io.github.qzkasomaluo.pigyai.core.security.storage

import androidx.sqlite.SQLiteConnection
import androidx.sqlite.SQLiteDriver
import io.github.qzkasomaluo.pigyai.core.security.crypto.SecretBytes
import io.github.qzkasomaluo.pigyai.core.security.vault.VaultLockedException
import net.zetetic.database.sqlcipher.driver.SQLCipherDriver

/**
 * A SQLCipher driver bound to one session's database key. Register it as a session resource so
 * locking closes it and wipes its passphrase.
 *
 * SQLCipher keeps the passphrase array by reference and reuses it for every [SQLiteDriver.open],
 * so this class holds on to the same array and overwrites it in [close]. The array is built by
 * [SqlCipherKey.rawKeySpec] and never goes through a String.
 *
 * After [close] the driver refuses to open anything: a wiped passphrase would otherwise let an
 * open on a not-yet-existing file create a new database under a well-known all-zero key.
 */
class SessionDatabaseDriver(databaseKey: SecretBytes) : AutoCloseable {

    // Must run before any property initializer below touches SQLCipher classes.
    init {
        ensureLibraryLoaded()
    }

    private val passphrase: ByteArray = SqlCipherKey.rawKeySpec(databaseKey)
    private val delegate: SQLiteDriver = SQLCipherDriver(passphrase, null, null)

    /** Guards [closed] and [passphrase]; [open] and [close] run under it. */
    private val lock = Any()
    private var closed = false

    /**
     * The driver for this session's database.
     *
     * @throws VaultLockedException from [SQLiteDriver.open] once this instance is closed
     */
    val driver: SQLiteDriver = object : SQLiteDriver {
        override fun open(fileName: String): SQLiteConnection = synchronized(lock) {
            if (closed) throw VaultLockedException()
            delegate.open(fileName)
        }

        override val hasConnectionPool: Boolean
            get() = delegate.hasConnectionPool
    }

    /** Overwrites the passphrase array that was handed to SQLCipher. Safe to call more than once. */
    override fun close() {
        synchronized(lock) {
            if (closed) return
            closed = true
            passphrase.fill(0)
        }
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
}
