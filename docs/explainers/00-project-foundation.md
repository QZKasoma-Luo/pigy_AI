# M0 讲解：工程地基

这一步没有做任何功能，做的是"以后每一行代码都要经过的关卡"：能编译的应用外壳、权限白名单检查、CI。面试时它能回答一类问题：**你怎么保证项目的安全和质量不是靠自觉？**

## 30 秒讲法

> 我先搭了地基再写功能。应用是单模块的 Compose 工程，底部三个标签页。我写了一个 Gradle 任务，把最终合并出来的清单里的权限和一份白名单逐项比对，多一项少一项都会让构建失败。它在我引入 Google 的扫描库时就起了作用：那个库通过依赖悄悄带进了联网权限，被检查拦了下来。CI 每次推送都跑编译、单元测试、lint 和这项检查。

英文讲法：

> Before any feature, I built the guard rails. A Gradle task compares the permissions in the merged manifest against an allowlist and fails the build on any difference. It paid off immediately: when I added Google's document scanner, a transitive telemetry library tried to bring in `INTERNET`, and the build caught it. CI runs build, unit tests, lint and this check on every push.

## 做了什么

- **应用外壳。** 单 Activity，Compose 和 Material 3，底部三个标签页，各有一个空状态页面；浅色和深色主题。
- **权限白名单检查。** `verifyDebugPermissions` 和 `verifyReleasePermissions` 两个 Gradle 任务。
- **关闭备份。** 应用数据不进云备份，也不参与换机传输。
- **CI。** GitHub Actions 每次推送运行编译、单元测试、lint 和权限检查。
- **供应链上的两处固定。** Gradle 发行包按 SHA-256 校验；CI 用到的 action 固定到具体提交。

## 为什么这么做

### 权限白名单：防的是依赖库，不是自己

安卓打包时会把所有依赖库的清单合并进应用的清单。库在自己的清单里声明一个权限，应用就拥有了这个权限，而应用自己的 `AndroidManifest.xml` 里一个字都不会变。所以只审查自己写的清单是不够的。

这项检查读的是**合并后**的清单，和 `app/permissions-allowlist.txt` 比对：

- 清单里有、白名单里没有：构建失败，提示是哪个权限。
- 白名单里有、清单里已经不用：同样失败。这样白名单不会变成一份过时的清单。
- 每加一行都要在同一次提交里写明理由。

**实际拦到的一次。** 试接 ML Kit 文档扫描库时，构建报出两个白名单之外的权限：`INTERNET` 和 `ACCESS_NETWORK_STATE`。查合并报告，来源是 `com.google.android.datatransport:transport-backend-cct`，这是 Google 用来上传使用统计的组件，由扫描库间接引入。

处理办法（已在试验分支验证，正式接入在 M3）：

1. 在清单里用 `tools:node="remove"` 去掉这两个权限。应用没有联网权限，进程里的任何代码都发不出网络请求，包括第三方库。
2. 把上传通道的注册项也去掉，统计事件直接被丢弃，不会在应用的数据库里排队。

在 Android 17 模拟器上实测：应用不持有任何联网权限，照样完成了一次完整扫描，拿回 1 页 PDF 和 1 张 JPEG；日志里出现 `Transport backend 'cct' is not registered`；统计事件库里是 0 条。扫描界面之所以不受影响，是因为它运行在 Google Play 服务的进程里，不在我们的应用里。

**顺带查清的一件事。** 扫描结果是明文文件，落在应用自己的缓存目录 `cache/mlkit_docscan_ui_client/` 里。所以 M3 接入时，导入后必须立刻加密入库并删掉这些明文文件。

### 关闭备份：只写 `allowBackup="false"` 不够

从 Android 12 起，换机时的设备间传输不再受 `allowBackup` 控制。所以除了 `allowBackup="false"`，还配了一份数据提取规则，把云备份和设备间传输的所有目录都排除掉。Android 11 不认这份新规则，另用 `fullBackupContent="false"` 覆盖。lint 会检查这一点。

### CI：最小权限，固定到提交

- 工作流只声明 `contents: read`。它只需要读代码，不需要写仓库的权限。
- 第三方 action 写的是提交哈希而不是 `v7` 这样的标签。标签可以被改指到别的代码，哈希不能。
- `setup-gradle` 会校验 `gradle-wrapper.jar`；`gradle-wrapper.properties` 里写了发行包的 SHA-256，下载到被替换的包会直接失败。

### 几个版本上的选择

- **AGP 9.5 自带 Kotlin 编译。** 不再应用 `kotlin-android` 插件。
- **KSP 用 2.3.12。** 2.3.13 被官方标注有并发问题。
- **Navigation Compose，没用 Navigation 3。** 三个标签页加几个详情页，用不上自己管理返回栈。
- **minSdk 30。** 原因在 M1 的讲解里：安全相关的密钥特性从 Android 11 才完整。

## 可能被追问的问题

**"为什么不直接相信依赖库？"**
不是不相信，是要看得见。库升级一个小版本就可能多一个权限，没有检查的话只有到用户手机上才会发现。

**"去掉联网权限，第三方库不会崩溃吗？"**
这正是要实测的原因。只去掉权限的话，上传任务仍会被安排，然后失败。所以同时去掉了上传通道的注册，让事件在入口就被丢弃。实测没有崩溃，也没有安全异常。

**"这项检查有什么查不到的？"**
它只看权限，不看对外导出的组件，也管不了 Google Play 服务进程里发生的事。前者后续可以用同样的办法加一项检查，后者写进威胁模型，作为明确的信任假设。

**"扫描功能依赖 Google Play 服务，还算离线吗？"**
扫描模块第一次使用时要由 Google Play 服务联网下载一次，这是这个方案的代价。下载之后扫描在本机完成，而应用自己从头到尾没有联网权限。

**"allowBackup 设成 false 不就行了？"**
见上文：Android 12 起设备间传输不看这个开关。

## 关键代码在哪

| 内容 | 位置 |
|---|---|
| 权限检查任务 | `app/build.gradle.kts` 里的 `VerifyPermissionsTask` |
| 白名单 | `app/permissions-allowlist.txt` |
| 备份设置 | `app/src/main/AndroidManifest.xml`、`app/src/main/res/xml/data_extraction_rules.xml` |
| CI | `.github/workflows/ci.yml` |
| Gradle 校验值 | `gradle/wrapper/gradle-wrapper.properties` |
| 应用外壳和标签页 | `ui/PigyApp.kt`、`core/navigation/TopLevelDestination.kt` |
| 试验分支 | `spike/mlkit-scanner`（不合并，只留作记录） |

## 英文关键词

merged manifest（合并清单）、manifest merger（清单合并）、transitive dependency（间接依赖）、least privilege（最小权限）、permission allowlist（权限白名单）、device-to-device transfer（设备间传输）、supply chain（供应链）、pin by commit SHA（按提交哈希固定）、telemetry（使用统计上报）。
