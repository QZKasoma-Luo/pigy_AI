# M1 讲解：安全设计

M1 做的是"数据锁得住"这件事：Keystore 密钥层级、保险库状态机、应用锁、设置页。面试时它能回答一类问题：**你怎么证明用户的数据不是被一个界面挡着，而是密钥本身打不开？**

## 30 秒讲法

> 我做了两层密钥。安全硬件里有一把密钥，每次使用都要系统先验证指纹或锁屏密码，它只用来解开一把随机主密钥；数据库和文件用主密钥派生的密钥加密。切后台超时、锁屏、手动上锁都会同步地把主密钥从内存抹掉，界面内容同时弹出返回栈。指纹不是界面开关——没验证就用密钥，系统直接抛异常。单元测试、模拟器上的仪器测试、两个走查脚本分别证明这些行为是真的。

英文讲法：

> I built a two-layer key hierarchy. A key in the secure hardware can only be used after the system verifies the user — fingerprint or screen lock — and it only unwraps a random master key. The database and files are encrypted with keys derived from that master key, and locking wipes them from memory. Authentication is not a UI gate: using the key without verification throws from the OS. Unit tests, instrumented tests on the emulator, and two walkthrough scripts prove each of these behaviours.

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

- **KEK**：Android Keystore 里的 AES-256-GCM 密钥，别名 `pigy.vault.kek.v1`，每次使用都要验证（timeout 0），接受三级生物识别或设备密码。设备有 StrongBox 就放 StrongBox，没有就退回 TEE。
- **主密钥**：32 字节随机数，只在解锁期间以 `SecretBytes` 的形式留在内存里。磁盘上只有它被 KEK 包裹后的密文（66 字节的 `master.key`）。
- **用途密钥**：主密钥从不直接使用，每个用途经 HKDF-SHA256（RFC 5869）派生一把，`info` 是 `pigy/v1/database` 或 `pigy/v1/files`，所以一个用途的密钥出问题不会牵连另一个。

### 解锁时序

```mermaid
sequenceDiagram
    participant UI as Unlock screen
    participant AL as AppLock
    participant V as DefaultVault
    participant KEK as Android Keystore
    participant S as System prompt
    UI->>AL: onScreenShown (first visit)
    AL->>V: beginUnlock()
    V->>V: read and decode master.key
    V->>KEK: newDecryptCipher(iv)
    V-->>AL: cipher (not usable yet)
    AL->>S: platform BiometricPrompt with CryptoObject(cipher)
    S->>S: user verifies: fingerprint or device PIN
    S-->>AL: authorized cipher
    AL->>V: completeUnlock(cipher)
    V->>V: doFinal -> master key; state = Unlocked(session)
    Note over UI: the root gate navigates into the session
```

### 上锁时发生什么

- **触发**：切到后台超过设定时间（立即 / 30 秒 / 1 分钟 / 5 分钟）、用户点"Lock now"、或系统锁屏状态改变。
- **同步翻转**：`vault.lock()` 先把状态立刻改成 Locked（CAS），保证内容页在下一帧画出来之前就退场；会话的实际关闭在 IO 调度器上排队做完。
- **清理顺序**：会话拥有的资源按创建顺序的**逆序**关闭（数据库、文件仓），然后所有派生密钥和主密钥被清零销毁。
- **界面**：根闸门（`PigyRoot`）看到状态变化就把会话路由整个弹出返回栈，ViewModels 和解密过的 UI 状态一起释放。所以上锁后再解锁，回到的是 Documents 标签页——返回栈被清空，这是已知取舍。

### 设置页

会话内导航的 `SettingsRoute`：自动上锁延时（四选一）、截屏保护开关、立即上锁、密钥保护级别（只读）、版本号。这两项设置存在保险库**外**的明文 DataStore 里，因为锁着的时候也要能读到延时和截屏开关。

## 为什么这么做，放弃了什么方案

### 两层密钥，而不是直接用 Keystore 密钥加密数据

Keystore 的密钥永远不离开安全硬件，每用一次都要系统先验证用户。如果拿它直接加密数据库，每翻一页都要弹一次指纹，而且硬件加解密速度也扛不住。所以它只做一件事：每次解锁做**一次**已验证的操作，解开主密钥。之后的一切都是软件加密，快，也不需要打扰用户。

### "每次使用都要验证"，而不是"验证后 N 秒有效"

密钥参数里 timeout 设成 0：没有"验证过之后 30 秒内免验证"的窗口。`BiometricPrompt.CryptoObject` 把一次验证和一次密钥操作绑在一起——验证成功，系统把授权的 cipher 交回来，这次 `doFinal` 能用，用完即失效。窗口期内任何拿到进程内存的东西都能乘机解密，去掉窗口就是去掉这条捷径。

### 指纹不是界面开关

这一点在模拟器上实测过：不经过系统验证直接调用密钥，`Cipher.doFinal` 抛 `javax.crypto.IllegalBlockSizeException`，cause 是 `android.security.KeyStoreException`。就算有 bug 让解锁页自己消失了，没有系统验证，密钥照样打不开数据。

### 为什么设备密码也能解锁；为什么新录指纹不失效

- **接受设备密码**：密钥只认生物识别的话，传感器坏了用户就永久出局；单独的应用密码则是另一把更弱的秘密。设备密码是 Android 安全模型的一等公民。
- **新录指纹不失效**：能录入新指纹的人本来就知道设备密码，而设备密码已经能解锁应用。让密钥失效只会毁数据，不增加安全。

### 移除锁屏会怎样

Keystore 会销毁所有要求用户验证的密钥。应用启动时发现包裹的主密钥还在、KEK 没了，进入"已失效"页，明确告诉用户数据无法恢复，唯一出路是清除后重新引导。实测：去掉设备锁屏 PIN 后启动应用 → "已失效"页；清除 → 回到引导页。

### StrongBox 和 TEE

StrongBox 是独立安全芯片，密钥和运算都不进主 CPU；TEE 是主芯片里的安全执行环境。这把密钥每次解锁只用一次，StrongBox 速度慢无所谓，所以**优先 StrongBox**。生成时如果抛 `StrongBoxUnavailableException`（比如芯片被别的密钥占满），退回 TEE 再生成一次。模拟器没有 TEE/StrongBox，实测 `protection()` 返回 Software（仅软件）；真机上的值待哥哥在 S25 Edge 上确认。

### 为什么用平台 `BiometricPrompt`，为什么不需要 Activity

minSdk 30 之后，AndroidX Biometric 的兼容代码没有用武之地；它的稳定版还要求 `FragmentActivity`，并且会把已废弃的 `USE_FINGERPRINT` 权限带进清单。平台 API 用 application context 就能构建弹窗，所以不需要 Activity。代价是模拟器上验证界面是系统界面里的浮层，应用收不到 `ON_STOP`；有些机型上它可能是个真正的 Activity。因此超时上锁只对"进入后台时保险库已解锁"的情况计时。这一点在真机上待确认。

### SQLCipher 用原始密钥形式；Tink 为什么分段、为什么文件名做 associated data；HKDF 的 info

- **SQLCipher**：派生的数据库密钥已经是 256 位均匀随机，直接用原始密钥形式（`x'<64 位十六进制>'`）传入，跳过它默认的口令 KDF。这条 key spec 按字节拼装，全程不经过 `String`。
- **Tink 流式加密**：文件可能很大，不能整体读进内存，所以用 AES-256-GCM-HKDF streaming，4 KiB 一段，每段独立认证；截断、重排、篡改都能被发现，小分段也让 M3 的 PDF 随机访问更便宜。文件名是 associated data：把 A 文件的密文换到 B 文件的名字下，认证会失败，防"换名冒用"。
- **HKDF 的 info 标签**：同一把主密钥派生多把用途密钥时，info 标签把用途写进派生过程。数据库密钥和文件密钥即使都被泄露，也无法从一把推出另一把。

### 上锁为什么是同步的；资源和密钥的清理顺序

锁必须先翻转状态再慢慢清理：如果先关数据库（可能是慢的 IO）再改状态，中间那几毫秒内容页还挂在屏幕上，而密钥已经没了。所以状态用 CAS 立即翻转，界面立刻退场；清理随后在 IO 调度器排队。清理顺序固定为资源逆序关闭、最后销毁密钥——先关用密钥的东西，再抹密钥。

### "说不清就按已锁定处理"

启动时读取初始状态：存储读失败 → 按 Locked 处理，让解锁路径重试；但**包裹密钥文件缺失或格式损坏、KEK 缺失或失效** → 进入 Invalidated，因为这不像是临时故障，继续假装能解锁只会骗用户。解锁中 AEADBadTagException（GCM 校验失败）同样进 Invalidated：要么密文被改过，要么密钥已经不对了，都意味着这把钥匙永远打不开了。

### 取消安全：操作一旦开始就做完

所有会改状态的操作在 mutex 里、`NonCancellable` 上下文中执行。用户按返回取消系统弹窗，取消的是**等待**；一旦某个状态转移开始（比如开始解包裹），即使协程被取消也要把它做完，否则会留下"密钥删了一半、状态还写着已解锁"的中间态。

### 自动上锁为什么既有计时又在回到前台时复查

后台进程可能被冻结，计时协程可能根本没跑。所以回到前台时用单调时钟复查实际经过的时间，超了就同步上锁——在第一帧画出来之前状态就是 Locked。

### 这套设计不防什么

root 过的系统、解锁状态下的内存取证、知道设备密码的人、用户自己启用的无障碍服务和输入法、对安全硬件本身的攻击。划界的原则：**威胁模型里写清楚**，而不是假装防了。

### 怎么证明它是对的

- **JVM 单元测试（154 个，CI 里跑）**：密钥派生对照 RFC 5869 测试向量；包裹密钥格式；保险库状态机（软件替身 KEK）；文件仓的往返、篡改、截断、换钥、改名；密钥字节的清零。
- **仪器测试（9 个，模拟器上跑）**：真 Keystore 密钥没有验证就用不了；SQLCipher 换一把密钥打不开、库文件里搜不到明文；去掉锁屏密钥被销毁。
- **走查脚本（模拟器）**：`e2e-applock.sh` 13 步走完整把锁的生命周期；`e2e-settings.sh` 10 步走设置页和手动上锁。每一步都真实点按 UI、读窗口状态。

## 可能被追问的问题

**"密钥在内存里清零真的清得干净吗？"**
分两半回答。能做的一半：主密钥和派生密钥用 `SecretBytes` 管起来，上锁关闭会话时逐个资源逆序关闭，然后逐字节清零销毁；SQLCipher 持有的口令数组也在关闭时清零。做不到的一半：托管运行时上对象可能被 GC 复制过、Tink 内部有自己的一份密钥副本，只能等回收。所以文档里写的是"best effort"，威胁模型里明确"解锁状态下的内存取证不设防"。

**"为什么不用 EncryptedSharedPreferences？"**
它是一次性读写键值对的工具，管不了整库和整文件；它的密钥也还是 Keystore 密钥，安全上不省任何事，反而多了 API 兼容包袱。我们的 DataStore 里只有两个不敏感设置（延时、截屏开关），明文放外面是故意的——锁着的时候也要能读。

**"数据库的 WAL 文件是明文吗？"**
不是。SQLCipher 是整库加密，`-wal`、`-shm`、`-journal` 都是库文件的一部分。实测：库里写入明文标记后，这几个文件里都搜不到标记的字节。

**"用户换手机数据怎么办？"**
带走不了，这是设计决定：密钥在旧手机的硬件里出不来，换机就是新开始，文档通过分享导出。备份和换机传输也被主动关掉了，防止"用户以为没备份、云端却有"。

**"如果 Keystore 的 GCM 校验失败说明什么？"**
说明包裹的主密钥密文被改过，或者这把密钥已经不是当初包它的那把（比如锁屏被重置过）。两种都意味着"永远解不开了"，应用直接进"已失效"状态，让用户知道真相而不是无限重试。

**"录第二枚指纹会把应用锁死吗？"**
不会，`setInvalidatedByBiometricEnrollment(false)`，并且实测录第二枚指纹后仍能正常解锁（手动验证，无自动化脚本）。理由见上：能录指纹的人已经知道设备密码。

**"为什么上锁后再解锁回到 Documents 而不是刚才的页面？"**
返回栈被整个弹掉是故意的：内容页的 ViewModel 里可能还留着解密过的状态，弹栈才能确保它们被释放。要恢复"刚才在哪"需要把导航状态也持久化，那是额外的泄露面。当前取舍：安全性优先。

## 关键代码在哪

| 内容 | 位置 |
|---|---|
| 密钥层级与保险库状态机 | `core/security/vault/DefaultVault.kt`、`VaultSession.kt`、`VaultState.kt` |
| Keystore 密钥（KEK） | `core/security/keystore/AndroidKeystoreKeyEncryptionKey.kt` |
| HKDF 派生 | `core/security/crypto/KeyDerivation.kt`、`KeyPurpose.kt` |
| 密钥字节的持有与清零 | `core/security/crypto/SecretBytes.kt` |
| 包裹密钥文件格式 | `core/security/crypto/WrappedKeyEnvelope.kt` |
| 系统验证弹窗 | `core/security/auth/BiometricPromptAuthorizer.kt` |
| 上锁编排与自动上锁 | `core/security/applock/AppLock.kt`、`AutoLock.kt` |
| 加密文件仓 | `core/security/storage/EncryptedFileStore.kt` |
| SQLCipher 驱动 | `core/security/storage/SessionDatabaseDriver.kt`、`SqlCipherKey.kt` |
| 根闸门导航（弹栈） | `ui/PigyRoot.kt`、`core/navigation/GateRoutes.kt` |
| 窗口 FLAG_SECURE | `MainActivity.kt` |
| 应用锁设置存储 | `core/settings/DataStoreSettingsRepository.kt` |
| 设置页 | `feature/settings/ui/SettingsScreen.kt`、`SettingsViewModel.kt` |
| 仪器测试 | `app/src/androidTest/.../AndroidKeystoreKeyEncryptionKeyTest.kt`、`SqlCipherDatabaseTest.kt` |
| 走查脚本 | `scripts/e2e-applock.sh`、`scripts/e2e-settings.sh` |

## 英文关键词

envelope encryption（信封加密）、key hierarchy（密钥层级）、Android Keystore、StrongBox、TEE（trusted execution environment）、user authentication per use（每次使用验证）、timeout 0、BiometricPrompt CryptoObject、AUTH_BIOMETRIC_STRONG / AUTH_DEVICE_CREDENTIAL、HKDF（RFC 5869）、key purpose label（用途标签）、SQLCipher raw key（原始密钥）、AEAD streaming encryption（流式认证加密）、associated data（关联数据）、synchronous lock（同步上锁）、navigation gate（导航闸门）、back stack pop（弹栈）、session teardown（会话清理）、key wiping（密钥清零）、cancel safety（取消安全）、key invalidation（密钥失效）、screen lock removal（移除锁屏）、FLAG_SECURE、walkthrough script（走查脚本）。
