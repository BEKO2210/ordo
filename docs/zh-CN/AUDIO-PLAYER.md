<sub>[Deutsch](../AUDIO-PLAYER.md) · [English](../en/AUDIO-PLAYER.md) · [简体中文](../zh-CN/AUDIO-PLAYER.md) · [繁體中文](../zh-TW/AUDIO-PLAYER.md)</sub>

# Ordo 音乐播放器——第一阶段基石

更新日期：16.11.2026。本文描述代码，不是设备测试。

将曲目移入保险库时，Ordo 会从当前队列、已保存的队列和用于撤销的副本中移除该曲目。即使之前在 Ordo 中改过名，或正在使用迷你播放器或投屏到电视，也同样适用。如果另一首曲目使用了原来的路径，新队列不会沿用之前的改名记录。

Ordo 会在自带的播放器中打开普通文件列表里的音频，只要 ExoPlayer 能播放该格式（MP3、AAC/M4A、Ogg/Opus/Vorbis、FLAC、WAV、Matroska/WebM-Audio、3GP/AMR）。播放列表（`.m3u`）、MIDI 和 WMA 仍会交给其他应用。播放队列包含同一文件夹中当前可见顺序下的音频文件，并从你点选的那首开始；若文件夹内超过 1000 个文件，则以点选曲目为中心取 1000 个文件的窗口。压缩包内的曲目仍像以前一样通过 `FileJobService.open`：解压到缓存后作为单首播放。快捷方式会打开只含这一首的队列；如果该类文件在“用其他应用打开”中已勾选，则打开那个应用（#629）。保险库中的文件仍故意保持以前的打开方式（由其他应用打开）：后台播放不应在保险库锁定后仍然存在。

在文件列表中，只选择可播放的音乐或只选择视频时，才会显示**更多 › 播放**。队列按列表显示的顺序排列，仅包含勾选的文件，即使它们来自不同文件夹。选中超过 1000 个文件时，Ordo 会提示只播放前 1000 个。文件夹、压缩包、压缩包内的文件和保险库里的文件均不支持此操作。播放多首选中的歌曲时，Ordo 会关闭随机播放和单曲循环。

在 Android 8 及更高版本中，快捷方式会授予所选应用读取权限。旧快捷方式在 Android 更新前仍像 Android 7 一样在 Ordo 中打开。

`AudioPlaybackService` 是一个带 ExoPlayer 的 Media3 `MediaSessionService`。它管理音频焦点、响应耳机拔出，并用 `WAKE_MODE_NETWORK` 保持 CPU 和 WLAN 唤醒，使 SFTP、SMB、WebDAV 和 FTP 上的播放熄屏后仍可继续，同时使用 Media3 的标准媒体通知。会话接收媒体按键。队列、位置和模式（随机、重复）分别存放在三个 SharedPreferences 条目中：队列仅在列表变化时写入，位置每 5 秒单独写入一次。外部调用带来的 `content://` 曲目不会保存，其权限随调用结束而失效。`onPlaybackResumption` 会恢复队列，并先在后台检查哪些文件仍然存在；若某文件缺失则跳到下一首仍存在的，若无一剩余则清除状态。

`PathDataSource` 通过 `SeekableByteChannel` 读取 Ordo 的 `java8.nio.file.Path`。本地存储、SD 卡、压缩包、SMB、SFTP 和 WebDAV 因此共用同一数据源；区间读取和中止会关闭通道；若文件比声明的长度更早结束，会抛出 `EOFException` 而不是静默截断。网络路径向 Media3 申报为网络源。`content://` 仍使用 Media3 的 `ContentDataSource`。本阶段既没有 FFmpeg，也没有其他原生解码扩展。

收听时若与服务器的连接中断，音乐会等待：Ordo 在约五分钟内反复尝试连接服务器，播放器显示正在重新连接的提示，随后从同一位置继续播放。一开始就没有响应的服务器会在几秒后报告；缺失的文件会立即跳过（`ServerRetryPolicy`）。

播放器界面以 `MediaController` 连接服务。它不拥有播放器，因此关闭界面后音乐仍会继续：左上角的向下箭头（“返回”）和返回键都会回到列表，在那里由迷你播放器控制音乐（#631）。手机与大窗口使用不同的 XML 布局：竖屏且至少 600 × 600 dp 时为单列（`layout-w600dp-h600dp-port`），横屏且宽度至少 600 或 840 dp 时封面与控制并排（`layout-w600dp-land`、`layout-w840dp-land`）；手机布局在横屏时可滚动；颜色与字体角色来自应用主题。封面来自内嵌图片，经 Ordo 已有的 Coil fetcher，否则显示静态音频占位图标。界面提供标题、艺术家、专辑、已播与剩余时间、搜索、上一首、播放/暂停、下一首、随机和重复。播放器里的速度按钮显示当前速度并打开选项；在 Bit-perfect 播放时它保持 1×、变暗，并在轻触时说明原因。队列播完或出错后，“播放”按钮会显示并可重新开始。

### 外观（阶段 1）

依据：团队的 `../PLAYER-OPTIK-RECHERCHE.md`（来源与许可证已于 18.11.2026 核对）。

- **取自封面的颜色：** `AudioPlayerColorWash.seed` 寻找最鲜艳的色调（36 个色调 bin，每个像素按其彩度的平方加权，相邻 bin 减半：一条亮带胜过一大块哑光区域）；几乎灰色的封面不产生结果，播放器则保留主题强调色。由此 `MaterialColors.getColorRoles`（所有 API 级别）得到强调色、强调色上的文字和容器色；底色最多向容器色调 14%。仅当底色上的文字对比度 ≥ 4,5:1、强调色（播放键、波形、开关）≥ 3:1、强调色上的图标 ≥ 4,5:1（明暗皆然）时，这些角色才生效；否则保留主题色，无封面时亦然。未播放轨道为强调色加尽可能低、仍对遮罩色达到 4:1 的不透明度（自 30% 起，`inactiveTrack`；WCAG 1.4.11 要求 3:1，实机测量 3:1 仅约 2,7–3,0:1，3,5:1 仍约 2,97:1）。在后台计算，换歌时所有颜色 300 ms 交叉淡入。1 dp 发丝线（24% onSurface）分隔浅色封面与浅色背景；无封面时以一大块静态音符（占面积三分之一）代替小图标。
- **波形进度条：** 来自 Auxio 的 `WavySlider`（GPL-3.0-or-later，保留文件头，在关于 › 许可证中列出），带已播部分波形的 MDC `Slider`；波形在歌曲前十之一内渐长（此前短片段看起来像钩子）。波形仅在播放时流动（10 dp/s，每秒 10 帧），暂停时弹簧式收平；减少动态效果时为静止线（原版此处判断曾写反）。从 Android 11 起，它在轨道上方的独立小 `SurfaceView` 中绘制（软件，仅其条带），以免为此重绘整个窗口；Surface 只负责图像，触控与 TalkBack 仍在 Slider 上。它不在下方流动，而是作为波形随进度前移。防误触规则（`PlayerSeekSlider`）：短按跳到该处，通过与拖拽相同的一套事件（开始、变化、结束）各一次，包括从右向左。滑动与滚动永不跳转。手指静止 150 ms 后才抓住滑块（触感反馈，手柄变两倍宽，手指处时间气泡），随后跟随直至松开。双击封面左半或右半分别后退或前进 10 秒，短暂显示“−10 秒”/“+10 秒”气泡。TalkBack 与按键照常操作滑块。
- **氛围：** `PlayerAtmosphereView` 位于每个播放器布局背后：封面缩至 128 px 并每首歌在后台模糊一次（`CoverBlur`，三次盒式模糊如 StackBlur，饱和度 ×1,35），其上有两块来自强调色与容器的漂浮色块，以及一层底色遮罩。遮罩需多不透明（浅色至少 42%，深色至少 40%）由 `veilAlpha` 对每第三个像素计算（文字 ≥ 4,5:1，强调色 ≥ 3:1）。Android 13 起用带缓慢液体扭曲的 AGSL 着色器，Android 12 另加 `RenderEffect` 模糊，其下为预制位图缓慢旋转漂移，均在独立 GPU 层。仅在音乐播放、播放器可见、动态效果为“完整”且未开省电模式时运动。它没有独立节拍：每秒与时间显示同一帧前移（软背景上每步最多约 5 px），因此不增加额外帧。灵感：Metrolist（GPL-3.0，Compose），用 View 重写。
- **迷你播放器：** 带 MDC 1.14 波形的 `LinearProgressIndicator`（2 dp，波长 21 dp，无端帽），播放时波形起伏、暂停时变平；卡片与波形经相同 WCAG 检验后采用封面色。流动波形在 Tab 上曾占单核 9%（MDC 每帧绘制）。
- **词不在中间断开：** 所有主题设置 `hyphenationFrequency="none"` 与 `breakStrategy="simple"`。Debug 构建中，`MidwordWatchProvider` 报告每个可见且词中断开的行（`WordBreaks`，Logcat `OrdoMidword`）；`../../e2e/no-midword-breaks.sh` 遍历启动页、设置、四个音乐标签页、文件夹与专辑页、播放器和声音面板，任一命中即失败。已发现并修复：“最近播放”双行磁贴与网格中的文件名会在词中断开（“01-first-light.m|p3”），因 Android 无断字换行时连 “-” 后也不换行；在 `.`、`-`、`_` 后插入不可见空格（`WordBreaks.breakableName`）提供断点。`../../e2e/ui.py` 比较时会去掉它。Galaxy A15（24.11.2026）上“最近播放”长名仍会在词中断开；此后这些磁贴改为单行显示并以“…”结尾（TalkBack 读全名）。
  在网格中从文件名开头或中间省略文字时，`WordBreaks` 只在完整的字素之间插入省略号。
- **媒体库标签页：** TabLayout 自带波形曾填满整个矩形标签区域（药丸外有方框）。已关闭；每个标签有波形，遮罩恰好为药丸形。
- **电量：** Ordo 绘制的每一帧在 Galaxy Tab S9 Ultra 上约占单核每秒 0,6–0,7 %，几乎全在 Android 送显（vsync 请求、缓冲交换；simpleperf、gfxinfo framestats）。因此统计的是帧数（`FrameGrid`）。列表中“正在播放”的三条柱曾与播放器下方以每秒 60 帧运行；现为共用节拍每秒 30 帧，窗口不可见即静止。

测量 18.11.2026，Galaxy Tab S9 Ultra（Android 16），Beta 构建（R8），带封面歌曲，媒体音量 0，进程 CPU 时间在 30–40 s 内占单核百分比：

| 状态 | 0.14.1 | 阶段 1 |
|---|---|---|
| 播放器，音乐播放中 | 8,8 % | 12,3 % |
| 播放器，暂停 | 0,07 % | 0,1 % |
| 熄屏，音乐播放中 | 11,1 % | 11,6 % |
| 媒体库，音乐播放中 | 31,5 % | 25,4 % |
| 播放器窗口 5 s 内帧数（音乐播放中） | 5 | 6 |

波形工作的中间状态：窗口内全帧每秒 60 或 30 时为 38,5 % 或 30,8 %，15 帧时 20,5 %，独立 Surface 硬件 Canvas 17,2 %，软件 Canvas 14,4 %，再加 10 帧且背景随时间显示节拍 12,3 %。

### 外观（阶段 2）

- **平板：** 封面保持在列边距内（此前会探入并失去圆角，手机上亦然）。平板上（`sw600dp`/`w600dp`）播放键 88 dp（图标 32 dp），上一首/下一首 64 dp，随机/重复 56 dp。竖屏列宽与窗口同宽（边距 55 dp），封面取宽至高度 60%；横屏至少 600 dp 时封面与控制并排。
- **歌词：** 若歌曲有歌词（旁置 `.lrc` 或内嵌，见 `lyrics/`），标题与艺术家下方有标注药丸“歌词”；旁为队列的“接下来播放 · n”（两者也在“更多”中，TalkBack 读其标签）。歌词层在氛围之上：顶栏含关闭（55 dp）、标题与艺术家，底部播放键，二者下方有遮罩色软渐变。行居中于最宽 640 dp 列；当前行精确位于顶栏与播放键之间空白中央，第一行之前与最后一行之后亦然，每次切换滑到该处（无动态时直接跳），除非读者在过去 3 s 内自行滚动。按距离分级高亮，类似 Apple Music、Spotify、Samsung Music 与 Musixmatch：当前行粗体全尺寸文字色，邻行 86% 尺寸次要色（均对遮罩检验），更远行 75% 与 55% 不透明度。分级用文字色而非 View  alpha：后者会令每行单独一层。不为远距行模糊，因每行一层成本高。长按某行跳到该处（TalkBack：“跳到此处”）。未同步文本静止居中。该层为 RecyclerView，仅可见行有 View。`Lyrics` 将 5000 行截为每行最多 500 字符，仅在词边界截断；解析器只读前 5100 行（安全检查：否则一份 512 KB 投毒文件可产生数万行）。
- **滑动封面：** 横向滑动换歌（`CoverSwipe`）。封面跟随手指，最多旋转 8°、缩小至 8%。越过宽度三分之一或明确甩动时切换。仅当横向移动至少是纵向两倍时才算，故滚动永不换歌。该方向无歌曲时封面最多让四分之一并弹回。
- **播放队列：** “更多 › 播放队列”打开列出所有歌曲的面板。正在播放的歌曲着色并带柱形标记。点按播放，拖动手柄重排，侧滑删除（正在播放的曲目保留）。TalkBack 提供“上移”“下移”和“从队列中移除”。“清空播放队列”会移除所有歌曲，包括正在播放的那首，并停止播放（#632）。面板打开期间，“撤销”可在原位置恢复；之后空的播放器会关闭。有声书记住的位置保留。旋转屏幕后，原始列表和随机播放顺序都会保留，投放时也一样。撤销时会跳过已移入保险库的曲目。服务仅在内存中保留副本，直到面板关闭、开始新的播放或进程结束。即使立即停止播放，新队列也会取代已清空的队列。
- **专辑页：** 顶部大封面以滚动量的 40% 滑动并最多变淡 60%（视差），无动态时正常随滚。
- **测量（18.11.2026，Beta 构建）：** 播放时歌词层在 Galaxy Tab S9 Ultra 上中位每帧 6–7 ms，Tabwee W90（低端）12 ms；甩动浏览截断的 20000 行文件 235 与 228 帧无卡顿，无 ANR。`../../e2e/player-stage2.sh` 检查歌词、队列、封面滑动与大文件。
- **封面圆角：** 封面平铺，发丝线加圆角裁剪，无阴影。卡片阴影在底角仍呈方形，即使有圆轮廓（机主微距照，19.11.2026；Tab 与 W90 上 1:1 裁切）。
- **视觉效果**（Ordo Music › 设置 › 外观）：“最大（稍多耗电）”，默认：背景每秒 30 帧流动，波形亦然。“均衡”：背景每秒随时间显示前移一次，波形每秒 10 帧。“省电（对电池更友好）”：二者静止。省电模式与减少动态效果（Ordo 或系统中）一律视为省电。最大模式下若背景帧率在 2 s 内大半低于一半，会话会自动切到均衡（`MusicEffects.degraded`）。没有按设备档次锁定。
- **调整颜色：** Ordo Music 侧边菜单中的设置打开专属“Ordo Music”› 外观页。顶部为迷你播放器预览，随每次选择即时变化。其下为“取自封面的颜色”（默认开启；关闭表示播放器与迷你播放器用所选强调色，封面仍作背景）、壁纸取色、Ordo Music 的“颜色”（默认“与 Ordo 相同”或 Ordo 某一强调色，仅作用于 Ordo Music；见 `VIDEO-PLAYER.md` › 颜色）、浅色/深色/跟随系统、夜间黑色与独立图标颜色。壁纸色与夜间模式与 Ordo 共用同一键。

### 新设计中的外观

仅在“设置 › 外观 › 外观设计”选择新设计时生效（`Settings.isNewDesign`）；经典外观保持上文所述不变。两种设计的行为和菜单相同。底色为中性色，颜色来自封面；每个界面只有一种强调色，即当前封面的颜色。

- **Ordo Music 首页**（`MusicStart`、`MusicLook`）：“最近添加”为一排封面（最多十二首，每张专辑一首），下面是收藏、播放列表、专辑、艺术家、“最近播放”和文件夹六个方块，然后是全部歌曲。宽度达到 600 dp 时由标签页代替方块；高度低于 480 dp 时不显示封面排。方块滚到标题栏下方后，同一组入口会以细长胶囊（含“歌曲”）留在标题下，方块重新可见时再消失。其他页面显示标签页，返回键回到首页。
- **专辑页：** 顶部为封面的色调，向下渐变到中性底色。
- **迷你播放器**（`MiniPlayerLook`）：胶囊形，圆形封面，进度是封面外的圆环。
- **播放器**（`PlayerStudio`、`audio_player_studio.xml`）：背景是封面的一种沉稳色调，播放按钮为白色（浅色模式为黑色）。封面高度取控件剩余的空间。点按艺术家名字可打开其在媒体库中的页面。“播放到”打开 WLAN 中电视和音箱的列表，其中也包含 Android 自带的耳机和蓝牙选择。
- **以条形代替波浪**（`WaveformSeekSlider`）：与 `PlayerSeekSlider` 是同一个控件，只是绘制不同。条形高度是由歌曲标识生成的装饰，不是测得的响度。
- **声音面板与队列**（`KlangLook`、`QueueLook`）：顶部是低音、人声和高音的 − 与 +（分别调整 31–250 Hz、500 Hz–2 kHz 和 4–16 kHz 频段，并打开均衡器），曲线位于“微调”下；中性底色上的平面卡片，预设带大曲线，队列显示封面。

## 声音与播放

顶栏“声音”按钮打开上限 610 dp（≈ 377 × φ）、平板上 987 dp（610 × φ）的可滚动面板，窄手机窗与平板均可用。所有值以一条容忍版本的 JSON 写入 Ordo 已有 SharedPreferences，并立即经私有会话命令作用于当前播放。面板遵循 `../KLANG-DESIGN.md`：舞台区为均衡器曲线（带渐变样条、dB 网格、拖拽数值气泡、“重置”），其下为带迷你曲线的预设磁贴，选中磁贴弹簧圆角 16→28 dp，“微调”区，效果卡片带强度环（低音增强、耳机房间音效、立体声宽度、混响、模拟温暖感、清晰度），音量与平衡卡片带电平条图示，速度为选择标签（0,75 至 2×，两行）步进 0,05×，睡眠定时器为选择标签且剩余时间为标签，另有跳过静音、音频焦点（两枚标签）和连接耳机时继续播放的独立卡片，各带图示。数值居中于 − 与 + 之间；效果关闭时其按钮禁用、图示退后。低音与清晰度仅在有设备支持时出现；否则一行平静说明原因。手机上卡片单列；仅当每张卡片至少 320 dp（平板更宽面板）时效果卡片与“速度旁睡眠定时器”两列。音量与其余卡片保持单列以免断词。间距与比例遵循黄金比（5 · 8 · 13 · 21 · 34 · 55 · 89 dp），说明文字 12 sp onSurfaceVariant。颜色来自浅/深主题，Material 3 容器色在 Material Components 族有计算替代；控件至少 48 dp，无动画时弹簧、形变与环直接跳到目标值。

均衡器曲线是主控件，按住 150 ms 后才可拖。TalkBack 可单独到达十个手柄，各可调 ±0,5 dB。精确频段与前置增益按钮起初折叠在“微调”下；开关向 TalkBack 报“已收起”或“已展开”，48 dp 目标仅绘小边框 36 dp 图标。均衡器关闭时状态为“关闭”，预设、曲线与微调 alpha 0,38 禁用；开启时念当前预设，无设备支持则念原因。英文与德文均已完整本地化。

自 API 28 起，`DynamicsProcessing` 挂在 Media3 报告的 audio session ID 上。Media3 更换 AudioTrack 从而更换 session 时，`Player.Listener.onAudioSessionIdChanged` 拆掉旧效果并为新 ID 重建。Pre-EQ 有十段（31、62、125、250、500 Hz 及 1、2、4、8、16 kHz），各 −12 至 +12 dB；另有前置增益、限幅器与每声道平衡。API 24–27 上将十个目标值对数映射到设备提供的 `Equalizer` 频段；`LoudnessEnhancer` 在那里承担前置增益。这些版本上平衡禁用，因旧 Equalizer 无每声道增益。Flat、Bass、Treble、Vocal、Rock、Pop、Jazz、Classical、Loudness-at-night 与 Custom 在代码与单元测试中定为固定表。`BassBoost` 仅在设备效果支持 0–1000 强度时出现。平台 `Virtualizer`（API 35 起弃用，AOSP 仅耳机）Ordo 不再使用；由自研房间音效取代，读取时迁移已存 Virtualizer 开关（强度 0–333 → 轻，334–667 → 中，668–1000 → 强）。设备拒绝某效果时仍可播放，面板平静说明不支持并禁用相关滑块。

### 音量超过 100%

录音音量较低时，打开**声音**，点按 **+ 调高**。每次调整 10 个百分点。
设为 200% 时，Ordo 在限幅前将振幅加倍。点按**设为 100%** 即可恢复原值。这些按钮不会改变 Android 系统音量。

使用内置扬声器时，Ordo 会永久记住此设置，音乐和视频共用。播放视频时，滑动调节音量也可以超过 100%。
调低增益时，如果另一个播放器也在使用内置扬声器且增益更高，其增益也会降到该值。

收到 `AudioTrack` 的输出切换通知后，Ordo 从下一个音频块起立即取消原增益。
已经处理并缓冲的音频仍可能以原增益播放。输出设备不明确时，增益保持在 100%。
跳转或切换格式时，**声音**面板仍显示你选择的增益。新的 `AudioTrack` 使用同一输出设备时，该增益会重新生效。

使用其他输出设备时，默认只对当前曲目生效，暂停和跳转时保留。开启**也用于接下来的曲目**后，设置持续到当前队列结束，
每首曲目开始时都会逐渐提高音量。新建队列、更换输出设备、投放或重启后恢复到 100%。
音乐和视频的设置相互独立。每次启动应用后，每个耳机输出首次提高音量时都会要求确认。请先调低耳机音量。

只能在本地 PCM 混音时调整。直通、位完美高解析度 USB 输出、硬件卸载或 Cast 模式下，面板会显示原因。
耳机校正后，现有的 `TruePeakLimiter` 将额外增益与响度均衡一起应用。限幅针对 Ordo 的数字信号，
实际听到的音量还取决于设备和耳机。

### 自研音效

依据 `../KLANG-EFFEKTE-RECHERCHE.md`（一手来源、许可证）。四种效果由 Ordo 自算，作为单一声音链上的阶段（`KlangAudioProcessor`，AudioTrack 前的 Media3 `AudioProcessor`），顺序为：单声道 → 房间音效 → 立体声宽度 → 温暖感 → 混响（`KlangProcessors`）。链路仅处理 16 位立体声（无 `setEnableFloatOutput` 时 `DefaultAudioSink` 始终 16 位）；单声道源与其他格式原样旁路。一次转 float，各激活阶段运算，一次软限幅（自 −0,9 dBFS 起），一次 TPDF 抖动（2 LSB 峰峰值，Lipshitz/Wannamaker/Vanderkooy 1992）写回 16 位；此前五个处理器各自四舍五入、无抖动（`../AUDIO-QUALITAET-RECHERCHE.md` 第 4 节）。无阶段激活时缓冲区按位复制、无抖动。随后 `TruePeakLimiter` 将响度匹配到所选目标（EBU R 128 s2：“原始” −23 LUFS 或“外出” −16 LUFS；此前在 `DynamicsProcessing` 中作输入增益）并将输出限制在最多 −1 dBTP，以 4 倍过采样测量（细节与测量见 `../VIDEO-SOUND.md`）。启用声音处理、响度调整或手动提升音量时，限幅器会生效，固定延迟 47 帧（48 kHz 下 1 ms）。设置为 `@Volatile` 字段，下一缓冲区生效，无需重启播放；跳转与格式切换（`flush`）及每次开启都从空滤波与混响状态开始。任何阶段不在音频路径上分配内存；混响在 `flush` 时若采样率变化才预留延迟线。

- **耳机房间音效**（`CrossfeedStage`）：Bauer 交叉馈送，移植自 libbs2b（MIT，© 2005 Boris Mikhaylov；文件头与关于 › 许可证中注明）。三档按 bs2b 预设：轻 650 Hz / 9,5 dB，中 700 Hz / 4,5 dB，强 700 Hz / 3 dB。仅在有耳机连接时运行（有线、USB、蓝牙、助听器、BLE），随输出切换自行开关。
- **立体声宽度**（`WidthStage`）：中/侧，`L' = M + w·S`，`R' = M − w·S`，0 %（单声道）至 150 %，步进 10 %。
- **模拟温暖感**（`WarmthStage`）：tanh 曲线（Padé 近似 `x(27 + x²)/(27 + 9x²)`，|x| = 3 时精确 ±1；与 tanh 差最多 0,03）加小偏移（偶次谐波），偏移再减掉且 0 处斜率为 1：小声不变，仅削峰。三档（驱动 0,6 / 1 / 1,6）。
- **混响**（`ReverbStage`）：Jezar Freeverb（公有领域）：每声道 8 个梳状滤波与 4 个全通，右声道长 23 样本，长度按采样率换算。空间 房间 · 录音室 · 俱乐部 · 音乐厅（大小/衰减 0,35/0,7 · 0,55/0,5 · 0,72/0,35 · 0,9/0,25），湿声 0–100 % 步进 5 %；干声随比例降低，避免一开就仅变大。
- **清晰度**：无独立处理器，而是 `DynamicsProcessing`（API 28+）的多频段压缩器，本就挂在 session 上用于 EQ、前置增益与平衡。三段（至 250 Hz、至 4 kHz、以上），轻/中/强 = 比 2/3/4，阈值 −18/−24/−30 dB，恢复增益 +2/+4/+6 dB；其后限幅器 catch 峰值。设备拒绝带压缩器配置时，Ordo 建无压缩器的均衡器，卡片让位于一行“不可用”；API 28 以下亦然。
- **补全缺失的高频**（`HighsStage`，默认关，轻 −30 dB、中 −24 dB，故意不做更强）：针对强压缩且编码器截断高频的文件（LAME 128 kbit/s：17 kHz）。`CutoffDetector` 对单声道混合谱约 2 s 平均（FFT 2048，Hann），若 500 Hz 内跌幅超 30 dB 且至 20 kHz 保持低位则报告截止；仅 11–18 kHz 计。再用 `x·|x|` 曲线从截止以下频段（半截止频率高通）生成谐波，截止处两阶高通仅让以上频段通过，最多以 −24 dB 混入。无检测截止则不添加（`HighsStageTest` 按位直通）。无法找回编码器丢弃的内容；卡片如实显示（“发现 16,0 kHz 处有截止，已在其上方补全”/“未发现缺失的高频，不会添加任何内容”）。听感测试与 ABX 待定。
- 开启单声道时，房间音效与立体声宽度无效：服务会关掉它们，卡片变灰。

### 无爆音

依据 `../AUDIO-QUALITAET-RECHERCHE.md`（第 1 节）。一切切换都非硬切，因硬切可闻为爆音：

- **开始、暂停、停止：** 会话的 `ForwardingPlayer` 在暂停与停止前用 120 ms 余弦曲线淡出播放器音量再暂停；恢复播放 80 ms 淡入（`TransportFader`）。播放器音量在混音器听感时刻生效；在 PCM 处理器里淡出会早 250–750 ms（androidx/media#2）。跳转与换曲由 Media3 自行淡入淡出（每新 AudioTrack 20 ms 斜坡）。拔耳机立即暂停，以免扬声器继续。新命令会先执行尚未完成的旧命令。
- **效果开关：** 每个自研效果（单声道、房间音效、宽度、温暖感、混响）在 30 ms 内干湿交叉；完全关闭后才再仅复制。档位、宽度、混响空间与比例逐样本滑动（时间常数 15 ms），交叉馈送系数亦然。
- **均衡器、前置增益、平衡、清晰度、低音：** 开关 `DynamicsProcessing` 与 `BassBoost` 可闻（DynamicsProcessing 改变延迟，按 FFT 块工作，并硬切到复制）。`EffectGate` 因此从不在有声音时关闭：播放中若全部设为中性与 0 dB，值滑向 0 dB 但效果保持开启；下一段静音（暂停淡出后、停止、结束、跳转后等待）再释放，使“全关”在设备上也按位精确。静音中开启则效果在再有音乐前立即打开；播放中则在短暂播放器音量凹陷内切换（80 ms 出、切换、80 ms 入）。新值每 10 ms 最多 1 dB 步进（`EffectGateTest`、`TransportFaderTest`）。
- **验证：** `ClickFreeTest` 将 1 kHz 立体声正弦（A = 0,5，48 kHz）以 64 帧缓冲过链，在两缓冲间切换，要求切换处相邻样本最大跳变不超过切换前后稳态最大跳变的 1,2 倍。`TransportFaderTest` 要求单调斜坡步长 ≤ 0,1，`SoundEffectGlideTest` 步长 ≤ 1 dB。

算力，17.11.2026 在 Android 16 模拟器（x86_64，API 36，Ryzen 7 5800X）测量，16 位立体声 44,1 kHz，应用后台，30 s 应用进程 CPU 占单核百分比：全关 0,4–0,5 %；仅混响（音乐厅，40 %）2,4 %；仅立体声宽度 1,0 %；仅温暖感 1,0–1,1 %（`Math.tanh` 时 4,1 %，故用近似）；跳过静音以及 EQ、低音、清晰度与响度匹配（在 audioserver，非应用进程）0,4 %；全开 3,5–3,6 %。模拟器无耳机，房间音效未跑。五处理器合并为单链一次 float 与一次抖动后（同模拟器，17.11.2026，各两次）：全关 0,3–0,4 %，仅温暖感 1,1–1,2 %，全开 2,7–2,8 % 而非 3,5–3,6 %。弱 ARM 设备尚未测。

测试：`KlangChainTest` 检验链与各阶段（首数据前 `EMPTY_BUFFER`、关闭时按位直通、开启时效果（单声道、宽度、温暖感、串扰、混响比例）、抖动（≤1 LSB、约 0,5 LSB RMS、零均值）及耳机与单声道链）；`ClickFreeTest` 测无爆音（下）；`AudioSettingsTest` 检验 Virtualizer 开关迁移。设备上 `../../e2e/klang.sh` 逐张打开新卡片并验证 16 位立体声曲目全开效果时 `state=PLAYING`。

### 声音链测量值

17.11.2026 用 `KlangMeasurementTest` 测量（JVM，48 kHz，16 位立体声，Ordo 自研链 `KlangAudioProcessor`）。均衡器、低音与清晰度在 Android 的 `DynamicsProcessing`/`BassBoost` audioserver 中运行，**未**包含在内；其频响与延迟仅能通过设备输出录音测量，尚无。

| 测量 | 值 |
|---|---|
| 全关（默认）：噪声、正弦、数字静音 | 按位相同，无抖动，无限幅器 |
| 处理路径频响（宽度 100 %，即 float、限幅器、抖动），20 Hz–20 kHz | ±0,0002 dB |
| 噪底，数字静音经处理路径 | −96,3 dBFS RMS（TPDF 抖动） |
| THD+N 1 kHz，−6 dBFS：仅处理路径 / 单声道 / 房间音效中 / 宽度 130 % / 混响录音室 25 % | −84,4 / −82,8 / −84,2 / −84,9 / −84,5 dB（16 位抖动极限） |
| THD+N 1 kHz，−6 dBFS：模拟温暖感中（刻意谐波） | −33,8 dB |
| 真峰值，0-dBFS 粉噪声，全部自研效果最强（房间音效强、宽度 150 %、温暖感强、混响音乐厅 100 %），4 倍过采样 | −1,17 dBTP（限幅器顶 −1,5 dBFS） |
| 链延迟（脉冲，有/无效果） | 0 样本 |
| 房间音效 直达/对耳 100 Hz · 1 kHz · 10 kHz，轻 | −2,5/−12,1 · −1,7/−17,3 · −1,2/−35,1 dB |
| 同上，中 | −4,0/−8,6 · −2,9/−13,4 · −2,0/−31,1 dB |
| 同上，强 | −4,6/−7,7 · −3,3/−12,5 · −2,3/−30,1 dB |

链上限幅器在较大声道即将超 −1,5 dBFS 顶时立即降增益，时间常数 80 ms 恢复（无弯折单个样本的曲线）。仅当至少一个自研效果开启时生效。

### 真机稳定性（18.11.2026）

- **格式**（`../../e2e/music-formats.sh`，ffmpeg 文件各 12 s，音效全关与全开各一次）：MP3 CBR 320k/VBR/Mono，AAC 立体声与 5.1，FLAC 16 位 44,1 kHz，24 位 96 与 192 kHz，5.1 与 Mono，Opus 立体声与 5.1，Vorbis，WAV 16/24 位与 32 位 float 至 192 kHz。Pixel 9（Android 17）与 Tabwee W90（Android 16，弱硬件）各格式均 `state=PLAYING`，播 12 s，点进度条 ¾ 处到 9 s 并继续；日志无播放错误、无崩溃。部分设备无法为 352.8 和 384 kHz 打开 `AudioTrack`（Pixel 9，Android 17），歌曲会因错误而中断；此时 `HalveRateProcessor` 先经低通滤波，再将采样率减半（2026 年 12 月 26 日实测：两种采样率在音效开启和关闭时均可播放）。Galaxy Tab S9 Ultra 可直接接受这两种采样率。
- **无缝：** 一 tone 拆为三份 4 s 文件；比较会话两次换文件时间戳（去掉播放器启动）。FLAC −4 至 +10 ms，MP3（LAME gapless）−5 至 +5 ms，有/无音效：在测量精度内无缝。
- **电量**（Galaxy S21，连续 2 h，30 min MP3 256 kbit/s，媒体音量 0，音效全关、响度匹配开，Debug“Ordo Dev”，`dumpsys batterystats` 重置后）：297,8 mAh（76 → 70 %），前 10 min 亮屏（测试脚本睡眠键未生效；32,7 mAh 屏幕）。熄屏：110 min 266 mAh，约 145 mA。batterystats：Ordo 245 mAh，其中 158 mAh 统一“audio”（设备播放配置文件，各播放器相同），CPU 50 mAh（约 25 mA），Wakelock 37 mAh（ExoPlayer 与 AudioMix 全程；约 18 mA）；audioserver（UID 1041）CPU 114 mAh。Ordo 自身约 43 mA。熄屏无可见 UI：后台仅 `ExoPlayer:Playback`，主线程 0,2 %（Pixel 9）。无崩溃，持续 `PLAYING`。本地文件此后不再持 WLAN 锁（`WAKE_MODE_LOCAL`，服务器文件仍 `WAKE_MODE_NETWORK`）。待定：音频卸载（Media3 `AudioOffloadPreferences`）在效果全关时或显著降低 CPU 与 audioserver；Release 构建测量待定（Debug 经 JNI 计 Ordo 缓冲访问，高估 CPU）。
- **高负载音效**（`../../e2e/klang-stress.sh`）：全开，播放中均衡器与各可达效果开关各连换 20 次、预设连换 20 次（约 60 s）。之后仍播、可暂停再播，无崩溃。应用 CPU（单核）：Pixel 9 48 kHz 9,3–10,3 %，后 7,6–8,5 %；W90 192 kHz 11,8–17,9 %，后 12,2–12,5 %。风暴后 W90 首个 20 s 窗口升至 92 %：主线程（UI）处理约 300 次 adb 注入点击，非声音链；Pixel 9 无此峰。变速开关也不爆音由 `ClickFreeTest` 验证（全效果每 5,3 ms 开关 40 次，再 20 次空间切换：跳变不超过稳态信号，输出有限且低于顶）。

### 小声听仍饱满

默认关闭。音量低时人耳先丢低频与部分极高频（等响曲线）。自耳机包起，Ordo 在自研链中按 ISO 226:2003 计算（真峰值限幅器前两个搁架滤波器，`QuietLoudnessStage`），不再用均衡器频段；听感级来自设备音量曲线与“你的耳机声音有多大？”（−10/0/+10 dB）；80 phon 起按位关闭。细节、测量与来源：[../KOPFHOERER.md](../KOPFHOERER.md)。开关仅在“耳机”面板（与视频共用）；音乐声音面板一行链到该处，开启时显示当前音量下的低音提升（最多 +10 dB）。仍存同一键（`quietFull`），此前开启的保持开启。

响度标准化仅读 Media3 1.11.1 实际提供的元数据：LAME MP3 Info ReplayGain、Vorbis 注释与 ID3 `TXXX` 的 ReplayGain 或 R128。曲目值优先于专辑值。R128（`R128_TRACK_GAIN`、`R128_ALBUM_GAIN`）指 EBU R 128，即 −23 LUFS（RFC 7845 5.2；EBU R 128 (2014) h），ReplayGain 2.0 指 −18 LUFS；Ordo 将 R128 加 +5 dB 换算到 ReplayGain 参考，否则 R128 标记的 Opus 会低 5 dB 播放（`ReplayGainMetadataTest`）。−18 LUFS 在 hydrogenaudio 的 ReplayGain 2.0 规范中，自动抓取被 Cloudflare 挡；此处经 rsgain RG2 扫描器文档佐证。一旦有抬升可能（手动提升音量、响度匹配、EQ 抬升、前置增益、低音），`DynamicsProcessing` 限幅器用 −1 dB 而非 −0,1 dB（EBU R 128：最多 −1 dBTP）；未处理音乐保持 −0,1 dB。

开启**均衡音量**后，前置放大会加到计算出的目标电平上。测量期间暂不应用前置放大。测量没有结果或无法测量时（例如无标签的网络文件），前置放大单独生效。与“音量超过 100%”同时使用时，`TruePeakLimiter` 也会限制峰值。

Ordo 在后台按 ITU-R BS.1770 测量无标签的本地文件。已知时长至少为 90 秒且可跳转时，Ordo 均匀选取 12 段，每段 4 秒。每段的前 200 毫秒用于稳定滤波器，不计入测量。测量块不跨越片段边界。`LoudnessAnalysis` 按路径、大小和修改时间缓存相对 −18 LUFS 的增益。只有完整测量才提供峰值。

`LoudnessMeterTest` 对照规范表（48 kHz）验滤波系数、校准（997 Hz，0 dBFS，单声道：−3,01 LKFS，44,1 与 48 kHz）、EBU Tech 3341 例 1（立体声 −23 dBFS：−23,0 LUFS）与门限。媒体文件不可信，解码受限：开头与每次格式切换 需使用合理的格式（1–8 声道，8–384 kHz，16 位或 float），最长超声明时长 10 %（最多 4 h），最多跑 30 s，解码器 5 s 无输出则中止。超时、解码器停滞或测量中断后，下次播放或重新开启均衡音量时可重试。旧的失败记录会重新检查，已有的有效测量值会保留。

Media3 未覆盖所有容器/标签变体；代码有明确 `TODO(TagLib)`，无自造解析器。

其余可存且即时生效的设置：速度 0,5–2,0 音高 1,0（`PlaybackParameters`）、跳过静音、单声道混合、音频焦点暂停或压低、“连接耳机时继续播放”（默认关）。自研焦点控制器 Android 8 起用 `AudioFocusRequest`；更早版本压低时 Ordo 自行降音量。睡眠定时器 15/30/45/60 分钟与曲目结束，最后十秒线性淡出后暂停。Media3 常规范无缝播放保持启用。

计划内、本阶段不含：0–12 s 交叉淡入淡出。Media3 1.11.1 无内置播放器过渡；正确方案需双播放器同步或自研混音管线。TagLib 仍计划用于 Media3 未暴露的 ReplayGain 变体。

一手来源：[`DynamicsProcessing`](https://developer.android.com/reference/android/media/audiofx/DynamicsProcessing)、[`Equalizer`](https://developer.android.com/reference/android/media/audiofx/Equalizer)、[`BassBoost`](https://developer.android.com/reference/android/media/audiofx/BassBoost)、[`Virtualizer`](https://developer.android.com/reference/android/media/audiofx/Virtualizer)、[`PlaybackParameters`](https://developer.android.com/reference/androidx/media3/common/PlaybackParameters)、[`setSkipSilenceEnabled`](https://developer.android.com/reference/androidx/media3/exoplayer/ExoPlayer#setSkipSilenceEnabled(boolean))、[`Mp3InfoReplayGain`](https://developer.android.com/reference/androidx/media3/extractor/mp3/Mp3InfoReplayGain)、[音频焦点](https://developer.android.com/media/optimize/audio-focus)、[Media3 交叉淡入淡出议题](https://github.com/androidx/media/issues/2)。

### 输出：原样传输、匹配采样率、卸载（`player/output/`）

更新日期 20.11.2026，仅代码与单元测试；未用真实 USB DAC 验证。

- **USB DAC 原样输出**（声音面板，Android 14 起，出厂默认开启；USB 图标卡片与波形示意信号不变进入输出）：当 USB DAC 为输出且据 `AudioManager.getSupportedMixerAttributes` 提供 `MIXER_BEHAVIOR_BIT_PERFECT` 混音器时，`HiResOutput` 按曲目将格式设为曲目的精确格式（`USAGE_MEDIA` 的 `setPreferredMixerAttributes`）。按曲决定（`OutputPolicy.songBitPerfect`）：仅当 DAC 恰好接受该曲率、声道数与位深 bit-perfect 时，绕过全部 Ordo 阶段（`OutputPolicy.bypassed`：声音、平台效果、响度匹配、限幅器增益、速度、跳过静音、单声道、平衡）；已存设置保留，面板会说明。以源位深为准，如提取器报告（FLAC STREAMINFO、WAV/ALAC PCM；MP3/AAC/Opus 视为 16 位，徽章则只显示采样率），非解码器输出：仅当混音器位深至少等于源且率与声道匹配时 bit-perfect。平台 renderer 在解码器启动前报告格式（`AudioRenderersFactory.buildAudioRenderers`）。≤16 位曲目解码为 16 位并按此输出（纯 16 位 DAC 亦有 CD 品质）；更深曲目以 float 出。Hi-Res（24 位）此模式下 Media3 解码为 float（24 位精确）且 `HiResAudioSink` 无损装入 DAC 的 32 或 24 位整数（`PcmPacking`）；若仅 float 则输出 float。因 `DefaultAudioSink` 构建时固定 float 输出，`HiResAudioSink` 持两个 sink（带声音链混音、纯净无链）且仅在 `configure` 切换；开关或插拔时服务重建解码器与 sink（`stop`/`prepare`，位置保留）。拔出或关闭：`clearPreferredMixerAttributes`，混音器归还 Android。无 bit-perfect 混音器匹配曲目（如单声道、DAC 不支持的采样率）则照常经下一级带全部声音设置播放，面板平静说明“DAC 无法原样播放这首歌曲”。播放器专辑下以小字显示“Bit-perfect · 24/96”（session extras）。
- **匹配采样率**（Android 14 起，始终）：若输出提供带曲目采样率的普通混音器（`MIXER_BEHAVIOR_DEFAULT`），Ordo 设定以免 Android 重采样；否则静默保持原状。亦适用于 Ordo Video 音频（那里永不 bit-perfect：混音、口型同步延迟与限幅器始终运行）。视频播放器信号路径现从 `getPreferredMixerAttributes` 读混音器率，在输出行显示“bit-perfect”或“Offload”。暂停时音乐服务释放混音器（Ordo Video 得以普通混音器）播放时再设；各播放器释放时只清除仍属于自己的设置。JVM 测试需两个小程序（`app/src/test` 下 `android.text.TextUtils`、`android.util.Pair`），否则 Media3 MP4 解析器会撞 android.jar 桩失败。
- **卸载**（电量）：无 Ordo 阶段且非 bit-perfect 时，服务允许 Media3 卸载（`AudioOffloadPreferences`、`AUDIO_OFFLOAD_MODE_ENABLED`，要求无缝）；任一阶段开启则关闭（`OutputPolicy.offloadAllowed`）。轨道是否真卸载由 `onAudioTrackInitialized` 报告；此时播放器显示“硬件卸载”。Media3 仅卸载设备声称支持的；电量测量待定。
- **无缝：** Media3 裁编码器延迟与填充（`TrimmingAudioProcessor`，卸载经 `setOffloadDelayPadding`）。`GaplessTrimTest` 用 ffmpeg 生成文件（`app/src/test/resources/gapless/make-fixtures.sh`）验证值到位：MP3（LAME/Xing）、MP4 内 AAC（iTunSMPB 与 edit list）、Opus（pre-skip），且裁剪样本数正确。

测试：`OutputPolicyTest`（何时 bit-perfect、率匹配、系统；各阶段关时卸载；绕过阶段；保存设置；显示“24/96”；精确打包与限制）。USB DAC 真机见 PR。

来源：[`setPreferredMixerAttributes`](https://developer.android.com/reference/android/media/AudioManager#setPreferredMixerAttributes(android.media.AudioAttributes,%20android.media.AudioDeviceInfo,%20android.media.AudioMixerAttributes))、[`AudioMixerAttributes`](https://developer.android.com/reference/android/media/AudioMixerAttributes)、[`AudioOffloadPreferences`](https://developer.android.com/reference/androidx/media3/common/TrackSelectionParameters.AudioOffloadPreferences)；Media3 1.11.1 `DefaultAudioSink`（无应用处理器的 float 路径，`shouldUseFloatOutput`）。

## 独立应用图标

设置 › 内置应用可分别为 Ordo Music、Ordo Video、Ordo Images、[Ordo Text](ORDO-TEXT.md) 和 [Ordo PDF](PDF.md) 启用独立主屏幕图标。侧边菜单可单独设置。新应用会自动加入一次，之后保留你的选择。`launcher/BuiltInApp.kt` 列出别名前缀，例如蓝色的 `MusicAlias` 和 `PdfAlias`。

- **开关：** 别名在清单中 `android:enabled="false"`。开关通过 `PackageManager.getComponentEnabledSetting` 读真实状态（打开页面时，非设置项），故重装或启动器重启后仍正确。开：`setComponentEnabledSetting(…, ENABLED, DONT_KILL_APP)` 及平静提示主屏幕可能需要片刻。关：`DISABLED`，图标消失。Ordo 主图标始终保留。
- **Play 政策：** 从不自动开启；仅用户开关，且同一开关可立即撤销。符合“欺骗性行为”：“不允许应用在用户不知情且未同意的情况下更改用户设备设置或功能”（含图标与主屏幕应用展示），且易于撤销（第 2.2.1 节）。
- **图标样式：** Takt（英文 Pulse）为默认；三张图片卡片各展示音乐、视频、图片、文本和 PDF 的五个图标。Intarsien（Inlay）和 Faltwerk（Fold）可选。Android 7 使用图层列表，Android 13 及以上提供主题图标的单色层。Ordo 主图标保持不变。
- **图形与别名：** Pulse 矢量图位于 `res/drawable/ic_launcher_*_pulse_*.xml`。现有别名名称全部保留。每种样式的每个应用都有八种颜色的别名；蓝色别名仍为 `MusicInlay` 和 `MusicFold`，其他例如 `MusicInlayTeal`。选定的颜色适用于三种样式。切换样式通过 `DONT_KILL_APP` 切换已启用的应用别名，不会结束 Ordo。
  从 1.8.0 升级后首次切换样式时，蓝色的 Inlay 和 Fold 图标也会恢复之前保存的颜色。
- **颜色适用范围：** 颜色选项作用于 Pulse、Inlay 和 Fold。
- **图标颜色：** 设置 › 内置应用 ›“图标颜色”中，Ordo 自身与每个有图标的内置应用一行：启动器所见图标（别名 `ActivityInfo.loadIcon`，55 dp），其下所选颜色名与色点（不辨色也可读），八个圆形色块（40 dp 圆于 55 dp 触控区，勾与环，TalkBack“图标颜色 绿色，已选择”），手机每行四个铺满宽，≥472 dp 八个一行间距 15 dp。与页面背景对比 <3:1 的色块（深色模式石墨灰）加 2 dp `colorOutline` 边。≥610 dp 窗口页面为居中列最宽 610 dp（`phi_content_max`），颜色行各在卡片（圆角 21 dp，间距 13 dp）；手机为简单列表。末行后再留 34 dp 加导航栏 inset。颜色：蓝（默认、原手写图标）、青色、绿、琥珀、红、粉、紫罗兰、石墨灰；与白图标对比均 ≥4,5:1（脚本校验）。Android 不能运行时改启动器图标，故每色独立 `activity-alias` 与自适应图标（共享前景与单色层，独立背景）。蓝为手写原版，其余七色由 `utils/launcher-icon-colors.py` 生成（`APPS` 列表：每个新应用一行及 `BuiltInApp` 项）。切换：先开新别名再关其他，`DONT_KILL_APP`，从不无启动器项（`IconAliases.switchesFor`）。Ordo 自身图标仅当 Ordo 在后台时切换（`ProcessLifecycleOwner` ON_STOP）；此前符号下显示“退出 Ordo 后更改”与小钟图标。若 Ordo 曾被结束，下次启动对照已存颜色与已开别名并在下一 ON_STOP 切换（`LauncherIcons.reconcile`、`IconAliases.needsReconcile`）。原因：One UI 在 Galaxy Tab S9 Ultra（Android 16，17.11.2026）上于关闭用来启动 Ordo 的别名时会结束 Ordo 任务含设置页。音乐颜色在图标关闭时也会保存，开启时使用。打开页面时从系统读颜色。
- **Ordo 自身图标自此次改为别名**（`launcher.HomeAlias`，清单中唯一开启），`HomeActivity` 本身无 `LAUNCHER`（仅 `LEANBACK_LAUNCHER` 电视）。更新后果：部分启动器会移除已放主屏的 Ordo 图标，因组件不再在启动器列表；应用列表中立即可见。换色也可能如此，换色后提示会说明。固定快捷方式（`ShortcutManagerCompat`，目标 `FileListActivity`）、通知（`Intent(…, HomeActivity)`）与 FileProvider 不点名启动器组件，不受影响。
- **打开内容：** `MusicLauncherActivity`：始终进入音乐媒体库（见下），即使有已存队列；不会自动跳进播放器。
- **独立应用：** Ordo Music 在独立任务（`taskAffinity` `me.zhanghai.android.files.music`，`documentLaunchMode=intoExisting`），最近任务中与文件管理器并列卡片，名“Ordo Music”与音乐图标（活动与别名均有）。媒体库或其迷你播放器打开的播放器留在此任务；“返回”离开 Ordo Music 不会进文件管理器。文件列表中打开曲目仍像以前在文件管理器任务中开播放器。
- **测试：** `BuiltInAppTest`（颜色和样式别名、图形、单色层、默认关闭除 Ordo 蓝外、每个启用应用恰有一个别名）、`LauncherIconsTest`、`IconResourcesTest` 和 `PlaybackResumeTest`。设备检查仍在 `../../e2e/launcher-icons.sh` 与 `../../e2e/icon-colors.sh`。

## 音乐媒体库（Ordo Music）

**更多**首先显示当前资料库可用的操作，例如添加音乐文件夹或管理播放列表。收藏列表可以重新排序，不能重命名或删除。**外观**提供颜色和图标，**Ordo Music** 提供设置和**打开 Ordo**。侧边菜单和选择操作栏保持不变。

在音乐播放器中，**更多**打开与播放器同色的面板。**播放**中有**播放队列**，有歌词时还会显示**歌词**。**文件**下根据来源依次显示**编辑信息**、**在文件夹中显示**和**删除**。没有可用操作时隐藏该组。

更新日期：17.11.2026。外观借鉴 Samsung Music（One UI），非其功能。

- **头部：** 大标题“音乐”如 One UI 初在底部 144 dp 高区（`music_header_height`），滚动时收入顶栏（`CollapsingToolbarLayout`）；下附六个固定标签 歌曲 · 专辑 · 艺术家 · 播放列表 · 收藏 · 文件夹（按使用排序；播放列表与收藏同侧边菜单视图，侧边菜单可选标签）为带图标药丸，高 48 dp、内边距 13 dp，选中药丸 `colorSecondaryContainer`（Material 2 主题主色 16%），切换时弹性滑向新标签（系统无动画则直接跳）。六个放不下宽（手机、W90 竖屏）则横向滚到边，标签文字不截断不断词；平板六个等距列于内容列首，列宽 <760 dp（Tab 竖屏旁侧边菜单）时图标在上文字在下。标签栏下与迷你播放器上列表 55 dp 软淡出（`requiresFadingEdge`，如 iOS 26“软滚动边缘”）而非硬切；仅当有内容在下方延续时才出现渐变，静止时第一首完整可见。有歌词的曲目（旁置或内嵌 .lrc）在时长前显示歌词图标（“有歌词”；平板每行预留位使两列时长对齐）；点图标直接开播放器进歌词。是否有歌词仅查可见行（`LyricsRepository`，最多同时两个，非 UI 线程）并按路径缓存至下次加载媒体库。放大镜本地过滤当前标签或打开页（标题、艺术家、专辑，文件夹另含路径）；打开时大标题让位。
- **来源：** 各存储上 `MediaStore.Audio.Media`：音乐与播客，Android 10 起含有声书（`IS_MUSIC`、`IS_PODCAST`、`IS_AUDIOBOOK`），不含铃声、通知、闹钟或录音；不含已不存在文件行。Ordo Music › 设置 ›“附加音乐文件夹”可用 Ordo 文件夹选择器添加/移除本地文件夹；更改立即生效，“确定”关闭编辑器。`queryMusic` 后台递归搜索并可中止，仅保留播放器支持的音频 MIME 扩展且 `MediaMetadataRetriever` 能开的文件。成功读到的标签按路径与修改时间有限缓存；语音备忘录、广播剧与 `.nomedia` 文件夹亦可用，无需每次启动重读未改文件。MediaStore 已有路径与重叠附加文件夹只出现一次（`MusicStore.kt`，`MusicStoreTest` 过滤测试）。无附加文件夹时仍用原 MediaStore 查询。媒体库、文件夹、搜索与播放列表均解析自这一查询。`MusicLibrary` 仅允许播放器可播格式（`isPlayableAudioMimeType`），隐藏文件与文件夹（路径段含“.”）仅在开启“显示隐藏文件”时与首页一致，并用设备语言 `Collator` 排序（变音字母按基础字母）。未知艺术家与专辑（MediaStore “<unknown>”）排最后。
- **歌曲：** 先“全部随机播放 (N)”，再所有曲目 48 dp 封面（圆角 8 dp）、标题、“艺术家 · 专辑”、时长；快速滚动条（`me.zhanghai.android.fastscroll`）。 看不到任何内容的标题标签（空、空格、零字节、字节顺序标记）一律视为缺失：列表、播放器、迷你播放器、队列和通知都显示文件名（`player/SongTitle.kt`，测试 `SongTitleTest`）。
- **专辑：** 方封面网格（圆角 13 dp）、专辑与艺术家；边距 21 dp，行列间距 13 dp，封面→标题 8 dp，标题→艺术家 5 dp。手机列数 = (宽 − 2 × 21 + 13) ÷ (144 + 13) dp，至少两列；平板从共用内容宽、单元 ≥180 dp。专辑页顶大图（手机宽三分之二、最多 233 dp、圆角 21 dp）、专辑、艺术家与“N 首歌曲 · 总时长”，下为“播放”与“随机播放”；曲目按 MediaStore `TRACK`（CD × 1000 + 号）列曲号而非重复封面，仅当曲目艺术家与专辑不同时第二行显示艺术家。打开页时大标题收起。
- **艺术家** 圆图（最多四张专辑封面拼贴，否则渐变首字母）与曲目数，**文件夹** 文件夹磁贴最多四小封面、数量与存储下路径（“Music/Rock”；仅重复名时省略）；存储根目录文件夹名“内部存储空间”或“SD 卡”而非“0”（同 Ordo Video）；二者打开大图页、名称、“N 首歌曲 · 总时长”与曲目列表（艺术家页第二行专辑），“返回”回标签。
- **子页：** 专辑/艺术家/文件夹页无大标题区；名称在顶栏仅当自有头部滚出后出现。≥600 dp 宽时封面、名称、信息与“播放”/“随机播放”固定左侧（38,2%），曲目右侧滚动（61,8%）。标签栏边距 13 dp，药丸不贴屏边。
- **侧边菜单：** Ordo 侧边菜单（`NavigationListAdapter`，行、药丸与层级同文件管理器），顶栏菜单键或滑动打开；≥840 dp（平板横屏）常显旁侧（`layout-w840dp`，`PersistentDrawerLayout`），否则媒体库仅暗三分之一。头：图标与“Ordo Music”，其下若有播放或可恢复则小封面标题艺术家（开播放器）。带图标项：媒体库、最近播放、播放最多、收藏、播放列表、声音、睡眠定时器（打开声音面板至定时器）、设置（内置应用）、前往文件管理器。每行稳定 ID，含分隔线（`MusicNavigation`，`MusicNavigationTest`）：重复 ID 曾使 Galaxy Tab S9 Ultra 上菜单崩溃。
- **播放历史：** `PlayHistoryStore` 在 Ordo 设置记每曲播放次数与上次时间（最多 500，仅 Ordo 路径，永不 `content://` 他应用，不出设备）。服务在曲目开始播放时计数；同曲暂停再继续不计。最近播放与播放最多显示仍在媒体库中的曲目，带“播放”与“随机播放”。
- 在 Ordo 中重命名或移动文件或其所在的文件夹时，收听进度、播放记录、播放列表和收藏夹中的条目都会保留。从回收站还原文件后，也可以从上次的位置继续收听。
- **有声书与播客位置（#271）：** `LongFormPositionStore` 在 Ordo 设置（`audio_long_form_positions`，同 `PlaybackStateStore` 非备份一部分）按文件记位置、时长与上次播放时间，键为队列 media ID；最多 300，最旧先删。曲目视为长内容若 Android 标为有声书或播客（`IS_AUDIOBOOK`、`IS_PODCAST`，`isMarkedLongFormBlocking` 在与媒体库同卷逐文件读，`MusicSong.markedLongForm`）或时长 ≥20 分钟（`isLongForm`）；否则为歌曲从 0 开始。服务每 5 s `persistPosition`、暂停、停止、换曲与 `onDestroy` 写位置。条目保留至位置 ≤10 s 及文件结束后（记为听完，不再续播、不显示进度）；仅当超 300、文件缺失（查询时、无全盘搜索）或“从头开始”删除。仅明确开始时续播：新队列（`onSetMediaItems`，起点 0）或用户跳队列（下一首、上一首、点按；服务在切换后设位），且仅当已存位置 >10 s 且不在结尾。队列自动前进时下一文件总从 0，不查找；旧文件记为听完。已存队列（`PlaybackResume`）保留自有位置。服务仅在播放器将续播文件报为当前曲时经 session extras 报告续播；播放器与迷你播放器连接时也读 extras，显示六秒“从 1:23:45 继续播放”与“从头开始”（跳到 0 并丢弃位置）。专辑或文件夹页上超半数文件为长内容时，“播放”从上次保存的文件开始（若已听完则下一首，若其为最后一首则第一首；`bookStartIndex`）；点章节则按该章节自身位置播放。可续播行在常规行前显示“1:23:45 / 5:02:11”。测试：`LongFormPositionStoreTest`、`../../e2e/music-audiobook-position.sh`。
- **正在播放曲目：** 点会话中当前曲目只开播放器；在原位继续播或暂停，不建新队列、不跳开头，即使来自其他列表（`MusicLibrary.isSameSong`，`MusicLibraryTest`）。
- **播放：** 点曲目从所在列表（搜索后为过滤列表）该曲起通过 `AudioQueueRequests` 如文件列表并开播放器；“随机播放”打乱列表一次（每曲恰一次）。超 1000 首队列仍为点选周围 1000 窗口（`queueWindow`，同文件夹限制）。
- **播放队列：** 拖动结束后，整行刷新通过 `RecyclerView.post` 排到当前布局过程之后；`clearView` 不会在 `isComputingLayout` 期间调用 `notifyDataSetChanged`。
- **正在播放、⋮：** 会话中曲目用强调色（浅色主题加深至与背景 4,5 : 1）；封面上（专辑页代替曲号）三条柱随播放轻微动、暂停或无动态时静止（`EqualizerBarsView`，`Motion.any`）。每行右 48 dp ⋮：“下一首播放”“添加到播放队列”（仅在有队列时，经 `MediaController.addMediaItem`，短确认）及“显示文件”（父文件夹文件列表滚动选中）。
- **封面：** 每曲自有图：内嵌（`SongCoverFetcher`，键含修改时间以便标签编辑器新封面即时显示），否则专辑图。MediaStore 将未标签同文件夹曲目合成一专辑；仅专辑图会使文件夹页每行同图（Galaxy Tab S9 Ultra，18.11.2026）。专辑、艺术家与文件夹仍用（Android 10 起 `…/audio/albums/<id>`，否则 `…/audio/albumart/<id>`），平静交叉淡入。无图时 `MusicPlaceholderDrawable` 用名称选八种柔和色对之一渐变（`String.hashCode`，恒定）、首字母与小图标；避免灰墙，用于网格、行、页头与迷你播放器。
- **迷你播放器：** 有播放或可恢复队列（`PlaybackStateStore` + `restorableState`）时列表下方（非上方，末行全可见）圆角卡片（21 dp）含封面、标题、艺术家、播放/暂停、“下一首”（48 dp，无下一首变灰）与 3 dp 进度线，经 `MediaController` 如播放器每秒更新。宽窗口与列表同宽最多 610 dp 居中。点按经 `createResumeIntent` 开播放器；无活跃会话时播放让服务恢复已存队列（`onPlaybackResumption`）。无可恢复则关播放器留媒体库。
- **无存储权限：** 平静文案与“允许访问”（Android 11 起 Ordo“访问所有文件”页，此前存储权限）；无音乐友好提示，无结果“未找到与“…”相关的内容”。
- **外观：** 浅/深主题色，φ 系列间距（边 21 dp，行 8 dp），行至少 55 dp，按钮至少 48 dp，无断字。手机列表最宽 610 dp（`phi_content_max`）。平板标题、标签、列表、专辑网格与迷你播放器共用内容宽（`musicContentWidthDp`）：≥600 dp 边 34 dp，≥840 dp max(61,8% 宽，宽 − 2 × 55 dp)，最多 1100 dp 居中；≥840 dp 内容宽时歌曲、艺术家、文件夹与播放列表两列。迷你播放器与封面交叉淡入仅当 Ordo 动态设置允许（`Motion.any`）。TalkBack 整行朗读，迷你播放器为“正在播放：标题，艺术家”。
- **测试：** `MusicStoreTest`（MediaStore 类别、附加文件夹音频过滤、重复、中止与元数据缓存）、`MusicLibraryTest`（Collator 排序、格式过滤、隐藏文件、重复行、按专辑/艺术家/文件夹分组、专辑曲序、搜索、随机每曲一次、队列窗口、首字母与按名固定占位色）、`PlayHistoryStore` 测试（计数、顺序、上限、编码）；设备 `../../e2e/music-library.sh`（亦：独立任务于 `dumpsys activity recents`，“返回”离开应用）。

### 选择、播放列表与收藏

- **选择：** 长按选曲（封面强调色勾、行着色），再点多选/取消；顶栏“已选择 N 项”及全员：“播放”（仅这些歌曲，替换播放队列，#632）“下一首播放”“添加到播放队列”（有队列时）、“添加到播放列表…”“添加到收藏”“全部编辑”（标签编辑器）。“返回”或 ✕ 结束选择。选择超过 1000 首歌曲并点按“播放”时，Ordo 会短暂提示仅播放前 1000 首。
- **播放列表** 为 `Music/Playlists` 内 M3U8（`PlaylistStore`），供他应用读：`#EXTM3U`，每行一路径，相对列表文件夹（“../Rock/song.mp3”）。亦读绝对路径、`file://`、Windows 分隔符与他应用 `.m3u`。保存经复制重命名。新建：“添加到播放列表…”›“新建播放列表”（名变文件名、去非法字符）。侧边菜单打开列表，带“播放”“随机播放”；⋮ 从列表移除曲目，顶栏垃圾桶删列表（歌曲保留）。
  曲目选择、打开的选择对话框和已输入的新名称会在配置变更及进程重启后恢复（路径总计不超过 50,000 个字符，约数百首曲目；更多内容无法安全放入保存状态）。
- **收藏** 为 `Music/Playlists/Favorites.m3u8`：播放器顶栏心形（仅 Ordo 自有文件）、曲目 ⋮ 与选择中“添加到收藏”/“从收藏中移除”、侧边菜单“收藏”项。移入保险库的曲目会从 `Music/Playlists` 的所有列表中消失，包括其他应用的列表，其余各行保持不变（前提是列表可写入）；从保险库恢复后，它会回到原来的位置。播放队列也会移除它（恢复后不会自动加回）；如果正在播放，则继续播放下一首。
- 测试：`PlaylistsTest`（Unicode 相对路径往返、外来 M3U 变体、重复、移除、收藏开关与置顶、无临时文件残留、标题作文件名、路径规范化）；`../../e2e/music-library.sh` 长按选两曲建列表、验设备上 M3U8、侧边菜单打开并将一曲加入收藏。测后删列表，收藏仅去测试曲。

### 音乐命令（`MusicActions`）

语音命令或日后设备助手对音乐的统一接口，与按钮同路径（`viewer/audio/MusicActions.kt`）：

- `play(MusicFilter, shuffle)`：按搜索文本、艺术家、专辑、流派、年份、文件夹、播放列表、收藏、最近或最多播放、添加/修改时间、时长范围、格式（扩展名）与上限筛选；新的在前，列表保序。`playNext`/`addToQueue`、`setSleepTimer(分钟, 曲目结束)`、`setKlangPreset`。规则在无 Android 的 `MusicSelection`（`MusicActionsTest`）；Ordo Music 中“下一首播放”“添加到播放队列”已走此路。流派需 Android 11（MediaStore 列）。
- **系统“播放 X”：** 助手经 `playFromSearch` 送仅含搜索文本的项。服务在 `onSetMediaItems`/`onAddMediaItems` 接受，在 Ordo 自有媒体库搜（标题、艺术家、专辑、流派）并播放命中；无搜索文本则全随机，无命中则失败。仅可信控制器可搜（系统应用如助手，`ControllerInfo.isTrusted`），否则应用可猜库。外部 URI 永不打开。

### 编辑信息（标签编辑器）

更新日期：17.11.2026。Belkis 的需求：“最好再集成 ID3 编辑器……但始终考虑易用性。”

**在来源端核对过的库：**

| 候选 | 许可证 | 状态 | Android | 决定 |
|---|---|---|---|---|
| jaudiotagger 3.0.1（`net.jthink:jaudiotagger`） | LGPL-2.1 或更高（[license.txt](https://bitbucket.org/ijabz/jaudiotagger/raw/master/license.txt)），与 GPL-3.0 兼容 | 最后发布 14.10.2021（[Maven Central](https://repo1.maven.org/maven2/net/jthink/jaudiotagger/maven-metadata.xml)） | 纯 Java（无 16 KB 问题），用 `java.nio.file`（Android 8 起），AWT/ImageIO 仅在 `StandardArtwork`/`StandardImageHandler`，Android 模式（`TagOptionSingleton.setAndroid(true)`）绕过 | **选用**：MP3（ID3v2，Ordo 写 v2.3）、FLAC 与 Ogg Vorbis（Vorbis 注释）、M4A/MP4（atom） |
| TagLib JNI | LGPL-2.1/MPL-1.1 | 活跃 | 每 ABI 原生库、16 KB 对齐、更长构建 | 否决：同等结果下成本与风险 |
| 自写 | – | – | – | 否决：一个错误可毁文件 |

Ordo 可读 Opus 但不写：jaudiotagger 3.0.1 无 Opus writer（JAR 无 `audio/opus`）。库在 R8 完整保留（`-keep class org.jaudiotagger.**`），因其用类名建 ID3 帧；JAR 1,17 MB。

**工作方式：**

- 入口：曲目 ⋮（“编辑信息”）、专辑/艺术家/文件夹页顶栏“全部编辑”、播放器中的“更多 › 文件”（仅 Ordo 自有文件；他应用 `content://` 不动）。长按多选尚无。
- 全屏媒体库风格：封面（手机 144 dp 以便首屏见字段；平板 233 dp）“更换封面”（系统选图，最多 10 MB）与“移除”，下三张带字段图标的卡片：标题、艺术家、专辑、专辑艺术家 · 曲目编号共 总数、光盘、年份、流派 · 歌词（无时间轴）。多文件时不同值字段显示“多个值”，仅在新内容时写入。
- 保存为顶栏勾（48 dp，TalkBack“保存”）；空字段第二文字色显示字段名，每字段有图标，含“共”。
- 保存前校验：年份四位、编号 1–999、曲号不大于总数。然后预览全部更改（“标题：旧 → 新”，“涉及 N 个文件”）。
- 保存（`SongTagIo.write`）：同文件夹复制，新信息写入副本，重读副本逐项对比，再.rename 替换原文件；之前原文件备份到 Ordo 缓存。失败则原文件不变；多文件时已写的原样回滚（全有或全无）。然后 MediaStore 重扫（`MediaScannerConnection`），媒体库与播放器显示新信息。
- “信息已保存 · 撤消”显示 10 秒；“撤消”恢复备份原文件；此后被其他应用更改过的文件保持不变，并提示恢复失败。否则删除备份（一日后清残留）。
- 只读时友好说明（`TagEditRules`，`TagEditRulesTest`）：Android 7 各入口开编辑器提示“编辑信息需要 Android 8 起”，不加载 jaudiotagger；其他格式（Opus、WAV …）说明格式，无“编辑副本”（副本格式相同）；Ordo 无权原地改的文件（如无权限 SD 卡、受保护文件夹）提供“编辑副本”（Music 文件夹内副本）。
- 测试：`SongTagsTest` 在 MP3、FLAC、Ogg Vorbis、M4A 读写含 Unicode 全字段、封面增删、清空字段、多文件只写变更、校验年份与编号、模拟失败前原文件按字节不变；`../../e2e/music-library.sh` 给 MP3 与 FLAC 新标题、在媒体库找到并仍能播放。

尚未验证：数千曲库（加载、内存）、Android 7–9 专辑图（`albumart`）、SD 卡、真机 TalkBack。

尚未验证：Pixel Launcher 与 One UI 如何显示图标及切换后刷新多快（均无来源佐证，见 `../MEDIEN-RECHERCHE.md`）、最近任务是否真有独立“Ordo Music”项，以及编译与测试（本环境无 Gradle）。

## 安全

播放器（`AudioPlayerActivity`）与服务（`AudioPlaybackService`）已导出，因媒体通知与 `audio/*` 的 `ACTION_VIEW` 需要。外部仅允许：

- **Activity：** 仅 `intent.data` 中带调用者读权限的 `content://`，经 Media3 `ContentDataSource`，永不 `PathDataSource`。Ordo 自有 provider 的 `content://`、`file://`、其他 scheme 与所有路径 extra 忽略或短提示拒绝后关闭。Ordo 自有界面（文件列表、`OpenFileActivity`、`OpenFileJob`）经进程内 `AudioQueueRequests` 传队列；Intent 仅随机 token，他应用猜不到（同 `ShowFileListLiveData.Request`）。
- **Service：** 仅 Ordo 自有界面可设或追加曲目（`onSetMediaItems`/`onAddMediaItems`）。唯一例外为可信控制器搜索（见音乐命令）：用 Ordo 自有文件回答。其他控制器含媒体通知仅播放控制：播放、暂停、搜索、上一首/下一首、停止、元数据与时间线。`onPlaybackResumption` 仅恢复 Ordo 自有已存队列。

尚未验证：编译与单元测试（本环境无 Gradle）、真机全部声音功能（DynamicsProcessing、设备均衡器、效果拒绝、低音、真耳机房间音效、弱机混响算力、ReplayGain/R128、单声道、平衡、速度、跳过静音、无缝、睡眠淡出、焦点压低与耳机）、Pixel 与 Galaxy Tab 播放与恢复、通知与媒体键、各存储提供方、大队列、压缩包曲目、连接前旋转、横屏与 TalkBack 及 API 24/25 不可 seek 通道上 `position()`。发布前须在测试设备跑 `../../e2e/audio-player.sh` 并录制 Play 控制台要求的 `mediaPlayback` 视频。

## 投屏到 Chromecast 与 Google TV

更新日期：17.11.2026。实现 `../STREAMING-RECHERCHE.md` 阶段 1 与 2，无 Google Play 服务、无新依赖（`player/cast/`）。

- **操作：** 播放器顶栏电视按钮（“在电视上播放”）开面板：上为平静搜索动画（电视图标与三圈 2,4 s 慢扩淡；减少动态时静止），下为“这部手机”与各发现设备名与型号，电视 TV 图标，扬声器（TXT `ca` 示无视频输出）用扬声器图标。行至少 55 dp。点按连接（行显示“正在连接…”），随后关面板。投屏时标题上标签“正在 客厅 上播放”；× 结束投屏，点标签再开面板。“播放到…”仍开系统输出 选择（蓝牙、有线）。
- **发现：** `NsdManager` 搜 `_googlecast._tcp`；名、型号与设备 ID 来自 TXT `fn`、`md`、`id`。mDNS 在系统服务，Ordo 不需 MulticastLock 与新权限（已有 `INTERNET`、`ACCESS_WIFI_STATE`）。
- **连接与真实性：** TLS 端口 8009。Cast 设备 TLS 证书自签且短寿（Chromium openscreen `cast_auth_util.cc`：最多四天；实测 48 小时），不证明身份、不固定。Ordo `TrustManager` 仅接受当前有效且寿命 ≤四天的证书，否则抛错（非“信任一切”，Play 帮助 6346016）。随后设备认证如 Chromium 发送端（openscreen，BSD-3-Clause，读后 Kotlin 重写，`CastDeviceAuth`）：16 字节随机 challenge，设备回设备证书、中间证书与对 `Nonce || DER(本连接 TLS 证书)` 的签名。Ordo 验回执含我方 nonce、链至 Chromium 自带两 Cast 根之一（“Cast Root CA”“Eureka Root CA”，与 `CastRoots.kt` 字节一致，来源见文件头），规则同 openscreen（除根外均须当前有效、CA 位与路径长度、密钥用途、RSA ≥2048、无未知关键扩展），并用设备证书密钥验签（SHA-256 或 SHA-1 依设备）。失败则不连接（“无法证明自己是正版 Cast 设备”）。过期证书如 openscreen 无例外拒绝；2025-03-09 过期的 Chromecast 2 代与 Chromecast Audio 中间证书不豁免，Google 固件 1.56.467165 已换。Ordo 不查 CRL（openscreen 可选）。另按设备名记设备 ID 与已确认设备证书密钥（SharedPreferences `cast_device_pins`）：名可自定，故已知名不同 ID 显示“与之前不同的设备”；已知名下不同设备连接前询问（“这真的是 客厅 吗？”，“仍然连接”）。
- **协议：** 自研 Cast V2 发送端（`CastClient`），手写 Protobuf `CastMessage`（`CastMessage.kt`，4 字节长度 + Protobuf，每条最多 64 KiB），JSON 用 `org.json`。命名空间 connection（CONNECT/CLOSE）、heartbeat（每 5 s PING，20 s 无应答断开）、receiver（LAUNCH 默认媒体接收器 `CC1AD845`、STOP、SET_VOLUME）与 media（LOAD 带 URL、Content-Type 与 `MusicTrackMediaMetadata`（metadataType 3：标题、艺术家、专辑、专辑艺术家、曲号、封面于 `images`；无标题标签用文件名）、PLAY、PAUSE、SEEK、STOP、GET_STATUS）。参考 pychromecast 与 node-castv2（MIT），仅阅读。
- **文件服务器**（`CastFileServer`，自研）：仅监听手机可达电视的地址上空闲端口；只接受所选设备 IP 连接（其他立即关）；每文件新随机 128 bit 路径，其余 404，无目录。仅服务当前曲目与其封面（内嵌，否则文件夹内 `cover.jpg`/`folder.jpg`/`front.jpg`/`album.jpg`，JPEG 最长边最多 1024 px，独立随机路径同 IP 规则），带 `Range`（206、`Content-Range`、越界 416）、`Content-Type`、`Content-Length`、CORS。经 Ordo `Path` 层读，含 SD、SMB、SFTP、WebDAV；他应用 `content://` 经 `ContentResolver`。仅在投屏时运行。
- **播放：** 连接时 `CastPlayer`（Media3 `SimpleBasePlayer`，`DeviceInfo.PLAYBACK_TYPE_REMOTE`）经 `PlayerTransferState` 接管队列、曲目、位置、重复与随机，会话 `MediaSession.setPlayer`。通知、锁屏、媒体键与音量键（20 级，`SET_VOLUME`）随后控电视；其 MEDIA_STATUS 回作播放器状态。曲末 Ordo 加载队列下一首。结束（标签、面板、关电视、断连）时 Ordo 关电视上应用（除非已断连）并以暂停接管手机曲目与位置。投屏期间 WifiLock 与 Partial-WakeLock 保持 WLAN 与 CPU，因 `WAKE_MODE_NETWORK` 仅 ExoPlayer 自播时有效。
- **投屏时无效：** 均衡器、音效、平衡、ReplayGain 标准化、单声道、速度、跳过静音与睡眠定时器淡出挂在已暂停的本地 ExoPlayer；面板说明（“音效仅在这部手机上有效”）。随机在切换时保留：`CastPlayer` 接手机随机顺序（ExoPlayer 时间线）并按此顺序继续；归还时 ExoPlayer 得同序（`DefaultShuffleOrder`）、当前曲与位置。投屏中开随机会重洗，当前曲在前。
- **格式：** 按扩展名 Content-Type 对应 Cast 所列（MP3、AAC/MP4、FLAC、Ogg/Opus/Vorbis、WAV、WebM），否则 `MediaMetadataRetriever` MIME。接收器拒绝则播放器报错。
- **隐私：** 不出 WLAN，无 Google 中转。电视得当前文件、封面（若有）、标题（否则文件名）、艺术家、专辑、专辑艺术家、曲号（文件有则送）、以及你改的音量。无其他文件。开发者不收任何数据。
- **targetSdk 37（Android 17）起：** 届时 `ACCESS_LOCAL_NETWORK` 为 NSD、出站连设备与电视拉文件服务器入站所必需（同 FTP 服务器）。此前 Ordo 不得声明或请求；`targetSdk` 保持 36。
- **真机测量（17.11.2026，Chromecast with Google TV“客厅”，发送端 pop-os 同 WLAN，`CastRealDeviceCheck`）：** 设备认证全过：设备证书（“Chromecast ICA 21 (ATV)”签发）链至内置 Cast 根，回执含我方 nonce，对本连接 TLS 证书的 SHA-256 签名正确；第二连接同 pin。TLS 证书恰好活 48 小时（16.11. 13:14 至 18.11. 13:14 UTC，自签）。LAUNCH 至接收器就绪 4,9 s；自文件服务器 LOAD MP3（44,1 kHz，立体声，192 kbit/s）至 PLAYING 1,1 s；PAUSE、SEEK 至 10 s、PLAY（2 s 后 11,99 s）、STOP 与关应用确认；音量设 0,1。接收器对 LOAD 先回无原因裸 IDLE，再 BUFFERING 与 PLAYING；`CastPlayer` 故等首个有内容状态。当晚 Cast 8009 端口偶发不可达（设备休眠），mDNS 不报设备；曾一次接 TCP 但永不完成 TLS，故握手与设备认证用连接超时（8 s）。
- **测试：** `CastMessageTest`（Protobuf 字节、帧、未知字段、过大消息）、`CastShuffleTest`（手机与电视随机顺序往返）、`CastProtocolTest`（LOAD JSON、接收器与媒体状态、状态映射、位置、音量、Content-Type、TXT 项）、`CastFileServerTest`（整文件、区间、416、HEAD、错 token 404、异 IP、停）、`CastDeviceAuthTest`（测试证书链至根、异 TLS 证书签名、异密钥、异 nonce、未知根、缺中间证书、过期设备与中间证书、中间无 CA 位、设备无签名权、1024 位密钥、内置根指纹、已知名异设备、TrustManager）。`CastRealDeviceCheck` 在真 Chromecast 播文件，仅当设 `CAST_HOST` 与 `CAST_TEST_FILE`。

- **媒体库外迷你播放器（#258）：** 主页与文件列表在音乐会话有曲目时显示同一条栏（封面、标题、艺术家、播放/暂停、关闭）。仅当服务已运行才查询，从不启动服务。关闭（X，48 dp）停播、清空会话与通知并隐藏栏；点按开播放器。栏在系统栏、选择栏与快捷菜单键之上；列表底部留出空间。

<sub>[About me](https://beko2210.github.io/ordo/en/about.html)</sub>
