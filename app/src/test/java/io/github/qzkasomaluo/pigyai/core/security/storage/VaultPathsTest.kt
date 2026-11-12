package io.github.qzkasomaluo.pigyai.core.security.storage

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class VaultPathsTest {

    @get:Rule
    val temporaryFolder = TemporaryFolder()

    @Test
    fun pathsFollowTheDocumentedLayout() {
        val paths = VaultPaths(temporaryFolder.root)
        assertEquals(File(temporaryFolder.root, "vault"), paths.root)
        assertEquals(File(paths.root, "master.key"), paths.wrappedKey)
        assertEquals(File(paths.root, "db/pigy.db"), paths.database)
        assertEquals(File(paths.root, "files"), paths.files)
    }
}

class VaultDirectoryWiperTest {

    @get:Rule
    val temporaryFolder = TemporaryFolder()

    @Test
    fun wipeRemovesTheRootAndEverythingUnderIt() {
        val paths = VaultPaths(temporaryFolder.root)
        paths.files.mkdirs()
        File(paths.files, "nested.txt").writeText("data")
        File(paths.root, "loose.txt").writeText("data")

        VaultDirectoryWiper(paths).wipe()

        assertFalse(paths.root.exists())
    }

    @Test
    fun wipeOfAMissingRootIsNotAnError() {
        val paths = VaultPaths(temporaryFolder.root)
        VaultDirectoryWiper(paths).wipe()
        assertFalse(paths.root.exists())
    }
}
