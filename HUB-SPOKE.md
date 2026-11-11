# Hub-and-Spoke：Fable 5.1 当 hub，DeepSeek 当 spoke

## 怎么运作

```
你 ── /hub <目标> ──▶ HUB：Claude Code + Fable 5.1
                       │ 先提交 contract（接口/数据类），再写工单 hub/tickets/NNN.md
                       ▼
              hub/spoke.sh NNN.md ──▶ 独立 worktree，分支 spoke/NNN
                                       SPOKE：claude --bare -p，后端是 DeepSeek
                                       只能改工单 "Allowed paths" 里的文件
                       ◀── hub/results/NNN.md：状态、改动文件、越界检查、闸门日志
                       │ hub 审 diff
         ┌─────────────┼──────────────────────┐
    PASS → land.sh   要改 → 追加 Review feedback 再派   BLOCKED → 补 contract 再派
```

- **Hub** 就是你平时用的 Claude Code 会话（`.claude/settings.json` 把这个项目的默认模型设成了 Fable 5.1）。它负责拆任务、定接口、写工单、审 diff、合并。Gradle 文件、`libs.versions.toml`、`AndroidManifest.xml`、DI、导航只由 hub 改。
- **Spoke** 由 `hub/spoke.sh` 启动：一个无头 Claude Code，指向 DeepSeek 的 Anthropic 兼容接口。每张工单一个 git worktree（默认在 `../<项目名>-spokes/<工单号>`）和一个分支 `spoke/<工单号>`。
- **闸门** `hub/gate.sh` = `./gradlew assembleDebug testDebugUnitTest lintDebug`。spoke 跑完后脚本自己再跑一遍，hub 只看 `hub/results/` 里的结果，不信 spoke 的自述。
- **权限**：spoke 只能编辑工单 `## Allowed paths` 列出的路径（Claude Code 权限规则当场拦截，越界编辑、用 shell 写文件、改版本目录都会被拒），命令只能跑 `./gradlew` 和只读命令。跑完后脚本再按 Allowed paths 复查一次。

## 准备
1. Android 项目已经是 git 仓库，并且在终端里 `./gradlew assembleDebug` 能通过（JDK 17、Android SDK 装好，`local.properties` 里有 `sdk.dir`）。
2. Claude Code 用较新的版本（`claude update`；这套脚本在 2.1.307 上测过）。Hub 用 Claude 订阅登录或 API key 都行，能用 Fable 5.1 就可以。
3. DeepSeek 开放平台的 API key，账户里有余额。

## 安装（一次）
1. 把本文件夹的内容复制到 Android 项目根目录（和 `settings.gradle.kts` 同级）：`CLAUDE.md`、`.claude/`、`hub/`、`docs/`、本文件。项目里已经有 `CLAUDE.md` 的话，手动合并。
2. `chmod +x hub/*.sh`
3. `cp hub/deepseek.env.example hub/deepseek.env`，填入 key。`hub/.gitignore` 已经忽略这个文件和 `hub/results/`。
4. 按实际情况改 `CLAUDE.md` 的 Stack 和 Layout（比如还没接 Hilt 就先删掉那条）。
5. `git add -A && git commit -m "Add hub-and-spoke tooling"`
6. 在项目里交互式运行一次 `claude`，接受信任提示；不接受的话 `.claude/settings.json` 里的权限不会生效。

## 冒烟测试（花费约几美分）
```bash
hub/gate.sh .                                # 先确认 base 本身能过闸门
hub/spoke.sh hub/tickets/000-smoke-test.md   # 派一张极小的工单
cat hub/results/000-smoke-test.md            # 应该是 PASS
git diff main...spoke/000-smoke-test         # 看看它写了什么
hub/land.sh 000-smoke-test                   # 合并、再跑闸门、清理 worktree
```

## 日常用法
在项目根目录：
```
claude
> /hub 做记事本模块：列表、编辑、Room 本地存储
```
Hub 会读 `CLAUDE.md` 和 `docs/ARCHITECTURE.md`，先给你几行计划，然后自己提交 contract、写工单、在后台派 spoke（最多两个并行）、读结果和 diff、合并或打回。新增权限、改 minSdk、签名、push 这类事它会先问你。

也可以手动：照 `hub/tickets/_TEMPLATE.md` 自己写工单、自己跑 `hub/spoke.sh`，再让 hub 审。`hub/tickets/_example-notes-list-viewmodel.md` 是一张写得比较到位的示例工单，可以对照着看颗粒度。

## 结果状态
| 状态 | 含义 | 下一步 |
|---|---|---|
| `PASS` | 有改动、都在范围内、闸门通过 | 审 diff，没问题就 `hub/land.sh <工单号>` |
| `GATE_FAILED` | 编译、测试或 lint 没过 | 看日志，在工单末尾追加 `## Review feedback (round N)` 再派 |
| `SCOPE_VIOLATION` | 有文件超出 Allowed paths（权限已经会拦，这是第二道检查） | 通常是工单范围写错了，改工单 |
| `BLOCKED` | spoke 主动停下并说明缺什么 | 在工单里回答，或在 base 上补 contract 并提交，再派；脚本会把新的 base 合进 worktree |
| `NO_CHANGES` | 分支相对 base 没有改动 | 多半是路径写错或 spoke 卡住，看报告 |
| `INCOMPLETE` | 闸门过了，但 spoke 没正常结束（比如轮数用完） | 看报告决定合并还是再派 |

同一张工单打回两次还不行：`hub/spoke.sh <工单> pro` 换 deepseek-v4-pro；再不行就拆小，或者 hub 自己写。

## 可调参数
| 变量 / 参数 | 默认 | 作用 |
|---|---|---|
| 第二个参数 | `flash` | `pro` 改用 deepseek-v4-pro |
| `SPOKE_MAX_TURNS` | `60` | 每次派单的最大轮数 |
| `SPOKE_EFFORT` | `max` | spoke 的思考强度（low / medium / high / xhigh / max） |
| `SPOKE_WARMUP` | `1` | 派单前在 worktree 里先跑一次 `./gradlew help` 预热 |
| `SPOKE_WORKTREES` | `../<项目名>-spokes` | worktree 放在哪 |
| `SPOKE_CONFIG_DIR` | `~/.claude-spoke` | spoke 专用的 Claude Code 配置目录 |
| `GATE_TASKS` | `assembleDebug testDebugUnitTest lintDebug` | 闸门跑哪些 Gradle 任务 |

## 成本（2026 年 10 月官方价格，每百万 token）
| 模型 | 输入（未命中缓存） | 输入（命中缓存） | 输出 |
|---|---|---|---|
| Claude Fable 5.1（hub） | $10 | $0.25 | $50 |
| deepseek-flash（spoke 默认），高峰 / 闲时 | $0.30 / $0.15 | $0.006 / $0.003 | $1.20 / $0.60 |
| deepseek-v4-pro，高峰 / 闲时 | $1.32 / $0.66 | $0.044 / $0.022 | $3.96 / $1.98 |

DeepSeek 的高峰时段是北京时间工作日 9:00–12:00 和 14:00–18:00，其余时间（包括整个周末和中国法定假日）半价，大批量派单可以挑闲时。Hub 的花费通常比所有 spoke 加起来还多，省钱的关键是让 hub 少读整文件、多读 `hub/results` 和 diff，工单写清楚减少返工，会话长了用 `/compact`。

## 注意事项
- Windows 上请在 WSL 里跑；macOS 自带的 bash 3.2 可以直接跑这些脚本。
- 每个并行的 spoke 都有自己的 Gradle 构建，16GB 内存的机器最多并行 2 个。
- 新 worktree 第一次构建较慢。脚本会先预热 Gradle，并把 spoke 的单条命令超时放宽到 10 分钟。
- spoke 用 `--bare` 模式和独立配置目录运行：不读你的 Claude 登录和 keychain，不加载你的 hooks、MCP，也不继承 hub 的项目权限，权限只来自脚本里的参数。
- hub 的设置里禁止它读取 `hub/deepseek.env`，key 不会进 hub 的上下文。hub 自己临时开的通用子代理用 Sonnet，避免按 Fable 的价格跑杂活。
- 代码会发到 DeepSeek 的服务器。自己的项目没问题；公司或实习单位的代码别走这条流水线。
- DeepSeek 对最新的 Compose 和 AGP API 不一定熟。依赖版本只由 hub 在 `libs.versions.toml` 里管理；需要用到新 API 时，在工单的 Notes 里写出用法。
- 想看 spoke 的完整输出：`hub/results/<工单号>.attempt-N.txt` 和同名的 `.stderr`。

## 文件清单
| 文件 | 作用 |
|---|---|
| `CLAUDE.md` | 项目约定，hub 和 spoke 都会读 |
| `.claude/settings.json` | hub 会话：默认 Fable、常用命令免确认、禁止读 key |
| `.claude/skills/hub/SKILL.md` | `/hub` 指令：hub 的工作流程 |
| `hub/spoke.sh` | 派单：建 worktree、跑 DeepSeek、提交、查范围、跑闸门、写报告 |
| `hub/gate.sh` | 闸门：编译 + 单元测试 + lint |
| `hub/land.sh` | 合并已审过的分支、再跑闸门、清理 |
| `hub/spoke-rules.md` | 追加给 spoke 的系统提示 |
| `hub/tickets/` | 工单模板、冒烟测试、示例工单 |
| `docs/ARCHITECTURE.md` | 架构说明，hub 维护 |
