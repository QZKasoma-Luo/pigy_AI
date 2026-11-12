package io.github.qzkasomaluo.pigyai.core.security.storage

import java.io.File

/**
 * Where everything under vault protection lives: one directory, so a reset is one recursive delete.
 * See docs/SECURITY_DESIGN.md for the layout.
 */
class VaultPaths(filesDir: File) {
    val root: File = File(filesDir, "vault")
    val wrappedKey: File = File(root, "master.key")
    val database: File = File(root, "db/pigy.db")
    val files: File = File(root, "files")
}
