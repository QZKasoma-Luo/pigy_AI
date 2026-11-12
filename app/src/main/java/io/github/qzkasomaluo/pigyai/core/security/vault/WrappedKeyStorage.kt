package io.github.qzkasomaluo.pigyai.core.security.vault

import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption

interface WrappedKeyStorage {
    fun read(): ByteArray?          // null when nothing is stored
    fun write(bytes: ByteArray)     // atomic replace
    fun delete()                    // no error when absent
}

/**
 * Stores the wrapped master key in one file, replaced atomically: the content is written to a
 * sibling `<name>.tmp`, synced to disk, then moved over the real file. A crash can leave at most
 * the temporary file behind; [delete] removes both.
 */
class FileWrappedKeyStorage(private val file: File) : WrappedKeyStorage {

    override fun read(): ByteArray? = if (file.isFile) file.readBytes() else null

    override fun write(bytes: ByteArray) {
        val parent = file.parentFile ?: File(".")
        parent.mkdirs()
        val tmp = File(parent, file.name + ".tmp")
        try {
            FileOutputStream(tmp).use { out ->
                out.write(bytes)
                out.flush()
                out.fd.sync()
            }
            Files.move(
                tmp.toPath(),
                file.toPath(),
                StandardCopyOption.ATOMIC_MOVE,
                StandardCopyOption.REPLACE_EXISTING,
            )
        } catch (t: Throwable) {
            tmp.delete()
            throw t
        }
    }

    override fun delete() {
        file.delete()
        File(file.parentFile ?: File("."), file.name + ".tmp").delete()
    }
}
