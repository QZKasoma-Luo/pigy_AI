package io.github.qzkasomaluo.pigyai.core.security.crypto

/**
 * What a derived key is for. The label is the HKDF info, so a released label must never change.
 */
enum class KeyPurpose(val label: String) {
    Database("pigy/v1/database"),
    Files("pigy/v1/files"),
}
