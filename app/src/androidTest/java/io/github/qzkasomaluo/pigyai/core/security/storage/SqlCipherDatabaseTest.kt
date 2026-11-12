package io.github.qzkasomaluo.pigyai.core.security.storage

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.qzkasomaluo.pigyai.core.security.crypto.SecretBytes
import io.github.qzkasomaluo.pigyai.core.security.vault.VaultLockedException
import java.io.File
import java.security.SecureRandom
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Exercises SQLCipher through [SessionDatabaseDriver] on the emulator: an encrypted database
 * round-trips under its own key, refuses another key, and never stores plaintext.
 */
@RunWith(AndroidJUnit4::class)
class SqlCipherDatabaseTest {

    private val context = ApplicationProvider.getApplicationContext<Context>()

    private val marker = "PIGY-PLAINTEXT-MARKER-0123456789"
    private val markerBytes = marker.toByteArray(Charsets.UTF_8)

    @Test
    fun encryptedDatabaseRoundTripsAndHidesPlaintext() {
        val dir = File(context.cacheDir, "sqlcipher-test-${System.nanoTime()}")
        dir.mkdirs()
        try {
            val dbFile = File(dir, "pigy.db")
            val k1 = SecretBytes.random(32, SecureRandom())
            val k2 = SecretBytes.random(32, SecureRandom())

            val driver1 = SessionDatabaseDriver(k1)
            val db = driver1.driver.open(dbFile.absolutePath)
            try {
                db.prepare("PRAGMA journal_mode=WAL").use { it.step() }
                db.prepare("CREATE TABLE notes (id INTEGER PRIMARY KEY, body TEXT NOT NULL)").use { it.step() }
                db.prepare("INSERT INTO notes (id, body) VALUES (?, ?)").use { statement ->
                    statement.bindLong(1, 1)
                    statement.bindText(2, marker)
                    statement.step()
                }
                db.prepare("SELECT body FROM notes WHERE id = 1").use { statement ->
                    assertTrue(statement.step())
                    assertEquals(marker, statement.getText(0))
                }

                // While the connection is open (and the WAL holds the fresh row), the database
                // and every sidecar file must contain no plaintext.
                assertTrue(dbFile.length() >= 16)
                assertFalse(
                    dbFile.readBytes().copyOfRange(0, 16)
                        .contentEquals("SQLite format 3\u0000".toByteArray(Charsets.US_ASCII)),
                )
                for (candidate in listOf("pigy.db", "pigy.db-wal", "pigy.db-shm", "pigy.db-journal")) {
                    val file = File(dir, candidate)
                    if (file.exists()) {
                        assertFalse("plaintext in $candidate", file.contains(markerBytes))
                    }
                }
            } finally {
                db.close()
            }

            // A rollback journal exists only during a transaction; check it separately.
            val journalDriver = SessionDatabaseDriver(k1)
            val journalDb = journalDriver.driver.open(File(dir, "journal.db").absolutePath)
            try {
                journalDb.prepare("CREATE TABLE t (x TEXT NOT NULL)").use { it.step() }
                journalDb.prepare("BEGIN").use { it.step() }
                journalDb.prepare("INSERT INTO t VALUES (?)").use { statement ->
                    statement.bindText(1, marker)
                    statement.step()
                }
                val journalFile = File(dir, "journal.db-journal")
                assertTrue(journalFile.exists())
                assertFalse("plaintext in journal.db-journal", journalFile.contains(markerBytes))
                journalDb.prepare("COMMIT").use { it.step() }
            } finally {
                journalDb.close()
                journalDriver.close()
            }

            driver1.close()
            // The passphrase handed to SQLCipher must be wiped by close().
            assertTrue(driver1.passphraseWiped())

            // Reopening under K1 still reads the row.
            SessionDatabaseDriver(k1).use { driver ->
                val reopened = driver.driver.open(dbFile.absolutePath)
                try {
                    reopened.prepare("SELECT body FROM notes WHERE id = 1").use { statement ->
                        assertTrue(statement.step())
                        assertEquals(marker, statement.getText(0))
                    }
                } finally {
                    reopened.close()
                }
            }

            // K2 must fail at open or on the first query.
            SessionDatabaseDriver(k2).use { driver ->
                try {
                    val wrongKeyDb = driver.driver.open(dbFile.absolutePath)
                    try {
                        wrongKeyDb.prepare("SELECT count(*) FROM sqlite_master").use { it.step() }
                        fail("Expected an exception when opening with another key")
                    } catch (e: Exception) {
                        println("WRONG-KEY-FAILURE type=${e.javaClass.name} at=firstQuery")
                    } finally {
                        runCatching { wrongKeyDb.close() }
                    }
                } catch (e: Exception) {
                    println("WRONG-KEY-FAILURE type=${e.javaClass.name} at=open")
                }
            }

            dir.deleteRecursively()
        } finally {
            if (dir.exists()) dir.deleteRecursively()
        }
    }

    @Test
    fun closedDriverRefusesToOpenAnything() {
        val dir = File(context.cacheDir, "sqlcipher-closed-${System.nanoTime()}")
        dir.mkdirs()
        try {
            val driver = SessionDatabaseDriver(SecretBytes.random(32, SecureRandom()))
            driver.close()
            val target = File(dir, "never.db")
            try {
                driver.driver.open(target.absolutePath)
                fail("Expected VaultLockedException")
            } catch (e: VaultLockedException) {
                // Expected: a wiped passphrase must never create a fresh database.
            }
            assertFalse(target.exists())
        } finally {
            dir.deleteRecursively()
        }
    }

    private fun File.contains(bytes: ByteArray): Boolean {
        val haystack = readBytes()
        if (bytes.isEmpty()) return false
        outer@ for (start in 0..haystack.size - bytes.size) {
            for (i in bytes.indices) {
                if (haystack[start + i] != bytes[i]) continue@outer
            }
            return true
        }
        return false
    }
}
