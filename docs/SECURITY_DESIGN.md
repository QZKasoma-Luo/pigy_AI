# Security design

How pigy protects what the user stores in it, what it defends against, and what it does not.

This is the design of record for milestone M1 (key hierarchy, vault, app lock, settings screen),
which is implemented and verified. Parts that arrive with later milestones (M3, M4) are marked
*(planned)*. The roadmap is in [PLAN.md](PLAN.md).

## Goals

- Content is readable only after the system has verified the user for that one unlock. The lock is
  enforced by the key store, not by a screen that could be skipped.
- Nothing readable is left on disk, in backups, or on screens outside the app.
- No cryptography is invented here. The app uses the Android Keystore, SQLCipher and Tink, and only
  decides how they fit together.

## Threat model

### What is protected

- **Content:** note text, reminder titles and details, scanned pages, thumbnails, document names.
- **Keys:** the master key and the keys derived from it.

### Who it is protected from

| Adversary | Defence |
|---|---|
| Someone holding the unlocked phone who does not know the screen-lock credential and has no enrolled fingerprint (a borrowed phone, a phone left on a desk) | Opening the vault needs a Keystore operation that the system authorises only after a Class 3 biometric or the device credential. The app locks itself after a period in the background. Screenshots and the recents preview are blocked by default (`FLAG_SECURE`); the user can turn this off in settings for casting or recording. |
| Someone who steals or finds the phone while it is locked or switched off | Android's file-based encryption comes first. On top of it the vault key stays wrapped by a hardware-held key, and credential guesses are rate-limited by the secure hardware. |
| Someone who obtains a copy of the app's files (cloud backup, device-to-device transfer, `adb backup`, a disk image) | Backup and transfer are switched off. The database and every stored file are ciphertext, and the key that unwraps them cannot leave the secure hardware of the original device. |
| Another app on the same device, without root | The app sandbox; no exported component except the launcher activity; nothing written to shared storage; no network permission. *(planned, M4)* Notifications show no content on the lock screen. *(planned, M3)* A PDF leaves the app only through an explicit share with a one-time URI grant. |
| A library that misbehaves or changes after an update | The permissions of the merged manifest are checked against an allowlist on every build; without `INTERNET`, no code in the process can upload anything; the Gradle distribution and the CI actions are pinned. |

### What is not defended

- **A rooted or compromised operating system.** It can read the process memory while the vault is
  unlocked, capture input and replace the app.
- **Memory forensics.** While unlocked, keys and content are in memory. After locking, keys are
  overwritten, but on a managed runtime that is best effort: copies may survive until reused.
- **Someone who knows the device PIN, pattern or password,** or who can force the user to unlock.
  The device credential is an accepted factor by design (see the trade-offs below).
- **Accessibility services and keyboards the user has enabled.** They see what the user sees and types.
- **The Google Play services scanner** *(M3)*. Pages are captured in its process before they reach pigy.
- **Attacks on the secure hardware itself,** and biometric spoofing beyond what Android's Class 3
  requirement covers.
- **Metadata.** Someone with access to the app's files can see how many encrypted files exist, their
  sizes and their timestamps.

### Trade-offs accepted

- **The device credential unlocks the app.** Biometric-only keys would lock the user out for good if
  the sensor failed, and a separate app passphrase would add a weaker secret to remember.
- **Removing the screen lock destroys the data.** The Keystore deletes keys that require user
  authentication when the secure lock screen is removed. The app says so plainly and offers a reset
  instead of crashing.
- **No backup means a lost phone is lost data.** Exporting a document is the user's way to keep a copy.

## Key hierarchy

```mermaid
flowchart TD
    KEK["Key-encryption key (KEK)<br/>AES-256-GCM in the Android Keystore, StrongBox or TEE<br/>user authentication required for every use"]
    MK["Master key<br/>32 random bytes, in memory only while unlocked"]
    DBK["Database key<br/>SQLCipher raw key"]
    FK["File key<br/>Tink AES-256-GCM-HKDF streaming"]
    KEK -- "wraps; stored as files/vault/master.key" --> MK
    MK -- "HKDF-SHA256, info pigy/v1/database" --> DBK
    MK -- "HKDF-SHA256, info pigy/v1/files" --> FK
```

Why two levels (envelope encryption):

- A Keystore key cannot encrypt a database page by page: it never leaves the hardware and every use
  needs the user. One authorised operation per unlock unwraps the master key; everything after that
  is fast software cryptography.
- The data keys exist only in memory and only while the vault is unlocked. Locking wipes them.
- The wrapping can change later (a new key policy, a second wrap for recovery) without re-encrypting
  any data.

### The key-encryption key

| Parameter | Value | Reason |
|---|---|---|
| Algorithm | AES-256-GCM; 12-byte IV generated by the Keystore; 128-bit tag | Authenticated encryption: a modified wrapped key is rejected, not decrypted to garbage. |
| User authentication | Required for every use (timeout 0); accepts `AUTH_BIOMETRIC_STRONG` or `AUTH_DEVICE_CREDENTIAL` | Each unlock is one operation that the system ties to one verification through `BiometricPrompt.CryptoObject`. There is no time window in which the key is usable without the user. This combination needs Android 11, hence minSdk 30. |
| Hardware | StrongBox when the device has it, otherwise the TEE | The key is used once per unlock, so StrongBox's lower speed does not matter. |
| Invalidation | Removing the screen lock destroys the key. Enrolling another fingerprint does not. | Whoever can enrol a fingerprint already knows the device credential, which unlocks the app anyway. |
| Alias | `pigy.vault.kek.v1` | |

The system prompt is the platform `android.hardware.biometrics.BiometricPrompt`. With minSdk 30 none
of the compatibility code in AndroidX Biometric applies; its stable release also requires a
`FragmentActivity` and adds the deprecated `USE_FINGERPRINT` permission to the manifest. The prompt
sits behind one interface (`UserAuthorizer`), so it can be swapped later.

### Derived keys

The master key is never used directly. Each purpose gets its own key through HKDF-SHA256 (RFC 5869)
with a purpose label as `info`, so a weakness in one use cannot expose the key of another.

## Data classification

| Tier | Data | Protected by | Readable while locked |
|---|---|---|---|
| Vault | Note text, reminder titles and details, scanned pages, thumbnails, document names | Database key or file key | No |
| Device-bound *(planned, M4)* | Reminder id and next trigger time | A second Keystore key without user authentication | Yes, by the app only: alarms must fire and be re-registered after a reboot while the vault is locked |
| Preferences | Auto-lock delay, screenshot protection | Nothing: not sensitive, and needed before unlock | Yes |
| Wrapped master key | `files/vault/master.key` | The KEK | It is ciphertext |

Everything under vault protection lives in one directory, `files/vault/`, so a reset is one
recursive delete plus the removal of the KEK.

## Storage formats

**Wrapped master key** (`files/vault/master.key`, 66 bytes):

| Offset | Length | Content |
|---|---|---|
| 0 | 4 | Magic `PGMK` |
| 4 | 1 | Format version, `0x01` |
| 5 | 1 | IV length, `0x0C` |
| 6 | 12 | IV |
| 18 | 48 | Master key encrypted with AES-256-GCM, followed by the 16-byte tag |

The associated data is the ASCII string `pigy.master-key.v1`. The file is replaced atomically
(write to a temporary file, then rename).

**Database.** SQLCipher 4 with its defaults (AES-256 per page, HMAC-SHA512 per page), opened through
the `SQLiteDriver` API that Room 3 uses. The key is passed in SQLCipher's raw-key form
(`x'<64 hex digits>'`), which skips the passphrase KDF: the key is already 256 uniformly random bits.

**Files.** Tink's AES-256-GCM-HKDF streaming construction with 4 KiB segments. Every file gets its
own key from a random salt, every segment is authenticated, and truncated or reordered segments are
detected. The file name is the associated data, so one file's ciphertext cannot be passed off under
another name. Small segments keep random access cheap, which PDF rendering needs in M3.

## Vault lifecycle

```mermaid
stateDiagram-v2
    [*] --> Uninitialized: no wrapped key on disk
    [*] --> Locked: wrapped key and KEK present
    Uninitialized --> Unlocked: setup, the user authorises the wrap
    Locked --> Unlocked: unlock, the user authorises the unwrap
    Unlocked --> Locked: lock, manual or after a timeout in the background
    Locked --> Invalidated: KEK missing or invalidated, or wrapped key corrupt
    Invalidated --> Uninitialized: reset, erase everything
```

- **Setup.** Create the KEK, get a cipher for wrapping, show the system prompt with that cipher. On
  success generate the master key, wrap it, store the result, and start a session.
- **Unlock.** Read the wrapped key, get a cipher for unwrapping, show the system prompt. On success
  unwrap the master key and start a session.
- **Session.** An unlocked vault has one session object. It derives the purpose keys and owns
  everything opened with them (the database, the file store).
- **Lock.** Close what the session owns in reverse order of creation, then overwrite the keys. In the
  UI the content destination is popped from the back stack, which clears its ViewModels and the
  decrypted state they hold. The state flips to Locked before `lock()` returns; the teardown runs
  afterwards on the IO dispatcher.
- **Manual lock.** The settings screen has a Lock now action. It marks the lock as user-requested
  before locking, so the unlock screen that appears does not answer it with an automatic system
  prompt; the user presses Unlock themselves. A successful setup or unlock clears the mark, and the
  mark is consumed by the first visit of the unlock screen.
- **Auto-lock.** A timer starts when the app leaves the foreground: immediately, 30 seconds,
  1 minute (default) or 5 minutes. The elapsed time is checked again on return, in case the process
  was frozen and the timer could not run. Only a backgrounding that starts while the vault is
  unlocked is timed. On some devices the system verification screen is a full activity that stops
  the app; with an immediate timeout, timing that pause would lock the vault again the moment the
  verification finishes. On the emulator the screen is an overlay and the app is not stopped; the
  behaviour on real hardware is still to be confirmed.
- **Reset.** Close the session, delete the wrapped key, the KEK and the vault directory.

## Rules for code

- Key material lives in `SecretBytes`, or in a `ByteArray` that is overwritten in a `finally` block.
  It is never put in a `String`, a log line or an exception message.
- Plaintext content is written to disk only for an export the user asked for.
- Anything opened with session keys is registered with the session, so locking closes it.
- A new primitive, parameter or key needs a line in this document in the same change.

## How it is verified

- **Unit tests (JVM, in CI):** key derivation against the RFC 5869 vectors; wrapped-key format;
  vault state machine with a software stand-in for the Keystore; file encryption round trip, tamper,
  truncation, wrong key and wrong name; key wiping on lock; the app lock and the auto-lock timer;
  the ViewModels of the lock and settings screens.
- **Instrumented tests (emulator, run locally):** the Keystore key refuses to work without user
  authentication (`Cipher.doFinal` throws `javax.crypto.IllegalBlockSizeException` caused by
  `android.security.KeyStoreException`); the key cannot be created on a device without a screen
  lock; a SQLCipher database cannot be opened with another key
  (`net.zetetic.database.sqlcipher.SQLiteNotADatabaseException` at `open()`), and its file, `-wal`,
  `-shm` and `-journal` contain no plaintext; a driver refuses to open anything after its session
  closed.
- **Walkthrough scripts (emulator, run locally):** `scripts/e2e-applock.sh` drives setup, lock on
  timeout, unlock, restart, a cancelled verification, rotation, and the invalidated and reset path
  after the screen lock is removed. `scripts/e2e-settings.sh` drives the settings screen: the
  auto-lock choices, `FLAG_SECURE` toggling, Lock now without an automatic prompt, and persistence
  across a restart. Both end with a check for crashes in logcat.
- **Checked by hand on the emulator:** enrolling a second fingerprint does not invalidate the vault.
- **Still to be confirmed on real hardware (Samsung S25 Edge):** the value of `protection()`, which
  is Software on the emulator because it has no secure hardware; and whether the system
  verification screen stops the app (see Auto-lock above).

Known trade-off: after a lock the app returns to the Documents tab, because the back stack was
cleared.

## Code map

| Concept in this document | Code |
|---|---|
| Key-encryption key | `core/security/keystore/AndroidKeystoreKeyEncryptionKey.kt` |
| Key hierarchy and state machine | `core/security/vault/DefaultVault.kt`, `VaultState.kt`, `VaultSession.kt` |
| Master key wrapping format | `core/security/crypto/WrappedKeyEnvelope.kt` |
| Key derivation (HKDF) | `core/security/crypto/KeyDerivation.kt`, `KeyPurpose.kt` |
| Key bytes in memory | `core/security/crypto/SecretBytes.kt` |
| Database encryption | `core/security/storage/SessionDatabaseDriver.kt`, `SqlCipherKey.kt` |
| File encryption | `core/security/storage/EncryptedFileStore.kt` |
| Vault directory layout and reset | `core/security/storage/VaultPaths.kt`, `VaultDirectoryWiper.kt` |
| System verification prompt | `core/security/auth/BiometricPromptAuthorizer.kt` |
| Lock orchestration | `core/security/applock/AppLock.kt` |
| Auto-lock timer | `core/security/applock/AutoLock.kt`, `MonotonicClock.kt` |
| Gate navigation and session scope | `ui/PigyRoot.kt`, `core/navigation/GateRoutes.kt` |
| `FLAG_SECURE` toggling | `MainActivity.kt` |
| App-lock settings storage | `core/settings/DataStoreSettingsRepository.kt`, `SecuritySettings.kt` |
| Settings screen | `feature/settings/ui/SettingsScreen.kt`, `SettingsViewModel.kt` |
| App-lock screens | `feature/applock/ui/` |
| Instrumented tests | `app/src/androidTest/java/io/github/qzkasomaluo/pigyai/core/security/` |
| Walkthrough scripts | `scripts/e2e-applock.sh`, `scripts/e2e-settings.sh` |
