package io.github.qzkasomaluo.pigyai.core.security.keystore

import android.app.KeyguardManager
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.qzkasomaluo.pigyai.core.security.storage.VaultDirectoryWiper
import io.github.qzkasomaluo.pigyai.core.security.storage.VaultPaths
import io.github.qzkasomaluo.pigyai.core.security.vault.DefaultVault
import io.github.qzkasomaluo.pigyai.core.security.vault.FileWrappedKeyStorage
import io.github.qzkasomaluo.pigyai.core.security.vault.VaultOperationException
import io.github.qzkasomaluo.pigyai.core.security.vault.VaultState
import java.io.File
import java.security.SecureRandom
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Assume.assumeFalse
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Exercises the real Android Keystore on the emulator.
 *
 * Tests that need a secure screen lock skip themselves with `assumeTrue(isDeviceSecure)`, so the
 * suite must be run once with a lock screen and once without.
 */
@RunWith(AndroidJUnit4::class)
class AndroidKeystoreKeyEncryptionKeyTest {

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val keyguardManager = context.getSystemService(KeyguardManager::class.java)!!
    private val kek = AndroidKeystoreKeyEncryptionKey(context, TEST_ALIAS)

    @After
    fun tearDown() {
        // The test key must never leak into the next test run.
        kek.delete()
    }

    @Test
    fun createExistsDelete() {
        assumeTrue(keyguardManager.isDeviceSecure)
        assertFalse(kek.exists())
        kek.create()
        assertTrue(kek.exists())
        kek.delete()
        assertFalse(kek.exists())
        kek.delete() // a second delete must not be an error
    }

    @Test
    fun encryptCipherProducesA12ByteIv() {
        assumeTrue(keyguardManager.isDeviceSecure)
        kek.create()
        assertEquals(12, kek.newEncryptCipher().iv.size)
    }

    @Test
    fun cipherRefusesToWorkWithoutUserAuthentication() {
        assumeTrue(keyguardManager.isDeviceSecure)
        kek.create()
        val cipher = kek.newEncryptCipher()
        try {
            cipher.doFinal(ByteArray(32))
            fail("Expected an exception when the key is used without user authentication")
        } catch (e: Exception) {
            // Log the concrete type so the failure mode is visible in the test output.
            println("NO-AUTH-FAILURE type=${e.javaClass.name} cause=${e.cause?.javaClass?.name}")
        }
    }

    @Test
    fun protectionIsNotUnknown() {
        assumeTrue(keyguardManager.isDeviceSecure)
        kek.create()
        val protection = kek.protection()
        println("PROTECTION value=$protection")
        assertNotEquals(KeyProtection.Unknown, protection)
    }

    @Test
    fun decryptCipherWithMissingKeyThrowsKeyInvalidated() {
        assertFalse(kek.exists())
        try {
            kek.newDecryptCipher(ByteArray(12))
            fail("Expected KeyInvalidatedException")
        } catch (e: KeyInvalidatedException) {
            // Expected.
        }
    }

    @Test
    fun createFailsWhenTheDeviceHasNoSecureLockScreen() {
        assumeFalse(keyguardManager.isDeviceSecure)
        try {
            kek.create()
            fail("Expected DeviceNotSecureException")
        } catch (e: DeviceNotSecureException) {
            // Expected.
        }
    }

    @Test
    fun completeSetupWithoutAuthorisationFailsAndCleansUp() {
        assumeTrue(keyguardManager.isDeviceSecure)
        val baseDir = File(context.cacheDir, "kek-test-vault-${System.nanoTime()}")
        val paths = VaultPaths(baseDir)
        val storage = FileWrappedKeyStorage(paths.wrappedKey)
        val vault = DefaultVault(
            keyEncryptionKey = kek,
            storage = storage,
            dataWiper = VaultDirectoryWiper(paths),
            secureRandom = SecureRandom(),
            ioDispatcher = Dispatchers.IO,
            scope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
        )
        try {
            runBlocking {
                val cipher = vault.beginSetup()
                try {
                    vault.completeSetup(cipher)
                    fail("Expected VaultOperationException")
                } catch (e: VaultOperationException) {
                    println("SETUP-FAILURE cause=${e.cause?.javaClass?.name}")
                }
                assertEquals(VaultState.Uninitialized, vault.state.value)
                assertNull(storage.read())
                assertFalse(kek.exists())
            }
        } finally {
            baseDir.deleteRecursively()
        }
    }

    private companion object {
        const val TEST_ALIAS = "pigy.test.kek"
    }
}
