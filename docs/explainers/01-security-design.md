# M1 讲解：安全设计

M1 做的是"数据锁得住"：密钥层级、保险库状态机、应用锁、设置页。面试时它回答一类问题：**你怎么证明用户的数据不是被一个界面挡着，而是没有用户本人就真的解不开？**

## 30 秒讲法

> 我用了两层密钥。安全硬件里有一把密钥，每用一次都要系统先验证指纹或锁屏密码，它只负责解开一把随机主密钥；数据库和文件用主密钥派生出的密钥加密。上锁时状态立刻翻转，内容页当场退出，密钥随后从内存清零。所以指纹不是一个界面开关：不经过系统验证去用那把密钥，系统会直接抛异常。这些行为分别由单元测试、模拟器上的仪器测试和两个走查脚本证明。

英文讲法：

> I built a two-level key hierarchy. A key in the secure hardware works only after the system has verified the user, by fingerprint or screen lock, and all it does is unwrap a random master key. The database and the files are encrypted with keys derived from that master key. Locking flips the state at once, removes the content from the screen, and then wipes the keys from memory. So the fingerprint is not a UI gate: using the key without verification makes the OS throw. Unit tests, instrumented tests on an emulator and two walkthrough scripts prove each of these behaviours.

## 设计与数据流

### 密钥层级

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

- **KEK。** Android Keystore 里的 AES-256-GCM 密钥，别名 `pigy.vault.kek.v1`。每次使用都要验证（超时设为 0），接受强生物识别（Class 3）或设备密码。设备有 StrongBox 就放 StrongBox，否则放 TEE。
- **主密钥。** 32 字节随机数，只在解锁期间留在内存里。磁盘上只有它被 KEK 加密后的 66 字节文件 `files/vault/master.key`。
- **用途密钥。** 主密钥从不直接使用。每个用途经 HKDF-SHA256 派生一把，`info` 分别是 `pigy/v1/database` 和 `pigy/v1/files`。

### 解锁时序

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

首次设置是同一套流程，方向相反：先生成 KEK，验证后生成主密钥并用 KEK 加密存盘。

### 上锁时发生什么

- **谁会触发。** 应用在后台超过设定时间（立即、30 秒、1 分钟、5 分钟，默认 1 分钟）；用户在设置页点"立即上锁"。进程被杀也等于上锁，因为密钥只在内存里。
- **状态先翻转。** `lock()` 返回时状态已经是 Locked。内容页在下一帧画出来之前就退出了。
- **然后清理。** 在 IO 线程上，按创建的逆序关闭会话名下的资源（数据库、文件仓），最后把派生密钥和主密钥清零。
- **界面。** 根导航（`PigyRoot`）把整个内容目的地弹出返回栈，它名下所有 ViewModel 随之销毁，解密后的界面状态一起释放。
- **手动上锁之后**不会马上自动弹出验证窗，等用户自己点"解锁"。超时上锁后回到应用，会自动弹一次。

### 设置页

自动上锁延时、截屏保护、立即上锁、密钥保护级别（只读）、版本号。两项设置存在保险库**之外**的明文 DataStore 里：它们不敏感，而且上锁状态下就要用。

## 为什么这么做，放弃了什么方案

### 两层密钥，而不是直接用 Keystore 密钥加密数据

Keystore 的密钥不能离开安全硬件，而且我们要求它每用一次都验证用户。拿它直接加密数据库的话，每读写一页都要验证一次，硬件的速度也不够。所以它只做一件事：每次解锁做**一次**经过验证的操作，解开主密钥。之后全是内存里的软件加解密。

附带的好处：将来要换验证策略，或者加一条恢复途径，只需要把主密钥重新包一次，不用重新加密数据。

### "每次使用都验证"，而不是"验证后 N 秒内有效"

超时设成 0，就没有"验证过之后一段时间内随便用"的窗口。`BiometricPrompt.CryptoObject` 把一次验证绑在一次密钥操作上：验证成功后，系统交回的那个 `Cipher` 只能完成这一次 `doFinal`。如果留了窗口，窗口期内应用进程里的任何代码都能再用这把密钥，不需要用户在场。

这也是 minSdk 定在 30 的原因："每次使用都验证，指纹或设备密码二选一"这个组合从 Android 11 才支持。

### 指纹不是界面开关

在模拟器上实测：不经过系统验证直接用这把密钥，`Cipher.doFinal` 抛 `javax.crypto.IllegalBlockSizeException`，cause 是 `android.security.KeyStoreException`。就算界面上有 bug 让解锁页被绕过，没有系统验证，主密钥解不出来，数据库也就打不开。

### 设备密码也能解锁；新录指纹不让密钥失效；移除锁屏会让密钥失效

- **接受设备密码。** 只认指纹的话，传感器坏了用户就永远进不去。另设一个应用密码，则是多一个更弱、更容易忘的秘密。
- **新录指纹不失效。** 能录入新指纹的人必然已经知道设备密码，而设备密码本来就能解锁应用，让密钥失效只会毁掉数据。代码里显式写了 `setInvalidatedByBiometricEnrollment(false)`。在模拟器上手动验证过：录入第二枚指纹后仍能解锁（没有自动化脚本）。
- **移除锁屏。** 系统会销毁所有要求用户验证的密钥，数据无法恢复。应用发现密钥文件还在而 KEK 没了，就进入"已失效"页，说明原因，只提供"清除并重新开始"。走查脚本覆盖了这条路径。

### StrongBox 和 TEE

StrongBox 是独立的安全芯片；TEE 是主处理器里隔离出来的执行环境。这把密钥每次解锁只用一次，StrongBox 慢一点没有影响，所以优先用它。设备声明支持 StrongBox 时先带这个要求生成，失败（`StrongBoxUnavailableException` 或其他 `ProviderException`）就退回普通方式再生成一次。

设置页会显示密钥实际落在哪里。模拟器上显示"Software only"，因为模拟器没有安全硬件。**S25 Edge 上的实际值待确认。**

### 用平台自带的 `BiometricPrompt`，不用 AndroidX Biometric

- minSdk 30 之后，AndroidX Biometric 里的兼容代码一行都用不上。
- 它的稳定版还停在 1.1.0，要求 `FragmentActivity`，并把已废弃的 `USE_FINGERPRINT` 权限带进清单。
- 平台接口用应用级的 Context 就能构建弹窗，不需要持有 Activity；回调落在 ViewModel 的协程里，旋转屏幕不受影响。AndroidX 内部也是用应用 Context 调用同一个平台弹窗。
- 弹窗被包在 `UserAuthorizer` 接口后面，将来要换实现只动一个类。

### SQLCipher 的原始密钥；Tink 的分段和文件名；HKDF 的标签

- **SQLCipher。** 数据库密钥已经是 256 位均匀随机数，所以用原始密钥形式 `x'<64 位十六进制>'` 传入，跳过它为"人类口令"准备的慢速 KDF。这串字节是逐字节拼出来的，全程不经过 `String`。
- **Tink 流式加密。** 文件按 4 KiB 分段，每段单独认证，不用把整个文件读进内存；被截断、被调换顺序、被改动都会在读取时报错。分段小，M3 渲染 PDF 时随机读取才便宜。文件名作为 associated data：把 A 的密文改名成 B，读取会失败。
- **HKDF 的 `info` 标签。** 同一把主密钥，标签不同，派生出的密钥互不相关。一个用途的密钥出了问题，推不出另一个用途的密钥。

### 上锁是同步的；用导航限定内容的生命周期

- **同步。** 应用回到前台时如果已经超时，必须在画第一帧之前变成 Locked，否则旧内容会闪一下。所以状态翻转是同步的，慢的清理放到后面做。
- **导航。** 根导航对每个保险库状态只有一个目的地。上锁时内容目的地被弹出返回栈，它名下所有 ViewModel 都会被销毁。只用 `when` 切换界面的话，这些 ViewModel 会留在 Activity 里，连同它们持有的解密内容。
- **代价。** 解锁后回到的是"文档"标签页，不是离开时的页面。以后可以只记住"在哪个标签页"这类不敏感的信息，列在 M5 的打磨项里。

### 说不清的时候按"已锁定"处理

"已失效"状态会给用户一个"清除全部数据"的入口，所以只有拿到确凿证据才能进入：

- 密钥文件格式不对；
- 密钥文件在，KEK 确实不存在，或者系统报告它已失效；
- 解包时 GCM 校验失败。

读文件出错、查询 Keystore 出错、操作被取消，都不算证据，一律按"已锁定"处理，让用户重试。

### 取消安全

保险库的每个操作，等锁的时候可以被取消，一旦开始就做完（放在 `NonCancellable` 里）。起因是评审时发现的一个真实问题：解锁读密钥文件时协程被取消，被通用的 `catch` 当成了失败，状态变成"已失效"。

### 自动上锁有两道保险，而且只对"已解锁"的后台计时

- 进入后台时启动计时，到点上锁。
- 后台进程可能被系统冻结，计时协程没机会跑。所以回到前台时用开机时钟再算一次，超时就同步上锁。
- 只有进入后台时保险库是已解锁的，才计时。原因：有些机型的系统验证界面是一个盖住应用的页面，会让应用以为自己进了后台；如果延时设成"立即"，用户刚验证完，回到应用又会被锁上。模拟器上的验证界面是浮层，不会触发这个情况。**真机上的表现待确认。**

### 这套设计不防什么

已经 root 或被攻破的系统；解锁状态下的内存取证；知道设备密码的人；用户自己启用的无障碍服务和输入法；对安全硬件本身的攻击；文件数量、大小、时间这类元数据。这些都写在 `docs/SECURITY_DESIGN.md` 的威胁模型里。写清楚不防什么，比假装什么都防更可信。

## 怎么证明它是对的

| 手段 | 在哪跑 | 证明了什么 |
|---|---|---|
| JVM 单元测试 | 本机和 CI | HKDF 对照 RFC 5869 的测试向量；密钥文件格式；保险库状态机的每条转移和失败路径（用软件密钥代替 Keystore）；文件加密的往返、篡改、截断、换密钥、改名；上锁后密钥被清零；应用锁和超时上锁的逻辑；各页面的 ViewModel |
| 仪器测试 | 模拟器 | 真实 Keystore 密钥没有用户验证就用不了；没有锁屏时无法创建密钥；SQLCipher 数据库换一把密钥打不开（`open()` 阶段抛 `SQLiteNotADatabaseException`），库文件和 `-wal`、`-shm`、`-journal` 里搜不到明文；驱动关闭后拒绝再开库 |
| 走查脚本 | 模拟器 | `scripts/e2e-applock.sh`：首次设置、密钥文件格式、防截屏标记、后台 5 秒不锁、65 秒上锁、重启后要解锁、取消验证后停在锁定页、旋转屏幕、移除锁屏后的"已失效"和重置。`scripts/e2e-settings.sh`：设置页的每一项，包括"立即"延时、截屏保护开关、手动上锁后不自动弹窗 |

M1 结束时：154 个单元测试，9 个仪器测试，两个走查脚本分别是 13 步和 10 步。

## 开发中抓到的四个问题

面试官问"讲一个你发现的 bug"时可以用。四个都是评审时发现的，都补了测试。

1. **取消被当成失败。** 解锁时协程被取消，状态误入"已失效"，用户会看到清除数据的页面。改成操作一旦开始就做完。
2. **上锁后的数据库驱动还能开库。** 密钥数组已被清零，这时在一个空路径上开库，会用全零密钥新建一个数据库。改成驱动关闭后直接拒绝。
3. **等待验证写进了状态更新的重试循环。** `MutableStateFlow.update` 的代码块在冲突时会重跑；把"等待系统验证"写在里面，就可能多弹一次验证。改成先拿到结果，再更新状态。
4. **"立即上锁"可能把用户锁在外面。** 见上文"只对已解锁的后台计时"。

## 可能被追问的问题

**"密钥在内存里清零，真的清得干净吗？"**
能做到的：主密钥和派生密钥都放在 `SecretBytes` 里，上锁时逐字节清零；交给 SQLCipher 的那份也清零。做不到的：运行时可能在垃圾回收时复制过对象；Tink 内部自己留了一份密钥副本，我们只能放手等它被回收。所以设计文档里写的是"尽力而为"，威胁模型里明说不防解锁状态下的内存取证。

**"为什么不用 EncryptedSharedPreferences？"**
它只管键值对，管不了整个数据库和大文件；官方已经把它标为弃用；按它的常规用法，密钥不要求用户验证，应用一启动就能解开，做不到"不验证就打不开"。

**"数据库的 WAL 文件是明文吗？"**
不是。SQLCipher 对 WAL 和回滚日志同样加密。仪器测试写入一条带标记的记录后，在库文件和 `-wal`、`-shm`、`-journal` 里都搜不到这个标记。

**"用户换手机，数据怎么办？"**
带不走。密钥在旧手机的安全硬件里，导不出来；系统备份和换机传输也主动关掉了。用户要留副本，靠导出文档（M3 做）。这是写在威胁模型里的取舍：丢了手机就丢了数据。

**"GCM 校验失败说明什么？"**
说明密钥文件的内容被改动或损坏了，或者 Keystore 里那个别名下已经不是当初的那把密钥。两种情况都解不开了，所以进入"已失效"。

**"录第二枚指纹会把应用锁死吗？"**
不会。原因和验证方式见上文。

**"系统验证界面是你们自己画的吗？"**
不是，是系统画的，指纹和密码都不经过应用。应用只拿到一个结果：那个 `Cipher` 能不能用。

**"为什么解锁后回到文档页，而不是刚才的页面？"**
上锁时整个内容目的地被弹出返回栈，这样解密后的界面状态才会被释放。代价是位置丢了。以后可以只记住标签页，列在 M5。

**"截屏保护关掉之后还安全吗？"**
关掉是为了投屏演示，是用户自己的选择。默认是开的，而且窗口一创建就先设上，读到设置为"关"才取消。

## 关键代码在哪

| 内容 | 位置 |
|---|---|
| 保险库状态机、会话 | `core/security/vault/DefaultVault.kt`、`VaultSession.kt`、`VaultState.kt` |
| Keystore 密钥（KEK） | `core/security/keystore/AndroidKeystoreKeyEncryptionKey.kt` |
| HKDF 派生 | `core/security/crypto/KeyDerivation.kt`、`KeyPurpose.kt` |
| 密钥字节的持有与清零 | `core/security/crypto/SecretBytes.kt` |
| 密钥文件格式 | `core/security/crypto/WrappedKeyEnvelope.kt` |
| 系统验证弹窗 | `core/security/auth/BiometricPromptAuthorizer.kt` |
| 应用锁编排、超时上锁 | `core/security/applock/AppLock.kt`、`AutoLock.kt` |
| 加密文件仓 | `core/security/storage/EncryptedFileStore.kt` |
| SQLCipher 驱动 | `core/security/storage/SessionDatabaseDriver.kt`、`SqlCipherKey.kt` |
| 根导航闸门 | `ui/PigyRoot.kt`、`core/navigation/GateRoutes.kt` |
| 防截屏标记 | `MainActivity.kt` |
| 设置的存储 | `core/settings/DataStoreSettingsRepository.kt` |
| 引导、解锁、失效页 | `feature/applock/ui/` |
| 设置页 | `feature/settings/ui/SettingsScreen.kt`、`SettingsViewModel.kt` |
| 仪器测试 | `app/src/androidTest/java/io/github/qzkasomaluo/pigyai/core/security/` |
| 走查脚本 | `scripts/e2e-applock.sh`、`scripts/e2e-settings.sh` |

## 英文关键词

envelope encryption（信封加密）、key hierarchy（密钥层级）、key-encryption key / KEK（包裹密钥的密钥）、master key（主密钥）、key wrapping（密钥包裹）、Android Keystore、StrongBox、TEE / trusted execution environment（可信执行环境）、authentication required for every use（每次使用都验证）、device credential（设备密码）、Class 3 biometric（强生物识别）、CryptoObject、HKDF、key derivation（密钥派生）、domain separation（用途隔离）、authenticated encryption / AEAD（认证加密）、associated data（关联数据）、streaming AEAD（流式认证加密）、raw key（原始密钥）、threat model（威胁模型）、auto-lock（自动上锁）、session（会话）、back stack（返回栈）、key invalidation（密钥失效）、zeroization（清零）、cancellation safety（取消安全）、FLAG_SECURE、instrumented test（仪器测试）、walkthrough script（走查脚本）。
