package io.github.qzkasomaluo.pigyai.core.settings

/** How long the app may stay in the background before the vault locks itself. */
enum class AutoLockTimeout(val millis: Long) {
    Immediately(0),
    ThirtySeconds(30_000),
    OneMinute(60_000),
    FiveMinutes(300_000),
}

/**
 * The app-lock settings. Both values are deliberately not sensitive: they are stored in
 * plaintext (outside the vault directory) because they must be readable while the vault is
 * locked (see docs/SECURITY_DESIGN.md, data classification).
 */
data class SecuritySettings(
    val autoLockTimeout: AutoLockTimeout = AutoLockTimeout.OneMinute,
    val screenshotProtection: Boolean = true,
)
