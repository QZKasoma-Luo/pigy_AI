# M1 explainer: security design

M1 built the part that keeps data locked: the key hierarchy, the vault state machine, the app lock and the settings screen. In an interview it answers a class of questions: **How do you show that user data is not merely hidden behind a screen, but genuinely undecryptable without the user?**

## 30-second version

> I used two levels of keys. A key in the secure hardware requires the system to verify the user by fingerprint or screen lock on every use, and it only unwraps a random master key; the database and files are encrypted with keys derived from that master key. Locking flips the state immediately, removes the content screen, and then wipes the keys from memory. So the fingerprint is not a UI switch: using the key without system verification makes the OS throw. Unit tests, instrumented tests on the emulator and two walkthrough scripts prove these behaviours.

Short English version:

> I built a two-level key hierarchy. A key in the secure hardware works only after the system has verified the user, by fingerprint or screen lock, and all it does is unwrap a random master key. The database and the files are encrypted with keys derived from that master key. Locking flips the state at once, removes the content from the screen, and then wipes the keys from memory. So the fingerprint is not a UI gate: using the key without verification makes the OS throw. Unit tests, instrumented tests on an emulator and two walkthrough scripts prove each of these behaviours.

## Design and data flow

### Key hierarchy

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

- **KEK.** An AES-256-GCM key in the Android Keystore, alias `pigy.vault.kek.v1`. Every use requires verification (timeout 0) and accepts a strong biometric (Class 3) or the device credential. It uses StrongBox when available, otherwise the TEE.
- **Master key.** 32 random bytes, kept in memory only while unlocked. On disk there is only the 66-byte file `files/vault/master.key`, which holds the master key encrypted by the KEK.
- **Purpose keys.** The master key is never used directly. Each purpose gets a key derived with HKDF-SHA256, with `info` set to `pigy/v1/database` and `pigy/v1/files`.

### Unlock sequence

```mermaid
sequenceDiagram
    participant UI as Unlock screen
    participant AL as AppLock
    participant V as DefaultVault
    participant KS as Android Keystore
    participant S as System prompt
    UI->>AL: unlock()
    AL->>V: beginUnlock()
    V->>V: read and decode master.key
    V->>KS: newDecryptCipher(iv)
    V-->>AL: cipher, not usable yet
    AL->>S: BiometricPrompt with CryptoObject(cipher)
    S->>S: user verifies by fingerprint or device PIN
    S-->>AL: the same cipher, now authorised
    AL->>V: completeUnlock(cipher)
    V->>V: doFinal gives the master key, state = Unlocked(session)
    Note over UI: the root gate navigates into the session
```

First-time setup uses the same flow in the opposite direction: generate the KEK, verify the user, generate the master key, encrypt it with the KEK and write it to disk.

### What happens on lock

- **Triggers.** The app spends longer than the configured time in the background (Immediately, 30 seconds, 1 minute, 5 minutes; default 1 minute); the user taps "Lock now" in Settings. A killed process also counts as locked, because the keys exist only in memory.
- **The state flips first.** When `lock()` returns, the state is already `Locked`. The content screen is gone before the next frame is drawn.
- **Then cleanup.** On the IO thread, resources registered to the session (database, file store) are closed in reverse creation order; finally the derived keys and the master key are zeroed.
- **UI.** The root navigation (`PigyRoot`) pops the entire content destination off the back stack, which destroys all ViewModels belonging to it and releases the decrypted UI state.
- **After a manual lock**, the verification prompt does not reappear immediately; the user taps "Unlock" when ready. After a timeout lock, returning to the app shows the prompt once.

### Settings

Auto-lock delay, screenshot protection, Lock now, key protection level (read-only), version. Two settings live in a plaintext DataStore **outside** the vault: they are not sensitive and must be readable while the vault is locked.

## Why this design, and what was rejected

### Two-level keys instead of encrypting data directly with the Keystore key

A Keystore key cannot leave the secure hardware, and we require user verification for every use. Encrypting the database directly with it would mean verifying once per page read or write, and the hardware is not fast enough. So it does one thing: a single verified operation per unlock, to unwrap the master key. Everything after that is software encryption in memory.

A side benefit: changing the verification policy later, or adding a recovery path, only requires re-wrapping the master key, not re-encrypting the data.

### "Verify on every use" instead of "valid for N seconds after verification"

With a timeout of 0 there is no window in which the key can be used freely after verification. `BiometricPrompt.CryptoObject` binds one verification to one key operation: after successful verification, the `Cipher` returned by the system can complete only that one `doFinal`. A window would let any code in the app process use the key again during it, without the user present.

This is also why minSdk is 30: the combination of "verify on every use" with "fingerprint or device credential" is supported only from Android 11.

### The fingerprint is not a UI switch

Tested on the emulator: using the key without system verification makes `Cipher.doFinal` throw `javax.crypto.IllegalBlockSizeException`, caused by `android.security.KeyStoreException`. Even if a UI bug bypassed the unlock screen, the master key cannot be unwrapped without system verification, and the database cannot be opened.

### The device credential can unlock; enrolling a new fingerprint does not invalidate the key; removing the screen lock does

- **Accept the device credential.** Fingerprint-only would lock the user out forever if the sensor broke. A separate app passphrase would add a weaker secret to remember.
- **A new fingerprint does not invalidate.** Anyone who can enrol a new fingerprint already knows the device credential, and the device credential can already unlock the app; invalidating the key would only destroy data. The code explicitly sets `setInvalidatedByBiometricEnrollment(false)`. Verified manually on the emulator: after enrolling a second fingerprint, unlock still works (no automated script).
- **Removing the screen lock.** The system destroys every key that requires user authentication, and the data cannot be recovered. When the app finds the key file still present but the KEK gone, it shows an "invalidated" screen that explains why and offers only "Erase and start over". The walkthrough script covers this path.

### StrongBox and TEE

StrongBox is a separate secure chip; the TEE is an isolated execution environment inside the main processor. The key is used once per unlock, so StrongBox's slower speed does not matter, and it is preferred. When the device reports StrongBox support, the key is generated with that requirement first; if that fails (`StrongBoxUnavailableException` or another `ProviderException`), generation is retried in the normal way.

Settings shows where the key actually lives. On the emulator it says "Software only" because the emulator has no secure hardware. **The value on the S25 Edge is still to be confirmed.**

### Use the platform's BiometricPrompt, not AndroidX Biometric

- With minSdk 30, none of the compatibility code in AndroidX Biometric is used.
- Its stable release is still 1.1.0, requires `FragmentActivity`, and brings the deprecated `USE_FINGERPRINT` permission into the manifest.
- The platform API can build the prompt with an application Context and does not need an Activity; callbacks land in the ViewModel's coroutine, so rotation does not matter. AndroidX also calls the same platform prompt with an application Context internally.
- The prompt sits behind the `UserAuthorizer` interface; changing the implementation later touches one class.

### SQLCipher raw key; Tink chunking and file names; HKDF labels

- **SQLCipher.** The database key is already 256 bits of uniform random data, so it is passed as a raw key, `x'<64 hex digits>'`, skipping SQLCipher's slow KDF for human passphrases. The bytes are assembled byte by byte and never pass through a `String`.
- **Tink streaming AEAD.** Files are split into 4 KiB chunks, each authenticated separately, so the whole file never has to be read into memory; truncation, reordering or modification fails on read. Small chunks also make random access cheap when M3 renders a PDF. The file name is associated data: renaming A's ciphertext to B makes the read fail.
- **HKDF `info` labels.** With the same master key, different labels produce unrelated keys. A problem with one purpose's key does not reveal another's.

### Locking is synchronous; navigation scopes the content lifetime

- **Synchronous.** If the app has timed out when it returns to the foreground, it must become `Locked` before the first frame, or old content flashes. The state flip is therefore synchronous; slow cleanup happens afterwards.
- **Navigation.** The root navigation has exactly one destination per vault state. On lock, the content destination is popped off the back stack, which destroys every ViewModel it owns. Switching screens with only a `when` would leave those ViewModels in the Activity, along with the decrypted content they hold.
- **Cost.** Unlocking returns to the Documents tab, not the screen the user left. A later version can remember non-sensitive information such as the active tab; it is on the M5 polish list.

### When in doubt, treat the vault as locked

The invalidated state gives the user an "erase all data" action, so it is entered only on hard evidence:

- the key file has the wrong format;
- the key file exists and the KEK is definitely missing, or the system reports it invalidated;
- GCM authentication fails during unwrap.

A file read error, a Keystore query error or a cancelled operation is not evidence; those leave the vault locked and let the user retry.

### Cancellation safety

Every vault operation can be cancelled while waiting for the lock, but runs to completion once started (inside `NonCancellable`). This came from a real issue found in review: cancelling the coroutine while it read the key file was caught by a generic `catch` and turned into the invalidated state.

### Auto-lock has two safeguards, and only times backgrounding while unlocked

- A timer starts when the app goes to the background and locks when it expires.
- The background process may be frozen by the system, so the timer coroutine never runs. On return to the foreground the app recomputes with the boot clock and locks synchronously if the timeout has passed.
- The timer starts only if the vault was unlocked when the app went to the background. Reason: on some devices the system verification screen is a full-screen page that makes the app think it went to the background; with the delay set to "Immediately", the user would be locked out right after verifying. On the emulator the verification UI is an overlay and does not trigger this. **Behaviour on a physical device is still to be confirmed.**

### What this design does not defend against

A rooted or compromised system; memory forensics while unlocked; someone who knows the device credential; accessibility services and input methods enabled by the user; attacks on the secure hardware itself; metadata such as file count, size and timestamps. All of this is in the threat model in `docs/SECURITY_DESIGN.md`. Stating what is not defended against is more credible than pretending everything is.

## How it is proven

| Method | Where it runs | What it proves |
|---|---|---|
| JVM unit tests | locally and in CI | HKDF against RFC 5869 test vectors; the key file format; every transition and failure path of the vault state machine (with a software key instead of the Keystore); file encryption round trip, tampering, truncation, key swap, rename; keys zeroed after lock; app-lock and timeout-lock logic; each screen's ViewModel |
| Instrumented tests | emulator | a real Keystore key cannot be used without user verification; a key cannot be created without a screen lock; a SQLCipher database cannot be opened with another key (`SQLiteNotADatabaseException` from `open()`), and the plaintext marker is absent from the database file and its `-wal`, `-shm`, `-journal`; a closed driver refuses to open the database |
| Walkthrough scripts | emulator | `scripts/e2e-applock.sh`: first-time setup, key file format, FLAG_SECURE, no lock after 5 seconds in the background, lock after 65 seconds, unlock required after a reboot, cancellation leaves the lock screen, rotation, invalidation and reset after removing the screen lock. `scripts/e2e-settings.sh`: every settings item, including the "Immediately" delay, the screenshot-protection switch, and no automatic prompt after a manual lock |

M1 finished with 154 unit tests, 9 instrumented tests, and two walkthrough scripts of 13 and 10 steps.

## Four bugs caught during development

Useful when an interviewer asks for a bug you found. All four were found in review, and all four got a test.

1. **Cancellation treated as failure.** Cancelling the unlock coroutine put the state into invalidated, showing the user the erase-data screen. Fixed by running the operation to completion once started.
2. **The database driver could still open a database after lock.** The key array had been zeroed; opening a database at an empty path then created one with an all-zero key. Fixed by refusing once the driver is closed.
3. **Waiting for verification inside the state-update retry loop.** `MutableStateFlow.update` reruns its block on contention; putting "wait for system verification" inside it could show the prompt twice. Fixed by getting the result first and updating the state afterwards.
4. **"Lock now" could lock the user out.** See "only times backgrounding while unlocked" above.

## Likely follow-up questions

**"Is zeroing keys in memory really clean?"**
What is possible: the master key and derived keys live in `SecretBytes` and are zeroed byte by byte on lock; the copy handed to SQLCipher is zeroed too. What is not possible: the runtime may have copied the object during garbage collection; Tink keeps its own copy of the key internally, and we can only let it be collected. The design document therefore says "best effort", and the threat model explicitly excludes memory forensics while unlocked.

**"Why not EncryptedSharedPreferences?"**
It only covers key-value pairs, not a whole database or large files; it is officially deprecated; and in its normal usage the key does not require user verification, so the app can decrypt at startup and cannot provide "no verification, no access".

**"Is the database WAL plaintext?"**
No. SQLCipher encrypts the WAL and rollback journal too. After the instrumented test writes a marked record, the marker is not found in the database file or its `-wal`, `-shm`, `-journal`.

**"What happens to data when the user changes phones?"**
It cannot be moved. The key is in the old phone's secure hardware and cannot be exported; system backup and device-to-device transfer are deliberately off. The user keeps a copy by exporting documents (M3). This is a trade-off recorded in the threat model: lose the phone, lose the data.

**"What does a GCM failure mean?"**
The key file's contents were modified or corrupted, or the alias in the Keystore no longer holds the original key. Neither can be decrypted, so the app enters the invalidated state.

**"Does enrolling a second fingerprint lock the app?"**
No. The reason and the verification are above.

**"Is the system verification screen drawn by you?"**
No, the system draws it; the fingerprint and credential never pass through the app. The app only receives one result: whether that `Cipher` can be used.

**"Why does unlock return to Documents instead of the previous screen?"**
Locking pops the whole content destination off the back stack so the decrypted UI state is released. The cost is losing the location. A later version can remember the tab; it is on the M5 list.

**"Is it still secure with screenshot protection off?"**
Turning it off is the user's choice, for casting demos. It is on by default and set when the window is created; it is cleared only after reading the setting as off.

## Where the key code lives

| What | Where |
|---|---|
| Vault state machine, session | `core/security/vault/DefaultVault.kt`, `VaultSession.kt`, `VaultState.kt` |
| Keystore key (KEK) | `core/security/keystore/AndroidKeystoreKeyEncryptionKey.kt` |
| HKDF derivation | `core/security/crypto/KeyDerivation.kt`, `KeyPurpose.kt` |
| Holding and zeroing key bytes | `core/security/crypto/SecretBytes.kt` |
| Key file format | `core/security/crypto/WrappedKeyEnvelope.kt` |
| System verification prompt | `core/security/auth/BiometricPromptAuthorizer.kt` |
| App-lock orchestration, timeout lock | `core/security/applock/AppLock.kt`, `AutoLock.kt` |
| Encrypted file store | `core/security/storage/EncryptedFileStore.kt` |
| SQLCipher driver | `core/security/storage/SessionDatabaseDriver.kt`, `SqlCipherKey.kt` |
| Root navigation gate | `ui/PigyRoot.kt`, `core/navigation/GateRoutes.kt` |
| FLAG_SECURE | `MainActivity.kt` |
| Settings storage | `core/settings/DataStoreSettingsRepository.kt` |
| Onboarding, unlock and invalidated screens | `feature/applock/ui/` |
| Settings screen | `feature/settings/ui/SettingsScreen.kt`, `SettingsViewModel.kt` |
| Instrumented tests | `app/src/androidTest/java/io/github/qzkasomaluo/pigyai/core/security/` |
| Walkthrough scripts | `scripts/e2e-applock.sh`, `scripts/e2e-settings.sh` |

## Key terms

envelope encryption, key hierarchy, key-encryption key / KEK, master key, key wrapping, Android Keystore, StrongBox, TEE / trusted execution environment, authentication required for every use, device credential, Class 3 biometric, CryptoObject, HKDF, key derivation, domain separation, authenticated encryption / AEAD, associated data, streaming AEAD, raw key, threat model, auto-lock, session, back stack, key invalidation, zeroization, cancellation safety, FLAG_SECURE, instrumented test, walkthrough script.
