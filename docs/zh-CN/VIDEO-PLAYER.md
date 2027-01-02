<sub>[Deutsch](../VIDEO-PLAYER.md) · [English](../en/VIDEO-PLAYER.md) · [简体中文](../zh-CN/VIDEO-PLAYER.md) · [繁體中文](../zh-TW/VIDEO-PLAYER.md)</sub>

# Ordo Video：视频播放器 – 阶段 1

更新日期：19.11.2026。本文描述的是代码，不是设备测试。计划与来源：
`ordo-team/VIDEO-PLAN.md`（第 3、4 节，阶段 1）。

## 打开

图标、分类和选择菜单都将 `.webm` 视为视频。Ordo 只在打开本地 WebM 文件时才在后台检查轨道。若全部为音轨，文件会在 Ordo Music 中打开。若有视频轨或无法确定，则仍由 Ordo Video 打开。点按**更多 › 播放**时，若选中的视频全部只有音轨，Ordo Music 会播放整个选择，否则由 Ordo Video 播放。将 WebM 与 MP3 等音乐文件一起选中时，菜单不显示“播放”。

文件列表中的视频（`MimeType.isVideo`）会打开 `viewer/video/VideoPlayerActivity`。播放队列是同一文件夹内、按当前可见顺序排列、从所点视频开始的视频；超过 1000 个时只保留其周围的一个窗口（`audioQueue`，与音乐播放器相同）。队列不放在 Intent 里：`AudioQueueRequests` 在进程内保存，Intent 只带一个 token（与音乐共用同一类，未泛化：diff 更小）。token 在播放器关闭前一直有效，以便重建的 Activity 能找回；进程结束后只剩实例状态里的那一个视频。快捷方式（`OpenFileLaunchActivity`）会打开只含该视频的队列；如果在“用其他应用打开”中勾选了视频，则打开那个应用（#629）。

在**打开方式**里也可以选择 Ordo 自带的查看器。Ordo 会记住文件提供程序的完整 URI，允许在 120 秒内用同一地址返回一次。保险库和 `Android/media` 中的文件除外。对于压缩包内的文件，Ordo 会打开 `FileJobService.open` 创建的只读副本。

在 Android 8 及更高版本中，快捷方式会授予所选应用读取权限。旧快捷方式在 Android 更新前仍像 Android 7 一样在 Ordo 中打开。 进程结束后，所选视频中只保留当前视频，此时“全部循环”只会重复播放这一个视频。已保存的播放列表不受影响。

该 Activity 对 `video/*` 导出。其他应用调用时，它只播放带有读权限的 `content://` URI，从不播放 Ordo 自有 Provider 的 URI；`file://` 与路径 extra 会被拒绝（提示后关闭）。`content://` 视频起初用 URI 最后一段作标题；Ordo 随后在后台向外部应用查询真实文件名（绝不在主线程，先保证当前视频在播，再收起界面），并写入 `MediaItem`，从而出现在标题栏、视频信息、通知与队列中。

## 播放

该 Activity 拥有自己的 `ExoPlayer`（阶段 1 无服务）和 ID 为 `video.<UUID>` 的 `MediaSession`（同进程的音乐会话使用默认 ID；两个播放器界面切换时可能短暂重叠）：媒体键与 `dumpsys media_session`。控制器可以播放与跳转，但不能自行设置条目（`onAddMediaItems` 会失败），否则下面的启动规则会失效。音频焦点由 ExoPlayer 处理（`setAudioAttributes(…, true)`，内容类型为电影），拔出耳机暂停（`setHandleAudioBecomingNoisy`），`WAKE_MODE_NETWORK` 与音乐相同。通过 `PathDataSource` 读取：本地存储、SD 卡、SMB、SFTP、WebDAV、FTP；`content://` 经 Media3。`onStop` 会保存位置并暂停（“仅声音”时除外，见阶段 3）。

`PlayerView` 使用 `surface_view`，不用 Media3 控件（`use_controller="false"`）：Media3 的 `DefaultTimeBar` 一点就跳，违反内部规则。旋转与尺寸变化不会重建 Activity（`configChanges`）。手机上（最小宽度低于 600 dp）方向跟随视频（宽片 `sensorLandscape`，高片 `sensorPortrait`），直到按下“旋转屏幕”按钮才锁定；平板上没有该按钮。

## 操控

在**更多 › 声音 › 音量超过 100%** 中，点按 **− 调低** 或 **+ 调高**，在 100% 至 200% 之间
以 10 个百分点为单位调整。点按**设为 100%** 即可恢复。**也用于接下来的视频**只对当前队列生效。
音乐和视频共用内置扬声器的增益，可以直接滑动到 100% 以上。
使用[其他输出设备](AUDIO-PLAYER.md)时，须先在**声音**中调高增益，使用耳机时还须确认提示。
滑到 100% 以下后，不抬手往回滑即可恢复起始值。切换输出设备会结束手势，此时松手也不会取消静音。

- 顶部为返回、文件名、在电视上播放、字幕和 ⋮。⋮ 打开“更多”面板（`VideoMoreSheet`）：与音乐播放器相同的“声音”式卡片，分组为“画面和声音”（声音、音轨、字幕、调整画面、带开关的画质增强、信号路径）、“播放”（播放速度、章节、逐帧播放、A-B 循环、睡眠定时器、画中画）和“文件”（保存当前帧、视频信息、“用其他应用打开”、自有文件的“删除”，与文件列表相同询问：回收站或永久删除）；宽面板（平板）上卡片分两列（`MasonryLayout`，每张卡片至少 320 dp 宽）。没有的功能（无章节、无画中画、保险库视频）在那里也不会出现。播放器所有面板共用 `KlangSheet` 骨架（拖柄、带强调色图标与关闭的标题栏、卡片、均衡行内等宽选项按钮，无动效时不做窗口动画）；速度与睡眠定时器沿用音乐声音面板的图示（摆锤、月弧）。中间为 −10 s · 播放/暂停 · +10 s。下方为时间（点击在已播/剩余之间切换）· `PlayerSeekSlider`（点击跳到位置，不支持滑动；静止 150 ms 后进入拖动）· 总时长，其下为速度、画面比例、锁定、旋转（手机）、上一个与下一个视频。
- 尺寸取自音乐播放器尺寸（`audio_player_*`），在平板上会放大（播放 88 dp，其余 56–64 dp）；每个按钮至少 48 × 48 dp。为此不需要单独的 `layout-sw600dp` 文件。
- 播放时控制栏 4 s 后淡出；暂停、出错或使用 TalkBack 时保持显示。控制栏与系统栏一同隐显（沉浸式，`BEHAVIOR_DEFAULT`：自 Android 12 起，系统栏隐藏时返回手势第一次滑动即可穿过；较早的 `BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE` 需要两次，测于 Pixel 11 Pro XL，Android 16，19.11.2026）。
- 点击画面显示或隐藏控制栏（延迟 300 ms，即双击时间窗）。左侧 28% 区域双击后退 10 s，右侧快进 10 s，每次再快速点击多 10 s（显示“+20 s”）；中间为播放/暂停（mpv-android 分区）。从右向左滑动时，左右侧与滑块对调。
- 面板内用标签选速度 0,5 · 0,75 · 1 · 1,25 · 1,5 · 2 · 2,5 · 3，音调不变。画面比例循环为 适应 → 填充 → 拉伸，短暂提示并作为按钮状态播报。
- 锁定：除“长按解锁”外全部隐藏；按住 600 ms 解锁，TalkBack 双击（“解锁”操作）解锁。锁定后点击不跳转。
- 出错：平静提示原因（格式、损坏、不可读、其他通用，按 Media3 错误码）和“用其他应用打开”；中间三个按钮（−10 s、播放、+10 s）暂时让位，以免挡住该按钮。前进/后退会尝试下一个视频。
- 标题为去掉扩展名的文件名，与媒体库一致。
- **片尾**（机主意愿，19.11.2026）：默认不自动继续。画面停在最后一帧（`pauseAtEndOfMediaItems`），中间为“再看一遍”，若有则为“下一个视频”；中间按钮让位。控制栏上的前进/后退仍可手动使用。
- **重复播放按钮**（`VideoRepeatMode`，在 `VideoFormatsTest` 中测试）：片尾停止（`repeat`，变暗）→ 重复播放此视频（`repeat_one`）→ 自动播放下一个（`playlist_play`，播完整个文件夹）→ 循环。
  对所有视频记住（SharedPreferences `video_settings`），TalkBack 有状态，短暂提示名称。重复单个视频时，即使播过片尾，其进度也不会被当作“看完”而清除。
  对播放列表和多个所选视频（#633），按钮依次为：重复播放已关闭 → 全部循环 → 重复播放此视频；视频会依次播完，设置保持不变。
- **设备不支持的格式：** 解码器无法启动时，Media3 往往只报 “Unexpected runtime error”（W90、Unisoc、Android 16、HEVC 10-Bit，19.11.2026）。因此提示会读原因链（`DecoderInitializationException`、`MediaCodecDecoderException`、`MediaCodec.CodecException`）和视频轨（MIME 类型、RFC-6381 codecs、位深），并准确说明“此设备无法播放该视频格式（HEVC 10-Bit）。”，附带“用其他应用打开”。
- **无解码器的音轨**（W90 上 AC3 无声）：`onTracksChanged` 发现已选或唯一的音轨设备无法解码时，顶部会平静显示 6 s：“此设备不支持 Dolby Digital (AC3) 音轨。”（AC3、E-AC3、DTS、TrueHD、AC-4 带名称）。若有其他可播放音轨，会选中并在提示中说明。视频继续播放。自 FFmpeg 音频（下文）起，Ordo 自行解码 AC3、E-AC3、DTS、TrueHD；提示仍用于 AC-4 以及设备和 FFmpeg 都无法处理的内容。
- **滑动手势**（阶段 4 提前，`VideoGestures`，在 `VideoGesturesTest` 中测试）：滑动须在 2× touch slop 之后才开始，且须沿明确轴向（|dy| > 2·|dx| 或反之）。左侧竖滑：仅本窗口亮度（`screenBrightness`，无需权限，至少 1 %，`onStop` 恢复系统值）；右侧竖滑：媒体音量 `setStreamVolume`，不显示系统滑块（固定音量时不可用）；高度 60 % 对应 0–100 %，0 与 100 % 有触感。横滑：预览“12:40 · +0:30”，全宽 = 2:30（mpv-android），不超过片长，松手才跳转；靠近开头向后滑会取消。静止 400 ms：松手前 2×，然后恢复先前速度。每个数值显示在提示胶囊中。与双击一样，不在系统手势区或顶部 5% 条带开始；锁定或 TalkBack 时不可用。尚不能单独关闭（计划 P4 目标 9）。

**手势与系统导航：** 不使用 `setSystemGestureExclusionRects`。`VideoControls.isInGestureArea` 丢弃在 `systemGestures`/`mandatorySystemGestures` 左、右、底或高于 max(状态栏, 高度 5%) 开始的触摸：永不计为双击，在该处单击只切换控制栏。底部控制栏位于 `navigationBars` inset 之上再加 8 dp。

**TalkBack：** 每个按钮有描述，播放/暂停会切换描述，速度、画面比例、锁定有状态，滑块报“x / y”。画面区域有“后退/前进 10 秒”和“显示控件”操作。

**动效：** 仅在 `Motion.any` 时淡入淡出与提示，否则立即。

## 从上次位置继续

在 Ordo 中重命名或移动视频或其所在的文件夹时，播放进度、已看标记、字幕和画面设置以及播放列表中的条目都会保留。从回收站还原视频后，也可以从上次的位置继续观看。副本从头播放。

`VideoResumeStore`（独立 SharedPreferences `video_resume`）：键为路径 + 大小 + 修改时间，值为位置与保存时间。最多 300 条，最旧的删除；不足 10 s、超过 95% 或剩余不足 10 s 时删除条目。“继续观看”读取时用 MediaStore 时长再验同一规则（永不出现“剩余 0:01”）。
播放中每 5 s、在 `onStop` 和切换到下一视频时写入；其他应用的 `content://` 从不记住。打开时出现胶囊“从 0:41 继续播放”（播放未满 5 s 时暂停则保持）；点击则跳转，否则从头播。在 `VideoResumeStoreTest`（键、上限、95% 规则）和 `VideoControlsTest`（点击区域、手势边距）中测试。

## Ordo Video（独立应用图标）

与 Ordo Musik 相同：`BuiltInApp.VIDEO` 与 `launcher.VideoAlias`（蓝色手写体）及 `utils/launcher-icon-colors.py` 的七种颜色；Manifest 中所有别名默认关闭，仅在“设置 › 内置应用”下开关打开。图标：Material Symbols `play_circle`（填充，比例 0,62 与音乐音符相同，由 codex 选定）在同一色块上，并作为单色图层。`VideoLauncherActivity` 在独立任务中运行（`taskAffinity` `me.zhanghai.android.files.video`，`documentLaunchMode=intoExisting`）；播放器留在其中。

媒体库：顶部“继续观看”（`VideoResumeStore` 记住的位置，最近观看在前，最多 20，横向卡片行带进度条和“剩余 0:41”），其下为 MediaStore 的“所有视频”（所有存储，仅存在文件，隐藏文件仅在“显示隐藏文件”时），最新在前，网格 16:9 预览与角落时长；无预览（损坏文件）时中间显示平静的视频图标。相机文件名及其他明显由机器生成的标题（`VID_`、`PXL_`、`IMG_`、`MVIMG_`、三星 `JJJJMMTT_hhmmss`、`lv_<数字>_<yyyyMMddHHmmss>`、`grok_video_…`、Screenrecorder、WhatsApp Video / `VID-…-WA…`）按时间命名，例如设备语言下的“18. Nov. · 14:19”——名称里有时间戳则用名称，否则用文件时间；人能手打的标题保持原样。TalkBack 另报真实名。列表上下 55 dp 软淡出，与音乐媒体库相同。标签行按文件夹筛选（与文件列表一样按名称自然排序，不受视频排序影响；两个以上文件夹时显示）。列宽约 180 dp，至少两列；600 dp 起与音乐媒体库内容同宽（`musicContentWidthDp`）。预览来自平台（Android 10 起 `ContentResolver.loadThumbnail`，更早 `ThumbnailUtils.createVideoThumbnail`），进内存缓存。无存储权限时与音乐相同的请求与按钮；无视频时平静提示。单击以该视频所在文件夹（按名称排序）为队列播放；从“继续观看”进入时播放器直接跳到位置（`EXTRA_RESUME`，仅与 Ordo 的 token 同时有效）。无 Android 逻辑在 `VideoLibrary`，在 `VideoLibraryTest` 中测试。

## 剧集、已观看、搜索、选择（媒体库 Pro）

**更多**首先显示资料库操作，包括排序、列表和网格预览卡片以及**仅未观看**开关。播放列表还有相应的管理操作。**外观**提供颜色和图标，**Ordo Video** 提供设置和**打开 Ordo**。选择视频时仍显示选择操作栏。

- **剧集：** `library/VideoEpisodes` 从文件名与文件夹名解析集数：`S01E02`/`s2e10`/`S01.E03`、`1x02`（不是 `1920x1080`，不是 `10x264`）、“Folge 3”、“Episode 9”、“Ep. 4”、“E03”、“Teil 2”（名或夹中有“Staffel 2”/“Season 2”/“S2”）、粉丝译制动漫“[Gruppe] Name - 03”（至少两位数字，非 720 等分辨率）。季文件夹“Staffel 1”、“Season_02”、“S3”；“Specials”/“OVA”为第 0 季。号前无剧名时取文件夹（季文件夹上一级）。一部剧至少两集。在 `VideoEpisodesTest` 中用 56 个名称测试（由 GitHub Copilot 生成，agy/Gemini 审后收紧规则）。
- **书架**（`library/VideoShelves`，在 `VideoShelvesTest` 中测试）：继续观看、剧集（卡片 → 独立页含季与集）、电影（超过 40 分钟且不在剧集中）、最近添加（30 天，最多 20），然后是文件夹标签与所有视频。一集以其季为队列播放：“自动播放下一个”时会连播整季。若剧的最后一集已看完，“继续观看”会提供下一集（“接下来 · S1 F3”），除非该剧某集已有记住的位置。
- **已观看**（`library/VideoWatchedStore`，SharedPreferences `video_watched`，键路径 + 大小）：播放器在 95% 或剩余不足 10 s 时标记（非“不记住播放位置”且非重复单视频时），也可在选择模式中手动操作。每张卡片显示进度，已看完为满条，未开始为强调色圆点；“更多” › “仅未观看”筛选。比已观看标记更旧的位置会从“继续观看”移除。
- **搜索**（放大镜）：每个词须出现在标题、文件夹名或剧名中，大小写与重音无关（“lowenzahn”可找到“Löwenzahn”）。
- **选择：** 长按进入选择（TalkBack“选择”），之后每次点击切换。顶部：播放（所选为队列）、分享、移至回收站（带确认；回收站关闭或某项无法入站时为“删除”并提示）、标记为已观看/未观看、移入保险库（与文件列表相同确认）、视频信息（一项时）和“在文件夹中显示”（一项时；文件列表打开父文件夹并滚动选中该文件）。返回先退出选择，再退出搜索，再退出剧集页。

## 新设计

仅当“设置 › 外观 › 外观设计”选为“全新”时启用（`Settings.isNewDesign`）；经典设计保持原样。`…Look.kt` 文件只负责装扮现有视图：两种设计的
ID、手势和设置相同。

- **媒体库**（`library/VideoLibraryLook`）：最近看过一部分的影片铺满顶部，带有名称、进度、“继续观看”和“视频信息”。如果设备无法给出它的画面，
  则换成下一部有画面的影片；若都没有画面，则显示由名称生成的封面。文件夹标签固定在标题下方、同一条栏同一底色上，下方有柔和淡出，只有影片随滚动离开。横向标签在屏幕边缘淡出（`EdgeFadeHorizontalScrollView` / `fadeEnds`），不会从第一枚和最后一枚胶囊中间切断。窗口高度低于 480 dp 时标签随页面滚动，并在栏前淡出而非硬切。列表为栏预留的空间随标签行增高（行缺失或大字体时也一样）。其下是“其他看过一部分的”和各个分栏；带箭头的标题会打开整个分栏。每张卡片只显示一个时间：时长，或开始观看后的剩余时间。
- **播放器**（`VideoPlayerLook`）：上一个、−10、暂停、+10 和下一个位于画面上，下方是带时间的进度条（右侧为剩余时间，点按显示总时长）和工具。
  图标下方的名称沿同一基线排列，整行的字号由最长的名称决定。竖屏时它们紧贴在影片下方。章节显示为进度条上的缺口。只有边缘变暗，影片本身不变暗。
- **面板**（`VideoSheetLook`）：“更多”是磁贴网格。声音面板不使用专业术语，开关就放在它所控制的均衡器旁边。
- **颜色**：每个屏幕只有一种强调色（您选择的颜色，否则为橙色），用于进度、开关和勾选；其余均为中性色。即使影片是白色，白色文字也保持 4.5:1
  的对比度（`VideoLookTest`）。

## 保险库视频

保险库中的视频（保险库已解锁）在 Ordo 播放器中打开，保险库内视频为队列。
`vault/VaultVideos` 通过 Tink 的 `newSeekableDecryptingChannel`（`VaultStore.openSeekable`）作为 Media3 `DataSource` 流式传输：分段在内存解密，磁盘上无明文（图片、PDF 等同样经 `vault/VaultProvider` 读取）。播放器只能读已解锁保险库放行的条目；锁定（含后台 2 分钟后）与进程结束会撤销授权。保险库视频没有记住的位置、已观看标记、预览，也不会出现在媒体库（MediaStore 看不到保险库）；播放器界面为 `FLAG_SECURE`（不可截屏，“最近任务”预览为空），无“用其他应用打开”。离开播放器即关闭（与保险库上锁一致）；因此保险库视频不会后台出声、通知或画中画。文件名不出保险库：媒体项 ID 为 `ordo-vault:///<id>`，标题“保险库视频”，无封面，格式仅以 MIME 表示；MediaSession、锁屏、通知监听与蓝牙仅见这些（测试 `VaultVideosTest`）。Ordo 在移入前为影片记住的内容（位置、已观看标记、字幕与画面选择）会加密后一并存入保险库，影片恢复到原位置时一并恢复。如果影片正在播放（例如仅后台播放声音），则播放下一个；没有下一个时播放器关闭。

将视频移入保险库时，Ordo 会从打开的播放队列中移除该视频。即使之前在 Ordo 中改过名，或正在使用画中画或投屏到电视，也同样适用。如果原路径已被其他文件占用，将文件移入保险库时，Ordo 会同时检查原路径和视频的新名称。

如果你将外挂字幕文件移入保险库或永久删除，Ordo 会停止在当前视频中显示该字幕，并清除已保存的选择。视频的字幕延迟设置会保留。

## 设备测试

`../../e2e/video-player.sh`（`--write`）用 `ffmpeg` 片段检验计划目标 1–7 和 9；
`../../e2e/no-midword-breaks.sh` 走查播放器、锁定与速度面板。耳机与音频焦点（目标 8）和 TalkBack（目标 10）需手动检查。

## 颜色

Ordo Musik 与 Ordo Video 的所有界面（播放器、媒体库、标签编辑器、声音面板、各自设置页）从主题取强调色（强调色 overlay 的 `colorPrimary`/`colorOnPrimary`，对比度由 `accent_colors.xml` 定明暗）；其中没有写死的强调色。两个应用在各自设置中有“颜色”选项：“与 Ordo 相同”（默认；跟随 Ordo 强调色，若开启则跟随壁纸颜色）或 Ordo 十二种强调色之一（`AccentPreference`，`AppAccentPreference` 前加“与 Ordo 相同”），或自 Android 12 起自定义颜色（`CustomAccentPreference`，下方行“自定义颜色”：Combo Studio 配色对或十六进制代码）。即使壁纸取色开启，明确选择的自定义颜色仍生效。
`CustomThemeHelper` 为每个 Activity 套 overlay（`AppAccentActivity`），更改会立即重建该应用已打开界面。解析（应用选择 → 有效强调色）在 `AppAccentTest` 中测试。有意不变色：音乐播放器封面色（“从封面取色”开关）、占位封面、视频上中性遮罩与胶囊（黑/灰底白字）。两个应用都可以从媒体库的“更多 › 设置”进入设置，Ordo Musik 也可以从侧边菜单进入。

## Ordo Video 的设置

通过媒体库的“更多 › 设置”（`settings_video.xml`，值在 `Settings.kt`，含义在 `VideoPrefs`，在 `VideoPrefsTest` 中测试）。仅列表与开关，无滑块；每行显示当前值。

- **外观：** 颜色（见上）。
- **播放：** 播放结束时（与重复播放按钮同一设置）、继续播放（询问并显示胶囊 / 始终自动 / 从不）、默认速度（0,5–3×）、双击跳转（5/10/15/30 s；也用于 ± 按钮及其图标与 TalkBack 文案；15 s 用简单箭头，因 Material Symbols 无 replay_15）、启动时的画面比例（适应 / 填充 / 拉伸，与按钮相同）、方向（跟随视频 / 跟随系统 / 始终横屏，仅手机）、保持屏幕常亮。
- **手势：** 亮度、音量、滑动跳转、双击跳转（关时单击只切换控制栏，无 300 ms 等待）和长按加速各一开关；长按时速度（1,5/2/3×）；记住亮度（上次滑动亮度用于下一个视频和返回时）。
- **声音：** 首选音轨语言经 `TrackSelectionParameters`（设备语言、原声 = 主轨、德语、英语）。
- **字幕：** 首选字幕语言（设备语言、德语、英语）、自动显示字幕。
- **媒体库：** 排序（最新 / 名称 / 大小 / 时长）、视图（网格 / 左侧预览的列表）、“继续观看”显示、易读的相机文件名、隐藏文件夹（从所有含视频的文件夹多选，带数量）。
- **隐私：** 清除“继续观看”（带确认）、不记住播放位置（同时不再提供继续播放提示）。

## 视频信息

⋮ › 播放器内“视频信息”和媒体库选择模式（长按一项）的“视频信息”打开面板，而非技术性文件属性：标题（与真实文件名）、时长、分辨率与帧率（“1920 × 1080 · 30 fps”）、HDR、视频编解码器明文（H.264、HEVC 10-Bit、AV1 …）、比特率、音轨（编解码器、声道“5.1”、语言）、字幕、大小、文件夹、拍摄日期（来自文件，否则修改日期）。播放器内轨道来自当前播放（任何来源，含 SMB/SFTP 与 `content://`），媒体库内来自 `MediaExtractor`。长按一行复制值。底部“所有文件详情”打开原有属性（所有者、权限、校验和）；其标签页现已自适应（`tabMode="auto"`、更窄边距、可滚动时软边），音频文件共用同一窗口。

## 画面（`viewer/video/picture/`）

决策来源：`ordo-team/QUALITAET-PANEL.md`，想法 1–4。无 Android 逻辑在 `PicturePolicy` 与 `SignalPath`，在 `PicturePolicyTest` 中测试。
- **匹配帧率**（设置 › 画面）：关 / 仅无缝（默认）/ 始终。“仅无缝”为 Media3 自带行为（`Surface.setFrameRate` 与 `ONLY_IF_SEAMLESS`，帧率 × 速度）。“始终”关闭 Media3 策略，API 31 起自行调用 `setFrameRate(fps, FIXED_SOURCE, CHANGE_FRAME_RATE_ALWAYS)`，用文件帧率（不 × 速度，否则“长按 2×”每次都会切刷新率）；API 30 则等同“仅无缝”。离开播放器、画中画或新 Surface 时收回或重设自有帧率（`FrameRateMatcher`）。切换时黑屏多久未测量。
- **画质增强**（设置 › 画面：关 / 均衡（默认）/ 最强；⋮ › “画质增强”可对比）：仅 SDR 且无 DRM，且视频至少放大 1,15 倍显示时启用。然后 `LanczosResample`（Media3，半径 3）精确缩放到 Surface 大小，再 **一个** 自定义着色器通道（`PictureShader`）：按 libplacebo 去色带（`pl_shader_deband`）、按 AMD FidelityFX CAS 锐化、颗粒与 TPDF 抖动 ±1 LSB。单通道是因为 Media3 的 SDR 链每通道以 8 bit 存储。去色带判定为平滑区域时不锐化（否则 CAS 会加强台阶）。数值：均衡 CAS 0,4、一步、阈值 3/1000、颗粒 2/1000；最强 CAS 0,8、两步、阈值 4/1000、颗粒 4/1000；半径 16 源像素 × 放大倍数，最多 64。
- **流水线：** Media3 仅在重置渲染器时构建 OpenGL 链并保持（`MediaCodecVideoRenderer.onEnabled`）。因此在 `prepare()` 前决定（`PictureProbe`、`PicturePolicy.preEngage`）：`MediaExtractor` 对本地与 `content://` 读当前与下一个视频的大小、旋转、色域、profile 与 PSSH（最多 400 ms，每文件缓存）。若第一个为 SDR 无 DRM 且当前或下一个会放大（任一方向），播放器以链启动（空效果列表，真实效果随轨道与 Surface 加入）；否则不用（HDR、Dolby Vision、大图直出解码器）。无探测（SMB/SFTP/WebDAV/FTP/压缩包、超时、HEVC Main 10 无色域）、探测错误、从无链启动经 ⋮ 开启、或队列中后续视频首次需放大时，Ordo 补挂效果并 `stop()` + `prepare()` 一次（位置保留）；又一个无需增强的 SDR 视频得空效果列表；之后 HDR 或 DRM 视频重建界面（`recreate()`），再次无链启动。切换后暂停并跳到同位置，让静帧显示新效果。
- **卡顿：** Media3 报告每秒丢弃超过 2 帧（至少 10 帧块内）时，对本界面关闭增强，顶部平静提示一次。GPU 链失败（错误 7000/7001）时，至下次进程启动前不再尝试。
- **设备测量：** `adb shell setprop log.tag.OrdoVideoPicture DEBUG`，重新打开视频，`adb logcat -s OrdoVideoPicture`：每视频决策、每帧 GPU 时间（仅日志，`glFinish`）及每 120 帧均值与峰值。**迄今未测量**。
- **信号路径**（⋮ › “信号路径”与“视频信息”中按钮）：画面：解码器（硬/软、名称）、格式、分辨率入 → 出（Lanczos 或屏幕缩放）、HDR 类型及屏幕是否直接显示或 Android 转 SDR、帧率与屏幕 Hz 及模式、生效阶段或未生效原因、丢帧。声音：格式、解码器（直通时“无”）、声音处理阶段（视频播放器目前仅速度）、输出设备（API 33 起来自 Android，更早为最可能外接）、采样率对 Android 输出率、声道与混缩或系统空间音频。“未改动”仅当无任何改变。每秒更新。
- **帧节奏**（信号路径一行，`FramePacing`，在 `PictureMeasuresTest` 中测试）：Media3 计划释放时间间隔（`VideoFrameMetadataListener`，已对齐 Vsync 栅格）除以显示 Vsync 周期，最近 1200 帧，跳转、新视频与变速时重置。帧率整除刷新率时显示“24 fps 在 120 Hz：99,9 % 均匀（每帧 5 个 Vsync）”，否则“3:2 下拉”及占比与长帧占比相对预期（3:2 时为 ½）。至少 48 帧后有效。测量 Ordo 调度；面板实际显示由 `../../e2e/video-picture.sh` 从 `dumpsys SurfaceFlinger --latency` 读取。目标见 `ordo-team/WISSENSCHAFT.md` §1.2.6：24p 在 120 Hz 上 99,9 % 帧恰好 5 个 Vsync。来源：developer.android.com/media/optimize/performance/frame-rate（120 Hz 上 24p 无下拉）；Chapiro, Atkins, Daly, ACM TOG 2019, doi:10.1145/3338696（抖动与亮度相关）。**未测量。** 调试日志每 240 帧：`pacing fps=… hz=… vsyncs={5=…}`。
- **环境光 Gamma**（设置 › 画面，实验性，默认关；`AmbientGamma`，在 `PictureMeasuresTest` 中测试）：ITU-R BT.2390-12（03/2025），非规范环境节（BBC 测试，21 人）：γ_亮 = γ_ref − 0,076 · log10(L_环境 / 5)，环境高于 5 cd/m²，γ_ref = 1,2（BT.2100 后系统 gamma）。假设（设备上待校准）：光线传感器 lux → cd/m²，漫反射室 20%（L = E · 0,2 / π）；全日照（100 000 lx）得 γ 0,96。5 s 时间常数平滑，每秒 gamma 最多变 0,01（防泵动）。着色器中对亮度用指数比，类似 HLG OOTF：rgb · Y'^(γ/1,2 − 1)，每帧读取，不重建链。仅在画质增强通道运行时生效；传感器仅在播放器可见时监听。信号路径行“环境光：1 200 lx → Gamma 1,11（参考 1,20）”。
- **HDR 显示**（设置 › 画面，“自动”出厂或“关（由 Android 转换）”；`HdrToneMap`、`HdrToneMapEffect`，在 `HdrToneMapTest` 中测试）：HDR10 与 HLG 在屏幕不支持该 HDR 类型时（`Display.HdrCapabilities.supportedHdrTypes`），Ordo 自行转 SDR；HDR 屏则解码器直出 HDR。Dolby Vision、DRM 与 FFmpeg 解码（如 Tab A8：无 HEVC Main 10 硬解，则仍由 Android 处理）时不介入。曲线：ITU-R **BT.2408-9 附录 5** EETF（至 BT.2390-8）：PQ 区 1:1 至膝点，其上 Hermite 样条精确落于屏幕峰值；用于 max(R,G,B) 保色调；再 BT.2020 → BT.709（BT.2087 矩阵），gamma 2,2。HLG 在 1000 cd/m² 用 BT.2100 OOTF（系统 gamma 1,2）。目标 = 屏幕峰值亮度（`getDesiredMaxLuminance`，100–2000 cd/m²，否则 HDR 参考白 203 cd/m²，BT.2408 § 2.1）。源峰值非 mastering 元数据，而是测量（libplacebo/mpv 峰值思路，代码自写）：主通道前 128×72 块小通道（每块 4×4 采样点取 2×2 的最大与平均亮度，四帧错位覆盖 16 点；1080p 上每隔一帧），PBO 异步 fence 读回（无等待），1024 级直方图 99,9% 分位；20 次测量平滑，PQ 均亮跳变超 3% 视为场景切立即更新新场景（其间自 1% 起滑动，阈值同 libplacebo）。通道不用 `pow`：膝上曲线（256 值，新峰值时重算）与输出级（1024 值）为 R16F 表，误差 <0,2% 或 <10-bit 码（测试）；大图直接写屏幕尺寸。Media3 路径：Ordo 自定义视频渲染器（`AudioRenderersFactory.buildVideoRenderers`，否则同 Media3）经 `HdrGraph` 建图；此情况下输出 HDR（仅此时效果得线性 BT.2020 RGBA16F，否则 Media3 输入着色器已固定曲线）并写到屏幕 Surface，无 BT.2020-PQ 色域（同 Media3 写编码器）。Surface 为 SDR，Android 不再二次转换；效果输出 PQ 码对应目标 SDR 码的光值。链绑定渲染器：HDR 通道与 SDR 在队列间切换会重建界面。画质增强（Lanczos、CAS、去带）对 HDR 仍不运行。信号路径：“HDR10 → 由 Ordo 为此屏转 SDR：测得峰值 … nits，目标 … nits”。GPU 时间始终测量；稳定后连续两秒（每段 ≥10 帧）均值超帧时间 10%（帧率 × 速度：24 fps 4,2 ms，60 fps 1,7 ms；无帧率则 2 ms）则至进程结束交还 Android。重建界面时提示一次，信号路径“HDR10，Android 转 SDR：Ordo 转换此处过慢（… ms/帧，限 … ms）”。相对附录两处偏离（21.11.2026 画面评审，高光过早饱和）：膝点更低，`KS = 2·maxLum − 1` 而非 `1,5·maxLum − 0,5`（`KNEE_OFFSET` 1 非 0,5；峰值 1083 对 540 cd/m² 膝在 266 非 380，203 参考白仍 1:1），样条末端斜率 0,75 非 0（`END_SLOPE`；1 使第二轮肩部 S 形）。计算：灰楔 400…1000 cd/m² 落在 211…249（8 bit）而非 222…251 且 248–255 塌缩，900/950/1000 cd/m² 相距 3–4 码非 0。单调且不低于目标，所有目标 ≥100 cd/m²（起/末斜率 2 与 1,5 × 割线，Fritsch-Carlson 圆内；测试）。
  **21.11.2026 测量，Tab S9 Ultra**（Adreno 740，Android 16；屏支持 HDR，开发构建当 SDR 输出，目标 540 cd/m² 来自 `getDesiredMaxLuminance`），测试片段 HDR10/HLG 1920×1080 与 HDR10 3840×2160（生成器见 PR）：每帧 GPU 时间（`EXT_disjoint_timer_query`，每秒均值）1080p 0,74–1,07 ms（峰 1,6 ms），4K 1,9–2,7 ms。当时固定 2 ms 限时 4K 回退（日志 “HDR to SDR off: 2,18 ms”，重建无通道）；按帧时间限时 4K24（4,2 ms）保留通道，4K60（1,7 ms）会回退。通道受内存限制（RGBA16F 读写；亮且难压画面更费）。测得峰值：夜景 191（目标 180），白天 1 054（目标 1 000；边缘压缩过冲），4 s 场景切立即识别，稳升 200→1000 无切（282 → 441 → 639 → 851 cd/m²/秒）。截屏白天（8 bit）：203 白 165（三星 166），条 900/950/1000 244/248/252（三星 251/253/253），楔 300…1000 196, 212, 220, 226, 231, 237, 244, 252（三星 188 … 251, 255）；HLG 与 PQ 同亮（三星自有 HLG：白 138）。画面评审（codex、Gemini、Copilot、Cursor）第 2 轮（仍斜率 1）：四人皆“Ordo 更好”，尤其高光与 HLG。Tab A8：无 HEVC-Main-10 解码，HDR 走 FFmpeg 无此通道。
- **调整画面**（⋮ › “调整画面”，`PictureAdjustSheet`）：亮度、对比度、饱和度、色温、锐度各 −3…+3，−/+（48 dp，无滑块），实时。全部在 **同一** `PictureShader` 通道：4×4 颜色矩阵（`PictureAdjust.colorMatrix`，`PictureAdjustTest`；顺序色温 → 饱和度绕 Rec.709 亮度 → 对比绕 0,5 → 亮度；每步 ±0,03 / ×0,08 / ×0,15 / R·B ±3%）在环境光 gamma 之后、颗粒与抖动之前；锐度 + 每步给 CAS +0,2，锐度 − 最多 60% 混 3×3 均值。值由 GL 线程每帧读（`PictureLive`），不重建链。无链时（如视频与屏同大）沿用规则（`PicturePolicy.pipeline(…, adjusted)`、`preEngage(…, adjusted)`）：已记住值在 `prepare()` 前开链，否则准备一次。无画质增强时无 Lanczos 且 `ADJUST_ONLY`（仅抖动）。HDR、DRM 或 GPU 失败时面板说明。按视频记住（`PictureAdjustStore`，最多 300）：保险库视频、其他应用 `content://`、`不记住播放位置` 时不记；“清除继续观看”一并清除。“重置”。
- **去隔行**（同面板 自动/开/关）：从 `Format.initializationData` 识别（`Deinterlace`，`DeinterlaceTest`）：H.264 SPS `frame_mbs_only_flag` 0、MPEG-2 序列扩展 `progressive_sequence` 0；H.264 电影帧率（≤24,5 fps）单凭标志视为未知（蓝光编码器全帧也设 0）；其他编解码器未知（开关）。独立首通道在 Lanczos 前对原始行（`DeinterlaceEffect`）：仅当一行与两邻同向偏离时做 1-2-1 线性混合（梳状线），平静区保持分辨率。无 YADIF（需邻帧）。
- **许可证：** CAS MIT（`PictureShader.kt` 头文件文本），libplacebo LGPL-2.1-or-later（§3 以 GPL-3.0 再授权）；均在 `res/raw/licenses.xml`。新依赖 `media3-effect` 1.11.1。
- **设备测试：** `../../e2e/video-picture.sh`（`--write` 列表在 `../../e2e/run.sh`）。

### 细节增强与测量值（`DetailPlus`、`DetailPlusEffect`、`MpvHook`、`PictureMeter`、`MeteredEffect`）

来源：`ordo-team/LOKALE-QUALITAETS-KI.md`，建议 1 和 2。无 Android 逻辑在 `DetailPlus`、`MpvHook`、`PictureMeter`，在 `DetailPlusTest`、`MpvHookTest`、`PictureMeterTest` 中测试。

- **放大**（设置 › 画面；选项打开带图标与简短说明的声音式面板）：默认（Lanczos）/ 细节增强：电影 / 细节增强：动画 / 自动（0.18 起出厂）。电影 = **FSRCNNX x2 8-0-4-1**（igv，着色器文件 LGPL-3.0-or-later，仓库 GPL-3.0），动画 = **Anime4K CNN x2 M**（bloc97，MIT）。
- **自动**（`DetailPlus.auto`，`DetailPlusTest`）按片决定，顺序：画质增强关（HDR、DRM、关闭）→ Lanczos；不足 1,5 倍 → Lanczos；本 GPU 跑不了该网络、本片已回退或 **预测** GPU 时间 >8 ms → 下一档。档位：动漫（路径、流派或标题：anime、zeichentrick、cartoon、manga、animation、OVA、粉丝组、模式 `[Gruppe] Titel - 01`）动画 → 电影 → Lanczos，否则电影 → Lanczos（FSRCNNX 在动画上也胜过 Lanczos+CAS，见下表）。预测 = 最近测得的每兆像素 GPU 时间（`DetailPlus.Budget`，网络在源分辨率计算）乘本片像素，按网络与版本记在设置；无测量时自动从不显示未测网络：先 Lanczos 播放，同时 `DetailPlusBench` 在独立 GL 上下文后台测：先一帧 480×270（若已慢到 960×540 片会超 8 ms 三倍则止步：预算机约 40 ms GPU 而非满十一张），否则 3 帧预热 + 8 帧测量 960×540；每帧 GPU 计时（0、GL 错误或 disjoint → 墙钟）与随后频率，按最高频重算中位数。测量失败则本屏跳过该网络（动漫：继续电影）。Tab S9 Ultra 新装（21.11.2026）：0,6 s Lanczos，测量 4,3 ms/MP（屏上 3,6 ms/MP，偏安全）→ 电影，0 丢帧。调试构建 `adb shell setprop debug.ordo.detailplus.slowdown 40` 模拟预算机：一帧 480×270，178 ms/MP → 0,4 s 后 Lanczos，网络不出现在屏上。W90 与 Tab A8 当时 adb 不可达：需重测。
  自动回退静默（无提示），信号路径写明原因，如“自动：细节增强电影，因为 960 × 540 → 2960 × 1665 且空闲 5,6 ms”或“自动：Lanczos 3，因为细节增强此处需 81,0 ms（目标 8,0 ms）”。
- **何时：** 仅画质增强在跑（SDR、无 DRM、开启）且至少 **1,5 倍** 放大。链：网络 ×2 → `LanczosResample` 到 Surface → 画质增强通道 **一半** CAS（网络已锐化）。
- **集成：** 原始 mpv 着色器原样在 `assets/detailplus/`（权重常量，无下载，共 ~109 KB）。`MpvHook` 读 `//!HOOK/BIND/SAVE/WIDTH/HEIGHT` 通道并为每通道生成 GLSL-ES-3.00 片段着色器与 mpv 宏（`NAME_pos/_pt/_size/_tex/_texOff`）；libplacebo y=0 在上而 GL 在下，宏翻转 y。`DetailPlusProgram`（一个 `GlEffect`）全通道算在独立 **RGBA16F** 纹理（特征有符号，Media3 8-bit 会破坏），纹理在最后使用后复用。FSRCNNX 如 mpv 只算亮度（Y' 自 R'G'B'，BT.709）；色度双线性加倍。
- **更快（0.18）：** `MpvHook.groups` 将同尺寸、互不读取的连续通道一次多目标绘制（FSRCNNX：14 通道 → 8 遍，成对只读一次输入；Anime4K 仍 9）。亮度 FSRCNNX 直读画面（无独立亮度通道/纹理）。最后一遍加倍直接写 Media3 输出含色（无 2× half-float 纹理、无结束通道）。源尺寸通道整 texel（`texelFetch`，边 `CLAMP_TO_EDGE`）用 **mediump**（half-float，Adreno 双倍率）；最后一遍位置 highp，仅和在 mediump。需 OpenGL ES 3 与 half-float 渲染目标（ES 3.2 或 `EXT_color_buffer_(half_)float`）；否则通道只复制，Ordo 回退 Lanczos（信号路径说明）。
- **回退：** 网络 GPU 时间一秒均值 **>8 ms 且为最高 GPU 频率，连续两秒**（至少 10 帧；测得时间 × 当前/最高频率，可读 `/sys/class/kgsl/kgsl-3d0/devfreq` – Adreno，否则用测得时间）→ 本屏 Lanczos，平静提示。丢帧仅在 GPU 无法测通道时计数（无 `EXT_disjoint_timer_query`）：稳定播放后（启动、跳转、暂停或新效果 2 s 后）每帧都算，Media3 卡顿块先关细节增强再关整个画质增强。有 GPU 计时器时丢帧不反映通道（Tab S9，21.11.2026：启动与跳转后 1–14 丢帧关掉 0,8 ms 网络）。⋮ 切换会重置两者。
- **测量值**（⋮ › 信号路径，底部，默认折叠关闭）：点击开始，再点结束。无测量时不包裹、不测量，除细节增强与 HDR 通道 GPU 时间（用于回退）。测量：每通道 GPU 时间（细节增强、Lanczos、画质增强、HDR→SDR）经 `EXT_disjoint_timer_query`（`GL_TIME_ELAPSED_EXT`，结果延后取，不等待；无扩展则测量时用 `glFinish` 与 CPU 钟）、丢帧（`DecoderCounters`）、热余量（`PowerManager.getThermalHeadroom` API 30 起每 5 s，预览 10 s）、声音链每缓冲 CPU 时间与欠载（`onAudioUnderrun`）、测量时长。“以 CSV 分享”每秒一行（`ordo-messwerte.csv`；列见 `PictureMeter.HEADER`）。
- **pop-os 上的质量**（RTX 3070，ffmpeg 6.1.1 `libplacebo` 与同 mpv 文件）：原图 → 半尺寸（双三次）→ ×2 回去，各 5 s（120–300 帧），相对原图 PSNR/SSIM，libplacebo 且 `dithering=-1`、yuv420p（`utils/detailplus/quality.sh`，原始值 `utils/detailplus/results-2026-11-20-pop-os.csv`）。Lanczos+CAS：ffmpeg `cas` 0,4 近似 Ordo CAS。

  | Clip | Lanczos | Lanczos+CAS 0,4 | Anime4K CNN x2 M | FSRCNNX x2 8-0-4-1 |
  |---|---|---|---|---|
  | Realfilm (Tears of Steel 720p → 640×266) | 42,24 dB / 0,9905 | 42,22 / 0,9888 | 42,25 / 0,9899 | **43,82 / 0,9931** |
  | CGI (Sintel 1080p, 1920×816) | 43,89 / 0,9869 | 43,40 / 0,9833 | 44,31 / 0,9859 | **45,22 / 0,9887** |
  | Grafik/Text (Motion-Design 1080p) | 37,26 / 0,9819 | 37,35 / 0,9777 | 42,37 / 0,9876 | **42,28 / 0,9884** |
  | 2D-Zeichentrick (Sita Sings the Blues 1080p) | 37,57 / 0,9639 | 37,78 / 0,9656 | 39,63 / 0,9674 | **40,25 / 0,9738** |

  数值：亮度 PSNR（dB）/ 亮度 SSIM。FSRCNNX 在四片段均胜 Lanczos+CAS（+1,6 至 +4,9 dB），Anime4K M 仅在图形与动画明显；实拍与之相当且 SSIM 略差，故“自动”= 电影，动漫名除外。真实动漫线稿（Anime4K 训练目标）未入测试集；PSNR/SSIM 偏好平滑，Belkis 盲测 A/B 尚缺。
  **移植已验**（20.11.2026，pop-os，桌面 GL `#version 300 es`）：`MpvHook` 生成通道（23 个均可编译）在 Python 版 `DetailPlusProgram` 中跑（`utils/detailplus/dump.sh` 与 `harness.py`，同纹理序列与同结束着色器）。Anime4K 与同图 libplacebo 同着色器：**66,4 dB**（Sita）与 **61,4 dB**（Tears of Steel），实质上相同；无 y 翻转仅 47,7/45,8 dB。方向正确。FSRCNNX（亮度路径双线性色，单帧 RGB-PSNR）：40,61 dB 对 40,50 无翻转；仅双线性 36,67 dB。0.18 起模拟仅验单通道（无分组，自有结束着色器）；分组与写入输出由设备验（下表）。
- **设备测量（21.11.2026，Galaxy Tab S9 Ultra 横屏，2960×1665，24 fps，静音，Ordo Dev 0.18.0 Beta）：**
  工具 `utils/detailplus/device-*.sh`（`device-clips.sh` 片段：`quality.sh` 5 s 片循环 3 min）。每通道 GPU 计时在测量构建（不在仓库），频率 `devfreq/cur_freq` 每 5 s。

  | FSRCNNX，输入 1267×540 | 通道 | GPU @220 MHz | @最高 719 MHz（换算） |
  |---|---|---|---|
  | 0.17.0 | 16 | **13,45 ms** | 4,12 ms |
  | 分组 + 亮度出自画面 + 结束写入输出 + texelFetch，highp | 8 | 11,38 ms | 3,48 ms |
  | … mediump 求和（0.18） | 8 | **8,11 ms**（−40 %） | 2,48 ms |

  调速器播放时 GPU 220–295 MHz（最高 31–41 %）。0.17 QA 的 8,10 ms 因此是低频时间，非网络真实需求：最高频下 8 ms 才是界。首次动漫跑 66 s 时 **一秒** 8,12 ms 回退（读到频率时 GPU 正升频；否则 1,4 ms）：此后 GPU 时间须连续两秒过慢才计数。长跑“自动”（真构建，每片 3 min，热状态前后 0）：

  | 片段（输入） | 选择 | 最高频 GPU 均/峰 | ~230 MHz 测得 | 丢帧 |
  |---|---|---|---|---|
  | 540p (1267×540) | 电影 | 2,49 / 3,44 ms | 8,13 ms | 0 |
  | 720p (1725×720) | 电影 | 4,60 / 6,52 ms | 13,89 ms | 0 |
  | 1080p (2588×1080) | Lanczos（1,1 倍） | – | – | – |
  | 动漫 540p (960×540) | 动画 | 1,42 / 1,65 ms | – | 0 |

  **画面**（静帧 960×540 → 2960×1665，截屏对原图，Lanczos 缩放，`device-shots.sh`/`device-quality.sh`；SSIM-Y / PSNR-Y）：

  | 图 | Lanczos 3 + CAS | 细节增强 0.17.0 | 细节增强 0.18 |
  |---|---|---|---|
  | Sintel (CGI) | 0,98884 / 45,35 dB | 0,98938 / 45,76 dB | 0,98936 / 45,64 dB |
  | Sita (动画) | 0,93518 / 36,19 dB | 0,94376 / 37,34 dB | 0,94388 / 37,32 dB |

  0.18 与 0.17 相当（抖动噪声差），仍高于 Lanczos+CAS。mediump 无可测代价：highp 0,94147 / 36,78 dB 对 mediump 0,94144 / 36,77 dB（当时仍有下述色偏）。首版丢色（采样器在 program 激活前设置：全灰，SSIM-Y 几乎不变）；`device-quality.sh` 亦测色 spread。待办：W90、Tab A8 运行时 adb 不可达；Pixel 9 未测。电量未测。
- **许可证：** Anime4K MIT，FSRCNNX LGPL-3.0-or-later（提示仍在着色器头与 `res/raw/licenses.xml`）。无新运行时库。
- **设备测试：** `../../e2e/video-detailplus.sh`（`--write` 列表）。

## 后台、画中画、睡眠定时器（阶段 3）

代码在 `viewer/video/background/`；Activity 只调 `VideoBackgroundController`（建会话、`onStop`、`onUserLeaveHint`、`onPictureInPictureModeChanged`、⋮ 项、`release`）。播放器仍在 Activity（最小改动，不经控制器绕行）；服务只托管其会话。

- **后台继续播放**（设置 › 播放，`VideoBackgroundPrefs.BACKGROUND`）：关（默认）/ 仅声音。选“仅声音”时 `onStart` 启动自有 `VideoPlaybackService`（`MediaSessionService`，FGS `mediaPlayback`）并挂上播放器会话；Ordo Musik 的 `AudioPlaybackService` 与其队列不受影响。服务在屏幕在前台时即启动，因 Android 12+ 禁止后台拉前台；故“仅声音”观看时已有媒体通知。`onStop` 时正在播的视频继续，仅关视频轨（`setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, true)`），`onStart` 再开，无需重启。关闭播放器或其画中画窗口总会暂停（`VideoBackgroundRules.keepsPlaying`，已测试）。
  通知：独立频道 `video_playback`，ID 2001（Media3 默认 1001 给音乐）。封面为视频画面（`VideoFrameLoader`：`MediaMetadataRetriever` 在当前位置，至少 10% 处；仅本地与 `content://`，网络无封面）。点通知或锁屏经 `VideoSessionActivity`（不显示）回到正在播放的任务。服务故意无 `MediaSessionService` Intent 过滤：Media3 `MediaButtonReceiver` 要求唯一此类服务（音乐的）。
- **画中画**（开关，默认开，`VideoBackgroundPrefs.PIP`；需 `FEATURE_PICTURE_IN_PICTURE`，否则 ⋮ › “画中画”也不出现）：Android 12 起播放时 `setAutoEnterEnabled`，8–11 经 `onUserLeaveHint`。视频宽高比（含像素格式，Android 上限 1:2,39–2,39:1，`VideoBackgroundRules.pipAspect`）、`sourceRectHint` 来自画面、`setSeamlessResizeEnabled(false)`。操作 −跳转 · 播放/暂停 · +跳转（跳转来自设置）经未导出 Receiver。小窗内控制栏、提示、胶囊不绘制（空 `clipBounds`，逻辑仍跑），字幕保留。位置仍每 5 s 存。关窗暂停。
- **返回进入小窗**（开关“返回时在小窗口中继续播放”，默认关，`VideoBackgroundPrefs.BACK_PIP`，Issue #270）：`VideoBackgroundController` 自有 `OnBackPressedCallback`（在 `VideoSeekPro` 的帧模式之前注册，故帧模式优先；面板与对话框自有窗口）。仅在返回真的会进画中画时启用（`VideoBackgroundRules.backEntersPip`：开关开、`pipAvailability` 可用即 Android 8+、`FEATURE_PICTURE_IN_PICTURE` 且应用 Op `OPSTR_PICTURE_IN_PICTURE` 未关；正在播；非分屏、未已在窗内；非保险库视频）。在启动、播放变化、开关、恢复与窗模式变化时重算。关开关则永不启用，返回仍走系统。`enterPictureInPictureMode` 仍失败则返回照旧关闭。无画中画时开关灰显并在摘要说明。Home、“仅声音”与 Cast 不变。关窗与 Home 一样结束播放器。设备测试：`../../e2e/video-back-window.sh`。
- **睡眠定时器**（⋮ › “睡眠定时器”，`VideoSleepTimer`）：等宽按钮 关 · 15 · 30 · 45 · 60 分钟 · 视频结束时；运行时面板显示剩余。最后 10 s 淡出声音（音乐 `SleepTimerSchedule`），然后暂停。“视频结束时”在“重复播放”或“自动播放下一个”时也停。
- **音频焦点、耳机：** 仍为 ExoPlayer（`handleAudioFocus`、`setHandleAudioBecomingNoisy`）—与音乐标准一致（duck、短暂丢失暂停后继续、拔耳机暂停），含后台。音乐的“焦点：暂停而非降低音量”和“拔出耳机继续”不适用于视频。
- **音乐与视频的媒体键：** Android 发给最近活跃会话（最后播过的）；谁最后启动谁赢。视频拿音频焦点时音乐暂停。视频播放器关闭后，会话只属于音乐。

### 公开接口（供日后自动化，非 AI）

`viewer/video/background/VideoActions.kt` 如 `MusicActions`：`VideoActions`（播文件/文件夹、跳转、速度、音轨与字幕语言、设/切重复、睡眠定时器、查状态），`VideoSelection`（无 Android，`VideoSelectionTest`：规范化语言码“deu”/“de-DE”→“de”、选轨、按名称文件夹队列），`ControllerVideoActions` 于已连 `MediaController`；`VideoBackground.actions(context, controller)` 直接提供（token：`VideoBackground.session?.token`）。自有会话命令（`VideoCommands`：`SLEEP_TIMER`、`SET_AUDIO_LANGUAGE`、`SET_SUBTITLE_LANGUAGE`、`SET_REPEAT`、`CYCLE_REPEAT`、`GET_STATE`）仅 Ordo 自有控制器（非通知）与可信系统控制器（`isTrusted`）；其余仍只能播放与跳转，不得设条目。

**设备测试：** `../../e2e/video-background.sh`（`--write`）：睡眠定时器面板、Home → `pinned` 且播放、画中画媒体键、“仅声音”熄屏（播、位置走、频道在）、唤醒见播放器。之后 `../../e2e/audio-player.sh`（音乐队列未动）。待测：三星 One UI 是否关 Ordo 画中画；双会话媒体键真机；`dumpsys` 是否写 `mode=pinned`。

## 字幕（阶段 2）

代码在 `viewer/video/subtitles/`，无新库。顶部“字幕”按钮打开面板：“关”、旁路字幕文件、片内轨、“加载字幕…”（Ordo 选择器，在影片文件夹）、单文件与片内文本轨的延迟、单文件字符编码、全片的 **字幕样式** 带实时预览（16:9，左亮右暗，Media3 自有 `SubtitleView` 同播放器绘制）：大小（60–200 %，10 % 步，−/+）、字体（标准、中等、紧凑、衬线；Android 字体族，无捆绑字体）、边缘（描边、阴影、方框）、颜色（白、黄、青、绿）、高度（距底 2–30 %，−/+）、“跟随系统”（Android 字幕设置经 `CaptioningManager`、`setUserDefaultStyle`/`setUserDefaultTextSize`；大小、字体、边缘、颜色随后灰显）、“文件自带样式”（ASS/SSA 保留色字体大小）和“重置样式”。无滑块。

- **旁路文件**（`SubtitleFiles.sidecars`，`SubtitleFilesTest`）：与影片同名（不分大小写），扩展名 `.srt .vtt .ass .ssa .ttml .dfxp`，中间语言如 `film.de.srt`、`film.en.forced.srt`、`Film.DEU.ass`、`film.German.srt`、`film.mkv.srt`。第一个语言标记有效（ISO 639-1/-2 及 `ger`/`fre` …、英文名）；`cc`、`sdh` 为听障标记；`hi` 作第一语言为印地语（`film.hi.srt`），已有语言后的 `hi`（`film.en.hi.srt`）只认第一个。码页依主语言（`ru-RU` → 1251）。仅 Ordo 路径（含 SMB/SFTP），非其他应用 `content://`；那里只能“加载字幕…”。
- **字符集**（`TextCharset`，与 Ordo Musik 共用）：BOM（UTF-8、UTF-16），再严格 UTF-8（`REPORT`），否则旧 Windows 页：按文件名语言（1250 中欧、1251 西里尔、1253 希腊、1254 土耳其、否则 1252），无标记则字节判西里尔/希腊（>80% 字母 ≥0xC0），否则设备语言。Android 无公开探测（`android.icu.text.CharsetDetector` 隐藏）。面板显示“自动（windows-1252）”等为识别结果；UTF-8、ISO-8859-15 与各页可每文件强制（`SubtitleStore.Entry.charsetFile`，内容键：大小 + CRC32）。有效 UTF-8 带变音与 BOM 文件 Ordo 总当 Unicode：强制的旧页只会 “fÃ¼r”（机主 Tab S9，20.11.2026，爬虫后）；然后忘记该选择。旧版选择（曾作用于影片全部文件）丢弃。同识别用于歌词（`.lrc`/`.txt`）、M3U 播放列表与串流字幕。
- **渲染：** 自读文件，Media3 解析器（`DefaultSubtitleParserFactory`：SubRip、SSA/ASS、WebVTT、TTML）拆分，每 50 ms 按播放位置写入 `PlayerView` 的 `SubtitleView`（`SubtitleTimeline`）；播放器文本轨关闭。ASS：仅文本与位置（`\an`、`\pos`），无特效。每文件最多 8 MB。
- **延迟** ±0,1 s / ±1 s（最多 ±10 min）只移时间轴查找，不重载。
- **阅读方向。** 外挂字幕和内嵌文本字幕中，每行的第一个强方向字符决定该行的阅读方向。行首的对话短横线或数字不影响方向。即使界面使用中文，阿拉伯语、希伯来语和波斯语句末的感叹号也会显示在左侧。
- **片内文本轨**（MKV/MP4：SRT、ASS、WebVTT、TX3G、MKV/MP4 内 CEA）Ordo 自绘：`Player.Listener.onCues` 将每组 cue 与时戳入 `EmbeddedCueQueue`（`EmbeddedCueQueueTest`：延迟、暂停、速度、跳转、阅读辅助）；每 50 ms 显示 播放位置 − 延迟 的组。暂停与速度无需特殊处理，跳转清空队列，渲染器发新位置。负延迟时 `SubtitleLead`（包 Media3 `TextRenderer` 的 `ForwardingRenderer`）向渲染器要超前量；cue 在队列等。超前量变则跳到同位置（短重载如音轨延迟），否则缺行。听障设置此后对新行生效。限制：超前超过 Media3 缓冲（约 50 s）则早行迟到。跳转后正延迟可能缺跳转前至多延迟长度的行。听障（音效、说话人色）与阅读辅助（行保持阅读时长，不压下一行）同文件； “文字过快时短暂减速”仅文件（轨行时长到行末才知）。**图像字幕**（PGS、VobSub、DVB）仍 Media3 原样，不可偏移；面板写“仅文本字幕支持时间偏移”。
- **片内轨**（MKV/MP4：SRT、ASS、WebVTT、TX3G、PGS、VobSub、DVB）经 `TrackSelectionOverride`。无选择时仅“强制”轨自动来（`setIgnoredTextSelectionFlags(SELECTION_FLAG_DEFAULT)`）。图像字幕（PGS、VobSub、DVB）不吃样式；面板说明。
- **自动**（`SubtitleChoice.pick`，`SubtitleLogicTest`）：先本片记住的选择（轨按 ID，否则按语言）；否则若“自动显示字幕”开（默认开）且声音不在首选语言：该语言文件、该语言轨、无语言标记文件。
- **按片记住**（`SubtitleStore`，SharedPreferences `video_subtitles`，键 = 路径 URI）：选择、延迟、字符集（仅所选对文件）；最多 300，最旧删；`不记住播放位置` 时不记，与“清除继续观看”同删。样式全局。
- **画面上位置与大小：** `SubtitleView`、内容框与 Surface 满播放器；画面经 Ordo 画面管加黑边，`player.videoSize` 为效果链输出（与 Surface 同大）。可见画面高度因此来自 `player.videoFormat`（宽、高、旋转、像素比）与适应（仅“适应”有黑边；`VideoSubtitles.pictureHeight`）。大小与边距按此换算（BBC：占“有效画面高度”比例）；以前在竖屏黑边下巨大（Tab A8，20.11.2026）。底边距按选择（默认 8 % 同 Media3）。控制栏可见时字幕上移 3 % 盖栏，按屏测 `SubtitleView` 与栏 `getLocationOnScreen`，两者每次 layout 与新视频尺寸更新。以前在首次暂停时缺失（Tab A8，20.11.2026：行压在时间轴上）。WebVTT 默认位（负行号）与 ASS 底行（`\an1`–`\an3`，分数 ≥0,8）Media3 贴 View 边绕过内边距：Ordo 改成无位置行（`VideoSubtitles.isAtBottom`）以应用边距与栏。顶与中（标牌、`\pos`）保留。
- **视频信息** 将文件列为额外字幕行（“德语 · film.de.srt”）。
- **日后接口：** `VideoSubtitles.choices()`、`currentChoice()`、`choose()`、`pickFile()`；播放器内无 AI。

### 阅读辅助、听障、对比度（来自 `ordo-team/WISSENSCHAFT.md` §3）

适用于字幕文件（Ordo 自管时间）；片内轨由 Media3 自管时间。

- **阅读辅助**（`ReadingAid`，设置 关 / 正常 17 / 慢 13 / 快 20 字/秒，默认 17）：每行取 max(字数÷限、**每词 0,3 s**、**每行 1 s**)。文件给更短时仍显示，但不越过下一行始（不重叠；文件自有重叠保留）。字数含空格，换行算一。行块（WebVTT/TTML）先合并。影片时间不变，声画同步。
- **文字过快时短暂减速**（默认关）：行超限时片以 0,9× 速度（音调不变），过后恢复；用户其间改速度则保留用户值。
- **显示声音描述**（默认开）：关则去掉 `[…]` 与 `(大写)` 及空行；`(小写)` 为对白保留（`Sdh`）。
- **说话人姓名着色**（默认开）：行首 `ANNA:` 按说话人 BBC 序（黄、青、绿；白为正文）整片同色。
- **对比度：** 默认“方框”（白 on 黑，BBC 8.1）。Alpha 至少 0,75 且各色在白底 **≥4,5:1**（WCAG 2.2，1.4.3；`ReadingAidTest` 十背景验白黄青绿）。已无“无”（无边框在亮画面消失）；旧“无”→“描边”，旧 S/M/L/XL→80/100/130/160 %。
- **默认大小**（`SubtitleStyle.baseFraction`）：手机（最小宽 <600 dp）6,4 % 画面高，一行约 7,5 %（BBC 9.2.1：16:9 7–8 %；9.2.2 小手机全尺寸）；平板 Media3 5,33 %（BBC 9.2.2：0,6–0,8 作者尺寸）。默认字体“中等”（`sans-serif-medium`），同 mpv（`--sub-font=sans-serif`）无衬线。最多两行由文件决定（BBC 3.3、Netflix TTSG）；Ordo 不自拆行。
- 文件仅保留斜体、粗体、下划线；文件色与大小让位于面板选择，除“文件自带样式”。

来源（据 `WISSENSCHAFT.md` §7 核对）：Netflix *English (USA) Timed Text Style Guide*（成人 ≤20 字/秒、儿童 ≤17）与 *Swedish Timed Text Style Guide*（≤17 / ≤13）；*BBC Subtitle Guidelines*（bbc.co.uk/accessibility/forproducts/guides/subtitles：每词 0,3 s、白 on 黑、说话人色）；Szarkowska, Gerber-Morón 2018, PLOS ONE, doi:10.1371/journal.pone.0199331（20 字/秒对多数人可读，过慢字幕干扰）；Jensema 1998, American Annals of the Deaf, doi:10.1353/aad.2012.0073（≈145 词/分舒适，170 起问题）；Burnham et al. 2008, J. Deaf Stud. Deaf Educ., doi:10.1093/deafed/enn003（阅读能力主因，故按偏好分档非按年龄）；W3C *WCAG 2.2* 1.4.3。未证假设：延长本身是否助理解（用户测试待做）。
## FFmpeg 音频

廉价设备（Unisoc W90）无 AC3、E-AC3、DTS、TrueHD 解码器；MKV 曾无声。Ordo 因此捆绑 Media3 FFmpeg 扩展（`decoder_ffmpeg`，不在 Maven），仅音频且仅这些解码器。

- **解码器选择：** `DefaultRenderersFactory` 与 `EXTENSION_RENDERER_MODE_ON` 用于视频播放器、视频信息轨探测（`VideoInfo.probeTracks`，使“支持”正确）与音乐播放器（`AudioRenderersFactory`，声音链也作用于 FFmpeg 音频）。平台解码器优先，FFmpeg 仅当设备不能（Media3 README，“Using the module with ExoPlayer”）。`FfmpegRendererTest` 验构造器，Media3 用反射找。
- **构建：** `utils/ffmpeg-audio/build.sh` 遵循 Media3 1.11.1 的 `libraries/decoder_ffmpeg/README.md`：Media3 标签 `1.11.1`，FFmpeg 标签 `n6.0.1`（release/6.0 分支，如 README），Media3 `build_ffmpeg.sh` 与 `ANDROID_ABI=24`（minSdk）及解码器 `ac3 eac3 dca truehd mlp`，NDK 30.0.16248370，再经 Media3 `CMakeLists.txt` 编 `ffmpeg_jni.cc` 并 strip。ABI：arm64-v8a、armeabi-v7a、x86_64（与其他 native 一致；无 x86）。Configure 行来自 `build_ffmpeg.sh`：`--target-os=android --enable-static --disable-shared --disable-doc --disable-programs --disable-everything --disable-avdevice --disable-avformat --disable-swscale --disable-postproc --disable-avfilter --disable-symver --enable-swresample --extra-ldexeflags=-pie --disable-v4l2-m2m --disable-vulkan --enable-decoder=…` 各解码器。
- **不在 git：** `.so`（每 ABI 约 1 MB，合计 >3 MB）由 Gradle 构建：`:ffmpeg:buildFfmpegAudio` 在 `preBuild` 前，每 checkout 一次（约一分钟，需网络、git、make、cmake、NDK），输出 `ffmpeg/build/ffmpeg-audio/<abi>/`。仅脚本变或 `clean` 后重建。git 含 Media3 Java 源与 `proguard-rules.txt`（标签 `libraries/decoder_ffmpeg` 原样复制，除 `ExperimentalFfmpegVideoRenderer` 与一条规则，见“软件视频”）；Media3 升级需手拷，脚本不动 Java。
- **供应链：** 脚本跑外部脚本（`build_ffmpeg.sh`、FFmpeg `configure`）。故两源钉 commit（`MEDIA3_SHA` 8c6678b6… 标签 1.11.1，`FFMPEG_SHA` c41ff724… n6.0.1）；克隆后 `git rev-parse HEAD` 不符则中止（改标签会暴露）。CI 独立步“Build FFmpeg decoders”（装 NDK、`:ffmpeg:buildFfmpegAudio`、检 `.so`），在 `play-internal.yml` 写签名密钥前；之后 Gradle `-x :ffmpeg:buildFfmpegAudio` 跳过。
- **16 KB：** `build.sh` 链 `-z max-page-size=16384`，`.so` 对齐更小则失败。总用固定 NDK 30，非 `$ANDROID_NDK_HOME`（GitHub Runner 可能指旧 NDK；CI 曾出 0x1000）。`utils/check-16k.sh` Beta APK/AAB 绿（LOAD align 0x4000）。
- **体积**（Beta，19.11.2026，`bundletool get-size total --dimensions=ABI`，Download MIN）：arm64-v8a 10 078 893 → 10 633 839 B（+554 946），armeabi-v7a 7 563 956 → 8 111 850 B（+547 894），x86_64 10 295 238 → 10 857 989 B（+562 751），x86 +12 420（仅 Java）。通用 APK 19 081 336 → 20 726 236 B（+1 644 900），AAB 29 617 397 → 31 277 543 B（+1 660 146）。解压 `libffmpegJNI.so`：arm64 1 160 616，armv7 1 060 880，x86_64 1 209 128 B。
- **许可：** FFmpeg 无 `--enable-gpl`、`--enable-nonfree`、`--enable-version3`，LGPL-2.1-or-later；静态链接，Ordo GPL-3.0 源码开放下允许（LGPL-2.1 §3/§6）。关于 › 许可证写“This software uses libraries from the FFmpeg project under the LGPLv2.1”并链源码包 `ffmpeg-6.0.1.tar.xz`（清单 https://ffmpeg.org/legal.html）。Media3 封装 Apache-2.0（已列）。专利未查（FFmpeg：“We do not know”）。
- **更新：** Media3 升级时改脚本 `MEDIA3_TAG`；构造器不匹配则 `FfmpegRendererTest` 失败。

## 对白分离增强（`DialogIsolation`、`DialogModel`）

语音模型（DeepFilterNet3，MIT 或 Apache-2.0）估计中道 `M = (L+R)/2` 中的语音 `S`；中道其余降 9 dB，侧边保留：`M' = S + g·(M − S)`。作为独立 `AudioProcessor` 在混缩（5.1/7.1 经 Ordo 立体声混缩）之后、声音链之前，仅 16-bit 立体声 48 kHz。
- **唇同步：** 模型延迟 1440 样本（30 ms）；中侧边同等等待，每次 flush 后前 1440 输出帧丢弃。输出帧 i = 输入帧 i，无 A/V 偏移。片末输出缓冲余量（`getOutput`/`isEnded`）。开关 0,2 s 渐变。
- **模型仅在开启并确认后：** 出厂关。首次开启对话框；仅“加载”从 GitHub 拉取（8 MB），钉 commit `7b14b895`，SHA-256 正确才留（`filesDir/models`，每次加载前再验）。“取消”关选项且无网络。
- **与清晰对白并存：** 两个独立开关。都开：先分离，再清晰对白按 LU 距测量与控制。
- **过慢则禁用：** 加载后在设备上测 300 hop（3 s）。RTF >0,7 → 选项消失。单 hop 失败重测一次；再败则本片关闭选项且不存（下一片重测）。库 `libordo_df.so` 仅 arm64-v8a 与 x86_64（`utils/deepfilter/build.sh`，同 FFmpeg 钉源），其他平台无选项。
- 测量与听感测试：`~/ordo-team/DF3-MESSUNG.md`（Tab S9 RTF 0,057，S21 0,10，A8 0,34–0,55）。

## 软件视频

廉价芯片部分格式不支持或报了却失败（W90、Unisoc、Android 16：HEVC 10-Bit，19.11.2026）；Xvid/DivX（MPEG-4 ASP）、MPEG-2、VC-1 按 Android 列表非保证。Ordo 用 FFmpeg 自解这些格式，但仅当设备解码器不接。

- **解码器选择：** Media3 `ExperimentalFfmpegVideoRenderer` 在 1.11.1 仅为占位（总报不支持，PR 1591 自 2024 开）。Ordo 在 `:ffmpeg` 模块换真实现；名与构造器不变，`DefaultRenderersFactory` 与 `EXTENSION_RENDERER_MODE_ON` 自载：在设备视频渲染器之后，用于播放器、`VideoInfo.probeTracks`、音乐播放器。Media3 取评级最佳；FFmpeg 仅在设备报“不支持”或“超能力”时赢。
- **设备报了却失败：** `VideoDecoderFallback`（`MediaCodecSelector`）在设备解码器失败后（`DecoderInitializationException`、`MediaCodecDecoderException`、视频渲染器 `CodecException`）屏蔽该 MIME，同位 `prepare()` 再来；FFmpeg 不支持或也失败则仍原平静错误（无二次试）。`VideoDecoderFallbackTest`。
- **渲染器来源：** 视频部分来自 nextlib（anilbeesetti/nextlib，GPL-3.0，标签 `v1.11.1-0.18.0`，commit `d774e7e6…`）：`ffvideo.cc`（JNI 名改 `androidx.media3.decoder.ffmpeg`，辅助函数自 Media3 `ffmpeg_jni.cc`）、`FfmpegVideoDecoder`（自有 MIME 表、各格式 extradata、Java 11 语法）、`DrainingDecoder`（仅包名）。全核解码（`availableProcessors`），每帧 libswscale 转 RGBA 自写 Surface（`ANativeWindow_lock`）；10-bit 变 8 bit，HDR 不上屏。
- **格式：** `h264 hevc mpeg2video mpeg4 h263 msmpeg4v2 msmpeg4v3 vc1`。含：HEVC 8/10 bit、H.264（High 10、4:2:2）、MPEG-2（TS、PS、MKV）、AVI/MKV Xvid/DivX、DivX 3（MP43）与 AVI MP42、H.263、MKV VC-1（`WVC1`）。不含：AV1（FFmpeg 需 dav1d，Android 14 起设备必有）、VP8/VP9（Android 4.4 起设备有）。
- **ASF/WMV：不支持。** Media3 无 ASF 提取器（不在 `DefaultExtractorsFactory`），非小自制。`.wmv`/`.asf` 显示格式提示与“用其他应用打开”。WMV3 无其他容器，故也无解码器。
- **信号路径与画质增强：** 解码器名 `ffmpegLavc…-hevc`；信号路径“软件解码（FFmpeg），因为芯片无法播放此格式”。画质增强（OpenGL 链）关闭（`PicturePolicy.Off.SOFTWARE`）：FFmpeg 自写 Surface，CPU 需算力。链已开则重建界面（同 HDR/DRM）；本片在本进程记住以免再带链启动。设备每秒丢 >2 帧时，每进程平静提示一次“此视频使用软件解码，在此设备上可能会卡顿。”
- **构建：** 同 FFmpeg 音频一次（`utils/ffmpeg-audio/build.sh`，同钉 commit）。唯一改 Media3 `build_ffmpeg.sh`：去掉 `--disable-swscale`（脚本先检该行存在）。Media3 `ffmpeg_jni.cc` 与 `ffvideo.cc` 由 `ffmpeg/src/main/jni/CMakeLists.txt` 编成 `libffmpegJNI.so`。`proguard-rules.txt` 增一行：`VideoDecoderOutputBuffer` 保留，因 `ffvideo.cc` 按名访问字段与方法。
- **权衡：nextlib 成品 AAR**（`nextlib-media3ext:1.11.1-0.18.0`，Maven Central，20.11.2026 测）：打包 `.so` arm64 4 722 836 B、armv7 4 505 327 B、x86_64 5 621 365 B/ABI，超 +3 MB 预算；解码器列表固定（无 `mpeg4`、无 `vc1`，另有 libass、dav1d、全部音频），只能自建 nextlib `setup.sh` 缩短。自建仅需视频渲染器（约 1 300 行）。
- **体积**（Beta，20.11.2026，`bundletool get-size total --dimensions=ABI`，Download MIN，对 `integrate/0.16.0`）：arm64-v8a 10 809 230 → 12 210 765 B（+1 401 535），armeabi-v7a 8 286 365 → 9 551 988 B（+1 265 623），x86_64 11 031 793 → 12 454 112 B（+1 422 319），x86 +12 907（仅 Java）。AAB 31 695 581 → 35 777 332 B。解压 `libffmpegJNI.so`（音视频）：arm64 4 469 800，armv7 4 007 688，x86_64 5 244 904 B。16 KB：`utils/check-16k.sh` Beta APK/AAB 绿（LOAD align 0x4000）。
- **许可：** FFmpeg 仍 LGPL-2.1-or-later（仍无 `--enable-gpl`、`--enable-nonfree`、`--enable-version3`；libswscale 为 LGPL）。nextlib 代码 GPL-3.0 同 Ordo；关于 › 许可证列出。

## 待测量

平板旋转卡顿；Tab S9 Ultra 与 S21 上 MKV 的 AC3/E-AC3/DTS；SMB/SFTP 大片缓冲与跳转；与三星视频、Google 相册对比；Tab Android 16 上 `sensorLandscape` 是否生效；W90 上 FFmpeg AC3/DTS（声音、CPU）；`dumpsys media_session` 如何命名 `video.<UUID>` 会话；W90 软件视频：HEVC 10-Bit 是否 FFmpeg 接管（信号路径）、720p/1080p HEVC 10-Bit 与 MPEG-2 576i、Xvid 的 CPU 与丢帧；每小时电量；设备→FFmpeg 同 Surface 切换是否干净及下一视频是否回退。

## 专业跳转（`viewer/video/seek`）

全在 `VideoSeekPro`（操控）、`SeekThumbnails`、`SeekBarMarks`、`SeekKeys`、`SeekLogic`（无 Android，`SeekLogicTest`）。播放器界面只透传触摸、键与横向滑动预览；新项由 `VideoSeekPro` 挂入 ⋮ 与视图。

- **跳转预览** 在画面上横滑时，圆点跟随播放进度，圆环标出目标位置。按住进度条 150 ms 后拖动时，圆点跟随手指，圆环标出起点。两者之间的区段会高亮显示。下方显示目标时间和从该处算起的剩余时间。目标位置上方显示时间、按影片比例显示的预览图和章节名（如有）。首张预览图加载时，其位置会先显示影片图标。`MediaMetadataRetriever` 在后台提取最近的关键帧（`OPTION_CLOSEST_SYNC`，最多相差一个关键帧间隔），长边 160 dp（平板 220 dp），LRU 内存 12 MB。栅格：长度/200，至少 1 s，最多 10 s。仅本地与 `content://`；SMB/SFTP/WebDAV/FTP 无图（第二路网络读会与播放抢），仍显示时间和章节名（如有）。
- **章节：** Media3 1.11 从 MP4（Nero/QuickTime）与 Matroska 读章节为轨元数据 `Chapter`。两章以上：条上刻度，⋮ › “章节”面板（当前带强调色播放图标，“正在播放”给 TalkBack，点击跳转），预览名。
- **逐帧播放：** ⋮ › “逐帧播放”暂停，标题下 ‹ 第 n 帧 › ✕；`,` 与 `.` 无栏也可用。目标 = 视频轨帧率下一/上一帧始（否则 30 fps），ms 向下取整；ExoPlayer 默认精确寻址（`SeekParameters.DEFAULT` = `EXACT`），从前关键帧解码显第一帧 ≥ 目标。固定帧率精确；可变帧率可能跳/重复一帧。后退需一关键帧间隔解码时间。播放退出模式。
- **A-B 循环：** ⋮ › “设置循环起点 (A)” → “设置循环终点 (B)” → “结束 A-B 循环”。B 在 A 前则交换，间隔 <0,5 s 仍等 B。`PlayerMessage` 在 B（`deleteAfterDelivery = false`）精确跳 A，每次。条上标记与色带强调色。换视频清除循环。
- **保存当前帧** 位于“更多 › 文件”的首位。暂停或逐帧播放时，如果空间足够，标题下方也会显示带相机图标的同名按钮。短暂显示的预览提供“查看”（在 Ordo 图片中打开）和“分享”（打开 Android 分享面板）。启用 TalkBack 时，预览显示更久。
  Ordo 通过 `PixelCopy` 从 `SurfaceView` 直接复制当前画面，不含叠加的字幕和控件。本机播放的网络视频也能保存画面。投屏期间、受保护的视频和保险库视频均无法导出。JPEG 会考虑旋转角度和像素宽高比。开启画面效果时，细节取决于输出表面，HDR 转 SDR 的颜色取决于播放器和设备。
  即使视频来自 SD 卡，图片也会保存到主存储空间的 `Pictures/Ordo`。文件名含片名和精确到毫秒的时间，已有图片会保留。Android 10 及以上使用 MediaStore，Android 7–9 需要写入权限，保存后会扫描媒体文件。Android 10 使用旧版存储模式时也可能需要写入权限。
- **缩放：** 双指缩放（1–5×）与平移；单指手势被取消，不连带跳转。双指短触或右上胶囊“1,8×”重置；换视频亦重置。缩放改 `PlayerView` 大小（非 View scale，SurfaceView 不一定跟），其内仍适用画面比例（适应/填充/拉伸）。锁定无缩放。
- **按键**（平板键盘、Chromebook、电视遥控）：空格/K 播放，←/→ 与 J/L ± 跳转，↑/↓ 音量，F 显隐控件，M 静音，`,`/`.` 逐帧。焦点在按钮上（遥控导航）时方向与空格仍导航；Ctrl/Alt/Meta 全禁。锁定无键。

设备测试：`../../e2e/video-seek.sh`（`--write`）；预览图与缩放需手测（无无障碍节点，`adb input` 不能双指）。

<sub>[About me](https://beko2210.github.io/ordo/en/about.html)</sub>
