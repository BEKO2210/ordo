<sub>[Deutsch](../VIDEO-NETWORK.md) · [English](../en/VIDEO-NETWORK.md) · [简体中文](../zh-CN/VIDEO-NETWORK.md) · [繁體中文](../zh-TW/VIDEO-NETWORK.md)</sub>

# Ordo Video：网络片源与电视播放

更新日期：19.11.2026。描述代码（`viewer/video/network/`、`viewer/video/cast/`），不是设备测试。补充 `VIDEO-PLAYER.md`（阶段 1）与 `AUDIO-PLAYER.md`（音乐投屏；此处复用同一 Cast 栈）。

## 通过 SMB、SFTP、WebDAV、FTP 播放大文件

- **按来源的缓冲**（`VideoBuffering`，在 `VideoBufferingTest` 中测试）：由播放队列的第一条视频决定（schema 为 `smb`、`sftp`、`ftp`、`ftps`、`ftpes`、`dav`、`davs`）。本地仍用 Media3 默认值（50 s，1 s 后开始）。网络：至少 60 s，最多 180 s，2.5 s 后开始，卡顿后 5 s 才继续（减少断续），另有 30 s 回退缓冲：往回跳 10 s 不会重新读取。在已缓冲范围内向前跳，Media3 从缓冲区提供（`seekInsideBuffer`）。字节上限仍是 Media3 默认，以免内存小的设备吃亏。
- **预读**（`ReadAheadDataSource`，在 `ReadAheadDataSourceTest` 中测试）：Media3 的提取器小块读取；没有缓冲时每一块都要往返服务器。网络源时 Ordo 一次最多读 512 KiB（128 KiB 起即可继续），并统计字节用于显示速度。
- **重试**（`ServerRetryPolicy`）：12 次尝试，间隔递增（1、2、3、4 s，此后各 5 s），约一分钟后再显示错误。短暂的 WLAN 中断会变成缓冲。
- **缓冲时的胶囊条**：700 ms 后才出现（避免闪烁），位于中部按钮下方，文案为「正在加载… 42 % · 3,1 MB/s」（百分数 = 继续播放前所需的缓冲储备）；加载失败后为「连接已中断。正在重新连接…」，TalkBack 只播报一次。仅用于网络源。
- **错误**：网络片的输入/输出错误显示「无法连接服务器。网络恢复后，Ordo 会立即重试。」（文件缺失：「此视频已不在服务器上。」）。Ordo 每 10 s 重试（最多 30 次），Android 上报有网时立即重试；`prepare()` 在同一位置继续。
- **媒体库中的「网络」**（`VideoNetworkLibrary`）：仅当存在指向服务器文件夹的书签时才显示「网络」标签（通过书签选择加入，无新设置）。首次点击才读取文件夹及一层子文件夹（最多 2000 个视频），无响应的服务器会跳过；结果在进程内缓存 5 分钟。无缩略图和时长（那意味着要读每个文件），长按也没有「视频信息」。点击播放该视频，同文件夹内其他视频（按名称）组成队列。

## 投屏到 Chromecast 与 Google TV

- **操作**：播放器顶栏的电视按钮（**在电视上播放**），与音乐相同的面板（`CastChooserSheet` 配 `Controller`/`Host`；音乐仍用 `CastManager`），有单独的隐私说明，没有音效提示。无画面的扬声器会被拒绝。
- **格式**（`VideoCastFormats.contentType`，已测试）：MP4/M4V/MOV 为 `video/mp4`，WebM，MKV（`video/x-matroska`）。其余（AVI、WMV、FLV、MPEG、TS、3GP）在连接前提示「电视无法播放 AVI 视频。支持 MP4、WebM 和 MKV。」若电视仍拒绝（编解码器），遥控器上显示「电视无法播放此视频。请尝试其他格式，或在本机观看。」
- **流程**（`VideoCastSession`）：连接、设备认证与设备固定与音乐相同（`CastClient`、同一 `cast_device_pins`），然后使用 Google 默认媒体接收器（Ordo 自有接收器面向音乐）。`CastFileServer.serveAll` 以各自随机路径提供影片和字幕，仅对电视 IP，`Range` 与 CORS。LOAD（`VideoCastProtocol`，已测试）带 `MovieMediaMetadata`，起始时间 = 手机上的位置，自动播放与手机一致。
- **字幕**：影片旁的 SRT/VTT（`Film.srt`、`Film.de.srt`、`Film.ger.forced.srt` …），设备语言优先，最多 8 条、每条 4 MiB。发送时 SRT 转为 WebVTT（逗号改点、小时两位数、去掉位置与 ASS 标签如 `{\an8}`），字符集与播放器一致（`TextCharset`：BOM、UTF-8，否则按文件语言选代码页）。第一条轨道默认开启。
- **遥控器**：影片在电视上播放时，一层界面盖住播放器（TalkBack 只读它）：设备、标题、状态、带 `PlayerSeekSlider` 的时间（点按跳转，否则先按住再拖）、−/+ 跳跃（幅度与符号同播放器）、播放/暂停、20 级音量调节（无滑块）及「音量 40 %」，音量键同样有效，以及 **在这部手机上观看**。横屏可滚动。
- **交接**：手机 → 电视在当前位置，手机暂停。电视 → 手机在电视位置，暂停，并保存位置供继续观看。电视播完，Ordo 关闭那端的应用，手机显示片尾（「再看一遍」）。连接期间手机已暂停，以保证位置一致。连接失败（格式、设备不可达、取消）时，若之前在播，手机在同一位置继续，并给出原因与「视频将在本机继续播放。」凡涉及网络或第三方提供方（`content://` 文件名、格式检查、连接、关闭）都不在主线程运行。连接断开：「与 X 的连接已断开。视频已在本机暂停。」关闭播放器也会结束电视上的播放（没有播放器就无法控制）。WLAN 与 Wake-Lock 与音乐相同。

## 各 AI 负责的部分

codex：审阅一轮（7 条发现，落实 6 条；未改：`CastFileServer.close()` 不会自行关闭进行中的连接，音乐代码保持不变）、`VideoCastFormats`（SRT→WebVTT、字符集、片旁字幕、Content-Type）及 `VideoBuffering`（缓冲选择、停顿、百分比、速度）和对应测试。Claude：其余全部，并核对 codex 的部分。

## 待办 / 需人工

`../../e2e/video-network.sh`（`--write`）检查按钮与面板；配合 `CAST_TV=<Name>` 与 `E2E_ALLOW_VOLUME=1`（电视会大声播放）还可测遥控器、暂停、音量与回传；仅 `CAST_TV` 时显示「SKIP casting」。需人工（测试环境无 SMB/SFTP 服务器）：经 SMB/SFTP 播放大片（胶囊条、回跳不重新加载、关开 WLAN）、**网络**标签、电视字幕、HEVC MKV 投到带 Google TV 的 Chromecast。未实现：投屏时切换字幕、电视上播放队列中的下一部、网络视频的缩略图。

<sub>[About me](https://beko2210.github.io/ordo/en/about.html)</sub>
