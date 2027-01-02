<sub>[Deutsch](../VIDEO-PLAYER.md) · [English](../en/VIDEO-PLAYER.md) · [简体中文](../zh-CN/VIDEO-PLAYER.md) · [繁體中文](../zh-TW/VIDEO-PLAYER.md)</sub>

# Ordo 的影片播放器 – 階段 1

截至 19.11.2026。這份說明描述的是程式碼，不是實機測試。計畫與來源：
`ordo-team/VIDEO-PLAN.md`（第 3、4 節，階段 1）。

## 開啟

圖示、分類和選取選單都將 `.webm` 視為影片。Ordo 只在開啟本機 WebM 檔案時才在背景檢查媒體軌。若全部都是音軌，檔案會在 Ordo Music 中開啟。若有影像軌或無法確定，則仍由 Ordo Video 開啟。輕觸**更多 › 播放**時，若選取的影片全都只有音軌，Ordo Music 會播放整份清單，否則由 Ordo Video 播放。將 WebM 與 MP3 等音樂檔案一起選取時，選單不會顯示「播放」。

從檔案清單點一部影片（`MimeType.isVideo`）會開啟 `viewer/video/VideoPlayerActivity`。播放佇列是
同一資料夾裡、依可見順序排列的影片，從被輕觸的那部開始；超過 1000 部時，取它周圍的一個視窗
（`audioQueue`，和音樂播放器一樣）。佇列不放進 Intent：`AudioQueueRequests` 把它留在處理程序裡，Intent
只帶一個 token（和音樂用同一個類別，沒有再抽成共用：差異比較小）。token 一直有效，
直到播放器關閉，這樣重建的 Activity 還找得到它；處理程序結束後，只留下
實例狀態裡的那部影片。捷徑（`OpenFileLaunchActivity`）會開一個只含這一部影片的播放佇列；
如果在「用其他應用程式開啟」裡勾選了影片，則開啟那個應用程式（#629）。

在 Android 8 以上版本中，捷徑會授予所選應用程式讀取權限。舊捷徑在 Android 更新前仍會像 Android 7 一樣在 Ordo 中開啟。 處理程序結束後，選取的影片中只保留目前的影片，此時「全部重複播放」只會重複播放這部影片。已儲存的播放清單不受影響。

在**開啟方式**裡也可以選擇 Ordo 內建的檢視器。Ordo 會記住檔案提供者的完整 URI，允許在 120 秒內用相同的位址返回一次。保險庫和 `Android/media` 中的檔案除外。對於壓縮檔內的檔案，Ordo 會開啟 `FileJobService.open` 建立的唯讀副本。

這個 Activity 對 `video/*` 是匯出的。其他應用程式播它時，只能是帶讀取授權的 `content://` URI，絕不會是
Ordo 自己的 Provider；`file://` 和路徑 extra 會被拒絕（提示後關閉）。一部 `content://` 影片開始時
用 URI 的最後一段當標題；真正的檔名由 Ordo 事後在背景向那個外部應用程式查詢
（絕不在主執行緒，先保住正在播的影片，再結束畫面），並寫進 `MediaItem`，因此會出現在
標題列、影片資訊、通知和播放佇列。

## 播放

Activity 自己持有 `ExoPlayer`（階段 1 沒有服務）和一條 `MediaSession`，ID 是 `video.<UUID>`（同一處理程序裡的
音樂 session 用預設 ID；兩個播放器畫面在切換時可能重疊）：
媒體鍵和 `dumpsys media_session`。控制器可以播放和跳至，但不能塞進自己的項目
（`onAddMediaItems` 會失敗），否則下面的開始規則就沒了。音訊焦點由
ExoPlayer 接管（`setAudioAttributes(…, true)`，內容類型為電影），拔下耳機就暫停
（`setHandleAudioBecomingNoisy`），`WAKE_MODE_NETWORK` 和音樂一樣。讀取走 `PathDataSource`：本機
儲存空間、SD 卡、SMB、SFTP、WebDAV、FTP；`content://` 走 Media3。`onStop` 會存下位置並暫停
（「僅聲音」除外，見階段 3）。

`PlayerView` 用 `surface_view`，不用 Media3 的控制列（`use_controller="false"`）：Media3 的 `DefaultTimeBar` 一輕觸就跳，
會打破自家的規則。旋轉和尺寸變化不會重建 Activity
（`configChanges`）。手機上（最小寬度低於 600 dp）方向跟隨影片（寬的用 `sensorLandscape`，
高的用 `sensorPortrait`），直到按下「旋轉螢幕」；平板沒有這個
按鈕。

## 操作

在**更多 › 聲音 › 音量超過 100%** 中，輕觸 **− 調低** 或 **+ 調高**，在 100% 到 200% 之間
以 10 個百分點為單位調整。輕觸**設為 100%** 即可還原。**也套用至接下來的影片**只對目前的佇列生效。
音樂和影片共用內建喇叭的增益，可以直接滑動到 100% 以上。
使用[其他輸出裝置](AUDIO-PLAYER.md)時，須先在**聲音**中調高增益，使用耳機時還須確認提示。
滑到 100% 以下後，不抬起手指往回滑即可還原起始值。切換輸出裝置會結束手勢，此時放開手指也不會解除靜音。

- 上方是返回、檔名、「在電視上播放」、字幕和 ⋮。⋮ 開啟「更多」面板（`VideoMoreSheet`）：聲音卡片和
  音樂播放器一樣，依「畫面和聲音」（聲音、音軌、字幕、調整畫面、畫質增強及開關、
  訊號路徑）、「播放」（播放速度、章節、逐畫格播放、A-B 循環、睡眠定時器、子母畫面）和「檔案」分組
  （儲存目前畫格、影片資訊、「用其他應用程式開啟」、自己的檔案才有「刪除」，問題和
  檔案清單一樣：移至資源回收筒或永久刪除）；寬面板（平板）上卡片排成兩
  欄（`MasonryLayout`，每張卡片至少 320 dp）。沒有的功能（沒有章節、沒有子母畫面、保險庫影片）
  那裡也不出現。播放器的所有面板都用同一個骨架 `KlangSheet`（拖曳把手、帶強調色符號的標題列
  和關閉、卡片、等寬的選擇按鈕排成均衡的列、沒有動作時不播放視窗動畫）；
  速度和睡眠定時器使用音樂聲音面板的圖（流動的音軌、月弧）。中間是 −10 秒 · 播放／暫停 · +10 秒。下方是時間（輕觸可切到剩餘時間）· `PlayerSeekSlider`
  （輕觸會跳到該處，滑動不會；按住 150 ms 不動才抓來拖）· 總長度，再下面是速度、畫面比例、鎖定、旋轉螢幕（手機）、上一部和
  下一部影片。
- 尺寸沿用音樂播放器的尺寸（`audio_player_*`），平板上本來就會變大（播放 88 dp，其餘
  56–64 dp）；每個按鈕至少 48 × 48 dp。為此不需要單獨的 `layout-sw600dp` 檔。
- 影片在播時，控制列 4 秒後淡出；暫停、出錯或開啟 TalkBack 時保持顯示。
  系統列跟著它一起出現和消失（沉浸式，`BEHAVIOR_DEFAULT`：Android 12 起，系統列隱藏時
  返回手勢第一次滑動就會生效；以前的 `BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE` 要滑兩次，
  在 Pixel 11 Pro XL、Android 16 上測得，19.11.2026）。
- 輕觸畫面會顯示或隱藏控制列（延遲 300 ms，也就是雙擊的時間窗）。左側 28%
  條帶雙擊倒退 10 秒，右側快轉 10 秒，之後每次快速再點多 10 秒（顯示「+20 秒」）；
  中間是播放／暫停（mpv-android 的分區）。由右至左版面會像滑桿一樣對調左右。
- 面板裡的速度用標籤按鈕 0.5 · 0.75 · 1 · 1.25 · 1.5 · 2 · 2.5 · 3，音調不變。畫面比例依序循環：適應 → 填充 →
  拉伸，短暫顯示，並作為按鈕狀態朗讀出來。
- 鎖定：除了「長按解鎖」全部消失；按住 600 ms 解鎖，TalkBack 用
  雙擊解鎖（動作「解鎖」）。鎖定時輕觸不會跳至。
- 錯誤：平靜的訊息說明原因（格式、已損壞、無法讀取，其他則為一般錯誤，依 Media3 錯誤碼），以及
  「用其他應用程式開啟」；中間的按鈕（−10 秒、播放、+10 秒）會暫時讓到一旁，才不會
  蓋住那個按鈕。上一個／下一個會改試下一部影片。
- 標題是不含副檔名的檔名，和媒體庫一樣。
- **播放結束時**（擁有者的要求，19.11.2026）：預設不會自動播下一部。畫面停在
  最後一格（`pauseAtEndOfMediaItems`），中央是「再看一遍」，若有下一部則還有「下一個
  影片」；中間的按鈕讓到一旁。控制列上的上一個／下一個仍可手動使用。
- **重複播放按鈕**（`VideoRepeatMode`，在 `VideoFormatsTest` 測試）：播完後停止（`repeat`，變暗）→
  重複播放此影片（`repeat_one`）→ 自動播放下一個（`playlist_play`，把資料夾播完）→ 回到開頭。
  對所有影片記住（SharedPreferences `video_settings`），TalkBack 有狀態，並以名稱短暫提示。
  重複播放一部影片時，即使它播到結尾，播放位置也絕不會被當成「看完」而清掉。
  對播放清單和多部選取的影片（#633），按鈕依序是：重複播放已關閉 → 全部重複播放 → 重複播放此影片；
  影片會一部接一部播完，設定維持不變。
- **裝置播不了的格式：** 解碼器無法啟動時，Media3 常常只報 “Unexpected runtime
  error”（W90、Unisoc、Android 16、HEVC 10-Bit，19.11.2026）。因此訊息會讀原因鏈
  （`DecoderInitializationException`、`MediaCodecDecoderException`、`MediaCodec.CodecException`）和視訊軌
  （MIME 類型、RFC 6381 codecs、位元深度），並明確說「此裝置無法播放該影片格式（HEVC 10 位元）。」，同時提供「用其他應用程式開啟」。
- **沒有解碼器的音軌**（W90 上的 AC3 當時是靜音）：`onTracksChanged` 看到一條已選或唯一的
  音軌，而裝置無法解碼；此時上方平靜顯示 6 秒「此裝置不支援 Dolby Digital (AC3) 音軌。」（AC3、E-AC3、DTS、TrueHD、AC-4 都帶名稱）。若另有可播放的
  音軌，就改選它，提示也會這麼說。影片繼續播。自從下面的 FFmpeg 音訊之後，Ordo
  自己解碼 AC3、E-AC3、DTS 和 TrueHD；提示仍留給 AC-4，以及裝置和 FFmpeg
  都不會的其他格式。
- **滑動手勢**（階段 4 提前做了，`VideoGestures`，在 `VideoGesturesTest` 測試）：滑動要超過
  2 倍 touch slop 才開始，而且只沿一條清楚的軸（|dy| > 2·|dx|，或反過來）。左側垂直：只調
  這個視窗的亮度（`screenBrightness`，不需要權限，最低 1%，在 `onStop` 恢復為系統亮度）；
  右側垂直：用 `setStreamVolume` 調媒體音量，不帶出系統滑桿（固定音量時不調）；高度的 60%
  對應 0–100%，0% 和 100% 有觸覺回饋。水平：預覽「12:40 · +0:30」，全寬 = 2:30
  （mpv-android），不超過影片長度，鬆手才跳；在開頭附近往回滑會取消。
  按住 400 ms 不動：直到鬆開都是 2 倍，然後恢復先前的速度。每個數值都顯示在提示膠囊裡。和
  雙擊一樣，它們絕不從系統手勢區或上方 5% 條帶開始；鎖定時以及開啟 TalkBack 時
  沒有這些手勢。還不能個別關閉（計畫 P4 目標 9）。

**手勢與系統導覽：** 沒有 `setSystemGestureExclusionRects`。`VideoControls.isInGestureArea` 會丟掉每一個
從 `systemGestures`／`mandatorySystemGestures` 的左、右或下方開始，或從
max(狀態列, 高度的 5%) 以上開始的觸控：它絕不算雙擊，在那裡輕觸只會把控制列
顯示或隱藏。下方控制列位於 `navigationBars` inset 再加 8 dp 之上。

**TalkBack：** 每個按鈕都有說明，播放／暫停會切換說明，速度、畫面比例和鎖定有
狀態，滑桿會念「x／y」。畫面有動作「後退 10 秒／快轉 10 秒」和「顯示控制元件」。

**動作：** 淡入淡出和提示只在 `Motion.any` 時做，否則立刻完成。

## 從上次的位置繼續

在 Ordo 中重新命名或移動影片或其所在的資料夾時，播放進度、已看標記、字幕和畫面設定以及播放清單中的項目都會保留。從垃圾桶還原影片後，也可以從上次的位置繼續觀看。副本會從頭播放。

`VideoResumeStore`（自己的 SharedPreferences `video_resume`）：鍵是路徑 + 大小 + 修改時間，值是位置和
儲存時間。最多 300 筆，最舊的會被丟掉；少於 10 秒、超過 95%，或剩餘少於 10 秒時，
該筆會刪除。「繼續觀看」讀取時會用 MediaStore 的長度再檢查一次同一條規則（絕不會
出現「剩餘 0:01」）。
播放中每 5 秒寫一次，`onStop` 時以及切到下一部影片時也寫；其他應用程式的 `content://`
絕不記住。開啟時出現膠囊「從 0:41 繼續播放」（播放最多 5 秒內；暫停時一直留著）；輕觸就跳到那裡，
否則影片從頭開始。在 `VideoResumeStoreTest`（鍵、上限、95% 規則）和
`VideoControlsTest`（輕觸分區、手勢邊緣）測試。

## Ordo Video（獨立的應用程式圖示）

和 Ordo Music 一樣：`BuiltInApp.VIDEO` 搭配 `launcher.VideoAlias`（藍色，手寫）和七種顏色，來自
`utils/launcher-icon-colors.py`；資訊清單裡所有別名都關閉，只有設定 › 內建應用程式
底下的開關會啟用它們。圖示：Material Symbols `play_circle`（填滿，縮放 0.62，和音樂的音符一樣，由 codex
選定），放在同一塊色面上，同時作為單色圖層。`VideoLauncherActivity` 跑在自己的工作裡
（`taskAffinity` `me.zhanghai.android.files.video`，`documentLaunchMode=intoExisting`）；播放器留在這個工作中。

媒體庫：上方是「繼續觀看」（`VideoResumeStore` 記住的位置，最近看的在前，最多 20 筆，
橫向卡片列，帶進度條和「剩餘 0:41」），下面是 MediaStore 的「所有影片」（所有
儲存空間，只有還在的檔案，隱藏檔只在「顯示隱藏檔案」時出現），最新的在前，網格為
16:9 預覽，時長在角落；沒有預覽（檔案損壞）時，中央放一個安靜的影片圖示。相機檔名與其他明顯由機器產生的標題（`VID_`、`PXL_`、`IMG_`、`MVIMG_`、Samsung 的 `JJJJMMTT_hhmmss`、
`lv_<數字>_<yyyyMMddHHmmss>`、`grok_video_…`、Screenrecorder、WhatsApp Video / `VID-…-WA…`）改以時間顯示，例如
「18. Nov. · 14:19」，用裝置的語言——名稱裡有時間戳就用名稱，否則用檔案時間；人能手打的標題維持原樣。
TalkBack 另外念出真正的檔名。清單上下各 55 dp 柔和淡出，和音樂媒體庫一樣。一排標籤依資料夾篩選（與檔案清單一樣依名稱自然排序，不受影片排序影響；至少兩個
資料夾才顯示）。欄：大約每欄 180 dp，至少兩欄；600 dp 起和
音樂媒體庫的內容一樣寬（`musicContentWidthDp`）。預覽由平台產生（Android 10 起 `ContentResolver.loadThumbnail`，
更早則 `ThumbnailUtils.createVideoThumbnail`），放進記憶體快取。沒有儲存空間存取權限時，和音樂一樣
以按鈕提出相同的請求；沒有影片時是一句平靜的提示。輕觸一下，就用該影片的資料夾（依
名稱排序）當播放佇列來播；從「繼續觀看」進來時，播放器直接跳到該位置（`EXTRA_RESUME`，只有
和 Ordo 的 token 一起才有效）。不含 Android 的邏輯在 `VideoLibrary`，於 `VideoLibraryTest` 測試。

## 劇集、已觀看、搜尋、選擇（媒體庫 Pro）

**更多**先顯示資料庫操作，包括排序、清單與格狀預覽卡片以及**僅未觀看**開關。播放清單另有相應的管理操作。**外觀**提供顏色與圖示，**Ordo Video** 提供設定與**開啟 Ordo**。選取影片時仍顯示選取操作列。

- **劇集：** `library/VideoEpisodes` 從檔名和資料夾名讀集數：`S01E02`／`s2e10`／`S01.E03`、`1x02`
  （不是 `1920x1080`，也不是 `10x264`）、「Folge 3」、「Episode 9」、「Ep. 4」、「E03」、「Teil 2」（名稱或資料夾裡有「Staffel 2」／「Season 2」／
  「S2」）、粉絲字幕動漫「[Gruppe] Name - 03」（至少兩位數字，不是像
  720 這樣的解析度）。季資料夾「Staffel 1」、「Season_02」、「S3」；「Specials」／「OVA」是第 0 季。編號前沒有劇名時，
  用資料夾（季資料夾的上一層）。一部劇至少要有兩集。以 56 個名稱在
  `VideoEpisodesTest` 測試（由 GitHub Copilot 建置，規則經 agy/Gemini 檢查後收緊）。
- **書架**（`library/VideoShelves`，在 `VideoShelvesTest` 測試）：繼續觀看、劇集（卡片 → 自己的頁面，
  含季和集）、電影（超過 40 分鐘、不屬於任何劇集）、最近新增（30 天，最多 20 筆），然後
  是資料夾標籤和所有影片。一集播放時用它所屬的季當播放佇列：開了「自動播放下一個」
  就會把該季播完。一部劇最近看的那集若已看完，「繼續觀看」會改提供下一集
  （「接下來 · S1 E3」），除非這部劇已有某一集記住了播放位置。
- **已觀看**（`library/VideoWatchedStore`，SharedPreferences `video_watched`，鍵是路徑 + 大小）：播放器
  在 95% 或剩餘少於 10 秒時標記（「不記住播放位置」時不標，重複播放一部
  影片時也不標），也可以從選擇裡手動標。每張卡片顯示自己的進度，看過的是滿條，從未
  開始的是強調色的一個點；「更多」 › 「僅未觀看」可篩選。比
  已觀看標記更舊的播放位置會從「繼續觀看」拿掉。
- **搜尋**（放大鏡）：每個詞都必須出現在標題、資料夾名或劇名裡，不分大小寫，也不管重音
  （「lowenzahn」找得到「Löwenzahn」）。
- **選擇：** 長按開始選（TalkBack 動作「選擇」），之後每次輕觸都是選取。上方：播放（把
  選擇當成播放佇列）、分享、移至資源回收筒（會再確認；資源回收筒關閉，或某部選中的
  影片放不進去時：改為「刪除」並
  提示）、標記為已觀看／未觀看、移至保險庫（確認方式和檔案清單一樣）、影片資訊（只有
  一部時）和「在資料夾中顯示」（只有一部時；在上層資料夾開啟檔案清單，捲到該檔並選取）。返回
  會先結束選擇，然後結束搜尋，然後離開劇集頁。

## 新設計

僅當「設定 › 外觀 › 外觀設計」選為「全新」時啟用（`Settings.isNewDesign`）；經典設計維持原樣。`…Look.kt` 檔案只負責裝扮現有檢視：兩種設計的
ID、手勢和設定相同。

- **媒體庫**（`library/VideoLibraryLook`）：最近看過一部分的影片鋪滿頂端，帶有名稱、進度、「繼續觀看」和「影片資訊」。如果裝置無法給出它的畫面，
  則換成下一部有畫面的影片；若都沒有畫面，則顯示由名稱產生的封面。資料夾標籤固定在標題下方、同一條列同一底色上，下方有柔和淡出，只有影片隨捲動離開。橫向標籤在螢幕邊緣淡出（`EdgeFadeHorizontalScrollView` / `fadeEnds`），不會從第一枚和最後一枚膠囊中間切斷。視窗高度低於 480 dp 時標籤隨頁面捲動，並在列前淡出而非硬切。清單為列預留的空間隨標籤列增高（列缺失或大字體時也一樣）。其下是「其他看過一部分的」和各個分欄；帶箭頭的標題會開啟整個分欄。每張卡片只顯示一個時間：長度，或開始觀看後的剩餘時間。
- **播放器**（`VideoPlayerLook`）：上一個、−10、暫停、+10 和下一個位於畫面上，下方是帶時間的進度列（右側為剩餘時間，點按顯示總長度）和工具。
  圖示下方的名稱沿同一基線排列，整列的字級由最長的名稱決定。直向時它們緊貼在影片下方。章節顯示為進度列上的缺口。只有邊緣變暗，影片本身不變暗。
- **面板**（`VideoSheetLook`）：「更多」是圖磚網格。聲音面板不使用專業術語，開關就放在它所控制的等化器旁邊。
- **顏色**：每個畫面只有一種強調色（您選擇的顏色，否則為橘色），用於進度、開關和勾選；其餘皆為中性色。即使影片是白色，白色文字也維持 4.5:1
  的對比（`VideoLookTest`）。

## 保險庫影片

保險庫裡的影片（保險庫已解鎖）用 Ordo 的播放器開啟，播放佇列是保險庫裡的影片。
`vault/VaultVideos` 透過 Tink 的 `newSeekableDecryptingChannel`（`VaultStore.openSeekable`）以 Media3
`DataSource` 串流：在記憶體裡分段解密，儲存空間上不留明文（圖片、PDF 和
其他檔案也同樣經 `vault/VaultProvider` 讀取）。播放器只能讀已解鎖的保險庫放行的
項目；鎖定（包括在背景 2 分鐘後）和處理程序結束都會收回放行。保險庫影片
沒有記住的播放位置、沒有已觀看標記、沒有預覽，也絕不會出現在媒體庫（MediaStore 看不到
保險庫）；此時播放器畫面是 `FLAG_SECURE`（不能截圖，「最近任務」裡的預覽是空的），
沒有「用其他應用程式開啟」。離開播放器時它會自己關閉（和保險庫鎖定一樣）；因此保險庫影片絕不會啟動背景聲音、
通知或子母畫面。檔名不會離開保險庫：媒體項目
的 ID 是 `ordo-vault:///<id>`，標題是「保險庫影片」，沒有封面，格式只以 MIME 類型表示；MediaSession、
鎖定畫面、通知監聽器和藍牙只看得到這些（測試 `VaultVideosTest`）。
Ordo 在移入前為影片記住的內容（播放位置、已觀看標記、字幕與畫面選擇）會加密後一起存入保險庫，影片還原到原位置時也一起恢復。
如果影片正在播放（例如只在背景播放聲音），就播放下一部；沒有下一部時播放器會關閉。

將影片移入保險庫時，Ordo 會從開啟的播放佇列中移除該影片。即使之前在 Ordo 中改過名，或正在使用子母畫面或投放到電視，也同樣適用。如果原路徑已由其他檔案使用，將檔案移入保險庫時，Ordo 會同時檢查原路徑和影片的新名稱。

如果你將外掛字幕檔移入保險庫或永久刪除，Ordo 會停止在目前的影片中顯示該字幕，並清除已儲存的選擇。影片的字幕延遲設定會保留。

## 實機測試

`e2e/video-player.sh`（`--write`）用 `ffmpeg` 的片段檢查計畫的目標 1–7 和 9；
`e2e/no-midword-breaks.sh` 會走播放器、鎖定和速度面板。耳機和音訊焦點
（目標 8）以及 TalkBack（目標 10）要手動檢查。

## 顏色

Ordo Music 和 Ordo Video 的所有畫面（播放器、媒體庫、標籤編輯器、聲音面板、它們的設定頁）
都從主題取強調色（強調色 overlay 的 `colorPrimary`／`colorOnPrimary`，對比由
`accent_colors.xml` 的淺色和深色定死）；那裡沒有寫死的強調色。兩個應用程式各自在
設定裡有自己的「顏色」：「與 Ordo 相同」（預設；跟隨 Ordo 的強調色，若已開啟，也跟隨
桌布的顏色），或 Ordo 十二個強調色之一（`AccentPreference`，作為 `AppAccentPreference`，
「與 Ordo 相同」排在最前），或從 Android 12 起的自訂顏色（`CustomAccentPreference`，下面一行「自訂顏色」：
來自 Combo Studio 的色彩組合，或一個十六進位色碼）。即使開啟了桌布配色，自訂選擇仍然有效，
因為那是明確指定的。
`CustomThemeHelper` 為每個 Activity 套上 overlay（`AppAccentActivity`），變更會立刻重建該應用程式
已開啟的畫面。解析（應用程式的選擇 → 生效的強調色）在 `AppAccentTest` 測試。刻意不
跟著改色的：音樂播放器的封面顏色（開關「取自封面的顏色」）、佔位封面、影片上
中性的遮罩和膠囊（黑／灰底、白字）。兩個應用程式都可以從媒體庫的「更多 › 設定」開啟設定，Ordo Music 也可以從側邊選單開啟。

## Ordo Video 的設定

從媒體庫的「更多 › 設定」進入（`settings_video.xml`，值在 `Settings.kt`，意義在 `VideoPrefs`，於
`VideoPrefsTest` 測試）。只有清單和開關，沒有滑桿；每一行都寫出自己的值。

- **外觀：** 顏色（見上）。
- **播放：** 播放結束時（和重複播放按鈕是同一項設定）、繼續播放（以膠囊詢問／始終
  自動繼續／從不）、預設速度（0.5–3×）、雙擊跳至（5／10／15／30 秒；也用於 ± 按鈕
  的圖示和 TalkBack 文字；15 秒用簡單的箭頭圖示，因為 Material Symbols 沒有 replay_15）、
  啟動時的畫面比例（適應／填充／拉伸，和按鈕一樣）、螢幕方向（跟隨影片／跟隨系統／一律
  橫向，僅手機）、保持螢幕常亮。
- **手勢：** 滑動調節亮度、滑動調節音量、滑動調節進度、雙擊跳至（關閉時：輕觸只顯示或
  隱藏控制列，沒有 300 ms 等待）和長按加速播放各一個開關；長按時的速度（1.5／2／3×）；記住
  亮度（下一部影片以及返回時，沿用上次滑動設定的亮度）。
- **聲音：** 經 `TrackSelectionParameters` 的偏好音訊語言（裝置語言、原聲 = 主音軌、德語、
  英語）。
- **字幕：** 偏好的字幕語言（裝置語言、德語、英語）、自動顯示字幕。
- **媒體庫：** 排序方式（最新／名稱／大小／長度）、檢視（網格／清單，預覽在左側）、
  顯示「繼續觀看」、易讀的相機檔名、隱藏的資料夾（從所有含影片的資料夾裡選，並顯示數量）。
- **隱私：** 清除「繼續觀看」（會再確認）、不記住播放位置（這樣也不會提供
  繼續播放）。

## 影片資訊

播放器裡的 ⋮ › 「影片資訊」，以及媒體庫選擇裡的「影片資訊」（長按一部影片）開啟的是面板，而不是技術性的
檔案屬性：標題（以及真正的檔名）、長度、帶畫格率的解析度（「1920 × 1080 · 30 fps」）、HDR、
用文字寫的影片編碼（H.264、HEVC 10-Bit、AV1 …）、位元率、音軌（編碼、聲道「5.1」、語言）、字幕、
大小、資料夾、錄製時間（來自檔案，否則用修改日期）。在播放器裡，軌來自正在
播放的內容（任何來源，包括 SMB／SFTP 和 `content://`），在媒體庫裡來自 `MediaExtractor`。長按
一行會複製該值。下方「所有檔案詳情」開啟原有的屬性，給擁有者、權限和
總和檢查碼；那些分頁現在會自行調整（`tabMode="auto"`、較窄的邊界、可以捲動時有柔和的邊緣），
音訊檔也一樣（同一個視窗）。

## 畫面（`viewer/video/picture/`）

決策來源：`ordo-team/QUALITAET-PANEL.md`，想法 1–4。不含 Android 的邏輯在 `PicturePolicy` 和
`SignalPath`，於 `PicturePolicyTest` 測試。

- **配合畫格率**（設定 › 畫面）：關閉／僅在無縫切換時（預設）／始終（螢幕可能會短暫變黑）。「僅在無縫切換時」是 Media3 自己的
  行為（`Surface.setFrameRate` 搭配 `ONLY_IF_SEAMLESS`，畫格率 × 速度）。「始終」關掉 Media3 的策略，並
  從 API 31 起自己呼叫 `setFrameRate(fps, FIXED_SOURCE, CHANGE_FRAME_RATE_ALWAYS)`，用檔案的畫格率（不
  × 速度，否則「按住 2×」每次都會切換螢幕模式）；API 30 上則仍是「僅在無縫切換時」。離開
  播放器、進入子母畫面，以及換了新的表面時，自己設的速率會收回或重新設定
  （`FrameRateMatcher`）。切換時螢幕黑多久，沒有量過。
- **畫質增強**（設定 › 畫面：關閉／均衡（預設）／最強；⋮ › 「畫質增強」用來
  對照）：只在沒有 DRM 的 SDR，而且影片至少放大 1.15 倍顯示時。然後
  `LanczosResample`（Media3，半徑 3）正好放到表面的大小，接著 **一次** 自訂著色器 pass
  （`PictureShader`）：依 libplacebo 去色帶（`pl_shader_deband`），依 AMD FidelityFX CAS 銳化，顆粒和
  TPDF 抖動 ±1 LSB。只有一個 pass，因為 Media3 的 SDR 鏈每個 pass 都存成 8 bit。去色帶認定是平滑
  區域的地方不再銳化（否則 CAS 正好會加強那些階梯邊緣）。數值：均衡 CAS 0.4，一
  步，閾值 3/1000，顆粒 2/1000；最強 CAS 0.8，兩步，閾值 4/1000，顆粒 4/1000；半徑是 16
  個來源像素 × 放大倍率，最高 64。
- **管線：** Media3 只在渲染器重設時建立 OpenGL 鏈，之後就留著
  （`MediaCodecVideoRenderer.onEnabled`）。因此在 `prepare()` 之前就決定（`PictureProbe`、`PicturePolicy.preEngage`）：
  `MediaExtractor` 對本機檔和 `content://` 讀取目前和下一部影片的大小、旋轉、色彩傳輸、設定檔和 PSSH
  （最多 400 ms，每個檔記住）。若第一部是沒有 DRM 的 SDR，而且
  它或下一部會被放大（兩種方向之一），播放器就帶著這條鏈啟動（效果清單是空的，真正的效果
  等軌和表面就緒再跟上）；否則不帶（HDR、Dolby Vision、大影片
  直接從解碼器畫到螢幕）。沒有探測（SMB／SFTP／WebDAV／FTP／壓縮檔、逾時、沒有色彩資訊的 HEVC
  Main 10）、探測錯誤、從一開始就沒有鏈的狀態用 ⋮ 打開，以及播放佇列裡
  稍後第一部會被放大的影片，Ordo 會改放上效果並
  重新準備一次（`stop()` + `prepare()`，位置保留）；下一部沒有增強的 SDR 影片得到空的效果清單；之後的 HDR 或
  DRM 影片會重建畫面（`recreate()`），再次以沒有鏈的方式啟動。暫停時會在
  切換後跳回同一位置，讓靜止畫面顯示新效果。
- **卡頓：** 若 Media3 回報每秒丟棄超過 2 格（且一塊裡至少 10 格），
  這個畫面的增強會關掉，上方出現一次平靜的提示。GPU 扛不住這條鏈
  （錯誤 7000／7001）時，Ordo 到下一次處理程序啟動前不再試。
- **在裝置上量：** `adb shell setprop log.tag.OrdoVideoPicture DEBUG`，重新開啟影片，`adb logcat -s
  OrdoVideoPicture`：每部影片的決定、每格的 GPU 時間（只有開 log 時，經 `glFinish`），以及每 120 格的
  平均和最大。到目前為止 **沒有量過**。
- **訊號路徑**（⋮ › 「訊號路徑」，以及「影片資訊」裡的按鈕）：畫面：解碼器（硬體／軟體、名稱）、格式、
  解析度 輸入 → 輸出（Lanczos，或由螢幕縮放）、HDR 類型以及螢幕是直接顯示還是 Android
  轉成 SDR、畫格率連同螢幕 Hz 和模式、啟用的處理階段或未啟用的原因、丟棄畫格。
  聲音：格式、解碼器（直通時為「無：串流原樣送往裝置」）、聲音處理階段（影片播放器目前只有速度）、輸出裝置（
  API 33 起由 Android 提供，更早則是最可能已連接的那個）、取樣率對照 Android 的輸出取樣率、聲道以及
  是否混縮或使用系統空間音訊。只有什麼都沒改時才顯示「未改動」。每秒更新。
- **畫格節奏**（訊號路徑裡的一行，`FramePacing`，在 `PictureMeasuresTest` 測試）：Media3
  為每格排定的釋放時間間隔（`VideoFrameMetadataListener`，已經對到垂直同步格點）除以
  顯示器的垂直同步時長，取最近 1200 格，跳至、新影片和速度改變時重設。若
  畫格率整除更新率，顯示「24 fps 在 120 Hz：99.9% 均勻（每畫格 5 個垂直同步）」，否則
  「3:2 下拉」，並附上所佔比例，以及長畫格比例對照預期值（3:2 時為 ½）。從 48 格起算。這量的是 Ordo 的排程；面板真正顯示了什麼，由
  `e2e/video-picture.sh` 從 `dumpsys SurfaceFlinger --latency` 讀取。依 `ordo-team/WISSENSCHAFT.md` §1.2.6 的目標：24p 在
  120 Hz 上 99.9% 的畫格正好 5 個垂直同步。來源：developer.android.com/media/optimize/performance/frame-rate（24p 在
  120 Hz 沒有 pulldown）；Chapiro、Atkins、Daly，ACM TOG 2019，doi:10.1145/3338696（抖動取決於亮度）。
  **沒有量過。** 每 240 格的偵錯 log：`pacing fps=… hz=… vsyncs={5=…}`。
- **根據室內光線調整 Gamma**（設定 › 畫面，實驗性，預設關閉；`AmbientGamma`，在
  `PictureMeasuresTest` 測試）：ITU-R BT.2390-12（03/2025），關於非標準環境的章節（BBC 測試，21 人）：
  環境高於 5 cd/m² 時，γ_亮 = γ_ref − 0.076 · log10(L_環境 / 5)，γ_ref = 1.2（依 BT.2100 的系統 gamma）。
  假設，需在裝置上校正：光感測器的 lux → cd/m²，經由反射率 20% 的霧面房間
  （L = E · 0.2 / π）；全日照（100 000 lx）這樣得到 γ 0.96。以 5 秒時間常數平滑，且每秒最多 0.01 gamma（不會
  來回抽動）。在著色器裡當作 luma 上的指數比，像 HLG 的 OOTF：rgb · Y'^(γ/1.2 − 1)，每畫格讀取，不必
  重建管線。只有畫質增強 pass 在跑時才生效；只有播放器可見時感測器才會聽。訊號路徑那一行是「室內光線：1 200 lx → Gamma 1.11（參考值 1.20）」。
- **HDR 顯示**（設定 › 畫面，出廠「自動」，或「關閉（由 Android 轉換）」；`HdrToneMap`、
  `HdrToneMapEffect`，在 `HdrToneMapTest` 測試）：HDR10 和 HLG 若落在不支援這種 HDR 的螢幕上
  （`Display.HdrCapabilities.supportedHdrTypes`），由 Ordo 自己轉成 SDR；HDR 螢幕則
  原樣直接從解碼器得到 HDR。Dolby Vision、DRM 和 FFmpeg 解碼時不做（例如 Tab A8：沒有 HEVC Main 10 的硬體
  解碼器，那時仍由 Android 轉換）。曲線：ITU-R **BT.2408-9 附錄 5** 的 EETF（直到
  該處的 BT.2390-8）：PQ 範圍內 1:1 直到膝點，之上是一條 Hermite 樣條，正好
  結束在螢幕的峰值；作用在 max(R,G,B) 上，色相才保得住；然後 BT.2020 → BT.709
  （BT.2087 矩陣），gamma 2.2。HLG 得到 1000 cd/m² 的 BT.2100 OOTF（系統 gamma 1.2）。目標 = 螢幕峰值亮度
  （`getDesiredMaxLuminance`，100–2000 cd/m²，否則用 BT.2408 § 2.1 的 HDR 參考白 203 cd/m²）。
  來源峰值不是母帶標示，而是量出來的（想法來自 mpv 裡 libplacebo 的峰值偵測，程式
  自己寫）：正式 pass 之前先有一個較小的 pass，分成 128 × 72 塊（每塊的最大光和平均光，取自
  4 × 4 取樣點裡的 2 × 2，四格錯開，使 16 個點都會輪到；1080p 以上只取每隔一
  格），經 PBO 和 fence 非同步讀回（沒有東西在等），1024 階直方圖的 99.9% 值；
  以 20 次測量平滑，平均亮度的 PQ 跳超過 3% 就視為場景切換，新
  場景立刻採用（其間從 1% 起滑動，閾值如同 libplacebo）。這個 pass 不算 `pow`：膝點
  之上的曲線（256 個值，峰值一變就重算）和輸出階（1024 個值）是 R16F 表，誤差低於 0.2%，以及低於
  一個 10-bit 碼（測試）；較大的影片它直接寫成螢幕大小。在 Media3 裡的路徑：Ordo 自己的影片渲染器
  （`AudioRenderersFactory.buildVideoRenderers`，其餘和 Media3 一樣）經 `HdrGraph` 建立影片圖；對
  這種情況它讓輸出保持 HDR（只有那時效果才得到線性 BT.2020 的 RGBA16F，否則 Media3 自己的
  輸入著色器已經用固定曲線轉過），並寫到螢幕表面，但不帶 BT.2020-PQ 色彩空間（如同 Media3 寫到
  編碼器）。表面因此是 SDR，Android 不會再轉第二次；效果為此輸出的
  光值，其 PQ 碼對應想要的 SDR 碼。這條鏈綁在渲染器上：播放佇列裡
  在 HDR pass 和 SDR 之間切換會重建畫面。畫質增強（Lanczos、
  CAS、去色帶）在 HDR 時仍然不跑。訊號路徑：「HDR10 → 由 Ordo 為此螢幕轉換為 SDR：實測峰值
  … 尼特，目標 … 尼特」。GPU 時間一律測量；穩定之後若連續兩秒（各 ≥ 10
  格）平均超過畫格時間的 10%（畫格率 × 速度：24 fps 為 4.2 ms，60 fps 為 1.7 ms；沒有畫格率則 2 ms），
  就由 Android 接手直到處理程序結束。重建後的畫面會顯示一次提示，訊號路徑則是
  「HDR10，由 Android 轉換為 SDR：Ordo 的轉換在此處太慢（每畫格 … 毫秒，上限 … 毫秒）」。對照附錄有兩處偏離，依
  畫面審查小組（21.11.2026，亮部太早飽和）：膝點更低，`KS = 2·maxLum − 1` 而不是 `1.5·maxLum − 0.5`
  （`KNEE_OFFSET` 是 1 不是 0.5；峰值 1083 對到 540 cd/m² 時落在 266 而不是 380 cd/m²，參考白 203
  仍是 1:1），而且樣條以斜率 0.75 結束，不是 0（`END_SLOPE`；1 會讓肩部在第二
  輪審查裡變成 S 形）。算過：400…1000 cd/m² 的灰階楔那時落在 211…249（8 bit），而不是 222…251 並且
  和 248–255 黏在一起；900／950／1000 cd/m² 彼此相差 3–4 個碼值，而不是 0。對所有 ≥ 100 cd/m² 的目標都單調，也從不高過目標
  （起點／終點斜率是割線的 2 倍和 1.5 倍，落在 Fritsch-Carlson 圓內；測試）。
  **21.11.2026 在 Tab S9 Ultra 上量過**（Adreno 740、Android 16；這塊螢幕能顯示 HDR，因此在開發者版本裡
  輸出成 SDR，目標 540 cd/m² 來自 `getDesiredMaxLuminance`），測試片段為 HDR10／HLG 1920 × 1080 和 HDR10 3840 × 2160
  （產生器見 PR）：每格 GPU 時間（`EXT_disjoint_timer_query`，每秒平均）1080p 為 0.74–1.07 ms（峰值
  1.6 ms），4K 為 1.9–2.7 ms。當時固定的 2 ms 上限讓 4K 退回（log “HDR to SDR off: 2.18 ms”，重建
  且不帶 pass）；改用畫格時間上限後，4K24（4.2 ms）留在 pass 上，4K60（1.7 ms）會退回。這個 pass 受記憶體限制（RGBA16F 讀和寫；
  亮、不好壓縮的畫面更貴）。量到的峰值：夜景 191（應為 180），日景 1 054（應為 1 000；
  邊緣上壓縮的過衝），4 秒處的場景切換立刻認出，200→1000 的穩定上升沒有
  切換（每秒 282 → 441 → 639 → 851 cd/m²）。日景截圖（8 bit）：203 cd/m² 的白是 165（Samsung 166），
  900／950／1000 cd/m² 的條帶是 244／248／252（Samsung 251／253／253），300…1000 cd/m² 的灰階楔是 196、212、220、226、231、237、
  244、252（Samsung 188 … 251、255）；HLG 和 PQ 一樣亮（Samsung 自己的 HLG 播放：白是 138）。畫面審查小組
  （codex、Gemini、Copilot、Cursor）第 2 輪（斜率仍是 1）：四位都說「Ordo 更好」，尤其是亮部和 HLG。Tab A8：沒有 HEVC Main 10 解碼器，HDR 在那裡
  經 FFmpeg 播放，不走這個 pass。
- **調整畫面**（⋮ › 「調整畫面」，`PictureAdjustSheet`）：亮度、對比度、飽和度、色溫和
  銳度各 −3…+3，用 −／+（48 dp，沒有滑桿），即時生效。全部在 `PictureShader` 的 **同一個** pass 裡：一個
  4×4 色彩矩陣（`PictureAdjust.colorMatrix`，在 `PictureAdjustTest` 測試；順序是色溫 → 圍繞 Rec. 709 luma 的飽和度 →
  圍繞 0.5 的對比度 → 亮度；每步 ±0.03／×0.08／×0.15／R·B ±3%），放在
  室內光線 gamma 之後、顆粒和抖動之前；銳度 + 每步給 CAS 加 0.2，銳度 − 最多混 60% 的
  3×3 平均。數值由 GL 執行緒每畫格讀取（`PictureLive`），不必重建管線。鏈
  沒在跑時（例如影片和螢幕一樣大），沿用既有規則（`PicturePolicy.pipeline(…, adjusted)`、
  `preEngage(…, adjusted)`）：記住的數值在 `prepare()` 之前就打開鏈，否則重新準備一次。
  沒有畫質增強時就不做 Lanczos，並用 `ADJUST_ONLY`（只有抖動）。HDR、DRM 或 GPU
  失敗時不可用（面板會說明）。按每部影片記住（`PictureAdjustStore`，最多 300）：保險庫影片絕不記，
  其他應用程式的 `content://` 不記，「不記住播放位置」時也不記；「清除『繼續觀看』」會一併清掉。「重設」。
- **去交錯**（同一個面板裡的自動／開啟／關閉）：從 `Format.initializationData` 辨認
  （`Deinterlace`，在 `DeinterlaceTest` 測試）：H.264 SPS 的 `frame_mbs_only_flag` 為 0，MPEG-2 序列擴充的
  `progressive_sequence` 為 0；H.264 若是電影畫格率（≤ 24.5 fps），單靠這個旗標視為未知
  （藍光編碼器在完整畫格上也會設它）；其他 codec 視為未知（用開關）。在 Lanczos 之前，對
  原始掃描線做一個自己的第一個 pass（`DeinterlaceEffect`）：只在一條掃描線相對兩個鄰居朝
  同一方向偏離的地方做 1-2-1 線性混合（梳狀條紋），平靜區域保留解析度。不用 YADIF（那需要相鄰畫格）。
- **許可證：** CAS 為 MIT（文字在 `PictureShader.kt` 檔頭），libplacebo 為 LGPL-2.1-or-later（依 §3 以 GPL-3.0
  再散布）；兩者都在 `res/raw/licenses.xml`。新依賴 `media3-effect` 1.11.1。
- **實機測試：** `e2e/video-picture.sh`（`--write` 清單在 `e2e/run.sh`）。

### 細節增強與測量（`DetailPlus`、`DetailPlusEffect`、`MpvHook`、`PictureMeter`、`MeteredEffect`）

來源：`ordo-team/LOKALE-QUALITAETS-KI.md`，建議 1 和 2。不含 Android 的邏輯在 `DetailPlus`、`MpvHook` 和
`PictureMeter`，於 `DetailPlusTest`、`MpvHookTest`、`PictureMeterTest` 測試。

- **放大**（設定 › 畫面；這個選項會開啟聲音面板，每個選項有圖示和簡短說明）：標準（Lanczos）／細節增強：電影／細節增強：動畫／
  自動（自 0.18 起為出廠預設）。電影 = **FSRCNNX x2 8-0-4-1**（igv，著色器檔 LGPL-3.0-or-later，存放庫 GPL-3.0），動畫 =
  **Anime4K CNN x2 M**（bloc97，MIT）。
- **自動**（`DetailPlus.auto`，在 `DetailPlusTest` 測試）為每部影片決定，順序如下：
  畫質增強關閉（HDR、DRM、被關掉）→ Lanczos；不到 1.5 倍 → Lanczos；這個 GPU 上網路跑不起來、
  這部影片已經退回，或 **預測的** GPU 時間 > 8 ms → 下一級。級別：
  動漫（路徑、類型或標題：anime、zeichentrick、cartoon、manga、animation、OVA、粉絲字幕群組、模式
  `[Gruppe] Titel - 01`）是動畫 → 電影 → Lanczos，否則是電影 → Lanczos（FSRCNNX 在
  卡通上也贏過 Lanczos+CAS，見下面的表）。預測是最近一次量到的、每
  百萬像素輸入的 GPU 時間（`DetailPlus.Budget`，網路以來源尺寸計算）乘上這部影片的像素，按網路和
  應用程式版本記在設定裡；沒有測量時，自動絕不會秀出還沒量過的網路：先播 Lanczos，同時 `DetailPlusBench` 在背景用自己的 GL 情境量這個網路：先一張 480×270（若已經慢到一部 960×540 的影片
  會超過 8 ms 的三倍，測量就停在這裡：平價裝置上大約 40 ms GPU，而不是完整的十一
  張），否則 3 張暖機和 8 張測量、960×540；每張用 GPU 計時器（0、GL 錯誤或 disjoint → 牆鐘），並且
  緊接著讀時脈，把中位數換算到最高時脈。測量失敗時，這個畫面的自動會跳過該
  網路（動漫：改繼續用電影）。Tab S9 Ultra，剛安裝（21.11.2026）：Lanczos 0.6 秒，
  測量 4.3 ms/MP（螢幕上是 3.6 ms/MP，所以偏保守）→ 電影，0 格丟棄。在
  偵錯版本裡，`adb shell setprop debug.ordo.detailplus.slowdown 40` 模擬平價裝置：一張 480×270，
  178 ms/MP → 0.4 秒後改 Lanczos，網路從不出現在螢幕上。W90 和 Tab A8 當時無法用 adb
  連上：要在那裡重新量。
  自動的退回是安靜的（沒有提示），訊號路徑會寫原因，例如「自動：細節增強電影模式，因為 960 × 540 → 2960 × 1665，且空閒 5.6 毫秒」或「自動：Lanczos 3，因為細節增強在此處需要 81.0 毫秒（目標 8.0 毫秒）」。
- **何時：** 只有畫質增強在跑（SDR、沒有 DRM、已開啟），而且影片至少放大 **1.5 倍**。
  鏈：網路 ×2 → `LanczosResample` 到表面 → 畫質增強 pass，CAS 強度 **減半**
  （網路已經有銳化）。
- **嵌入：** 原始 mpv 著色器原樣放在 `assets/detailplus/`（權重是常數，不
  下載，合計約 109 KB）。`MpvHook` 讀 `//!HOOK/BIND/SAVE/WIDTH/HEIGHT` pass，並為每個 pass 產生一個
  GLSL ES 3.00 片段著色器，帶 mpv 的巨集（`NAME_pos/_pt/_size/_tex/_texOff`）；因為 libplacebo 的 y = 0 在上、
  GL 在下，巨集會把 y 翻轉。`DetailPlusProgram`（一個 `GlEffect`）在自己的 **RGBA16F**
  紋理裡算所有 pass（特徵是有號的，Media3 的 8-bit pass 會毀掉它們），紋理在
  最後一次使用後再重用。FSRCNNX 和在 mpv 裡一樣只作用在 luma（Y' 來自 R'G'B'，BT.709）；色彩
  以雙線性放大後疊上。
- **更快（0.18）：** `MpvHook.groups` 把連續、同樣大小、彼此不
  讀取的 pass 一次畫完，使用多個渲染目標（FSRCNNX：14 個 pass → 8 次繪製，成對的那些輸入
  只讀一次；Anime4K 仍是 9）。luma 由 FSRCNNX 直接從畫面讀取（沒有單獨的 luma pass，也沒有
  luma 紋理）。最後一個 pass，也就是放大那次，連色彩一起直接寫進 Media3 的輸出（沒有 2× 半精度浮點
  紋理，也沒有單獨的收尾 pass）。來源尺寸的 pass 讀整顆 texel（`texelFetch`，邊緣如同
  `CLAMP_TO_EDGE`），並以 **mediump** 計算（半精度浮點，在 Adreno 上速率加倍）；最後一個 pass 的位置用
  highp，只有它的和用 mediump。需要帶半精度浮點渲染目標的 OpenGL ES 3（ES 3.2 或
  `EXT_color_buffer_(half_)float`）；否則這個 pass 只做複製，Ordo 退回 Lanczos（訊號路徑會寫原因）。
- **退回：** 網路的 GPU 時間在一秒的平均 **於最高 GPU 時脈下 > 8 ms，且連續兩秒**（從 10 格已測量的
  畫面起；測量時間 × 目前／最高時脈，時脈來自 `/sys/class/kgsl/kgsl-3d0/devfreq`，讀得到的話——Adreno；否則
  用測量時間）→ 這個畫面改 Lanczos，並給平靜的提示。丟棄畫格只在 GPU
  量不到這個 pass 時才算（沒有 `EXT_disjoint_timer_query`）：那時每一格都算在穩定播放裡（開始、跳至、暫停或新效果之後 2 秒），而且 Media3 的一個卡頓區塊會先拿掉細節增強，然後才拿掉
  整個畫質增強。有 GPU 計時器時，丟棄畫格不能說明這個 pass（Tab S9，21.11.2026：開始和跳至後 1–14 格丟棄
  曾關掉一個 0.8 ms 的網路）。用 ⋮ 切換會把兩者都重設。
- **測量**（⋮ › 訊號路徑，下方，已收起且已關閉）：輕觸開始測量，再輕觸一次結束。
  沒有測量時什麼都不包、也不量，除了細節增強 pass 和 HDR pass 的 GPU 時間（給
  退回用）。量的是：每個 pass 的 GPU 時間（細節增強、Lanczos、畫質增強、HDR → SDR），經 `EXT_disjoint_timer_query`
  （`GL_TIME_ELAPSED_EXT`，結果幾格之後才取回，沒有東西在等；沒有擴充功能時，只在測量中用
  `glFinish` 和 CPU 時鐘）、丟棄畫格（`DecoderCounters`）、溫控餘量（`PowerManager.getThermalHeadroom`，
  API 30 起，每 5 秒，預覽 10 秒）、聲音鏈每個緩衝區的計算時間，以及聲音緩衝不足
  （`onAudioUnderrun`）、測量時間。「以 CSV 分享」每秒送出一行（`ordo-messwerte.csv`；欄位在
  `PictureMeter.HEADER`）。
- **在 pop-os 上的品質**（RTX 3070，ffmpeg 6.1.1 的 `libplacebo`，用同一批 mpv 檔）：原始 → 一半大小
  （雙三次）→ ×2 放大回來，各 5 秒（120–300 格），對原始算 PSNR／SSIM，全部經 libplacebo，
  `dithering=-1` 且 yuv420p（`utils/detailplus/quality.sh`，原始數值在 `utils/detailplus/results-2026-11-20-pop-os.csv`）。Lanczos+CAS：以 ffmpeg 的 `cas` 0.4 近似 Ordo 的 CAS。

  | 片段 | Lanczos | Lanczos+CAS 0.4 | Anime4K CNN x2 M | FSRCNNX x2 8-0-4-1 |
  |---|---|---|---|---|
  | 實拍（Tears of Steel 720p → 640×266） | 42.24 dB / 0.9905 | 42.22 / 0.9888 | 42.25 / 0.9899 | **43.82 / 0.9931** |
  | CGI（Sintel 1080p，1920×816） | 43.89 / 0.9869 | 43.40 / 0.9833 | 44.31 / 0.9859 | **45.22 / 0.9887** |
  | 圖形／文字（Motion-Design 1080p） | 37.26 / 0.9819 | 37.35 / 0.9777 | 42.37 / 0.9876 | **42.28 / 0.9884** |
  | 2D 卡通（Sita Sings the Blues 1080p） | 37.57 / 0.9639 | 37.78 / 0.9656 | 39.63 / 0.9674 | **40.25 / 0.9738** |

  數值：luma 的 PSNR（dB）／luma 的 SSIM。FSRCNNX 在四個片段上都贏過 Lanczos+CAS（+1.6 到 +4.9 dB），
  Anime4K M 只在圖形和卡通上明顯較好；實拍上打平，SSIM 還略差，因此
  「自動」= 電影，除非是動漫名稱。真正的動漫線條（Anime4K 受訓的對象）不在
  測試集裡；PSNR／SSIM 偏好平滑的結果，Belkis 的盲測 A/B 比較還沒做。
  **移植已檢查**（20.11.2026，pop-os，桌面 GL，經 `#version 300 es`）：`MpvHook` 產生的 pass（23 個全部
  編譯通過）在 `DetailPlusProgram` 的 Python 重現裡跑（`utils/detailplus/dump.sh` 和 `harness.py`，相同的紋理順序、
  相同的收尾著色器）。Anime4K 的結果對照 libplacebo 在同一張圖上跑同一個著色器：**66.4 dB**
  （Sita）和 **61.4 dB**（Tears of Steel），實際上相等；沒有 y 翻轉時只有 47.7／45.8 dB。因此
  方向是對的。FSRCNNX（luma 路徑加雙線性色彩，一張圖的 RGB-PSNR）：對照沒有
  翻轉的 40.50，得到 40.61 dB；只有雙線性是 36.67 dB。從 0.18 起，重現只檢查單一 pass（沒有群組，用
  自己的收尾著色器）；群組和寫進輸出的收尾由裝置檢查（見下面的畫面表）。
- **在裝置上量過（21.11.2026，Galaxy Tab S9 Ultra 橫向，2960×1665，24 fps，靜音，Ordo Dev 0.18.0 Beta 版本）：**
  工具在 `utils/detailplus/device-*.sh`（片段來自 `device-clips.sh`：把 `quality.sh` 的 5 秒片段
  迴圈成 3 分鐘）。每個 pass 在一個測量版本裡用 GPU 計時器（不在版本庫裡），時脈經 `devfreq/cur_freq` 每 5 秒讀一次。

  | FSRCNNX，輸入 1267×540 | pass 數 | 220 MHz 的 GPU 時間 | 換算到最高時脈 719 MHz |
  |---|---|---|---|
  | 0.17.0 | 16 | **13.45 ms** | 4.12 ms |
  | 群組 + 從畫面取 luma + 收尾寫進輸出 + texelFetch、highp | 8 | 11.38 ms | 3.48 ms |
  | …以及 mediump 的和（0.18） | 8 | **8.11 ms**（−40%） | 2.48 ms |

  播放時 governor 把 GPU 維持在 220–295 MHz（最高時脈的 31–41%）。因此 0.17 QA 的那 8.10 ms
  是低時脈下的時間，不是網路真正需要的：8 ms 上限
  只有在最高時脈下才是上限。第一次動漫播放在 66 秒後因為 **某一** 秒 8.12 ms 而退回（讀時脈時
  GPU 正好在升頻；其他時候 1.4 ms）：從那以後，GPU 時間要連續兩秒都太慢才算。
  用「自動」的長時間播放（真正的版本，每個片段 3 分鐘，溫控狀態前後都是 0）：

  | 片段（輸入） | 選擇 | GPU 時間，最高時脈 平均／最大 | 在約 230 MHz 量到 | 丟棄畫格 |
  |---|---|---|---|---|
  | 540p（1267×540） | 電影 | 2.49 / 3.44 ms | 8.13 ms | 0 |
  | 720p（1725×720） | 電影 | 4.60 / 6.52 ms | 13.89 ms | 0 |
  | 1080p（2588×1080） | Lanczos（1.1 倍） | – | – | – |
  | 動漫 540p（960×540） | 動畫 | 1.42 / 1.65 ms | – | 0 |

  **畫面**（靜態畫面 960×540 → 在平板上 2960×1665，截圖對照原始、以 Lanczos 縮放，
  `device-shots.sh`／`device-quality.sh`；SSIM-Y／PSNR-Y）：

  | 畫面 | Lanczos 3 + CAS | 細節增強 0.17.0 | 細節增強 0.18 |
  |---|---|---|---|
  | Sintel（CGI） | 0.98884 / 45.35 dB | 0.98938 / 45.76 dB | 0.98936 / 45.64 dB |
  | Sita（卡通） | 0.93518 / 36.19 dB | 0.94376 / 37.34 dB | 0.94388 / 37.32 dB |

  0.18 和 0.17 算得一樣好（差別在抖動的雜訊），並且仍高於 Lanczos+CAS。mediump 沒有
  可量到的代價：highp 的和是 0.94147 / 36.78 dB，mediump 是 0.94144 / 36.77 dB（兩者都還帶有下面說的色彩錯誤）。
  第一個版本掉了色彩（取樣器在程式啟用前就設了：全灰，SSIM-Y 幾乎沒掉）；
  因此 `device-quality.sh` 也量色彩分散。尚未完成：那次執行時 W90 和 Tab A8 無法用 adb
  連上；Pixel 9 沒量。電量沒量。
- **許可證：** Anime4K 為 MIT，FSRCNNX 為 LGPL-3.0-or-later（兩則說明都原樣留在著色器檔頭，以及
  `res/raw/licenses.xml`）。沒有新的執行期程式庫。
- **實機測試：** `e2e/video-detailplus.sh`（`--write` 清單）。

## 背景播放、子母畫面、睡眠定時器（階段 3）

程式在 `viewer/video/background/`；Activity 只呼叫 `VideoBackgroundController`（建立 session、`onStop`、
`onUserLeaveHint`、`onPictureInPictureModeChanged`、⋮ 項目、`release`）。播放器仍屬於 Activity（改動
最小，不繞一層控制器）；服務只收容它的 session。

- **在背景繼續播放**（設定 › 播放，`VideoBackgroundPrefs.BACKGROUND`）：關閉（預設）／
  僅聲音。「僅聲音」時，`onStart` 啟動自己的 `VideoPlaybackService`（`MediaSessionService`，前景服務
  `mediaPlayback`），並掛上播放器的 session；Ordo Music 的 `AudioPlaybackService` 和它的播放佇列
  不受影響。服務在畫面還在前景時就啟動，因為 Android 12+ 禁止從背景
  轉到前景；因此「僅聲音」時，觀看期間媒體通知就已經在。`onStop` 讓正在播的影片繼續，只關掉畫面軌
  （`setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, true)`），`onStart` 再打開它，不必重頭開始。關閉
  播放器或它的子母畫面視窗一律暫停（`VideoBackgroundRules.keepsPlaying`，已測試）。
  通知：自己的頻道 `video_playback`，自己的 ID 2001（Media3 預設的 1001 是音樂的）。它的
  封面是影片的一張圖（`VideoFrameLoader`：`MediaMetadataRetriever` 取目前位置，至少
  進去 10%；只有本機檔和 `content://`，網路上沒有封面）。輕觸通知或
  鎖定畫面會經 `VideoSessionActivity`（它自己不顯示）回到正在跑的播放器所在的工作。
  服務刻意沒有 `MediaSessionService` 的 intent-filter：Media3 的 `MediaButtonReceiver` 要求正好
  一個這樣的服務（音樂那個）。
- **子母畫面**（開關，預設開，`VideoBackgroundPrefs.PIP`；只有 `FEATURE_PICTURE_IN_PICTURE` 才有，否則
  ⋮ › 「子母畫面」也不出現）：Android 12 起只在播放中 `setAutoEnterEnabled`，Android 8–11 經
  `onUserLeaveHint`。影片的長寬比（含像素長寬比，截在 Android 的 1:2.39–2.39:1，
  `VideoBackgroundRules.pipAspect`），`sourceRectHint` 來自畫面區域，`setSeamlessResizeEnabled(false)`。動作是
  −跳至 · 播放／暫停 · +跳至（跳至幅度來自設定），經一個未匯出的 receiver。
  在小視窗裡，控制列、提示和膠囊什麼都不畫（空的 `clipBounds`，它們的邏輯照舊），
  字幕還在。位置儲存繼續（5 秒節奏）。關閉視窗就暫停。
- **返回時用小視窗**（開關「返回時在小視窗中繼續播放」，預設關閉，
  `VideoBackgroundPrefs.BACK_PIP`，議題 #270）：`VideoBackgroundController` 裡自己的 `OnBackPressedCallback`
  （在 `VideoSeekPro` 的畫格模式之前註冊，所以畫格模式先處理；面板和對話有自己的
  視窗）。只有返回真的會進子母畫面時它才開啟（`VideoBackgroundRules.backEntersPip`：
  開關開、`pipAvailability` 可用，也就是 Android 8+、`FEATURE_PICTURE_IN_PICTURE`，且 App Op
  `OPSTR_PICTURE_IN_PICTURE` 沒被關掉；影片正在播；不是多視窗，也還沒在小視窗裡；
  不是保險庫影片）。在開始、播放狀態改變、開關、繼續播放和視窗模式改變時重新計算。
  沒開開關時它從不開啟，返回仍走系統。即使如此
  `enterPictureInPictureMode` 仍失敗的話，返回和以前一樣關閉。沒有子母畫面時，開關呈灰色，
  摘要裡寫原因。Home、「僅聲音」和 Cast 維持不變。關閉視窗會結束
  播放器，和按 Home 一樣。實機測試：`e2e/video-back-window.sh`。
- **睡眠定時器**（⋮ › 「睡眠定時器」，`VideoSleepTimer`）：等寬按鈕，關閉 · 15 · 30 · 45 · 60 分鐘 · 影片結束時；
  計時進行中，面板會顯示剩餘時間。最後 10 秒聲音淡出（音樂的 `SleepTimerSchedule`），然後
  暫停。「影片結束時」即使在「重複播放」或「自動播放下一個」時也會停下。
- **音訊焦點、耳機：** 仍由 ExoPlayer 處理（`handleAudioFocus`、`setHandleAudioBecomingNoisy`），和
  音樂的標準一致（其他聲音出現時降低音量、短暫失去焦點時暫停並在之後繼續、拔下時暫停），背景
  也一樣。音樂的開關「暫停 Ordo」（而不是「降低 Ordo 的音量」）和「連接耳機時繼續播放」對影片不生效。
- **音樂和影片同時存在時的媒體鍵：** Android 把它們送給最近活躍的 session（最近播過的）；
  最後啟動的那個贏。因為影片拿走音訊焦點，影片一開始音樂就暫停。
  影片播放器關閉後，session 又只屬於音樂。

### 公開介面（留給以後自動化的鉤子，不是 AI）

`viewer/video/background/VideoActions.kt` 如同 `MusicActions`：`VideoActions`（播放檔案／資料夾、跳至、速度、
音訊和字幕語言、設定／輪換重複播放、睡眠定時器、查詢狀態）、`VideoSelection`
（不含 Android，在 `VideoSelectionTest` 測試：語言代碼正規化，「deu」／「de-DE」→「de」，選對的軌，
資料夾播放佇列依名稱）、連上的 `MediaController` 上的 `ControllerVideoActions`；
`VideoBackground.actions(context, controller)` 把它們備好（token：`VideoBackground.session?.token`）。自己的
session 指令（`VideoCommands`：`SLEEP_TIMER`、`SET_AUDIO_LANGUAGE`、`SET_SUBTITLE_LANGUAGE`、`SET_REPEAT`、
`CYCLE_REPEAT`、`GET_STATE`）只有 Ordo 自己的控制器（不是通知）和可信任的
系統控制器（`isTrusted`）能用；其他的仍只能播放和跳至，絕不能塞進自己的項目。

**實機測試：** `e2e/video-background.sh`（`--write`）：睡眠定時器面板、按 Home → `pinned` 且正在播放、子母畫面裡的
媒體鍵、「僅聲音」且螢幕關閉（繼續播、位置繼續走、頻道在）、喚醒後顯示播放器。接著
`e2e/audio-player.sh`（音樂播放佇列不受影響）。尚未測量：Samsung One UI 是否為 Ordo
關掉子母畫面；兩條 session 在實機上的媒體鍵；`dumpsys` 是否寫成 `mode=pinned`。

## 字幕（階段 2）

程式在 `viewer/video/subtitles/`，沒有新的程式庫。控制列上方的「字幕」按鈕開啟面板：
「關閉」、字幕檔、影片裡的軌、「載入字幕…」（Ordo 自己的選擇器，在影片所在的資料夾）、
對一個檔和影片裡的一條文字軌可調延遲，對一個檔可調字元編碼，對所有影片可調
**字幕樣式**，並有即時預覽（16:9，左淺右深，由 Media3 自己的
`SubtitleView` 繪製，和播放器裡一樣）：大小（60–200%，每步 10%，−／+）、字型（標準、中等、緊湊、襯線；
Android 的字型家族，沒有隨附字型）、邊緣（描邊、陰影、方框）、顏色（白色、黃色、
青色、綠色）、高度（距畫面底緣 2–30%，−／+）、「跟隨系統」（Android 的字幕設定，經
`CaptioningManager`、`setUserDefaultStyle`／`setUserDefaultTextSize`；大小、字型、邊緣和顏色
那時會隱藏）、「檔案自帶樣式」（ASS／SSA 保留自己的顏色、字型、大小）和「重設樣式」。沒有滑桿。

- **旁邊的檔**（`SubtitleFiles.sidecars`，在 `SubtitleFilesTest` 測試）：和影片同名，不分
  大小寫，副檔名 `.srt .vtt .ass .ssa .ttml .dfxp`，中間可以有代碼，如 `film.de.srt`、
  `film.en.forced.srt`、`Film.DEU.ass`、`film.German.srt`、`film.mkv.srt`。第一個語言標示算數（ISO 639-1／-2
  含 `ger`／`fre` …，以及英文名稱）；`cc`、`sdh` 視為聽障標記；`hi` 作為第一個語言標示是印地語（`film.hi.srt`），跟在一個語言後面時
  （`film.en.hi.srt`）只算第一個。字碼頁由主要語言選擇（`ru-RU` → 1251）。只針對
  Ordo 的路徑（含 SMB／SFTP），絕不針對其他應用程式的 `content://`；那裡只能「載入字幕…」。
- **字元編碼**（`TextCharset`，和 Ordo Music 共用）：BOM（UTF-8、UTF-16），然後嚴格 UTF-8（`REPORT`），
  否則用舊的 Windows 字碼頁：依檔案的語言代碼（1250 中歐、1251 西里爾、1253
  希臘、1254 土耳其，其他 1252）；沒有代碼時，Ordo 從位元組辨認西里爾／希臘文字（
  0xC0 以上的字母超過 80%），否則看裝置語言。Android 沒有公開的字元編碼偵測器
  （`android.icu.text.CharsetDetector` 是隱藏的）。面板上「自動（windows-1252）」顯示辨認結果；
  UTF-8、ISO-8859-15 和那些字碼頁可以按每個檔強制（`SubtitleStore.Entry.charsetFile`，檔案的
  內容鍵：大小 + CRC32）。有效的、帶變音字母的 UTF-8，以及有 BOM 的檔，Ordo 一律當
  Unicode 讀：強制的字碼頁只會得到 “fÃ¼r”（擁有者的 Tab S9，20.11.2026，在一次
  爬蟲執行之後）；那時這個選擇會被忘掉。較舊版本的選擇（曾套用到該影片的所有檔）會丟棄。
  同一套辨認也用於歌詞（`.lrc`／`.txt`）、M3U 播放清單，以及在電視上播放時的字幕。
- **呈現：** 檔案自己讀，用 Media3 自己的解析器拆開（`DefaultSubtitleParserFactory`：
  SubRip、SSA／ASS、WebVTT、TTML），然後每 50 ms 依播放位置放進 `PlayerView` 的 `SubtitleView`
  （`SubtitleTimeline`）；播放器的文字軌此時是關的。ASS：只有文字和位置
  （`\an`、`\pos`），沒有效果。每個檔最多 8 MB。
- **延遲** ±0.1 秒／±1 秒（最多 ±10 分鐘）只移動時間軸上的查找，不重新載入。
- **閱讀方向。** 外掛字幕和內嵌文字字幕中，每行的第一個強方向字元決定該行的閱讀方向。行首的對話破折號或數字不影響方向。即使介面使用中文，阿拉伯文、希伯來文和波斯文句末的驚嘆號也會顯示在左側。
- **影片裡的文字軌**（MKV／MP4 裡的 SRT、ASS、WebVTT、TX3G、CEA）由 Ordo 自己畫：`Player.Listener.onCues`
  把每一組 cue 連同時間放進 `EmbeddedCueQueue`（在 `EmbeddedCueQueueTest` 測試：延遲、
  暫停、速度、跳至、閱讀輔助）；每 50 ms 顯示播放位置 − 延遲所對應的那一組。暫停和速度
  不需要額外處理，跳至會清空佇列，渲染器送出新位置。對於「提早」
  （負的延遲），`SubtitleLead`（包住 Media3 `TextRenderer` 的 `ForwardingRenderer`）會提前該段延遲去問渲染器；
  cue 就在佇列裡等。這個提前量一變，Ordo 就跳回同一位置
  （短暫重新載入，和音訊延遲一樣），否則被跳過的行會缺。變更後的
  聽障設定從那時起的行開始生效。界限：比 Media3 已緩衝的更早（大約 50 秒）時，
  提早的一行會來得太晚。跳至之後，若延遲為正，跳至點之前最多會缺該延遲長度的行。
  聽障選項（聲音、說話者顏色）和閱讀輔助（一行停留它的
  閱讀時間，絕不蓋過下一行）和檔案一樣；「文字過快時短暫減速」只針對檔案（軌的一行要到
  它結束才知道持續多久）。**圖片字幕**（PGS、VobSub、DVB）仍用 Media3 自己的
  呈現，不能偏移；面板會說「僅文字字幕支援時間偏移。」。
- **影片裡的軌**（MKV／MP4：SRT、ASS、WebVTT、TX3G、PGS、VobSub、DVB）走 `TrackSelectionOverride`。沒有選擇時，
  只有「強制」軌會自己出現（`setIgnoredTextSelectionFlags(SELECTION_FLAG_DEFAULT)`）。圖片字幕
  （PGS、VobSub、DVB）不接受樣式；面板會這麼說。
- **自動**（`SubtitleChoice.pick`，在 `SubtitleLogicTest` 測試）：先用這部影片記住的選擇
  （軌先依 ID，否則依語言）；否則在「自動顯示字幕」（預設開）時，若聲音還不是
  偏好的語言：該語言的檔、該語言的軌、沒有語言代碼的檔。
- **按每部影片記住**（`SubtitleStore`，SharedPreferences `video_subtitles`，鍵 = 路徑 URI）：選擇、延遲、
  字元編碼（只針對選它的那個檔）；最多 300，最舊的丟掉；「不記住播放位置」時不記，並隨「清除『繼續觀看』」刪除。
  樣式適用於所有影片。
- **在畫面裡的位置和大小：** `SubtitleView`、內容框和表面填滿整個播放器；畫面由
  Ordo 的畫面管線帶著黑邊放進去，而 `player.videoSize` 是效果鏈的輸出（和
  表面一樣大）。因此可見的畫面高度來自 `player.videoFormat`（寬、高、旋轉、
  像素長寬比）和縮放方式（只有「適應」有黑邊；`VideoSubtitles.pictureHeight`）。大小和
  距離由 Ordo 換算到這個高度上（BBC：佔 “active video height” 的比例）；以前那些行會直著、巨大地出現在畫面下方的黑邊裡
  （Tab A8，20.11.2026）。距畫面底緣的距離依選擇（預設 8%，和 Media3 一樣）。控制列
  可見時，字幕會移到它上方 3%，在螢幕上量（`SubtitleView` 和控制列的 `getLocationOnScreen`），
  兩者每次版面配置以及每次新的影片大小都重算。以前第一次暫停時少了這一步
  （Tab A8，20.11.2026：那一行壓在時間軸上）。標準位置的 WebVTT 行（負的
  行號）和底部的 ASS 行（`\an1`–`\an3`，分數 ≥ 0.8）會被 Media3 放到 View 的邊緣，
  越過內距：Ordo 把它們變成沒有位置的行（`VideoSubtitles.isAtBottom`），距離和控制列
  才生效。上方和中間的位置（標牌、`\pos`）保留。
- **影片資訊**把這些檔列成額外的字幕行（「德語 · film.de.srt」）。
- **留給以後的介面：** `VideoSubtitles.choices()`、`currentChoice()`、`choose()`、`pickFile()`；播放器裡
  沒有 AI。

### 閱讀輔助、聽障、對比（出自 `ordo-team/WISSENSCHAFT.md` §3）

適用於字幕檔（時間由 Ordo 自己管）；影片裡的軌由 Media3 用它們自己的時間顯示。

- **閱讀輔助**（`ReadingAid`，設定為關閉／正常每秒 17 個字元／慢每秒 13 個字元／快每秒 20 個字元，預設 17）：
  每一行取以下三者的最長：字元數 ÷ 上限、**每個詞 0.3 秒**、**每一行 1 秒**。若檔案顯示得
  更短，它會停留更久，但最多到下一行開始（絕不重疊；檔案自己就有的重疊
  會保留）。字元連空白一起算，一個換行算一個。一行的片段
  （WebVTT／TTML 會給出區段）先合併。影片的時間從不改變，畫面和聲音
  保持同步。
- **文字過快時短暫減速**（預設關閉）：只要某一行超過上限，影片就以
  它速度的 0.9× 播放（音調不變），之後恢復如前。若使用者在這段時間自己改了速度，
  就維持他的。
- **顯示聲音描述**（預設開）：關掉時，`[…]` 和全大寫的 `(GROSSBUCHSTABEN)` 會消失，
  連同因此變空的行；小寫的 `(klein geschrieben)` 是對白，會保留（`Sdh`）。
- **為說話者姓名著色**（預設開）：行首的 `ANNA:` 依說話者給一個顏色，順序依
  BBC（黃色、青色、綠色；白色是正文），整部影片一致。
- **對比：** 預設是「方框」（白字黑底，BBC 指引 8.1）。它的 alpha 至少 0.75，並且高到
  每種顏色即使蓋在純白上也達到 **≥ 4.5:1**（WCAG 2.2，1.4.3；在 `ReadingAidTest`
  用十種背景檢查白色、黃色、青色、綠色）。不再有「無」（沒有邊緣的文字在亮的
  畫面上會消失）；舊的「無」會變成「描邊」，舊的大小 S／M／L／XL 變成 80／100／130／160%。
- **預設大小**（`SubtitleStyle.baseFraction`）：手機上（最小寬度 < 600 dp）是畫面高度的 6.4%，也就是
  一行大約 7.5%（BBC 9.2.1：16:9 時 7–8%；9.2.2：小手機用完整大小）；平板上是
  Media3 的 5.33%（BBC 9.2.2：作者大小的 0.6–0.8）。預設字型「中等」（`sans-serif-medium`），和 mpv
  （`--sub-font=sans-serif`）一樣是無襯線。最多兩行是檔案的事（BBC 3.3、Netflix TTSG）；Ordo
  不自己換行。
- 檔案裡只保留斜體、粗體和底線；檔案的顏色和大小讓給面板裡的選擇，
  「檔案自帶樣式」除外。

來源（依 `WISSENSCHAFT.md` §7 查過）：Netflix *English (USA) Timed Text Style Guide*（成人 ≤ 20 字元／秒，
兒童 ≤ 17）和 *Swedish Timed Text Style Guide*（≤ 17／≤ 13）；*BBC Subtitle Guidelines*
（bbc.co.uk/accessibility/forproducts/guides/subtitles：每個詞 0.3 秒、白字黑底、說話者顏色）；Szarkowska、
Gerber-Morón 2018，PLOS ONE，doi:10.1371/journal.pone.0199331（20 字元／秒對大多數人可讀，太慢的字幕
會干擾）；Jensema 1998，American Annals of the Deaf，doi:10.1353/aad.2012.0073（約 145 詞／分鐘舒服，170 起有問題）；
Burnham 等人 2008，J. Deaf Stud. Deaf Educ.，doi:10.1093/deafed/enn003（閱讀能力是最重要的因素，
因此依意願分級，不依年齡）；W3C *WCAG 2.2* 1.4.3。假設，尚未證實：延長本身
會改善理解（使用者測試未做）。

## FFmpeg 音訊

平價裝置（Unisoc W90）沒有 AC3、E-AC3、DTS 和 TrueHD 的解碼器；MKV 電影在那裡是靜音的。Ordo
為此帶上 Media3 的 FFmpeg 擴充（`decoder_ffmpeg`，不在 Maven 上），只用於音訊，也只有這些
解碼器。

- **解碼器的選擇：** 影片播放器裡的 `DefaultRenderersFactory` 用 `EXTENSION_RENDERER_MODE_ON`，
  影片資訊的軌探測也用（`VideoInfo.probeTracks`，這樣「支援」才正確），音樂播放器也用
  （`AudioRenderersFactory`，聲音鏈也作用在 FFmpeg 音訊上）。平台解碼器優先，只有
  裝置播不了這條軌時才用 FFmpeg（Media3 README，“Using the module with ExoPlayer”）。`FfmpegRendererTest` 檢查
  Media3 用反射尋找的那個建構子。
- **建置：** `utils/ffmpeg-audio/build.sh` 依循 Media3 1.11.1 的 `libraries/decoder_ffmpeg/README.md`：Media3 標籤
  `1.11.1`，FFmpeg 標籤 `n6.0.1`（分支 release/6.0，如 README 所建議），Media3 的 `build_ffmpeg.sh` 搭配
  `ANDROID_ABI=24`（minSdk）和解碼器 `ac3 eac3 dca truehd mlp`，NDK 30.0.16248370，然後 `ffmpeg_jni.cc`
  經 Media3 的 `CMakeLists.txt` 建置並 strip。ABI：arm64-v8a、armeabi-v7a、x86_64（和其他原生部分一樣；
  不含 x86）。Configure 那一行就是 `build_ffmpeg.sh` 的：`--target-os=android --enable-static
  --disable-shared --disable-doc --disable-programs --disable-everything --disable-avdevice --disable-avformat
  --disable-swscale --disable-postproc --disable-avfilter --disable-symver --enable-swresample --extra-ldexeflags=-pie
  --disable-v4l2-m2m --disable-vulkan --enable-decoder=…`，每個解碼器一個。
- **不在 git 裡：** `.so`（每個 ABI 大約 1 MB，合計超過 3 MB）由 Gradle 自己建：`:ffmpeg:buildFfmpegAudio`
  在 `preBuild` 之前跑，每個 checkout 一次（大約一分鐘，需要網路、git、make、cmake 和 NDK），並放到
  `ffmpeg/build/ffmpeg-audio/<abi>/`。只有腳本變了或跑過 `clean` 才重建。git 裡有
  Media3 的 Java 原始碼和 `proguard-rules.txt`（來自該標籤的 `libraries/decoder_ffmpeg`，除了
  `ExperimentalFfmpegVideoRenderer` 和一條規則之外都沒改，見「軟體影片」）；Media3
  更新時要手動再複製，腳本不會去動它們。
- **供應鏈：** 腳本會執行外來腳本（`build_ffmpeg.sh`、FFmpeg 的 `configure`）。因此兩個
  來源都釘在 commit 上（`MEDIA3_SHA` 8c6678b6… 對應標籤 1.11.1，`FFMPEG_SHA` c41ff724… 對應 n6.0.1）；
  克隆之後若 `git rev-parse HEAD` 不一致就中止（被改指向的標籤會這樣被發現）。CI 裡
  建置是單獨的步驟 “Build FFmpeg decoders”（安裝 NDK、`:ffmpeg:buildFfmpegAudio`、檢查 `.so`），
  在 `play-internal.yml` 裡位於寫入簽章金鑰的步驟之前；之後的 Gradle 呼叫
  用 `-x :ffmpeg:buildFfmpegAudio` 跳過它。
- **16 KB：** `build.sh` 以 `-z max-page-size=16384` 連結，若某個 `.so` 對齊更小就中止。
  它一律用指定的 NDK 30，不用 `$ANDROID_NDK_HOME`（GitHub runner 在那裡指向較舊的 NDK；
  CI 裡曾經因此出現 0x1000）。`utils/check-16k.sh` 對 Beta APK 和 AAB 是綠的（LOAD align 0x4000）。
- **大小**（Beta，19.11.2026，`bundletool get-size total --dimensions=ABI`，Download MIN）：arm64-v8a
  10 078 893 → 10 633 839 B（+554 946），armeabi-v7a 7 563 956 → 8 111 850 B（+547 894），x86_64 10 295 238 →
  10 857 989 B（+562 751），x86 +12 420（只有 Java）。通用 APK 19 081 336 → 20 726 236 B（+1 644 900），AAB
  29 617 397 → 31 277 543 B（+1 660 146）。`libffmpegJNI.so` 解壓後：arm64 1 160 616，armv7 1 060 880，x86_64
  1 209 128 B。
- **授權：** FFmpeg 沒有 `--enable-gpl`、`--enable-nonfree` 和 `--enable-version3`，因此是 LGPL-2.1-or-later；
  靜態連結，在 Ordo 開放的 GPL-3.0 原始碼下是允許的（LGPL-2.1 § 3／§ 6）。關於 › 許可證會寫
  “This software uses libraries from the FFmpeg project under the LGPLv2.1”，並連結到原始碼 tarball
  `ffmpeg-6.0.1.tar.xz`（檢查清單 https://ffmpeg.org/legal.html）。Media3 的包裝是 Apache-2.0（已經列出）。
  專利未經查核（FFmpeg 自己說：“We do not know”）。
- **更新：** Media3 更新時，腳本裡的 `MEDIA3_TAG` 要一起改；建構子不再相符時，`FfmpegRendererTest` 會失敗。

## 對白分離增強（`DialogIsolation`、`DialogModel`）

一個語音模型（DeepFilterNet3，MIT 或 Apache-2.0）估計中央 `M = (L+R)/2` 裡的語音 `S`；中央的其餘部分
降低 9 dB，兩側保留：`M' = S + g·(M − S)`。作為自己的 `AudioProcessor`，放在
混縮之後（因此 5.1／7.1 是在 Ordo 的立體聲混音之後）和聲音鏈之前，只在 16-bit 立體聲、48 kHz 時。
- **唇音同步：** 模型晚 1440 個樣本（30 ms）才回應；中央和兩側等一樣久，而且
  每次 flush 後的前 1440 個輸出格丟掉。輸出格 i = 輸入格 i，沒有影音偏移。
  影片結尾時，留住的剩餘部分會出來（`getOutput`／`isEnded`）。開／關以 0.2 秒滑動。
- **只有開啟並確認後才有模型：** 出廠關閉。第一次開啟時會問一個對話；只有「載入」
  才會從 GitHub 取它（8 MB），釘在 commit `7b14b895`，並且只在 SHA-256 相符時保留（`filesDir/models`，
  每次載入前再檢查一次）。「取消」讓選項保持關閉，不連線。
- **和清晰對白一起：** 兩個各自的開關。兩個都開時：先分離，然後
  清晰對白照舊依它的 LU 距離測量並控制。
- **太慢就拿掉：** 載入後 Ordo 在裝置上量 300 個 hop（3 秒）。RTF > 0.7 → 選項消失。
  某個 hop 失敗時，Ordo 再量一次；若還是失敗，這部影片的選項保持關閉，而且
  什麼都不存（下一部影片 Ordo 會再量）。
  程式庫 `libordo_df.so` 只有 arm64-v8a 和 x86_64（`utils/deepfilter/build.sh`，和 FFmpeg 一樣從
  釘死的來源建置），其他地方不出現這個選項。
- 測量和聽測：`~/ordo-team/DF3-MESSUNG.md`（Tab S9 的 RTF 0.057，S21 0.10，A8 0.34–0.55）。

## 軟體影片

平價晶片有些格式沒有，或是回報了卻接著失敗（W90、Unisoc、Android 16：HEVC 10-Bit，
19.11.2026）；依 Android 清單，Xvid／DivX（MPEG-4 ASP）、MPEG-2 和 VC-1 並未保證。為此 Ordo
自己用 FFmpeg 解碼這些格式，但只在沒有裝置解碼器接受它們時。

- **解碼器的選擇：** Media3 的 `ExperimentalFfmpegVideoRenderer` 在 1.11.1 只是佔位（一律說
  「不支援」，PR 1591 從 2024 起仍開著）。Ordo 在模組 `:ffmpeg` 裡把這個類別換成真正的實作；
  名稱和建構子不變，因此 `DefaultRenderersFactory` 會以 `EXTENSION_RENDERER_MODE_ON`
  自己載入它：排在裝置的影片渲染器後面，用於播放器、`VideoInfo.probeTracks` 和音樂播放器。Media3 取
  評分最好的渲染器；因此只有裝置回報「不支援」或「超出能力」時，FFmpeg 才會勝出。
- **裝置回報了格式卻失敗：** `VideoDecoderFallback`（一個 `MediaCodecSelector`）在裝置解碼器出錯後
  （影片渲染器的 `DecoderInitializationException`、`MediaCodecDecoderException`、`CodecException`）
  把該 MIME 類型從這個播放器排除，並在同一位置再呼叫一次 `prepare()`。若
  FFmpeg 不支援這個類型，或 FFmpeg 也失敗，就停留在那句平靜的錯誤訊息（不再試第二次）。
  在 `VideoDecoderFallbackTest` 測試。
- **渲染器的來源：** 影片部分來自 nextlib（anilbeesetti/nextlib，GPL-3.0，標籤
  `v1.11.1-0.18.0`，commit `d774e7e6…`）：`ffvideo.cc`（JNI 名稱改到 `androidx.media3.decoder.ffmpeg`，
  輔助函式來自 Media3 的 `ffmpeg_jni.cc`）、`FfmpegVideoDecoder`（自己的 MIME 表、每種帶初始化資料的格式的額外資料、
  Java 11 語法）、`DrainingDecoder`（只有那個套件）。它用全部核心解碼
  （`availableProcessors`），用 libswscale 把每格轉成 RGBA，並自己寫進 Surface
  （`ANativeWindow_lock`）；10-bit 在這裡降成 8 bit，HDR 不直通到螢幕。
- **格式：** `h264 hevc mpeg2video mpeg4 h263 msmpeg4v2 msmpeg4v3 vc1`。因此：HEVC 8／10 bit、H.264（High 10、
  4:2:2）、MPEG-2（TS、PS、MKV）、AVI 和 MKV 裡的 Xvid／DivX、AVI 裡的 DivX 3（MP43）和 MP42、H.263、MKV 裡的 VC-1（`WVC1`）。
  不包括：AV1（FFmpeg 為此需要 dav1d，Android 14 起裝置必須有）、VP8／VP9（Android 4.4 起裝置就有）。
- **ASF／WMV：不支援。** Media3 沒有 ASF 提取器（不在 `DefaultExtractorsFactory`），自己做一個
  不會是小工程。`.wmv`／`.asf` 顯示格式訊息，並提供「用其他應用程式開啟」。WMV3 不會出現在
  其他容器裡，因此也沒有那個解碼器。
- **訊號路徑和畫質增強：** 解碼器名叫 `ffmpegLavc…-hevc`；訊號路徑顯示「軟體解碼（FFmpeg），因為晶片無法播放此格式」。畫質增強（OpenGL 鏈）保持關閉
  （`PicturePolicy.Off.SOFTWARE`）：FFmpeg 自己寫進 Surface，而且 CPU 需要那些效能。若鏈
  已經在跑，播放器會重建畫面（和 HDR／DRM 一樣）；這部影片會為這個處理程序記住，
  以免再次帶著鏈啟動。裝置若每秒丟棄超過 2 格，每個處理程序會平靜地顯示一次
  「此影片使用軟體解碼，在此裝置上可能會卡頓。」
- **建置：** 和 FFmpeg 音訊同一次執行（`utils/ffmpeg-audio/build.sh`，同一批釘死的 commit）。對 Media3 的 `build_ffmpeg.sh` 唯一的
  改動：拿掉 `--disable-swscale` 那一行（腳本會先檢查那一行在）。Media3 的 `ffmpeg_jni.cc` 和 `ffvideo.cc` 由 `ffmpeg/src/main/jni/CMakeLists.txt` 建成一個
  `libffmpegJNI.so`。`proguard-rules.txt` 加了一行：`VideoDecoderOutputBuffer` 保持不縮短，因為
  `ffvideo.cc` 用名稱存取欄位和方法。
- **評估過：把 nextlib 當現成 AAR**（`nextlib-media3ext:1.11.1-0.18.0`，Maven Central，20.11.2026 量過）：
  打包的 `.so`，arm64 4 722 836 B、armv7 4 505 327 B、x86_64 5 621 365 B，每個 ABI，因此超過 +3 MB 的範圍；
  解碼器清單是固定的（沒有 `mpeg4`、沒有 `vc1`，另外有 libass、dav1d、所有音訊解碼器），只有用
  自己建置 nextlib 的 `setup.sh` 才能縮短。自己的建置則只需要影片渲染器（大約 1 300 行）。
- **大小**（Beta，20.11.2026，`bundletool get-size total --dimensions=ABI`，Download MIN，對照
  `integrate/0.16.0`）：arm64-v8a 10 809 230 → 12 210 765 B（+1 401 535），armeabi-v7a 8 286 365 → 9 551 988 B
  （+1 265 623），x86_64 11 031 793 → 12 454 112 B（+1 422 319），x86 +12 907（只有 Java）。AAB 31 695 581 →
  35 777 332 B。`libffmpegJNI.so` 解壓後（音訊和影片）：arm64 4 469 800，armv7 4 007 688，x86_64 5 244 904 B。
  16 KB：`utils/check-16k.sh` 對 Beta APK 和 AAB 是綠的（LOAD align 0x4000）。
- **授權：** FFmpeg 仍是 LGPL-2.1-or-later（仍然沒有 `--enable-gpl`、`--enable-nonfree`、`--enable-version3`；
  libswscale 是 LGPL）。nextlib 的程式是 GPL-3.0，和 Ordo 一樣；關於 › 許可證會列出它。

## 尚未測量

旋轉時在平板上的卡頓；Tab S9 Ultra 和 S21 上 MKV 裡的 AC3／E-AC3／DTS；經
SMB／SFTP 的大片緩衝和跳至；和 Samsung Video、Google Fotos 的比較；`sensorLandscape` 在 Android 16 的平板上是否有效；
W90 上經 FFmpeg 的 AC3／DTS（聲音、CPU 負載）；`dumpsys media_session` 如何命名 session `video.<UUID>`；
W90 上的軟體影片：HEVC 10-Bit 時 FFmpeg 是否接手（訊號路徑）、720p／1080p HEVC 10-Bit 的 CPU 負載和丟棄畫格、
MPEG-2 576i、Xvid；每小時電量；同一張 Surface 上從裝置切到 FFmpeg 是否乾淨，
以及下一部影片切回去是否也乾淨。

## 進階跳至（`viewer/video/seek`）

全部在 `VideoSeekPro`（操作）、`SeekThumbnails`、`SeekBarMarks`、`SeekKeys` 和 `SeekLogic`（不含 Android，
在 `SeekLogicTest` 測試）。播放器畫面只把觸控、按鍵和滑動預覽交過去；
新項目由 `VideoSeekPro` 自己掛進 ⋮ 選單和畫面。

- **跳轉預覽** 在畫面上水平滑動時，圓點跟隨播放進度，圓環標示目標位置。按住時間軸 150 ms 後拖曳時，
  圓點跟隨手指，圓環標示起點。兩者之間的區段會醒目顯示。下方顯示目標時間和從該處算起的剩餘時間。
  目標位置上方顯示時間、依影片比例顯示的預覽圖和章節名稱（如有）。載入第一張預覽圖時，原位會先顯示影片圖示。
  `MediaMetadataRetriever` 在背景擷取最近的
  關鍵畫格（`OPTION_CLOSEST_SYNC`，最多偏一個關鍵畫格間距），長邊 160 dp（平板 220 dp），記憶體 LRU（12 MB）。格點：長度／200，最少 1 秒，最多 10 秒。只有本機檔和
  `content://`；SMB／SFTP／WebDAV／FTP 不顯示圖（網路上的第二個讀取者會和播放
  搶），仍顯示時間和章節名稱（如有）。
- **章節：** Media3 1.11 從 MP4（Nero／QuickTime）和 Matroska 把章節讀成軌中繼資料裡的 `Chapter`。
  至少兩個章節：時間軸上有刻度，⋮ › 「章節」是面板（目前章節用強調色的播放符號，「正在播放」給 TalkBack，
  輕觸即跳），預覽裡有名稱。
- **逐畫格播放：** ⋮ › 「逐畫格播放」會暫停，並在標題列下方顯示 ‹ 第 n 畫格 › ✕；按鍵 `,` 和 `.` 在
  沒有控制列時也能用。目標 = 視訊軌畫格率所決定的下一格／上一格的起點（否則 30 fps），
  捨去到毫秒；ExoPlayer 預設精確尋找（`SeekParameters.DEFAULT` = `EXACT`），從前面的
  關鍵畫格開始解碼，並顯示目標之後的第一格。固定畫格率時準確；可變畫格率時一步
  可能跳過或重複一格。往回要花一個關鍵畫格間距的解碼時間。播放會結束
  這個模式。
- **A-B 循環：** ⋮ › 「設定循環起點 (A)」→「設定循環終點 (B)」→「結束 A-B 循環」。B 在 A 之前
  會對調，間隔少於 0.5 秒時繼續等 B。在 B 放一個 `PlayerMessage`（`deleteAfterDelivery = false`），
  每次都精確跳回 A。時間軸上的標記和色帶用強調色。換影片會清掉循環。
- **儲存目前畫格** 位於「更多 › 檔案」的第一項。暫停或逐畫格播放時，若空間足夠，標題下方也會顯示帶有相機圖示的同名按鈕。短暫顯示的預覽提供「檢視」（在 Ordo 圖片中開啟）及「分享」（開啟 Android 分享面板）。啟用 TalkBack 時，預覽會停留更久。
  Ordo 透過 `PixelCopy` 從 `SurfaceView` 直接複製目前畫面，不含疊加的字幕及控制項。在本機播放的網路影片也能儲存畫面。投放期間、受保護的影片及保險庫影片均無法匯出。JPEG 會考量旋轉角度和像素長寬比。開啟畫面效果時，細節取決於輸出表面，HDR 轉 SDR 的色彩取決於播放器和裝置。
  即使影片來自 SD 卡，圖片也會儲存到主要儲存空間的 `Pictures/Ordo`。檔名包含片名及精確到毫秒的時間，既有圖片會保留。Android 10 以上使用 MediaStore，Android 7–9 需有寫入權限，儲存後會掃描媒體檔案。Android 10 使用舊版儲存模式時也可能需要寫入權限。
- **縮放：** 兩指縮放（1–5×）並平移；此時單指手勢會被取消，因此不會
  跟著跳至。短的雙指輕觸，或右上角的膠囊「1.8×」，會重設；換影片也會。縮放
  經由 `PlayerView` 的大小（不是 View 縮放，SurfaceView 不一定跟得上），
  裡面的畫面比例（適應／填充／拉伸）仍然有效。鎖定時不能縮放。
- **按鍵**（平板鍵盤、Chromebook、電視遙控器）：空白鍵／K 播放，←／→ 和 J／L 為 ± 跳至幅度，
  ↑／↓ 音量，F 顯示／隱藏控制元件，M 靜音，`,`／`.` 逐畫格。若某個按鍵有焦點（遙控器
  在導覽），方向鍵和空白鍵留給導覽；加上 Ctrl／Alt／Meta 則什麼都不做。鎖定時沒有按鍵。

實機測試：`e2e/video-seek.sh`（`--write`）；預覽圖和縮放要手動檢查（沒有無障礙
節點，`adb input` 不能做兩指）。

<sub>[About me](https://beko2210.github.io/ordo/en/about.html)</sub>
