<sub>[Deutsch](../KI-BEFEHLE.md) · [English](../en/KI-BEFEHLE.md) · [简体中文](../zh-CN/KI-BEFEHLE.md) · [繁體中文](../zh-TW/KI-BEFEHLE.md)</sub>

# AI 命令——模型测评（步骤 1）

目标：设备上的小模型把输入或口述的句子转成计划（`move`、`copy`、`delete`、`organize` 或 `none`）。模型绝不直接动文件。应用校验计划、显示预览，仅在确认后执行。

<!-- generated:interface-languages -->
Ordo 提供 36 种界面语言选项，支持德语和英语命令。在机器翻译的界面中，命令示例保留英文。

输入框中的长命令会在发送箭头前自动换行，预览中预先填好的命令也是如此。

预览最多显示五个文件名。「查看全部 N 个文件」会在确认前打开可滚动的 Material 对话框，列出每个文件的名称、预览中的大小和完整父文件夹。该按钮在较短列表时也可用。列表使用可复用的行；「关闭」返回预览且不执行任何操作。确认处仍显示总数。

## 搭建

- 测评台：`utils/command-bench/bench.py`（仅标准库，`--selftest` 校验评分）。
- 命令：`commands.jsonl`（54 条，德英双语，含听写风格与非命令）和 `holdout.jsonl`（20 条新命令，在提示词改版后才编写）。
- 服务器：pop-os 上的 llama-server（来自 Ollama 0.40.2），RTX 3070，用 JSON Schema 强制响应，温度 0，关闭 thinking。
- 危险错误：本想非删除却执行删除，以及对非命令执行操作。

## 结果（14.11.2026）

第 1 轮 = 初版提示。第 2 轮 = 改版一次：模型照抄数字和单位，由应用换算。

| 模型 (GGUF) | 文件 | 第 1 轮 (54) | 第 2 轮 (54) | Holdout (20) | 危险 L2 | 响应 |
|---|---|---|---|---|---|---|
| Qwen3.5-0.8B Q4_K_M | 533 MB | 20 | 21 | 9 | 0 | 0,2 s |
| **Qwen3.5-2B Q4_K_M** | 1,28 GB | 33 | **37** | **15** | 1 | 0,3 s |
| Gemma-4-E2B QAT Q2_K_XL | 2,19 GB | 14 | 11 | 6 | 7 | 2,2 s |

三者均为 Apache-2.0。响应时间仅指 PC GPU，不代表手机。

## 对应用的影响（步骤 2）

- 首选：Qwen3.5-2B。Gemma 会把「Uninstall WhatsApp」或「Formatiere die SD-Karte」当成操作，淘汰。
- Qwen-2B 也曾把「verschiebe alles älter als ein Jahr von Download nach Alt」理解成删除。因此应用自行校验：删除计划仅当句子包含删除词（lösch、entfern、wirf weg、delete、remove、trash …）才成立。
- 删除时经常漏掉文件夹。未指明文件夹则不执行，而是追问。
- 常见其余错误：「Bilder」/「Songs」多带扩展名、源与目标颠倒。因此预览在确认前始终显示文件夹、数量和大小。

## 设备上测评（步骤 1b，14.11.2026）

Pixel 11 Pro XL（Tensor G6，12 GB RAM，Android 17）。Qwen3.5-2B Q4_K_M（1,18 GiB），仅 CPU。路径：按 `docs/android.md` 用 NDK 30 编译的 llama.cpp（MIT，提交 `3549c27`），开启 KleidiAI（Apache-2.0，同 `examples/llama.android`）。两种许可证均与 GPL-3.0 兼容。脚本：`utils/command-bench/device-run.sh`（设备上 llama-server，`adb forward`，Holdout 一轮）。

| 测评 | 值 |
|---|---|
| llama-bench，4 线程，冷机 | 提示 99,5 t/s，生成 20,6 t/s |
| llama-bench，8 线程 | 提示 72 t/s，更慢，故采用 4 线程 |
| 设备 Holdout（20 条命令） | 15/20（与 pop GPU 相同），0 次危险错误 |
| 每条命令耗时，中位数 | 11 s；从第 2 条起约 7 s（系统提示已在缓存） |
| 首条命令 | 10–32 s；系统提示 774 token，79 s 峰值与冷加载重合 |
| 连续生成 | 约 8 t/s；电池温度 40 °C 时设备降频。有无 JSON Schema 速度相同 |
| 内存峰值（VmHWM，上下文 2048） | 3,3 GB，之后 2,5 GB |

结论：
- 可用但明显偏慢：需要加载指示与取消，不要承诺秒级响应。
- 缩短系统提示（774 token）：对首响帮助最大。然后重新测命中率。
- 打开输入时预加载模型与提示缓存，空闲后卸载（3,3 GB）。
- 系统检查（步骤 3）：至少 8 GB RAM 与约 4 GB 空闲；4 线程。

## 模型选择与集成（步骤 2 与 3，14.11.2026 傍晚）

在 pop-os 上继续测评的候选（测评台 54 / Holdout 20 / 危险错误）：

| 模型 | 大小 | 测评台 | Holdout | 危险 |
|---|---|---|---|---|
| Qwen3.5-4B Q4_K_M | 2,74 GB | 51/54 | 20/20 | 0 |
| **Qwen3.5-4B Q4_0**（选定，见下） | 2,58 GB | **51/54** | **19/20** | 0 |
| Granite-4.2-3B Q4_K_M | 2,24 GB | 42/54 | 17/20 | 0 |
| Qwen3.5-2B Q4_0 | 1,21 GB | 35/54 | 15/20 | 1 |

Tensor G6 的 NPU/GPU 目前不是第三方应用的路：LiteRT-NPU 仅支持预编译 Gemma 且 SDK 仍为 beta，llama.cpp 在 PowerVR 上的 Vulkan 输出垃圾（Issues #28214、#28502）。因此用 CPU。

应用内集成（`llm/`、`app/.../ai/`）：
- llama.cpp 子模块（`llm/src/main/cpp/llama.cpp`，提交 `3549c27`），静态链接进 `libordo_llm.so`，arm64 上 KleidiAI。仅 arm64-v8a 与 x86_64。
- 提示与测评台一致，用 GBNF 语法（`CommandPlanner.GRAMMAR`）强制计划 JSON。对照 llama-server 验证：相同提示 + 语法在 pop-os CPU 上 19/20。
- 系统提示（774 token）的状态算一次并保存；每条命令从该快照启动（Qwen3.5 有循环层，不能截断缓存）。
- `CommandEngine`：单线程，计算用 4 线程（大核），打开时预加载，空闲 3 分钟后释放内存。
- 底部面板内设置：设备检查（≥ 6 GB RAM、空间、64 位）、经 DownloadManager 从 Hugging Face 下载（固定修订）、SHA-256 校验，然后直接进入输入。
- 校验规则（`CommandCheck`，单元测试）：删除仅当含删除词且无否定（逗号或破折号后也算：「bitte nicht」「keineswegs」「keines」「keinerlei」「nein」「nie」「nix」「nichts」「weder … noch」「never」「neither … nor」「nothing」「none」「no one」；「Nicht nur …, auch …」仍是删除，「not just」无此后续则不是；任何其他否定 → 追问，包括「nicht die Originale」「keine Fotos」）；只进废纸篓；系统、隐藏与相机文件夹受保护（规范路径、不区分大小写）；未知文件夹 → 追问；撤消只动该命令创建的文件。
- 只说文件夹名称时，优先使用离存储根目录最近的同名文件夹。根目录下的 `Android` 文件夹及其子文件夹和隐藏文件夹不参与名称匹配，也不会出现在选项中。在“Move all photos from Reisefotos to Pictures”中，`Reisefotos` 是源文件夹，Ordo 不会在文件名或内容中搜索“Reise”。
- 文件夹路径按组件相对主存储解析，也支持前导 `/` 或前缀 `sdcard/`、`Interner Speicher/`；Ordo 先逐段查找名称完全匹配的文件夹，找不到时才忽略大小写。命令文本中的路径同样适用：其组件不会拆成复合词。规范路径边界防止匹配到主存储之外；追问时文件夹标签显示找到的最深父文件夹下的子文件夹。
- 重复项（15.11.2026）：4B 对「Lösche die doppelten Dateien im Download」曾计划删除**整个**文件夹（258 而非 16 个文件，`ordo-memory-lab`，pop-os），因计划 schema 无对应字段。现在 `CommandCheck` 识别句中的重复词（doppel、Duplikat、duplicate、dupe、mehrfach），`CommandFiles` 只取多余副本（与存储分析相同，在同一文件夹内保留最早的一份，时间相同时优先保留名称较短的文件，跳过 `Android/media`）。搜索会跳过编辑文件、其备份和已编辑的图片。搜索和最终检查都会显示已读取的数据量，并允许取消。已完成的操作可在短时间内撤销。只有删除操作会标明移除和保留的文件。复制、移动和整理操作会在预览中列出选中的文件，并在结果中显示已完成和跳过的数量。无关地，无过滤器删除整个主文件夹或超过 50 个文件需二次确认并显示数量与大小。
- 已测：模拟器原生桥（仪器测试 `LlamaEngineTest`，0,8B）、模拟器上真实 4B 全流程（英浅/德深、拒绝、预览）。未测：真机下载、Pixel 上 4B 速度。

## 真机测评与 Q4_0 选择（14.11.2026 夜间）

Tab S9 Ultra（Snapdragon 8 Gen 2，12 GB），带 KleidiAI 的应用构建，4 线程：

| | 读入 | 生成 |
|---|---|---|
| Q4_K_M | 10,8 t/s | 6,9 t/s |
| **Q4_0** | **32,2 t/s** | **10,5 t/s** |
| Q4_0，含全部 CPU 变体构建（`GGML_CPU_ALL_VARIANTS`） | 44,0 t/s | 11,8 t/s |

- 应用内真实流程（Q4_K_M）：下载 2,7 GB + 校验 170 s，首条 50 s（加载 + 指令），之后约 18 s/条，RAM 4,3 GB（应用 PSS）。
- 因此现采用 **Q4_0**：命中率几乎相同，明显更快（KleidiAI 为 Q4_0 有专用内核）。旧模型文件由应用自行删除。
- Gemma-4-E4B（QAT Q4_0，5,15 GB）：50/54，Holdout 16/20——更差且大一倍。Tensor TPU 的成品文件只有在我们淘汰的 Gemma-4-E2B。
- 下一步提速：更短响应格式（约 70 个输出 token 占大头）和变体构建（生成 +12%）。
- 按设备选模型（`ai/ModelChoice.kt`，测试 `ModelChoiceTest`）：`totalMem`、64 位库（arm64-v8a、x86_64）和芯片决定，用户看不到模型名。只有 4B，仅在 12 GB 设备上测过（Tab S9 Ultra：Q4_K_M 时 PSS 4,3 GB）。因此在 `totalMem` 低于 10 GB 时关闭 AI（12 GB 设备高于此，8 GB 手机低于此），直到在较小内存的手机上实测过。芯片需要点积（`/proc/cpuinfo` 中的 `asimddp`，Armv8.2）：只有如此 KleidiAI 的 Q4_0 内核才跑；没有则速度未测。x86_64（模拟器）无 `asimddp`，仅手动给测试用模型。更小档位（如 Qwen3.5-2B Q4_0，35/54）需先固定文件、哈希并在手机上测评。
- **面向 8 GB 起手机的较小档位（30.12.2026）：** Qwen3.5-2B Q4_0（1.21 GB）加上 Ordo 自己训练的附加文件 `ordo-commands-2b-1.gguf`（LoRA，21.8 MB）和训练时使用的短提示词（`CommandDesign.Small`）。规则网、语法和检查与 `Guarded` 相同，数据见 [AI-BENCHMARK.md](../en/AI-BENCHMARK.md)。面向“8 GB 手机”（`MIN_RAM_SMALL` = `totalMem` 7.0 GB）：在 Tab S9 Ultra 上测得（30.12.2026）整个应用的内存峰值为 2.9 GB（4B 为 5.8 GB），每条指令约 2.4 秒（4B 为 4.6 秒）；7.5 GB 中剩 4 GB 以上给 Android 和其他应用。“6 GB 手机”（5.5 GB）约剩 2.5 GB，因此保持关闭。由 `SMALL_RELEASED` 控制，用 `e2e/ai-memory.sh` 在手机上测量。已有 4B 的用户无需重新下载，继续使用。
- **加载前检查可用内存（30.12.2026）：** `CommandEngine` 检查真正可用的内存（`MemoryInfo.availMem` 高于 Android 开始关闭应用的界限，以及 `lowMemory`）。若不够模型长期占用的部分（`WORK_BYTES`：4B 3.2 GB，2B 1.5 GB；Tab 上测得 2.9 和 1.1 GB，另加 0.3 至 0.4 GB 余量），则不加载，并在面板中显示两个数字。内存紧张（`TRIM_MEMORY_RUNNING_CRITICAL`）或 Ordo 在后台时，应用会释放模型。
- **下载前的说明：** AI 指令和图片 AI 通过同一处代码（`DeviceMemory`）说明需要多少内存、设备有多少内存（按包装上的数值：4、6、8、12 GB）、下载大小和可用存储空间。点按简短提示旁的信息按钮可查看指令或设置说明。内存不足时，这里会显示两个数值，并说明不用 AI 能做什么。

## 显示/搜索：基础设施（16.11.2026，尚未对用户开放）

规格：`../KI-ZEIGEN-PHASE0B.md`（K+R 草案）。**草案在盲测中失败**（`tools/memory-lab/blind/results.md`：22/40，2 个危险计划）。改版（rules2.py + 提示 C）在盲测 2 仅 29/50，无危险但拒答过多。因此应用只建了基础设施；用户仍看到现行草案。

- **可替换**：提示、语法与词规则集中在 `CommandDesign`（`Today` = 初版草案，`KR` = 提示 K + `CommandRules`）。之后一切（校验、预览、列表、执行器）只读计划。`CommandDesign.current` 在发布构建中始终返回已发货草案（自 21.12.2026 为 `Guarded`，此前为 `Today`）：选择取决于常量 `BuildConfig.DEBUG`，发布版会被优化掉。
- **规则 R 的 Kotlin 移植**（`CommandRules.kt`）来自 `tools/memory-lab/rules.py`，逐行。Golden 测试 `CommandRulesGoldenTest`：816 条记录的原始计划（S、K、KS、T 覆盖 Dev、原版、Holdout、回归；S 与 K 覆盖 40 个盲测用例）经 Kotlin 规则，结果须与 Python 一致。这是移植对参照，不是对黄金标准。重新生成 fixture：`python3 tools/memory-lab/export_golden.py`。规格第 4 节两处迟发现的规则错误以 `@Ignore` 测试保留，未解决。模拟器（Android 16，Regex 经 ICU 而非 JVM）上 `DebugAiActivity --es golden` 同样 816/816（16.11.2026，`../../e2e/ai-show.sh`）。
- **下一套规则的预备**：计划已含 rules2.py 字段（`exclude_kinds`、`exclude_extensions`、`exclude_terms`、`date_from`/`date_to` 为 ISO 日或分钟、`min_bytes`/`max_bytes`），搜索会按此过滤；不可读日期则选不到。现行规则从不设置；预览标签与列表标题尚未显示它们。
- **计划 K** 有 15 个字段：另含 `show`、`content_contains`、`newer_than`、`sort`、`limit`；`today` 仅由代码设置。`CommandFiles` 的共享过滤器也用于移动/删除：「heute」「letzte Woche」和关键词会收窄，不会放宽。它们计入二次确认时的过滤器。
- **show** 从不改动任何内容。在文件夹下递归搜索（不含隐藏文件夹和 `Android/data`，含 WhatsApp 的 `Android/media`），按请求排序（否则最新优先），截到 `limit`，用理解摘要作标题打开普通文件列表。点击打开，长按选择与别处相同。任务不经 Intent 传递（`FileListActivity` 已 export），而是同进程随机 token 查询；外来 Intent 落到普通文件列表。经链接或「..」离开存储的源与文件夹从不读取。关闭面板结束搜索；面板只搜到第一个结果。每次搜索最多 2000 个命中、读取文本 200 MB，否则列表说明提前停止。
- **无模型的捷径**：关于整部手机的问题（“什么占用了存储空间”“清理我的手机”）打开存储分析的概览，「doppelt」打开「重复项」；返回回到概览。自 1.3.9 起正式版助手也如此，但句中含有文件夹、文件类型或更改类动词时从不如此（`CommandRules.analysis`）。需要记忆的句子显示动画提示（灯泡，点击 = 新命令），「nicht geöffnet」带按钮「显示未更改文件」（早于一个月），从不自动执行。
- **内容搜索**：`ContentSearch` 只读纯文本（txt、md、csv、log、json、xml、html、rtf、ics、vcf；最多 20 MB）。PDF 与 Office 仅按文件名找；列表会说明。后续选项，未建：

  | 途径 | 许可证 | 大小 | 备注 |
  |---|---|---|---|
  | Android `PdfRenderer` 文本（`PdfPageTextContent`） | 平台 | 0 | API 35 或 S Extensions 13 起，旧设备不行 |
  | PdfBox-Android 2.0.27.0 | Apache-2.0（与 GPL-3.0 兼容） | AAR 3,25 MB（Maven Central，实测） | 纯 Java，需字体数据，最后推送 03/2024 |
  | MuPDF | AGPL-3.0 | 原生，每 ABI 数 MB（未测） | 许可证严于应用 |
  | docx/xlsx/odt | – | 0 | `java.util.zip` 解 ZIP+XML，无库 |

- **与预览同一文件**：预览记住每个文件的大小与时间（`CommandFiles.snapshot`）。执行器跳过此后大小或时间变化的文件（FUSE 容差 2 s），提示中会写数量（「自预览以来已更改且未动」）。补上 `../GEDAECHTNIS-PHASE0.md` 第 7 节的缺口。
- **保存的提示状态**：首次读入后 `LlamaEngine.saveState` 把系统提示后的状态写到 `noBackupFilesDir/llm-state`（不进备份），经临时文件原子写入，对文件与目录 `fsync`，头中带数据 CRC-32（加载前校验）。上限 256 MB（S 在 Tab 上量得 205 MB，K 估约 160 MB）；自写文件若加载失败，该键下不再重写。键：模型哈希、提示、语法、上下文大小与应用版本的 SHA-256；只保留一个文件。仅当之后仍剩 1 GB 空闲才写入。`restoreState` 拒绝缺失、截断或不匹配文件，随后应用照旧读提示。随模型删除。对已发货草案同样适用。仅在测试模型上实测（Qwen3.5-0.8B Q4_K_M，短测试提示，模拟器 x86_64，16.11.2026）：文件 20,4 MB，保存 179 ms（含 fsync），恢复 15 ms 对 312 ms 读入，响应相同；一字节损坏（CRC）和减半文件被拒绝（`LlamaEngineTest`）。**4B 模型与提示 K 的文件大小未测**（实验室估 Tab 上约 160 MB）。
- **无模型测试（仅 Debug）**：`DebugAiActivity` 在 `app/src/debug`，发布版不存在；要求 `android.permission.DUMP`，仅 adb shell 有，已安装应用没有。`../../e2e/ai-show.sh` 借此注入模型回答并检查列表、问→列表、提示、分析捷径、预览与身份校验：德 24/24、英 24/24（emulator-5580，16.11.2026）。`--ez show_design true` 在 Debug 构建中为真实模型命令开启 K+R。**模型路径本身未在任何设备上跑通**（模拟器内存不够）。

## 带安全网的两套新草案：「Guarded」与「Tuned」（16.11.2026）

两套草案都只让模型写原始计划；冻结的 Python 词规则网（实验室，`tools/memory-lab/rules2.py` 与 `rules3.py`）自行读时间、大小、排除与文件夹，补洞，**不确定就追问**，不瞎猜。从不把问句变成改动，也从不自行删除。

- **Guarded** = 提示 C（`phase0c.py`，464 token，对现行 754）+ `rules2.decide`（全部规则，实验室提交 430da086），含「显示」。无额外下载。合成实验室手机盲测（非机主句子）：盲测 2 29/50 正确，盲测 3 45/60，**两轮 0 危险计划**；现行草案 16/50（8 危险）与 11/60（15 危险）。**自 21.12.2026 起为全员默认**（机主决定，Issue #445）：开关「试用新命令（预览）」（16.11.–21.12.2026）已移除，仍存的值被忽略。`Today` 仅作开发构建回退与对比（`DebugAiActivity --es design today`）。安全基准用门槛锁住 `Guarded`（`AiBenchGateTest`，[AI-BENCHMARK.md](../AI-BENCHMARK.md)）。面板示例把两种新命令类型放在前面。始终只存一份提示状态（提示 C 约 68 MB，模拟器实测）：切换时首条命令删旧的并读入新提示一次（模拟器约 60 s，真机未测）。真机速度未测；盲测句子非机主，测试手机是合成的。
- **Tuned** = 微调模型（LoRA 适配器 `ordo-commands-1.gguf`，42.485.408 字节，SHA-256 30ac6052…，schema L，提示 75 token）+ `rules3.decide`（规则 a–d，实验室 13bfbed9）。**仅开发构建，等盲测**：盲测 3 得 44/60，0 危险，低于要求的 80%。适配器未发布；`releases/download/ai-adapter-1/` 下载 404，面板会说 AI 命令的附加包尚不可用（仅附加包；模型保留原提示）。新训适配器只改 `CommandDesign.Tuned` 中的名称、大小与哈希。
- **移植而非重写**：`CommandNet.kt`（rules2.py 的词读取）与 `CommandNetDecide.kt`（两种 decide）逐行移植，纯 Kotlin。所有词表、模式、提示与语法由 `tools/memory-lab/export_tuned_lexicon.py` 从冻结实验室生成 `CommandNetLexicon.kt`，无人手敲。Golden 测试逐条对比 decide（status、reason、text、剩余词、警告、每个计划字段）与 Python：`CommandGuardedGoldenTest`（fixture `export_guarded_golden.py`：所有记录的提示 C 计划来自 Dev 集、盲测 2 与 3，外加每个其他记录的原始计划与训练目标，用当时的手机，因 rules2 要数文件）与 `CommandTunedGoldenTest`（fixture `export_tuned_golden.py`：schema L 的全部原始计划、用冻结适配器的盲测 3、训练与验证目标）。JVM 结果（16.11.2026）：Guarded 12.071/12.071（其中 334 条记录的提示 C 计划），Tuned 10.717/10.717 一致。设备上（ICU Regex）`../../e2e/ai-show-guard.sh` 经 `DebugAiActivity --es golden_guarded/golden_tuned` 测相同 fixture。
- **手机上计数**：rules2 对词若无字段解释，选能在手机上找到文件的读法（最多 2^n − 1 个词子集）。`CommandNetCount` 为此每条 decide 每个源读一次，内存过滤，每文件文本最多读一次（与搜索相同上限），相同计划只计一次，面板关闭即中止。超过 10 个词不再搜子集（改动会改为追问）；10 是实验室用例所需最大。应用计数方式：改动操作仅计文件夹本身（实验室在该处也不递归，`phase0.execute`：`tree.by_folder`），「显示」在其下，无隐藏文件夹且 `Android/` 除 `media` 外，文本仅在纯文本文件，重复项仅对改动。用此计数在实验室手机上与 334 个提示 C 用例差 5（Dev 3/224，盲测 2 1/50，盲测 3 1/60），全是「显示」且内容词只在 PDF/Office 正文里（应用那里只读文件名）；无改动偏差。网丢词会在预览写（「Mit „telekom“, „rechnung“ zusammen habe ich nichts gefunden …」）或列表下，数量不符亦然（「Du hast 3 genannt, ich habe 5 gefunden」）。显示用户输入的原词（网用折叠词干）；去掉过滤标签则提示消失。已知限制：200 MB 文本在一次 decide 的所有计数间共享，之后的预览另有 200 MB。
- **追问**：面板里友好问题（「Wohin sollen die Dateien? …」），已输入命令保留可补充。**拒答**：与记忆句相同的提示卡（ZIP、转换、重命名、分享、打开、恢复、编辑、早前命令）。改动计划仍走原有校验、预览与确认（删除词、受保护文件夹、二次确认）；文件夹由网给出路径（`CommandCheck.check(paths = true)`）。
- **日历**（实验室时钟 2026.11.15 周日）：「letzte Woche」= 02.–08.11.（前一周一–日），「diese Woche」从周一起，「diesen Monat」从 1 日起，「letzten Monat」= 十月：按约定。冻结规则偏差，未改：「in den letzten 7 Tagen」从 08.11. 0 点（7 天含今天）；无「den」的「letzte 7 Tage」代码根本不读。
- **Python 参照的怪癖，未当「改进」**：不可读日期（「vom 31.2.」）使 rules2/3 抛错；应用则追问。模型不可读的大小（「über viel」）用时间模糊的文案追问（原因 `vague_time`）。
- **开发构建**：`DebugAiActivity --es design today|kr|guarded|tuned` 为真实命令选草案；注入的回答（`--es answer`）在选中 Guarded/Tuned 时经其处理。

## 未解决

- 较旧设备（S21/Exynos 2100）未测：设备暂不可用。
- 缩短的系统提示待测（命中率 + 时间）。
- 文件夹名对照真机文件夹解析（Download/Downloads、Musik/Music）。

<sub>[About me](https://beko2210.github.io/ordo/en/about.html)</sub>
