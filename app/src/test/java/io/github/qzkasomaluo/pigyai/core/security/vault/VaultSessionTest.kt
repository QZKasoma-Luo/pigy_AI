package io.github.qzkasomaluo.pigyai.core.security.vault

import io.github.qzkasomaluo.pigyai.core.security.crypto.KeyPurpose
import io.github.qzkasomaluo.pigyai.core.security.crypto.SecretBytes
import kotlinx.coroutines.CancellationException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class VaultSessionTest {

    private fun session() = VaultSession(SecretBytes(ByteArray(32) { it.toByte() }))

    @Test
    fun derivedKeysDifferByPurposeAndAreCachedPerPurpose() {
        val session = session()
        val db1 = session.key(KeyPurpose.Database)
        val db2 = session.key(KeyPurpose.Database)
        val files = session.key(KeyPurpose.Files)
        assertSame(db1, db2)
        db1.use { a -> files.use { b -> assertFalse(a.contentEquals(b)) } }
    }

    @Test
    fun resourcesAreCreatedOnceAndClosedInReverseCreationOrder() {
        val session = session()
        val events = mutableListOf<String>()
        val keyA = ResourceKey<AutoCloseable>("a")
        val keyB = ResourceKey<AutoCloseable>("b")
        val first = session.resource(keyA) { AutoCloseable { events += "close-a" } }
        val second = session.resource(keyB) { AutoCloseable { events += "close-b" } }
        assertSame(first, session.resource(keyA) { throw AssertionError("must not be created twice") })
        assertSame(second, session.resource(keyB) { throw AssertionError("must not be created twice") })
        session.close()
        assertEquals(listOf("close-b", "close-a"), events)
    }

    @Test
    fun aFailingResourceCloseDoesNotStopTheOthersOrTheKeyWipe() {
        val session = session()
        val events = mutableListOf<String>()
        val badKey = ResourceKey<AutoCloseable>("bad")
        val goodKey = ResourceKey<AutoCloseable>("good")
        val key = session.key(KeyPurpose.Database)
        session.resource(badKey) {
            AutoCloseable {
                events += "close-bad"
                throw IllegalStateException("boom")
            }
        }
        session.resource(goodKey) { AutoCloseable { events += "close-good" } }
        session.close() // must not throw
        assertEquals(listOf("close-good", "close-bad"), events)
        assertTrue(key.isDestroyed)
        assertFalse(session.isOpen)
    }

    @Test
    fun aClosedSessionRejectsKeysAndResources() {
        val session = session()
        session.close()
        assertThrows(VaultLockedException::class.java) { session.key(KeyPurpose.Database) }
        assertThrows(VaultLockedException::class.java) {
            session.resource(ResourceKey<AutoCloseable>("r")) { throw AssertionError("must not run") }
        }
    }

    @Test
    fun lockedExceptionIsACancellationException() {
        val session = session()
        session.close()
        val e = assertThrows(VaultLockedException::class.java) { session.key(KeyPurpose.Database) }
        assertTrue(e is CancellationException)
    }

    @Test
    fun closeDestroysPreviouslyHandedOutKeys() {
        val session = session()
        val databaseKey = session.key(KeyPurpose.Database)
        val filesKey = session.key(KeyPurpose.Files)
        session.close()
        assertTrue(databaseKey.isDestroyed)
        assertTrue(filesKey.isDestroyed)
    }

    @Test
    fun closeIsIdempotent() {
        val session = session()
        session.close()
        session.close()
        assertFalse(session.isOpen)
    }

    @Test
    fun aThrowingCreateRegistersNothing() {
        val session = session()
        val key = ResourceKey<AutoCloseable>("r")
        var attempts = 0
        assertThrows(IllegalStateException::class.java) {
            session.resource(key) {
                attempts++
                if (attempts == 1) throw IllegalStateException("first call fails")
                AutoCloseable { }
            }
        }
        val resource = session.resource(key) {
            attempts++
            AutoCloseable { }
        }
        assertEquals(2, attempts)
        assertNotNull(resource)
    }
}
