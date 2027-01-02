<sub>[Deutsch](../AUDIO-PLAYER.md) · [English](../en/AUDIO-PLAYER.md) · [简体中文](../zh-CN/AUDIO-PLAYER.md) · [繁體中文](../zh-TW/AUDIO-PLAYER.md)</sub>

# Ordo 的音樂播放器 – 第一個組件

狀態：16.11.2026。這裡描述的是程式碼，不是裝置測試。

將曲目移入保險庫時，Ordo 會從目前佇列、已儲存的佇列與供復原用的副本中移除該曲目。即使之前在 Ordo 中改過名，或正在使用迷你播放器或投放到電視，也同樣適用。如果另一首曲目使用了原來的路徑，新佇列不會沿用先前的改名記錄。

Ordo 從一般檔案清單用自己的播放器開啟音訊，只要 ExoPlayer 能播放該格式（MP3、AAC/M4A、Ogg/Opus/Vorbis、FLAC、WAV、Matroska/WebM 音訊、3GP/AMR）。播放清單（`.m3u`）、MIDI 與 WMA 仍交給其他應用程式。播放佇列收的是同一資料夾裡、目前可見順序的音訊檔，並從輕觸的那一首開始；資料夾超過 1000 個檔案時，就是以輕觸那一首為中心的 1000 首視窗。壓縮檔裡的曲目仍像以前一樣走 `FileJobService.open`：先解壓到快取，再當成單曲播放。捷徑會開啟只含這一首的播放佇列；如果在「用其他應用程式開啟」裡勾選了這類檔案，則開啟那個應用程式（#629）。保險庫裡的檔案刻意維持由其他應用程式開啟的舊做法：背景播放不該在保險庫上鎖之後還活著。

在檔案清單中，只選取可播放的音樂或只選取影片時，才會顯示**更多 › 播放**。佇列只包含勾選的檔案，依清單顯示的順序播放，即使檔案來自不同資料夾也一樣。選取超過 1000 個檔案時，Ordo 會提示只播放前 1000 個。資料夾、壓縮檔、壓縮檔內的檔案和保險庫裡的檔案均不支援此操作。播放多首選取的歌曲時，Ordo 會關閉隨機播放和單曲循環。

在 Android 8 以上版本中，捷徑會授予所選應用程式讀取權限。舊捷徑在 Android 更新前仍會像 Android 7 一樣在 Ordo 中開啟。

`AudioPlaybackService` 是帶一個 ExoPlayer 的 Media3 `MediaSessionService`。它管理音訊焦點、回應拔掉耳機，並用 `WAKE_MODE_NETWORK` 讓 CPU 與 Wi-Fi 保持清醒，使 SFTP、SMB、WebDAV 與 FTP 的播放在螢幕變暗後仍繼續，並使用 Media3 的標準媒體通知。這個工作階段接收媒體按鍵。播放佇列、位置與模式（隨機播放、重複播放）存在三個分開的 SharedPreferences 項目：播放佇列只在清單有變時寫入，位置則每 5 秒單獨寫入。外部呼叫帶來的 `content://` 曲目不會儲存，其權限隨該次呼叫結束。`onPlaybackResumption` 還原播放佇列，事先在背景檢查哪些檔案還在，缺檔就跳到下一首仍在的，什麼都不剩就清掉狀態。

`PathDataSource` 透過 `SeekableByteChannel` 讀取 Ordo 的 `java8.nio.file.Path`。因此本機儲存空間、SD 卡、壓縮檔、SMB、SFTP 與 WebDAV 用的是同一種來源；範圍讀取與中止會關掉通道；檔案比宣告的更早結束時，丟出 `EOFException`，而不是安靜地截斷。網路路徑向 Media3 表明自己是網路來源。`content://` 仍用 Media3 的 `ContentDataSource`。這個組件裡既沒有 FFmpeg，也沒有其他原生解碼器擴充。

收聽時若與伺服器的連線中斷，音樂會等待：Ordo 在約五分鐘內反覆嘗試連線伺服器，播放器顯示正在重新連線的提示，隨後從同一位置繼續播放。一開始就沒有回應的伺服器會在幾秒後回報；缺少的檔案會立即略過（`ServerRetryPolicy`）。

播放器畫面以 `MediaController` 連上服務。它並不擁有播放器，所以關掉之後音樂繼續播：左上角的向下箭頭（「返回」）和返回鍵都會回到清單，在那裡由迷你播放器控制音樂（#631）。手機與大視窗用分開的 XML 版面：直向且至少 600 × 600 dp 時為單欄（`layout-w600dp-h600dp-port`），橫向且寬度至少 600 或 840 dp 時，封面與控制並排（`layout-w600dp-land`、`layout-w840dp-land`）；手機版面在橫向可以捲動；顏色與字級來自應用程式主題。封面取自內嵌圖片，經由 Ordo 既有的 Coil fetcher；否則出現安靜的音訊預留圖示。畫面有標題、演出者、專輯、已過時間與剩餘時間、拖曳進度、上一首、播放／暫停、下一首、隨機播放與重複播放。播放器裡的速度按鈕顯示目前速度並開啟選項；在 Bit-perfect 播放時維持 1×、變暗，並在輕觸時說明原因。播放佇列結束或出錯後，按鈕顯示「播放」，並重新開始。

### 外觀（第 1 階段）

依據：團隊的 `../PLAYER-OPTIK-RECHERCHE.md`（來源與授權於 18.11.2026 核對）。

- **取自封面的顏色：** `AudioPlayerColorWash.seed` 找最鮮豔的色相（36 個色相格，每個像素以其彩度的平方加權，相鄰格子算一半：一小條亮色壓過一大片灰暗）；近乎灰色的封面不給顏色，播放器就維持主題強調色。接著 `MaterialColors.getColorRoles`（所有 API 級別）做出強調色、強調色上的文字，以及容器色；表面最多往容器色染 14 %。這些角色只有在染色上的文字 ≥ 4.5:1、強調色（播放鍵、波浪、開關）≥ 3:1、強調色上的圖示 ≥ 4.5:1 時才採用，淺色與深色都一樣；否則維持主題色，沒有封面時也是。未播放的軌跡是強調色加上最小的不透明度，從 30 % 起，直到對罩層色仍有 4:1（`inactiveTrack`；WCAG 1.4.11 要求 3:1，螢幕上實測 3:1 只到 2.7–3.0:1，3.5:1 仍只有 2.97:1）。計算在背景進行，換曲時所有顏色以 300 ms 交錯淡入。一條 1 dp 的髮絲線（onSurface 的 24 %）把亮封面和亮背景分開；沒有封面時，放一個大而安靜的音符（面積的三分之一），而不是一個極小的圖示。
- **波浪進度列：** Auxio 的 `WavySlider`（GPL-3.0-or-later，檔案頭保留，並在關於 › 許可證中列出），是一個在已播放部分帶波浪的 MDC `Slider`；波浪在歌曲的前十分之一長出來（以前短短一截看起來像一個勾）。波浪只在播放時流動（10 dp/s，每秒 10 張畫面），暫停時用彈簧收平；減少動態時它是一條靜止的線（原作把這項檢查弄反了）。從 Android 11 起，它畫進正蓋在軌跡上的一小塊自己的 `SurfaceView`（軟體繪製，只有那一條），視窗就不必為此重畫；Surface 只是畫面，觸控與 TalkBack 仍留在 Slider。再往下它不流動，就停成一道波浪，隨進度往前。防止誤觸的自家規則（`PlayerSeekSlider`）：短輕觸跳到該處，走和拖曳同一組回呼（開始、變更、結束），剛好一次，從右到左也一樣。滑動與捲動絕不跳至。手指先靜止 150 ms 才抓住滑桿（觸覺回饋，握把加寬一倍，時間氣泡跟在手指旁），然後跟到放開為止。在封面左半或右半點兩下，後退或前進 10 s，並短暫顯示氣泡「−10 秒」／「+10 秒」。TalkBack 與按鍵仍照常操作滑桿。
- **氣氛：** `PlayerAtmosphereView` 躺在每個播放器版面後面：封面縮到 128 px，每首歌在背景模糊一次（`CoverBlur`，三次 box blur，做法如 StackBlur，飽和度 ×1.35），上面是強調色與容器色組成的兩片流動色塊，再加上染色表面做成的罩層。罩層要多不透明（淺色從 42 % 起，深色從 40 % 起）由 `veilAlpha` 對每第三個像素計算（文字 ≥ 4.5:1，強調色 ≥ 3:1）。Android 13 起用帶緩慢液態扭曲的 AGSL shader，Android 12 另外加上 `RenderEffect` 模糊，更舊的則用預先做好、慢慢旋轉並漂移的點陣圖，全部在自己的 GPU 層。只有音樂在播、播放器看得到、動態設在「完整」，而且省電模式關閉時才動。它沒有自己的節拍：每秒跟時間顯示在同一張畫面裡前進一次（柔和背景上每步最多約 5 px），因此不額外多畫一張。構想來自 Metrolist（GPL-3.0，Compose），以 View 重做。
- **迷你播放器：** `LinearProgressIndicator` 帶 MDC 1.14 的波浪（2 dp，波長 21 dp，沒有端點），播放時停在那裡，暫停時變平；卡片與波浪採用封面色，並做同一套 WCAG 檢查。流動的波浪在平板上吃掉一個核心的 9 %（MDC 每一張畫面都畫它）。
- **沒有字在中間被切斷：** 所有主題都設 `hyphenationFrequency="none"` 與 `breakStrategy="simple"`。偵錯組建裡，`MidwordWatchProvider` 回報每一行在單字中間被截斷的可見文字（`WordBreaks`，Logcat `OrdoMidword`）；`e2e/no-midword-breaks.sh` 走過首頁、設定、四個音樂分頁、資料夾頁與專輯頁、播放器與聲音 Sheet，一有命中就失敗。找到並修好的：兩行高的「最近的檔案」方塊與網格裡的檔名會在單字中間斷開（「01-first-light.m|p3」），因為 Android 在沒有斷字時，連「-」後面也不換行；在 `.`、`-` 與 `_` 後面放一個看不見的空格（`WordBreaks.breakableName`）才給它換行點。`e2e/ui.py` 比對時會拿掉它。在 Galaxy A15（24.11.2026）上，「最近的檔案」裡的長名稱仍然在單字中間斷開；從那時起，這些方塊把名稱改成單行，結尾用「…」（TalkBack 仍唸完整名稱）。
  在格狀檢視中從檔名開頭或中間省略文字時，`WordBreaks` 只在完整的字素之間插入刪節號。
- **媒體庫分頁：** TabLayout 自己的波浪會填滿整個矩形分頁區（膠囊外面多一個方角框）。它已關閉；每個分頁有自己的波浪，遮罩剛好就是膠囊。
- **電池：** Ordo 畫的每一張畫面，在 Galaxy Tab S9 Ultra 上大約是每張畫面、每秒一個核心的 0.6–0.7 %，幾乎全在 Android 的畫面送出（vsync 請求、緩衝區交換；simpleperf、gfxinfo framestats）。所以數的是畫面張數（`FrameGrid`）。清單裡「正在播放」的長條原本以每秒 60 張跑，而且在播放器底下還繼續；現在改成共同節拍上的 30，所在視窗不可見就停。

測量 18.11.2026，Galaxy Tab S9 Ultra（Android 16），Beta 組建（R8），帶封面的歌曲，媒體音量 0，處理程序在 30–40 s 內的 CPU 時間，以一個核心的百分比計：

| 狀態 | 0.14.1 | 第 1 階段 |
|---|---|---|
| 播放器，音樂播放中 | 8.8 % | 12.3 % |
| 播放器，暫停 | 0.07 % | 0.1 % |
| 螢幕關閉，音樂播放中 | 11.1 % | 11.6 % |
| 媒體庫，音樂播放中 | 31.5 % | 25.4 % |
| 5 s 內播放器視窗的畫面數（音樂播放中） | 5 | 6 |

波浪工作的中間結果：視窗內所有畫面以每秒 60 或 30 張為 38.5 % 或 30.8 %，15 張為 20.5 %，自己的 Surface 配硬體 Canvas 為 17.2 %，配軟體 Canvas 為 14.4 %，再加上 10 張畫面、背景跟時間顯示同一節拍，為 12.3 %。

### 外觀（第 2 階段）

- **平板：** 封面留在欄位邊緣之內（以前會伸進去，圓角也沒了，手機上也一樣）。在平板上（`sw600dp`／`w600dp`）播放鍵 88 dp（圖示 32 dp），上一首／下一首 64 dp，隨機播放／重複播放 56 dp。直向時欄寬等於視窗（邊距 55 dp），封面寬度用到高度的 60 % 為止；橫向從 600 dp 起，封面與控制並排。
- **歌詞：** 歌曲若有歌詞（旁邊一份 `.lrc`，或內嵌，見 `lyrics/`），標題與演出者下方有一顆寫著字的膠囊「歌詞」；旁邊是播放佇列的「接下來播放 · n」（兩者也在「更多」裡，TalkBack 唸它們的標籤）。歌詞層蓋在氣氛之上：頂端是關閉（55 dp）、標題與演出者，底部是播放鍵，兩者都疊在罩層色的柔和漸層上。歌詞行在最多 640 dp 寬的欄裡置中；正在唱的那一行正好落在頂端與播放鍵之間空位的正中，第一行之前與最後一行時也一樣，每次更換都滑到那裡（沒有動態就直接跳），除非讀者在最近 3 s 內自己捲過。強調依距離分級，做法如 Apple Music、Spotify、Samsung Music 與 Musixmatch：正在唱的一行用粗體、完整大小、文字色，相鄰行 86 % 大小、次要色（兩者都對罩層檢查過），更遠的行用不透明度 75 % 與 55 %。級數做在文字色上，不做在 View 不透明度上：後者會讓每一行各自佔一層。較遠的行不做模糊，因為每一行都要多一層。長按一行就跳到那裡（TalkBack：「跳到此處」）。沒有時間同步的文字安靜地置中。這一層是 RecyclerView，只有看得到的行才有 View。`Lyrics` 把上限設在 5,000 行、每行最多 500 個字元，只在單字邊界截斷；解析器只拿到前 5,100 行（安全檢查：一份刻意做成的 512 KB 檔案否則會有數萬行）。
- **滑動封面：** 橫向滑動換歌（`CoverSwipe`）。封面跟著手指，最多轉 8°，並縮小最多 8 %。超過寬度的三分之一，或甩動夠明顯，就換歌。只有橫向位移至少是垂直兩倍的動作才算，所以捲動絕不換歌。那個方向沒有歌時，封面只讓出四分之一再彈回。
- **播放佇列：** 「更多 › 播放佇列」會打開列出所有歌曲的面板。正在播的那首著上顏色，並以長條標出。輕觸就播放，握把可以移動它，橫向滑動則移除（正在播的那首留著）。TalkBack 提供「上移」、「下移」與「從佇列中移除」。「清空播放佇列」會拿掉所有歌曲，包括正在播的那首，並停止播放（#632）。Sheet 開著的時候，「復原」會在原來的位置把它們放回來；之後空的播放器會關閉。有聲書記住的位置保留。旋轉螢幕後，原始清單和隨機播放順序都會保留，投放時也一樣。復原時會略過已移入保險庫的曲目。服務只在記憶體中保留副本，直到面板關閉、開始新的播放或處理程序結束。即使立即停止播放，新佇列也會取代已清空的佇列。
- **專輯頁：** 上方的大封面以捲動距離的 40 % 滑動，並最多變淡 60 %（視差）；沒有動態時就跟著正常捲動。
- **測量值（18.11.2026，Beta 組建）：** 播放時歌詞層在 Galaxy Tab S9 Ultra 上中位數每張畫面 6–7 ms，在 Tabwee W90（低階）上 12 ms；快速甩過被截斷的 20,000 行檔案為 235 與 228 張畫面，沒有卡頓，也沒有 ANR。`e2e/player-stage2.sh` 檢查歌詞、播放佇列、封面滑動與那個大檔案。
- **封面圓角：** 封面是平的，有髮絲線與圓角裁切，沒有陰影。卡片陰影的下角仍是方角，就算輪廓是圓的也一樣（擁有者的微距照片，19.11.2026；平板與 W90 上的 1:1 裁切）。
- **視覺效果**（Ordo Music › 設定 › 外觀）：「最大（稍多耗電）」是預設：背景以每秒 30 張畫面流動，波浪也是。「均衡」：背景每秒跟時間顯示前進一次，波浪以 10 張畫面流動。「省電（對電池更友好）」：兩者都靜止。省電模式與減少動態（在 Ordo 或系統裡）一律等於省電。在最大之下，若背景的畫面在 2 s 內多數不到一半的速率，這次工作階段會自己切到均衡（`MusicEffects.degraded`）。沒有依裝置等級鎖死。
- **設定顏色：** Ordo Music 側邊選單裡的設定會打開專屬頁面「Ordo Music」› 外觀。上方是迷你播放器的圖，每次選擇都立刻跟著變。下面接著「取自封面的顏色」（預設開啟；關閉表示：播放器與迷你播放器使用所選的強調色，封面仍當背景）、桌布顏色、Ordo Music 的「顏色」（預設「與 Ordo 相同」，或 Ordo 的其中一種強調色，只作用於 Ordo Music；見 `VIDEO-PLAYER.md` › 顏色）、淺色／深色／系統、黑色夜間模式，以及自己圖示的圖示顏色。桌布顏色與夜間模式用的鍵和 Ordo 相同。

### 新設計中的外觀

僅在「設定 › 外觀 › 外觀設計」選擇新設計時生效（`Settings.isNewDesign`）；經典外觀維持上文所述不變。兩種設計的行為與選單相同。底色為中性色，顏色來自封面；每個畫面只有一種強調色，即目前封面的顏色。

- **Ordo Music 首頁**（`MusicStart`、`MusicLook`）：「最近加入」為一排封面（最多十二首，每張專輯一首），下方是收藏、播放清單、專輯、演出者、「最近播放」與資料夾六個方塊，然後是所有歌曲。寬度達 600 dp 時由分頁代替方塊；高度低於 480 dp 時不顯示封面列。方塊滾到標題列下方後，同一組入口會以細長膠囊（含「歌曲」）留在標題下，方塊重新可見時再消失。其他頁面顯示分頁，返回鍵回到首頁。
- **專輯頁：** 頂部為封面的色調，向下漸層到中性底色。
- **迷你播放器**（`MiniPlayerLook`）：膠囊形，圓形封面，進度是封面外的圓環。
- **播放器**（`PlayerStudio`、`audio_player_studio.xml`）：背景是封面的一種沉穩色調，播放按鈕為白色（淺色模式為黑色）。封面高度取控制項剩餘的空間。點按演出者名稱可開啟其在音樂庫中的頁面。「播放到」開啟 Wi-Fi 中電視與喇叭的清單，其中也包含 Android 內建的耳機與藍牙選擇。
- **以長條代替波浪**（`WaveformSeekSlider`）：與 `PlayerSeekSlider` 是同一個控制項，只是繪製不同。長條高度是由歌曲識別碼產生的裝飾，不是測得的響度。
- **聲音面板與佇列**（`KlangLook`、`QueueLook`）：頂部是低音、人聲與高音的 − 與 +（分別調整 31–250 Hz、500 Hz–2 kHz 與 4–16 kHz 頻段，並開啟等化器），曲線位於「微調」下；中性底色上的平面卡片，預設帶大曲線，佇列顯示封面。

## 聲音與播放

頂端列的「聲音」按鈕打開一個 Sheet，手機上限制在 610 dp（≈ 377 × φ），平板上限制在 987 dp（610 × φ），可以捲動，因此窄的手機視窗與平板都能用。所有數值存成 Ordo 既有 SharedPreferences 裡的一筆可容忍版本差異的 JSON，並立刻用一則私有的工作階段指令套到正在播放的內容。Sheet 依 `../KLANG-DESIGN.md` 的設計：一座舞台顯示均衡器曲線（帶漸層的樣條、dB 格線、拖曳時的數值氣泡、「重設」），下面是帶迷你曲線的預設集方塊，選中的那塊用彈簧把圓角從 16 dp 收到 28 dp，一塊「微調」區，帶強度環的效果卡（低音增強、耳機房間音效、立體聲寬度、混響、類比溫暖感、清晰度），音量與平衡卡配電平條圖，速度做成選擇膠囊（0.75 到 2×，兩列），微調步進 0.05×，睡眠定時器做成選擇膠囊、剩餘時間也是一顆膠囊，以及跳過靜音、音訊焦點（兩顆膠囊）與連接耳機時繼續播放各自的卡片，每張都有自己的圖。數值置中於 − 與 + 之間；效果關閉時，它的按鈕停用，圖也退到後面。低音增強與清晰度只在裝置支援時出現；沒有的話，就放一行安靜的說明寫出原因。手機上卡片排成一欄；兩欄（效果卡，以及速度旁邊放睡眠定時器）只有在每張卡片至少拿到 320 dp 時才出現，也就是平板上較寬的 Sheet。音量與其餘卡片維持單欄，免得有字被拆開。間距與比例依黃金比例（5 · 8 · 13 · 21 · 34 · 55 · 89 dp），說明文字是 onSurfaceVariant 的 12 sp。顏色來自淺色或深色主題；Material 3 主題的容器色在 Material Components 這一家裡有算出來的替代色；控制項至少 48 dp，沒有動畫時，彈簧、形變與圓環直接跳到目標值。

均衡器曲線是主要控制，按住 150 ms 之後才能拖。TalkBack 可以逐一碰到十個握把，並把每一個提高或降低 0.5 dB。精確的頻段與前置增益按鈕一開始收在「微調」下面；開關對 TalkBack 說「已收起」或「已展開」，它的 48 dp 觸控目標只畫出帶框的 36 dp 小圖示。均衡器關閉時狀態是「關閉」，預設集、曲線與微調以透明度 0.38 停用；開啟時它報出目前的預設集，裝置不支援時則報出原因。英文與德文都已完整提供。

從 API 28 起，`DynamicsProcessing` 掛在 Media3 回報的音訊工作階段 ID 上。Media3 換掉 AudioTrack、因而換掉工作階段時，`Player.Listener.onAudioSessionIdChanged` 會釋放舊效果，並為新 ID 重建。Pre-EQ 有十個頻段（31、62、125、250、500 Hz，以及 1、2、4、8 與 16 kHz），各為 −12 到 +12 dB；另外有前置增益、限幅器與逐聲道平衡。在 API 24–27，十個目標值以對數對應到裝置提供的 `Equalizer` 頻段；那裡的前置增益由 `LoudnessEnhancer` 負責。這些版本上平衡是停用的，因為舊的 Equalizer 沒有逐聲道增益。Flat、Bass、Treble、Vocal、Rock、Pop、Jazz、Classical、Loudness-at-night 與 Custom 在程式碼與單元測試裡是固定的對照表。`BassBoost` 只在裝置效果支援強度 0–1000 時出現。平台的 `Virtualizer`（API 35 起已過時，在 AOSP 裡只給耳機）Ordo 不再使用；改由自己的耳機房間音效接手（見下），讀取時會承接已儲存的 Virtualizer 開關（強度 0–333 → 輕，334–667 → 中，668–1000 → 強）。裝置若拒絕某個效果，播放仍可繼續，Sheet 安靜地說明缺少支援，並停用相關滑桿。

### 音量超過 100%

錄音音量較低時，開啟**聲音**，輕觸 **+ 調高**。每次調整 10 個百分點。
設為 200% 時，Ordo 在限幅前將振幅加倍。輕觸**設為 100%** 即可還原。這些按鈕不會改變 Android 系統音量。

使用內建喇叭時，Ordo 會永久記住此設定，音樂和影片共用。播放影片時，音量滑動手勢也可超過 100%。
調低增益時，若另一個播放器也在使用內建喇叭且增益較高，其增益也會降到這個值。

收到 `AudioTrack` 的輸出切換通知後，Ordo 從下一個音訊區塊起立即取消原有增益。
已處理並緩衝的音訊仍可能以原有增益播放。輸出裝置不明時，增益維持在 100%。
跳轉或切換格式時，**聲音**面板仍會顯示你選擇的增益。新的 `AudioTrack` 使用相同的輸出裝置時，該增益會再次生效。

使用其他輸出裝置時，預設只對目前的曲目生效，暫停和跳轉時保留。開啟**也套用至接下來的曲目**後，設定會保留到目前的佇列結束，
每首曲目開始時都會逐漸提高音量。建立新佇列、更換輸出裝置、投放或重新啟動後會回到 100%。
使用其他輸出裝置時，音樂和影片的設定彼此獨立。每次啟動應用程式後，每個耳機輸出首次提高音量時都會要求確認。請先調低耳機音量。

只能在本機 PCM 混音時調整。直通、位元完美高解析度 USB 輸出、硬體卸載或 Cast 模式下，面板會顯示原因。
耳機校正後，現有的 `TruePeakLimiter` 會將額外增益與響度平衡一起套用。限幅只針對 Ordo 的數位訊號，
實際聽到的音量還取決於裝置和耳機。

### 自己的音效

依據是研究 `../KLANG-EFFEKTE-RECHERCHE.md`（原始來源、授權）。四個效果由 Ordo 自己算，作為單一音效鏈的各級（`KlangAudioProcessor`，放在 AudioTrack 之前的一個 Media3 `AudioProcessor`），順序是：單聲道 → 耳機房間音效 → 立體聲寬度 → 類比溫暖感 → 混響（`KlangProcessors`）。這條鏈只處理 16 位元立體聲（沒有 `setEnableFloatOutput` 時，`DefaultAudioSink` 一律給 16 位元）；單聲道來源與其他格式原樣通過。它轉換成浮點一次，讓每個啟用的級去算，柔和限制一次（從 −0.9 dBFS 起），再用 TPDF 抖動寫回 16 位元一次（峰對峰 2 LSB，Lipshitz/Wannamaker/Vanderkooy 1992）；以前五個處理器各自四捨五入，沒有抖動（`../AUDIO-QUALITAET-RECHERCHE.md`，第 4 節）。沒有任何一級開啟時，緩衝區逐位元複製，不抖動。然後 `TruePeakLimiter` 把音量均衡拉到所選的 EBU R 128 s2 目標（「原始」−23 LUFS 或「外出」−16 LUFS；以前它是 `DynamicsProcessing` 裡的輸入增益），並把輸出壓在最高 −1 dBTP，以 4 倍過取樣測量（細節與測量值在 `../VIDEO-SOUND.md`）。啟用音效處理、音量均衡或手動提高音量時，限幅器會介入，並固定延遲 47 個音訊幀（48 kHz 時為 1 ms）。設定是 `@Volatile` 欄位，下一個緩衝區就生效，不必重新開始播放；搜尋與格式變更（`flush`）以及每次開啟，都從空的濾波器與混響狀態開始。沒有任何一級在音訊路徑上配置記憶體；混響在 `flush` 時、取樣率有變才保留它的延遲線。

- **耳機房間音效**（`CrossfeedStage`）：Bauer 的 crossfeed，從 libbs2b 移植（MIT，© 2005 Boris Mikhaylov；檔案頭與關於 › 許可證中有註明）。三個級別依 bs2b 預設：輕 650 Hz／9.5 dB，中 700 Hz／4.5 dB，強 700 Hz／3 dB。只在接上耳機時運行（有線、USB、藍牙、助聽器、BLE），並隨輸出裝置的切換自己開關。
- **立體聲寬度**（`WidthStage`）：中／側，`L' = M + w·S`，`R' = M − w·S`，從 0 %（單聲道）到 150 %，每步 10 %。
- **類比溫暖感**（`WarmthStage`）：tanh 特性曲線（Padé 近似 `x(27 + x²)/(27 + 9x²)`，從 |x| = 3 起正好是 ±1；與 tanh 相差最多 0.03），帶一點偏移（偶次泛音），偏移會再減回去，0 處的斜率是 1：小聲維持一樣響，只有峰值被修圓。三個級別（驅動 0.6／1／1.6）。
- **混響**（`ReverbStage`）：Jezar 的 Freeverb（公有領域）：每聲道 8 個梳狀濾波器與 4 個全通濾波器，右聲道長 23 個取樣，長度依取樣率換算。空間為房間 · 錄音室 · 俱樂部 · 音樂廳（房間大小／阻尼 0.35/0.7 · 0.55/0.5 · 0.72/0.35 · 0.9/0.25），混合量 0–100 %，每步 5 %；乾聲比例跟著下降，免得一打開只是變大聲。
- **清晰度**：不是自己的處理器，而是 `DynamicsProcessing` 的多頻段壓縮器（API 28+），它本來就為了均衡、前置增益與平衡掛在工作階段上。三個頻段（到 250 Hz、到 4 kHz、以上），級別輕／中／強 = 壓縮比 2/3/4，閾值 −18/−24/−30 dB，補償增益 +2/+4/+6 dB；後面既有的限幅器接住峰值。裝置若拒絕帶壓縮器的設定，Ordo 就建一個沒有它的均衡器，卡片改成一行「此裝置不支援」；API 28 以下也一樣。
- **補全缺失的高頻**（`HighsStage`，預設關閉，級別輕 −30 dB 與中 −24 dB，刻意沒有更強的）：給重度壓縮、編碼器把某個界限以上全部切掉的檔案（LAME 在 128 kbit/s：17 kHz）。`CutoffDetector` 把單聲道和的頻譜在大約 2 s 內平均（FFT 2048，Hann），若電平在 500 Hz 內掉超過 30 dB，而且一路到 20 kHz 都停在下面，就回報一個界限；只有 11 到 18 kHz 之間的界限算數。然後一條 `x·|x|` 特性曲線從界限以下的頻段（高通在界限頻率的一半）產生泛音，界限上的兩個二階高通只讓上面的頻段通過，再以最高 −24 dB 混進去。沒有偵測到界限時，這一級什麼都不加（`HighsStageTest` 裡逐位元相同的直通）。編碼器丟掉的東西不會回來；卡片誠實說出偵測到什麼（「發現 16.0 kHz 處有截止，已在其上方補全」／「未發現缺失的高頻，不會新增任何內容」）。聽力測試與 ABX 尚未做。
- 單聲道開啟時，耳機房間音效與立體聲寬度沒有作用：服務會把它們關掉，卡片變灰。

### 沒有爆音

依據：`../AUDIO-QUALITAET-RECHERCHE.md`（第 1 節）。沒有東西會硬切，因為硬切換就是聽得見的爆音：

- **開始、暫停、停止：** 工作階段的 `ForwardingPlayer` 在暫停與停止之前，用 120 ms 的餘弦曲線把播放器音量淡出，然後才暫停；按下播放之後用 80 ms 淡入（`TransportFader`）。播放器音量在混音器裡作用於聽到的那個時刻；在 PCM 處理器裡淡出會早 250–750 ms（androidx/media#2）。搜尋與換曲由 Media3 自己淡（每條新的 AudioTrack 20 ms 斜坡）。耳機拔掉就立刻暫停，免得揚聲器接著播。新指令會先把還沒做完的較舊指令做完。
- **效果開與關：** 每個自己的效果（單聲道、耳機房間音效、寬度、溫暖感、混響）在 30 ms 內於乾聲與處理後的聲音之間過渡；要完全關掉之後，才又只做複製。級別、寬度、混響空間與混合量每個取樣滑動（時間常數 15 ms），crossfeed 係數也一樣。
- **均衡器、前置增益、平衡、清晰度、低音：** 開關 `DynamicsProcessing` 與 `BassBoost` 聽得見（DynamicsProcessing 會改自己的延遲，它以 FFT 區塊工作，而且硬切到一份複本）。因此 `EffectGate` 在聽得見聲音時從不切換它們：音樂播放中若所有設定都回到中性，數值滑向 0 dB，效果保持開啟；到下一段靜音（暫停淡出之後、停止、結束、跳躍後的等待）才放開，使「全部關閉」在裝置上也是逐位元精確。在靜音中打開某個東西時，效果立刻開啟，然後音樂才再進來；音樂播放中則在播放器音量的短暫下陷裡做（80 ms 淡出、切換、80 ms 淡入）。新數值每 10 ms 滑動，每步最多 1 dB（`EffectGateTest`、`TransportFaderTest`）。
- **檢查：** `ClickFreeTest` 把 1 kHz 立體聲正弦（A = 0.5，48 kHz）以 64 幀的緩衝區送過這條鏈，在兩個緩衝區之間切換，並要求切換前後兩個取樣之間的最大跳躍，最多是它前後最大跳躍的 1.2 倍。`TransportFaderTest` 要求單調斜坡、每步最多 0.1，`SoundEffectGlideTest` 要求每步最多 1 dB。

運算負載，17.11.2026 在 Android 16 模擬器上測量（x86_64，API 36，跑在一顆 Ryzen 7 5800X 上），16 位元立體聲 44.1 kHz，應用程式在背景，應用程式處理程序 30 s 的 CPU 時間，以一個核心的百分比計：全部關閉 0.4–0.5 %；只有混響（音樂廳，40 %）2.4 %；只有立體聲寬度 1.0 %；只有溫暖感 1.0–1.1 %（用 `Math.tanh` 時是 4.1 %，所以才用近似）；跳過靜音，以及均衡、低音、清晰度與音量均衡（跑在音訊伺服器，不在應用程式處理程序）0.4 %；全部開啟 3.5–3.6 %。當時耳機房間音效沒有跑（模擬器沒接耳機）。把五個處理器合成一條鏈、只做一次浮點轉換與一次抖動之後（同一台模擬器，17.11.2026，各兩次）：全部關閉 0.3–0.4 %，只有溫暖感 1.1–1.2 %，全部開啟 2.7–2.8 %，而不再是 3.5–3.6 %。在較弱的 ARM 裝置上還沒測過。

測試：`KlangChainTest` 在第一筆資料之前用 `EMPTY_BUFFER` 檢查整條鏈與每一級，關閉時逐位元精確通過，開啟時的作用（單聲道、寬度、溫暖感、串音、混響尾音），抖動（最多 1 LSB，約 0.5 LSB RMS，平均值為零），以及接上耳機與單聲道時的鏈；`ClickFreeTest` 量是否無爆音（見下）；`AudioSettingsTest` 檢查 Virtualizer 開關的承接。在裝置上，`e2e/klang.sh` 打開每一張新卡片，並檢查一首 16 位元立體聲在所有效果下都到達 `state=PLAYING`。

### 音效鏈的測量值

17.11.2026 以 `KlangMeasurementTest` 測量（JVM，48 kHz，16 位元立體聲，Ordo 自己的鏈 `KlangAudioProcessor`）。均衡器、低音與清晰度跑在 Android 音訊伺服器裡的 `DynamicsProcessing`／`BassBoost`，**不**含在其中；它們的頻率響應與延遲只能在裝置輸出端錄音測量，而那還沒有。

| 測量 | 數值 |
|---|---|
| 全部關閉（預設）：雜訊、正弦波、靜音 | 逐位元相同，無抖動，無限幅器 |
| 處理路徑的頻率響應（寬度 100 %，也就是浮點、限幅器、抖動），20 Hz–20 kHz | ±0.0002 dB |
| 雜訊底，數位靜音通過處理路徑 | −96.3 dBFS RMS（TPDF 抖動） |
| THD+N 1 kHz、−6 dBFS：僅處理路徑／單聲道／耳機房間音效中／寬度 130 %／混響錄音室 25 % | −84.4 / −82.8 / −84.2 / −84.9 / −84.5 dB（16 位元抖動下限） |
| THD+N 1 kHz、−6 dBFS：類比溫暖感中（刻意產生泛音） | −33.8 dB |
| 真實峰值，0 dBFS 粉紅雜訊，所有自有效果開到最強（耳機房間音效強、寬度 150 %、溫暖感強、混響音樂廳 100 %），4 倍過取樣 | −1.17 dBTP（限幅器上限 −1.5 dBFS） |
| 音效鏈延遲（脈衝，有無效果） | 0 個取樣 |
| 耳機房間音效直達／到另一耳，100 Hz · 1 kHz · 10 kHz，級別輕 | −2.5/−12.1 · −1.7/−17.3 · −1.2/−35.1 dB |
| 同上，級別中 | −4.0/−8.6 · −2.9/−13.4 · −2.0/−31.1 dB |
| 同上，級別強 | −4.6/−7.7 · −3.3/−12.5 · −2.3/−30.1 dB |

鏈上的限幅器在較響的那個聲道即將超過 −1.5 dBFS 上限時立刻降低增益，並以 80 ms 的時間常數放回來（沒有會扭曲個別取樣的特性曲線）。至少有一個自己的效果開啟時它才作用。

### 實機上的穩定性（18.11.2026）

- **格式**（`e2e/music-formats.sh`，ffmpeg 產生的檔案，各 12 s，一次所有音效關閉、一次全部開啟）：MP3 CBR 320k／VBR／單聲道，AAC 立體聲與 5.1，FLAC 16 位元 44.1 kHz、24 位元 96 與 192 kHz、5.1 與單聲道，Opus 立體聲與 5.1，Vorbis，WAV 16／24 位元與 32 位元浮點直到 192 kHz。在 Pixel 9（Android 17）與 Tabwee W90（Android 16，硬體較弱）上，每種格式都播放（`state=PLAYING`），顯示 12 s，在進度列四分之三處輕觸後落到 9 s 並從那裡繼續；日誌沒有播放錯誤，也沒有當機。部分裝置無法為 352.8 和 384 kHz 開啟 `AudioTrack`（Pixel 9，Android 17），歌曲會因錯誤而中斷；此時 `HalveRateProcessor` 先經低通濾波，再將取樣率減半（2026 年 12 月 26 日實測：兩種取樣率在音效開啟和關閉時皆可播放）。Galaxy Tab S9 Ultra 可直接接受這兩種取樣率。
- **無縫：** 一個音拆成三個 4 s 的檔案；比較的是這次工作階段兩次換檔的時間戳（播放器的起動時間不計入）。FLAC −4 到 +10 ms，MP3（LAME gapless 資訊）−5 到 +5 ms，有無音效都一樣：在測量精度內沒有空隙。
- **電池**（Galaxy S21，連續 2 h，256 kbit/s 的 30 min MP3，媒體音量 0，所有音效關閉，音量均衡開啟，偵錯組建「Ordo Dev」，重設後的 `dumpsys batterystats`）：297.8 mAh（76 → 70 %），其中前 10 min 螢幕開著（測試腳本的休眠鍵沒有生效；螢幕 32.7 mAh）。螢幕關閉：110 min 266 mAh，約 145 mA。依 batterystats 的分配：Ordo 245 mAh，其中 158 mAh 是一筆固定的「audio」（裝置給正在播放的耗電設定檔，每個播放器都一樣），CPU 50 mAh（約 25 mA），Wakelock 37 mAh（ExoPlayer 與 AudioMix，各佔整個執行時間；約 18 mA）；audioserver（UID 1041）CPU 114 mAh。Ordo 自己的部分因此約 43 mA。螢幕關閉時沒有任何看得到的東西在跑：背景只有 `ExoPlayer:Playback`，主執行緒在 0.2 %（Pixel 9）。沒有當機，全程 `PLAYING`。本機檔案從此不再拿 Wi-Fi Lock（`WAKE_MODE_LOCAL`，伺服器上的檔案仍是 `WAKE_MODE_NETWORK`）。尚未完成：音訊硬體卸載（Media3 `AudioOffloadPreferences`）在效果都關閉時，也許能明顯減輕 CPU 與 audioserver；發行組建的測量還沒做（偵錯組建透過 JNI 計算 Ordo 的緩衝區存取，會高估它的 CPU）。
- **負載下的聲音**（`e2e/klang-stress.sh`）：所有效果開啟，然後在播放中把均衡器與每個碰得到的效果開關各連續切 20 次，並換 20 次預設（約 60 s）。之後繼續播、暫停、再播，沒有當機。應用程式的 CPU 占比（一個核心）：Pixel 9 在 48 kHz 為 9.3–10.3 %，之後 7.6–8.5 %；W90 在 192 kHz 為 11.8–17.9 %，之後 12.2–12.5 %。風暴後的第一個 20 s 視窗，W90 上升到 92 %：那是主執行緒（UI）在補做 adb 灌進去的大約 300 下輕觸，不是音效鏈；Pixel 9 沒有這種尖峰。開關在快速度下也不爆音，由 `ClickFreeTest` 檢查（所有效果每 5.3 ms 開關 40 次，然後換 20 次空間：沒有超過平穩訊號的跳躍，輸出有限且低於上限）。

### 低音量時保持飽滿音質

預設關閉。音量小時，耳朵先失去低頻，最高的高頻也少一點（等響度曲線）。從耳機套件起，Ordo 在自己的鏈裡依 ISO 226:2003 補上（True-Peak-Limiter 之前的兩個擱架濾波器，`QuietLoudnessStage`），不再走均衡器頻段，聽感電平來自裝置的音量曲線以及「你的耳機聲音有多大？」（−10/0/+10 dB）；從 80 phon 起逐位元精確地關閉。細節、測量值與來源：[耳機.md](../KOPFHOERER.md)。開關現在只在「耳機」Sheet 裡（與影片共用）；音樂的聲音 Sheet 有一行導到那裡，開啟時顯示目前音量下的低音提升（最多 +10 dB）。數值仍存在同一個鍵（`quietFull`），所以以前打開的開關維持開啟。

音量正規化只讀 Media3 1.11.1 真正提供的中繼資料：LAME MP3 Info 的 ReplayGain、Vorbis 註解，以及 ReplayGain 或 R128 的 ID3 `TXXX`。曲目值優先於專輯值。R128 值（`R128_TRACK_GAIN`、`R128_ALBUM_GAIN`）對應 EBU R 128，也就是 −23 LUFS（RFC 7845，第 5.2 節；EBU R 128（2014），第 h 點），ReplayGain 2.0 對應 −18 LUFS；因此 Ordo 把 R128 值加 5 dB 換到 ReplayGain 的基準，否則帶 R128 標籤的 Opus 會小聲 5 dB（`ReplayGainMetadataTest`）。−18 LUFS 寫在 hydrogenaudio 的 ReplayGain 2.0 規格裡，該站拒絕自動抓取（Cloudflare）；這裡這個數值由 RG2 掃描器 rsgain 的文件佐證。一旦有東西可能把電平拉高（手動提高音量、音量均衡、拉高的均衡頻段、前置增益、低音），DynamicsProcessing 的限幅器就用 −1 dB 而不是 −0.1 dB（EBU R 128：最高 −1 dBTP）；未處理的音樂維持 −0.1 dB。

開啟**均衡音量**後，前置放大會加到算出的目標電平上。測量期間暫不套用前置放大。測量沒有結果或無法測量時（例如沒有標籤的網路檔案），前置放大單獨生效。與「音量超過 100%」同時使用時，`TruePeakLimiter` 也會限制峰值。

Ordo 在背景依 ITU-R BS.1770 測量沒有標籤的本機檔案。已知長度至少 90 秒且可跳轉時，Ordo 均勻選取 12 段，每段 4 秒。每段的前 200 毫秒用於穩定濾波器，不計入測量。測量區塊不跨越片段邊界。`LoudnessAnalysis` 依路徑、大小和修改時間快取相對於 −18 LUFS 的增益。只有完整測量才提供峰值。

`LoudnessMeterTest` 用標準的表格核對濾波器係數（48 kHz）、校準（997 Hz、0 dBFS、單聲道：−3.01 LKFS，在 44.1 與 48 kHz），EBU Tech 3341 案例 1（立體聲 −23 dBFS：−23.0 LUFS）以及門限。媒體檔案不可信，所以解碼有限制：開頭以及每次格式變更都要是合理格式（1–8 聲道、8–384 kHz、16 位元或浮點），最長比標示的時長多 10 %（絕不超過 4 h），執行最多 30 s，解碼器 5 s 沒有輸出就中止。逾時、解碼器停滯或測量中斷後，下次播放或重新開啟均衡音量時可重試。舊的失敗紀錄會重新檢查，有效測量值會保留。

Media3 並未涵蓋每一種容器／標籤變體；程式碼裡為此有明確的 `TODO(TagLib)`，沒有自己發明的解析器。

另外已儲存且即時生效的設定有：速度 0.5–2.0、音高 1.0（`PlaybackParameters`），跳過靜音，單聲道混合，音訊焦點為暫停或降低音量，以及「連接耳機時繼續播放」（預設關閉）。自己的音訊焦點控制器從 Android 8 起使用 `AudioFocusRequest`；較舊版本上，壓低音量時由 Ordo 自己降低音量。睡眠定時器提供 15／30／45／60 分鐘與曲目結束時，在最後十秒線性淡出並暫停。Media3 平常的無縫播放維持不變、保持啟用。

已規劃、不在這一步：交叉淡出 0–12 s。Media3 1.11.1 沒有內建的播放器過渡；正確的做法需要兩個同步的播放器，或一條自己的混音管線。同樣地，Media3 沒有露出的 ReplayGain 變體仍計劃用 TagLib。

原始來源：[`DynamicsProcessing`](https://developer.android.com/reference/android/media/audiofx/DynamicsProcessing)、[`Equalizer`](https://developer.android.com/reference/android/media/audiofx/Equalizer)、[`BassBoost`](https://developer.android.com/reference/android/media/audiofx/BassBoost)、[`Virtualizer`](https://developer.android.com/reference/android/media/audiofx/Virtualizer)、[`PlaybackParameters`](https://developer.android.com/reference/androidx/media3/common/PlaybackParameters)、[`setSkipSilenceEnabled`](https://developer.android.com/reference/androidx/media3/exoplayer/ExoPlayer#setSkipSilenceEnabled(boolean))、[`Mp3InfoReplayGain`](https://developer.android.com/reference/androidx/media3/extractor/mp3/Mp3InfoReplayGain)、[音訊焦點](https://developer.android.com/media/optimize/audio-focus)、[尚未解決的 Media3 交叉淡出議題](https://github.com/androidx/media/issues/2)。

### 輸出：原樣、相符取樣率、硬體卸載（`player/output/`）

狀態 20.11.2026，只有程式碼與單元測試；這些都還沒用真正的 USB DAC 驗證。

- **Bit-perfect 輸出到 USB DAC**（聲音 Sheet，Android 14 起，出廠關閉；卡片有 USB 圖示，以及一道原樣進入輸出的波浪）：若輸出是 USB DAC，而且依 `AudioManager.getSupportedMixerAttributes` 它有一個 `MIXER_BEHAVIOR_BIT_PERFECT` 的 Mixer，`HiResOutput` 就為每一首正好設上該曲的格式（對 `USAGE_MEDIA` 呼叫 `setPreferredMixerAttributes`）。決定按每一首做（`OutputPolicy.songBitPerfect`）：只有 DAC 能 bit-perfect 接受正好是它的取樣率、聲道數與位元深度時，所有 Ordo 的級才被繞過（`OutputPolicy.bypassed`：聲音、平台效果、音量均衡、限幅器增益、速度、跳過靜音、單聲道、平衡）；儲存的設定還在，Sheet 會說出來。以來源的位元深度為準，就是提取器回報的那個（FLAC STREAMINFO、WAV／ALAC PCM；MP3／AAC／Opus 視為 16 位元，標記那時只顯示取樣率），不是解碼器的輸出：只有 Mixer 的位元數至少和來源一樣，而且取樣率與聲道相符，才是 bit-perfect。平台的 renderer 在解碼器啟動前就回報格式（`AudioRenderersFactory.buildAudioRenderers`）。16 位元以內的曲目解成 16 位元並這樣送出（純 16 位元 DAC 上也是 CD 品質）；更深的曲目以浮點進來。Hi-Res（24 位元）在這個模式裡由 Media3 解成浮點（到 24 位元都精確），`HiResAudioSink` 再無損地裝進 DAC 的 32 或 24 位元整數（`PcmPacking`）；它若只有浮點，就送出浮點。因為 `DefaultAudioSink` 在建立時就固定是否輸出浮點，`HiResAudioSink` 持有兩個 sink（一個混音、帶音效鏈，一個純的、不帶），只在 `configure` 裡切換；開啟或關閉、插入或拔除時，服務重建解碼器與 sink（`stop`／`prepare`，位置保留）。拔除或關閉：`clearPreferredMixerAttributes`，Mixer 交回 Android。沒有 bit-perfect Mixer 符合這首（例如單聲道，或 DAC 做不到的取樣率）時，它就完全正常地帶著所有聲音設定走下一級，Sheet 安靜地說「DAC 無法原樣播放這首歌曲」。播放器裡那時在專輯下方小字顯示「Bit-perfect · 24/96」（工作階段附加資料）。
- **相符的取樣率**（Android 14 起，一律）：若輸出有一個普通 Mixer（`MIXER_BEHAVIOR_DEFAULT`）帶著這首的取樣率，Ordo 就設上它，讓 Android 不必轉換；否則安靜地維持原樣。Ordo Video 的聲音也適用（那裡從不 bit-perfect：混音、唇音同步延遲與限幅器一律運行）。影片播放器的訊號路徑現在從 `getPreferredMixerAttributes` 讀取 Mixer 取樣率，並在輸出那一行顯示「無損直通」或「硬體卸載」。暫停時音樂服務交回 Mixer（Ordo Video 因此拿到一個普通的），播放時再設回去；每個播放器在釋放時只刪掉仍屬於自己的那一項設定。JVM 測試為此需要兩個小的測試替身（`app/src/test` 下的 `android.text.TextUtils`、`android.util.Pair`），否則 Media3 的 MP4 解析器會撞上 android.jar 的 stub。
- **硬體卸載**（電池）：沒有任何 Ordo 的級開啟，而且也不是 bit-perfect 時，服務允許 Media3 硬體卸載（`AudioOffloadPreferences`、`AUDIO_OFFLOAD_MODE_ENABLED`，並要求無縫）；任何開啟的級都會關掉它（`OutputPolicy.offloadAllowed`）。音軌是否真的在卸載中運行，由 `onAudioTrackInitialized` 回報；那時播放器顯示「硬體卸載」。Media3 只卸載裝置回報能做的；電池測量尚未做。
- **無縫：** Media3 切掉編碼器延遲與填充（`TrimmingAudioProcessor`，硬體卸載時經 `setOffloadDelayPadding`）。`GaplessTrimTest` 用 ffmpeg 產生的檔案（`app/src/test/resources/gapless/make-fixtures.sh`）檢查數值有到達：MP3（LAME／Xing）、MP4 裡的 AAC（iTunSMPB 與編輯清單）、Opus（Pre-Skip），以及切掉的正好是對的那些取樣。

測試：`OutputPolicyTest`（何時 bit-perfect、取樣率對齊、系統；每一級關閉時的硬體卸載；繞過各級；儲存設定；顯示「24/96」；精確裝箱與限制）。在接上 USB DAC 的裝置上要檢查的：見 PR。

來源：[`setPreferredMixerAttributes`](https://developer.android.com/reference/android/media/AudioManager#setPreferredMixerAttributes(android.media.AudioAttributes,%20android.media.AudioDeviceInfo,%20android.media.AudioMixerAttributes))、[`AudioMixerAttributes`](https://developer.android.com/reference/android/media/AudioMixerAttributes)、[`AudioOffloadPreferences`](https://developer.android.com/reference/androidx/media3/common/TrackSelectionParameters.AudioOffloadPreferences)；Media3 1.11.1 的 `DefaultAudioSink`（沒有應用程式處理器的浮點路徑，`shouldUseFloatOutput`）。

## 獨立的應用程式圖示

設定 › 內建應用程式可分別為 Ordo Music、Ordo Video、Ordo Images、[Ordo Text](ORDO-TEXT.md) 和 [Ordo PDF](PDF.md) 啟用獨立主畫面圖示。側邊選單可單獨設定。新應用程式會自動加入一次，之後保留你的選擇。`launcher/BuiltInApp.kt` 列出別名前綴，例如藍色的 `MusicAlias` 和 `PdfAlias`。

- **開關：** Alias 在資訊清單裡是 `android:enabled="false"`。開關經由 `PackageManager.getComponentEnabledSetting` 讀取真正的狀態（打開頁面時讀，不從某項設定讀），所以重新安裝或啟動器重啟之後仍然正確。開：`setComponentEnabledSetting(…, ENABLED, DONT_KILL_APP)`，並安靜地說明主螢幕可能要一會兒。關：`DISABLED`，圖示消失。Ordo 的主圖示永遠留著。
- **Play 政策：** 從來不會自動打開；只經由開關，而且同一個開關可以立刻還原。這遵循「Deceptive Behavior」：“We don't allow apps that make changes to the user's device settings or features outside of the app without the user's knowledge and consent”（包含圖示以及應用程式在主螢幕上的呈現），而且很容易還原（第 2.2.1 節）。
- **圖示樣式：** Takt（英文 Pulse）是預設；三張圖片卡片各顯示音樂、影片、圖片、文字和 PDF 的五個圖示。Intarsien（Inlay）與 Faltwerk（Fold）可供選擇。Android 7 使用圖層清單，Android 13 以上提供主題圖示的單色層。Ordo 主圖示維持不變。
- **圖形與別名：** Pulse 向量圖位於 `res/drawable/ic_launcher_*_pulse_*.xml`。所有既有別名名稱都保留。每種樣式的每個應用程式都有八種顏色的別名；藍色別名仍為 `MusicInlay` 和 `MusicFold`，其他例如 `MusicInlayTeal`。選定的顏色適用於三種樣式。切換樣式以 `DONT_KILL_APP` 切換已啟用的應用程式別名，不會結束 Ordo。
  從 1.8.0 升級後首次切換樣式時，藍色的 Inlay 和 Fold 圖示也會還原先前儲存的顏色。
- **顏色適用範圍：** 顏色選項套用於 Pulse、Inlay 和 Fold。
- **圖示顏色：** 在設定 › 內建應用程式 ›「圖示顏色」裡，Ordo 自己以及每個有圖示的內建應用程式都有一行：啟動器拿到的那個圖示（alias 的 `ActivityInfo.loadIcon`，55 dp），下面是所選顏色的名稱加一個色點（不靠分辨顏色也能讀），以及八個圓形色塊（55 dp 高的輕觸區裡一個 40 dp 圓，有勾與環，TalkBack「圖示顏色 綠色，已選擇」），手機上每行四個、拉滿寬度，從 472 dp 起八個排成一行、固定間隔 15 dp。色塊與頁面對比低於 3:1 時（深色模式的石墨灰）得到一條 2 dp 的 `colorOutline` 邊。視窗從 610 dp 起，頁面是置中、最多 610 dp 的欄（`phi_content_max`），顏色列放在自己的卡片上（圓角 21 dp，間距 13 dp）；手機仍是一份單純的清單。最後一行之後，清單再留 34 dp，另外加上導覽列的內縮。顏色：藍色（預設，也就是原來的圖示）、青色、綠色、琥珀色、紅色、粉色、紫羅蘭、石墨灰；每一種與白色圖示至少有 4.5:1 的對比（腳本會檢查）。Android 不能在執行時把啟動器圖示重新上色，所以每種顏色有自己的 `activity-alias` 與調適圖示（前景與單色層共用，背景各自）。藍色是手寫的原件，另外七個由 `utils/launcher-icon-colors.py` 寫出（清單 `APPS`：每個新應用程式一行，再加上它在 `BuiltInApp` 的項目）。切換：先打開新的 alias，再關掉其他的，`DONT_KILL_APP`，所以絕不會沒有啟動器項目（`IconAliases.switchesFor`）。Ordo 自己的圖示要等 Ordo 在背景才換（`ProcessLifecycleOwner` 的 ON_STOP）；在那之前，它那一行的圖示下面寫著「離開 Ordo 後更改」，帶一個小時鐘圖示。若 Ordo 先前已結束，下次啟動會把儲存的顏色與目前開啟的 alias 對齊，並在下一次 ON_STOP 切換（`LauncherIcons.reconcile`、`IconAliases.needsReconcile`）。原因：One UI 在 Galaxy Tab S9 Ultra（Android 16，17.11.2026）上，一旦關掉 Ordo 用來啟動的那個 alias，就會連設定頁一起關掉 Ordo 的工作。音樂的顏色在圖示關閉時也會儲存，打開時使用。頁面在打開時從系統讀取顏色。
- **Ordo 自己的圖示從這次變更起是一個 alias**（`launcher.HomeAlias`，資訊清單裡唯一開啟的那個），`HomeActivity` 本身不再有 `LAUNCHER`（只留電視用的 `LEANBACK_LAUNCHER`）。更新時的後果：有些啟動器會拿掉已經放在主螢幕上的 Ordo 圖示，因為它的元件不再出現在啟動器裡；在應用程式清單裡它立刻又在。每次換色也可能這樣，換完之後的訊息會說出來。釘選的捷徑（`ShortcutManagerCompat`，目標 `FileListActivity`）、通知（`Intent(…, HomeActivity)`）與 FileProvider 都不指名啟動器元件，因此不受影響。
- **它打開什麼：** `MusicLauncherActivity`：一律是音樂庫（見下），就算存著播放佇列也一樣。它絕不會自己跳進播放器。
- **獨立的應用程式：** Ordo Music 跑在自己的工作裡（`taskAffinity` 為 `me.zhanghai.android.files.music`，`documentLaunchMode=intoExisting`），並在最近使用的應用程式裡作為檔案管理器旁邊的一張自己的卡片，名稱「Ordo Music」、音樂圖示（兩者也在活動本身上，不只在 alias 上）。音樂庫或它的迷你播放器打開的播放器留在這個工作裡；從音樂庫「返回」會離開 Ordo Music，不會進到檔案管理器。從檔案清單點一首，仍像以前一樣在檔案管理器的工作裡打開播放器。
- **測試：** `BuiltInAppTest`（顏色與樣式別名、圖形、單色層、預設關閉除 Ordo 藍外、每個啟用的應用程式正好一個 alias）、`LauncherIconsTest`、`IconResourcesTest` 和 `PlaybackResumeTest`。裝置檢查仍在 `e2e/launcher-icons.sh` 與 `e2e/icon-colors.sh`。

## 音樂庫（Ordo Music）

**更多**先顯示目前資料庫可用的操作，例如新增音樂資料夾或管理播放清單。我的最愛清單可重新排序，無法重新命名或刪除。**外觀**提供顏色與圖示，**Ordo Music** 提供設定與**開啟 Ordo**。側邊選單與選取操作列維持不變。

在音樂播放器中，**更多**會開啟與播放器同色的面板。**播放**中有**播放佇列**，有歌詞時還會顯示**歌詞**。**檔案**下會依來源依序顯示**編輯資訊**、**在資料夾中顯示**和**刪除**。沒有可用操作時隱藏該群組。

狀態：17.11.2026。外觀以 Samsung Music（One UI）為範本，不是它的功能。

- **頂端：** 大標題「音樂」，像 One UI 那樣一開始在一個 144 dp 高的區域底部（`music_header_height`），捲動時移進列裡（`CollapsingToolbarLayout`）；下面釘著六個分頁：歌曲 · 專輯 · 演出者 · 播放清單 · 收藏 · 資料夾（依使用；播放清單與收藏就是側邊選單裡的那些畫面，側邊選單會一併選中分頁），做成圖示在文字旁的膠囊，高 48 dp，內距 13 dp，選中的是 `colorSecondaryContainer` 的膠囊（在 Material 2 主題裡是主色的 16 %），換頁時有彈性地滑到新分頁（系統沒有動畫就直接跳）。六個塞不進寬度時（電話、W90 直向），這一行橫向捲到邊緣，沒有標籤被截短或拆開；平板上六個以相等間距排在內容欄的開頭，欄寬低於 760 dp 時（直向平板、側邊選單旁邊）圖示在文字上方。分頁列下方、迷你播放器上方，清單以 55 dp 柔和地淡出（`requiresFadingEdge`，像 iOS 26 的「soft scroll edge」），而不是硬切；只有那裡還有內容繼續時漸層才出現，所以靜止時第一首完整看得到。有歌詞的歌曲（旁邊一份 .lrc，或內嵌）在時長前顯示歌詞圖示（「有歌詞」；平板上每一行都為它留位置，兩欄的時長才正好上下對齊）；輕觸它會直接在歌詞中打開播放器。一首有沒有歌詞只對看得到的行檢查（`LyricsRepository`，最多同時兩個，不在 UI 執行緒），並按路徑記住到下次載入媒體庫。放大鏡依標題、演出者、專輯，以及（資料夾時）路徑，在本機過濾目前的分頁或打開的頁面；它開著時，大標題讓位。
- **來源：** 所有儲存空間上的 `MediaStore.Audio.Media`：音樂與 Podcast，Android 10 起再加上有聲書（`IS_MUSIC`、`IS_PODCAST`、`IS_AUDIOBOOK`），但不含鈴聲、通知音、鬧鐘或錄音；也不含指向已不存在檔案的列。在 Ordo Music › 設定 ›「額外音樂資料夾」裡，可以用 Ordo 的資料夾選擇器加入本機資料夾，並逐一移除；變更立刻生效，「確定」關掉編輯器。`queryMusic` 在背景遞迴搜尋它們，並帶中止點，只收播放器支援的音訊 MIME 類型的副檔名，而且只有 `MediaMetadataRetriever` 打得開的檔案。成功讀到的標籤依路徑與修改時間有限度地快取；因此語音錄音、廣播劇與 `.nomedia` 資料夾也能用，不必每次啟動都把沒變的檔案再讀一遍。MediaStore 已經給過的路徑，以及重疊的額外資料夾，只出現一次（`MusicStore.kt`，過濾測試在 `MusicStoreTest`）。沒有選額外資料夾時，就維持原來的 MediaStore 查詢。媒體庫、資料夾、搜尋與播放清單都從這一次查詢解析所有曲目。`MusicLibrary` 只允許播放器會播的格式（`isPlayableAudioMimeType`），隱藏檔案與資料夾（路徑中有一段以「.」開頭）只有在「顯示隱藏檔案」開啟時才納入，和首頁一樣，並用裝置語言的 `Collator` 排序（變母音排在基本字母的位置）。未知的演出者與專輯（MediaStore「<unknown>」）排在最後。
- **歌曲：** 先是「全部隨機播放 (N)」，然後所有歌曲，48 dp 封面（圓角 8 dp）、標題、「演出者 · 專輯」與時長；快速捲動列（`me.zhanghai.android.fastscroll`）。 看不到任何內容的標題標籤（空白、空格、零位元組、位元組順序標記）一律視為沒有標題：清單、播放器、迷你播放器、播放佇列與通知都顯示檔名（`player/SongTitle.kt`，測試 `SongTitleTest`）。
- **專輯：** 網格，正方形封面（圓角 13 dp）、專輯與演出者；邊距 21 dp，欄與列之間 13 dp，封面 → 標題 8 dp，標題 → 演出者 5 dp。電話上欄數 =（寬度 − 2 × 21 + 13）÷（144 + 13）dp，至少兩欄；平板上從共同的內容寬度來，格子從 180 dp 起。專輯頁以大封面開始（電話寬度的三分之二，最多 233 dp，圓角 21 dp）、專輯、演出者與「N 首歌曲 · 總時長」，下面是「播放」與「隨機播放」；曲目依 MediaStore 的 `TRACK`（CD × 1000 + 編號）排列，顯示曲目編號而不是重複的封面，只有演出者和專輯的不同時才有第二行。打開一個頁面時，大標題收起來。
- **演出者**用圓形圖片（最多四張專輯封面的拼貼，否則是漸層上的縮寫）與歌曲數，**資料夾**是資料夾方塊，最多四個小封面，數量與儲存空間下的路徑（「Music/Rock」；只是重複名稱的地方就省略）；直接在儲存空間上的資料夾叫「內部儲存空間」或「SD 卡」，而不是「0」（與 Ordo Video 相同）；兩者都打開一個頁面，有大圖、名稱與「N 首歌曲 · 總時長」，以及它們的曲目（演出者頁以專輯為第二行），「返回」回到分頁。
- **頁面：** 專輯、演出者或資料夾頁沒有大標題區；自己的頂端捲走之後，名稱才出現在列上。寬度從 600 dp 起，封面、名稱、資訊與「播放」／「隨機播放」固定在左側（38.2 %），曲目在右側捲動（61.8 %）。分頁列有 13 dp 邊距，膠囊才不會碰到螢幕邊緣。
- **側邊選單：** Ordo 自己的側邊選單（`NavigationListAdapter`，列、膠囊與展開的層次和檔案管理器相同），由列上的選單鍵或滑動打開；視窗寬度從 840 dp 起（橫向平板）就固定在旁邊（`layout-w840dp`、`PersistentDrawerLayout`），否則只把音樂庫壓暗三分之一。頂端：圖示與名稱「Ordo Music」，下面在有東西正在播或可以接續時，是小封面加上標題與演出者（打開播放器）。帶圖示的項目：媒體庫、最近播放、播放最多、收藏、播放清單、聲音、睡眠定時器（把聲音 Sheet 打開在定時器處）、設定（內建應用程式）、前往檔案管理器。每一列有自己穩定的識別碼，分隔線也有（`MusicNavigation`，測試 `MusicNavigationTest`）：相同的識別碼曾讓選單在 Galaxy Tab S9 Ultra 上當機。
- **播放紀錄：** `PlayHistoryStore` 在 Ordo 自己的設定裡記住每一首播了幾次、上次是何時（最多 500 首，只有 Ordo 自己的路徑，絕不是其他應用程式的 `content://`，什麼都不離開這部裝置）。服務在一首開始播放時計一次；同一首的暫停與繼續不重新計。「最近播放」與「播放最多」由此顯示仍在音樂庫裡的曲目，帶「播放」與「隨機播放」。
- 在 Ordo 中重新命名或移動檔案或其所在的資料夾時，收聽進度、播放記錄、播放清單和最愛中的項目都會保留。從垃圾桶還原檔案後，也可以從上次的位置繼續收聽。
- **有聲書與 Podcast 的位置（#271）：** `LongFormPositionStore` 在 Ordo 自己的設定裡記住每一個檔案的位置、時長與上次播放時間（`audio_long_form_positions`，和 `PlaybackStateStore` 一樣不屬於備份），鍵是播放佇列的媒體 ID；最多 300 筆，最舊的先去掉。Android 把它標成有聲書或 Podcast 時（`IS_AUDIOBOOK`、`IS_PODCAST`，由 `isMarkedLongFormBlocking` 逐檔在與媒體庫相同的儲存空間上讀取，媒體庫裡是 `MusicSong.markedLongForm`），或時長至少 20 分鐘時（`isLongForm`），這首就算長的；其餘是歌曲，從 0 開始。服務在 `persistPosition` 的 5 秒節拍、暫停、停止、換曲與 `onDestroy` 時寫入位置。位置到 10 s 以內，以及檔案結束之後，項目仍保留（那時存成已聽完，它絕不會接續，也不顯示進度）；只有超過 300 筆的上限時才去掉，若檔案不見了（查看時，不做掃描搜尋），或用「從頭開始」。只有明確的開始才接續：新的播放佇列（`onSetMediaItems`，起點 0），或使用者在佇列裡跳（下一首、上一首、輕觸；服務在換過之後設上位置），而且只有儲存的位置超過 10 s、又不在結尾時。播放佇列自己往下走時，下一檔一律從 0 開始，也不搜尋；舊檔存成已聽完。儲存的播放佇列（`PlaybackResume`）保留自己的位置。服務要等播放器把接續的檔案報成目前曲目，才經由工作階段附加資料報出接續；播放器與迷你播放器在連上時也讀這些附加資料，並顯示六秒「從 1:23:45 繼續播放」，帶「從頭開始」（跳到 0 並丟掉位置）。專輯頁或資料夾頁上的「播放」，若其中超過一半的檔案是長的，就從上次儲存的那個檔案開始（那個已聽完就從下一個，它是最後一個就從第一個；`bookStartIndex`）；輕觸一個章節就以該章節自己的位置播放。有可接續位置的列，在平常那一行之前顯示「1:23:45 / 5:02:11」。測試：`LongFormPositionStoreTest`、`e2e/music-audiobook-position.sh`。
- **正在播放的那首：** 輕觸工作階段裡正在播的那首，只打開播放器；它從自己的位置繼續播（或暫停），沒有新的播放佇列，也不跳回開頭，從另一份清單點也一樣（`MusicLibrary.isSameSong`，測試在 `MusicLibraryTest`）。
- **播放：** 一首歌會啟動它所在的清單（搜尋之後是過濾過的），從這一首經由 `AudioQueueRequests` 開始，和檔案清單一樣，並打開播放器；「隨機播放」把清單洗一次（每一首正好一次）。超過 1000 首時，播放佇列仍是以輕觸那首為中心的 1000 首視窗（`queueWindow`，和資料夾同一條界限）。
- **播放佇列：** 拖曳結束後，整列重新整理會透過 `RecyclerView.post` 排到目前的版面配置程序之後；`clearView` 不會在 `isComputingLayout` 期間呼叫 `notifyDataSetChanged`。
- **正在播放，⋮：** 工作階段裡的那首用強調色（淺色主題裡會壓暗到在表面上以 4.5:1 可讀）；封面上方（專輯頁上則在編號的位置）有三根安靜移動的長條，播放時動，暫停或動態關閉時靜止（`EqualizerBarsView`、`Motion.any`）。每一列右側有一個 48 dp 的 ⋮：「下一首播放」與「新增到播放佇列」（只有已有播放佇列時，經 `MediaController.addMediaItem`，並有短確認）以及「顯示檔案」（父資料夾的檔案清單，捲到該檔並選中）。
- **封面：** 每一首顯示自己的圖：檔案裡內嵌的（`SongCoverFetcher`，鍵含修改時間，標籤編輯器換的新封面才會立刻出現），否則是專輯圖。MediaStore 會把一個資料夾裡沒標籤的曲目收成一張專輯；只用專輯圖時，資料夾頁每一列都是同一張封面（Galaxy Tab S9 Ultra，18.11.2026）。專輯、演出者與資料夾仍用（Android 10 起 `…/audio/albums/<id>`，否則 `…/audio/albumart/<id>`），並安靜地交錯淡入。沒有圖時，`MusicPlaceholderDrawable` 從八組柔和配色裡畫一條漸層，依名稱選（`String.hashCode`，所以永遠一樣），加上縮寫與一個小圖示；網格、列、頁面頂端與迷你播放器就不會是一整面相同的灰方塊。
- **迷你播放器：** 有東西在播，或播放佇列可以接續（`PlaybackStateStore` + `restorableState`）時，清單下方（不是蓋在上面，最後一列仍完整看得到）有一張圓角卡片（圓角 21 dp），帶封面、標題、演出者、播放／暫停、「下一首」（48 dp，沒有下一首時變灰）以及一條 3 dp 的進度線，像播放器一樣經一個 `MediaController` 更新（每秒一次）。寬視窗上它和清單一樣最多 610 dp 寬、置中。輕觸經 `createResumeIntent` 打開播放器；沒有正在進行的工作階段時按播放，會讓服務接續儲存的播放佇列（`onPlaybackResumption`）。若那時已沒有東西可接續，播放器關閉，音樂庫留著。
- **沒有儲存空間存取權：** 一段安靜的文字與「允許存取」（Android 11 起是 Ordo 的「存取所有檔案」頁，更早是儲存空間權限）；沒有音樂時是一句友善的提示，沒有結果時是「未找到與「…」相關的內容」。
- **外觀：** 顏色來自淺色或深色主題，間距來自 φ 數列（邊距 21 dp，列 8 dp），列至少 55 dp，按鈕至少 48 dp，不斷字。電話上清單最多 610 dp 寬（`phi_content_max`）。平板上，歌曲、分頁、清單、專輯網格與迷你播放器共用一個內容寬度（`musicContentWidthDp`）：600 dp 起邊距 34 dp，840 dp 起為 max(寬度的 61.8 %，寬度 − 2 × 55 dp)，最多 1100 dp，置中；內容寬度從 840 dp 起，歌曲、演出者、資料夾與播放清單排成兩欄。迷你播放器的淡入與封面交錯只有在 Ordo 的動態設定允許時才做（`Motion.any`）。TalkBack 把整列當一整句唸，迷你播放器則是「正在播放：標題，演出者」。
- **測試：** `MusicStoreTest`（MediaStore 類別，以及額外資料夾的音訊過濾、重複、中止與中繼資料快取）、`MusicLibraryTest`（Collator 排序、格式過濾、隱藏檔案、重複列、依專輯／演出者／資料夾分組、專輯內的曲目順序、搜尋、隨機包含每一首正好一次、播放佇列視窗、縮寫與每個名稱固定的預留色）、`PlayHistoryStore` 測試（計數、順序、上限、編碼）；在裝置上 `e2e/music-library.sh`（也包含：`dumpsys activity recents` 裡自己的工作，「返回」會離開應用程式）。

### 選擇、播放清單與收藏

- **選擇：** 長按一首就選中它（封面變成強調色並打勾，列著色），再輕觸可以把歌曲加進來或拿掉；列上顯示「已選擇 N 項」，以及對全部的：「播放」（只有這些歌曲，取代播放佇列，#632）、「下一首播放」與「新增到播放佇列」（已有播放佇列時）、「新增到播放清單…」、「新增到收藏」、「全部編輯」（標籤編輯器）。「返回」或 ✕ 結束選擇。選取超過 1000 首歌曲並輕觸「播放」時，Ordo 會短暫提示只播放前 1000 首。
- **播放清單**是 `Music/Playlists` 裡的 M3U8 檔（`PlaylistStore`），其他音樂應用程式才讀得到：`#EXTM3U`，然後每行一個路徑，相對於清單所在的資料夾（「../Rock/song.mp3」）。也讀絕對路徑、`file://`、Windows 分隔字元，以及其他應用程式的 `.m3u`。儲存時先寫複本再重新命名。新清單：「新增到播放清單…」›「建立播放清單」（名稱變成不含禁用字元的檔名）。一份清單從側邊選單打開，帶「播放」與「隨機播放」；⋮ 從清單移除一首，上方的資源回收筒刪掉清單（歌曲本身留下）。
  歌曲選取、開啟的選擇對話方塊和已輸入的新名稱，會在設定變更及程序重新啟動後恢復（路徑總計不超過 50,000 個字元，約數百首曲目；更多內容無法安全放入儲存狀態）。
- **收藏**是清單 `Music/Playlists/Favorites.m3u8`：播放器列上的愛心（只對 Ordo 自己的檔案）、「新增到收藏」／「從收藏中移除」在歌曲的 ⋮ 與選擇裡，側邊選單有自己的「收藏」項目。移入保險庫的歌曲會從 `Music/Playlists` 的所有清單中消失，包括其他應用程式的清單，其餘各行保持不變（前提是清單可寫入）；從保險庫還原後，它會回到原來的位置。播放佇列也會移除它（還原後不會自動加回）；如果正在播放，則繼續播放下一首。
- 測試：`PlaylistsTest`（相對路徑來回，含 Unicode、別人的 M3U 變體、重複、移除、收藏開／關且排在最前、暫存檔不留殘餘、由曲目產生的檔名、路徑正規化）；`e2e/music-library.sh` 長按選兩首、建立清單、在裝置上檢查 M3U8 檔、在側邊選單打開它，並把一首加進收藏。測試清單之後會刪掉，收藏裡只去掉測試曲目。

### 音樂指令（`MusicActions`）

一個介面，給語音指令或以後在裝置上的助理對音樂所要的一切，走和按鈕相同的路（`viewer/audio/MusicActions.kt`）：

- `play(MusicFilter, shuffle)`：依搜尋文字、演出者、專輯、類型、年份、資料夾、播放清單、收藏、最近或播放最多、加入或變更自何時起、時長從／到、格式（副檔名）與上限找出曲目；新的排在前面，清單維持自己的順序。`playNext`／`addToQueue`、`setSleepTimer(分鐘, 曲目結束時)`、`setKlangPreset`。規則在沒有 Android 的 `MusicSelection` 裡（`MusicActionsTest`）；Ordo Music 裡的「下一首播放」與「新增到播放佇列」已經走這條。類型需要 Android 11（MediaStore 欄位）。
- **系統的「播放 X」：** 助理經 `playFromSearch` 送來只有搜尋文字的一筆。服務在 `onSetMediaItems`／`onAddMediaItems` 接受它，在 Ordo 自己的音樂庫裡搜（標題、演出者、專輯、類型）並播放結果；沒有搜尋文字就全部隨機，沒有結果則這次要求失敗。只有受信任的控制器可以搜尋（系統應用程式，例如助理，`ControllerInfo.isTrusted`），否則一個應用程式可以靠猜測把音樂庫讀出去。外面來的 URI 絕不會被打開。

### 編輯資訊（標籤編輯器）

狀態：17.11.2026。Belkis 的願望：「最好再整合一個 ID3 編輯器……但要時時想到易用性。」

**函式庫，已對照原始來源檢查：**

| 候選 | 授權 | 現況 | Android | 決定 |
|---|---|---|---|---|
| jaudiotagger 3.0.1（`net.jthink:jaudiotagger`） | LGPL-2.1 或更新版本（[license.txt](https://bitbucket.org/ijabz/jaudiotagger/raw/master/license.txt)），與 GPL-3.0 相容 | 最後發行 14.10.2021（[Maven Central](https://repo1.maven.org/maven2/net/jthink/jaudiotagger/maven-metadata.xml)） | 純 Java（沒有 16 KB 問題），使用 `java.nio.file`（Android 8 起），AWT／ImageIO 只用在 `StandardArtwork`／`StandardImageHandler`，Android 模式（`TagOptionSingleton.setAndroid(true)`）會繞過它們 | **選用**：MP3（ID3v2，Ordo 寫 v2.3）、FLAC 與 Ogg Vorbis（Vorbis 註解）、M4A／MP4（atoms） |
| 經 JNI 的 TagLib | LGPL-2.1／MPL-1.1 | 仍在維護 | 每個 ABI 自己的原生函式庫、16 KB 對齊、組建更久 | 捨棄：同樣的結果，卻有成本與風險 |
| 自己的寫入器 | – | – | – | 捨棄：一個錯誤就會毀了檔案 |

Opus 檔案 Ordo 讀、但不寫：jaudiotagger 3.0.1 沒有 Opus 寫入器（JAR 裡沒有 `audio/opus`）。這個函式庫在 R8 下完整保留（`-keep class org.jaudiotagger.**`），因為它用類別名稱建立 ID3 框架；JAR 有 1.17 MB。

**它如何運作：**

- 進入：一首歌的 ⋮（「編輯資訊」），專輯、演出者或資料夾頁列上的「全部編輯」（該頁所有曲目），以及播放器中的「更多 › 檔案」（只對 Ordo 自己的檔案；其他應用程式的 `content://` 曲目不動）。長按的多重選擇還沒有。
- 全螢幕，風格和音樂庫一樣：封面（電話 144 dp，欄位才從第一屏開始；平板 233 dp），帶「更換封面」（系統的圖片選擇，最多 10 MB）與「移除」，下面三張卡片，每個欄位有圖示：標題、演出者、專輯、專輯演出者 · 曲目 共 總數、光碟、年份、類型 · 歌詞（不含時間標記）。多個檔案時，值不相同的欄位顯示「多個值」，只有裡面寫了新內容才寫入。
- 儲存是列上的一個勾（48 dp，TalkBack「儲存」）；空欄位用次要文字色顯示自己的名稱，每個欄位都有圖示，「共」也有。
- 儲存前檢查：年份四位數字，編號 1–999，曲目編號不超過總數。然後是所有變更的預覽（「標題：舊 → 新」、「涉及 N 個檔案」）。
- 儲存（`SongTagIo.write`）：在同一資料夾做檔案複本，把新資料寫進複本，重新讀取複本並比對每一項變更，然後複本才以重新命名取代原檔；在那之前原檔先備份到 Ordo 的快取。有任何失敗，原檔保持不變；多個檔案時，已經寫過的會把原檔放回去（全部成功，或全部不變）。然後 MediaStore 重新讀取檔案（`MediaScannerConnection`），音樂庫與播放器顯示新資料。
- 「資訊已儲存 · 復原」顯示 10 秒；「復原」把備份的原檔放回去；之後被其他應用程式更改過的檔案維持不變，並提示復原失敗。否則備份會刪掉（剩下的過一天也刪）。
- 只能讀、並友善說明（`TagEditRules`，測試 `TagEditRulesTest`）：在 Android 7 上，所有項目都打開編輯器並提示「編輯音樂資訊需要 Android 8 或更高版本。」，不載入 jaudiotagger；其他格式（Opus、WAV …）會說出格式，沒有「編輯副本」（複本也會是同一種格式）；Ordo 不能在原地修改的檔案（沒有授權的 SD 卡、受保護的資料夾），則提供「編輯副本」（複本在音樂資料夾）。
- 測試：`SongTagsTest` 在 MP3、FLAC、Ogg Vorbis 與 M4A 寫入並讀回所有欄位，含 Unicode，封面加回去再移除，清空欄位，多個檔案只寫有變更的，檢查年份與編號，並顯示模擬的錯誤在取代之前讓原檔一個位元組都不差；`e2e/music-library.sh` 給一個 MP3 與一個 FLAC 新標題，在音樂庫裡找到它，然後播放該檔。

尚未檢查：數以千計曲目的媒體庫（載入時間、記憶體）、Android 7–9 的專輯圖（`albumart`）、SD 卡、裝置上的 TalkBack。

尚未檢查：Pixel Launcher 與 One UI 如何顯示圖示、換色之後多快更新（來源對兩者都沒有佐證，見 `../MEDIEN-RECHERCHE.md`），「Ordo Music」在最近使用的應用程式裡是否真的有自己的一筆，以及編譯與測試（這個環境沒有 Gradle）。

## 安全性

播放器（`AudioPlayerActivity`）與服務（`AudioPlaybackService`）是 exported，因為媒體通知與 `audio/*` 的 `ACTION_VIEW` 需要這樣。從外面允許的是：

- **活動：** 只有呼叫端帶讀取權限、放在 `intent.data` 裡的 `content://`，經 Media3 的 `ContentDataSource` 讀取，絕不用 `PathDataSource`。指向 Ordo 自己提供者的 `content://`、`file://`、所有其他 scheme，以及所有路徑附加資料，都會被忽略，或用一句短提示拒絕，畫面自己關閉。Ordo 自己的畫面（檔案清單、`OpenFileActivity`、`OpenFileJob`）在處理程序內經 `AudioQueueRequests` 交出播放佇列；Intent 裡只有一個別的應用程式猜不到的隨機權杖（和 `ShowFileListLiveData.Request` 同一種做法）。
- **服務：** 只有 Ordo 自己的畫面可以設定或附加曲目（`onSetMediaItems`／`onAddMediaItems`）。唯一的例外是受信任控制器的搜尋（見音樂指令）：用 Ordo 自己的檔案回答。其他任何控制器，包括媒體通知，只拿到播放指令：播放、暫停、搜尋、上一首／下一首、停止、中繼資料與時間軸。`onPlaybackResumption` 只還原 Ordo 自己儲存的播放佇列。

尚未檢查：編譯與單元測試（這個工作環境沒有 Gradle），實機上的全部聲音功能（DynamicsProcessing、裝置均衡器、效果被拒、低音、接上真耳機的耳機房間音效、弱裝置上的混響運算負載、ReplayGain／R128、單聲道、平衡、速度、Skip Silence、無縫過渡、睡眠淡出、音訊焦點／壓低音量，以及耳機），Pixel 與 Galaxy Tab 上的播放與接續，通知與媒體按鍵，所有儲存空間提供者，大播放佇列，壓縮檔裡的曲目，連上之前旋轉裝置，橫向與 TalkBack，以及 API 24 與 25 上對不能搜尋的通道呼叫 `position()`。發布之前必須在測試裝置上跑 `e2e/audio-player.sh`，並錄下 Play Console 對 `mediaPlayback` 要求的影片。

## 串流到 Chromecast 與 Google TV

狀態：17.11.2026。實作 `../STREAMING-RECHERCHE.md` 的第 1 與第 2 階段，沒有 Google Play 服務，也沒有新的相依（`player/cast/`）。

- **操作：** 播放器頂端列的電視按鈕（「在電視上播放」）打開一個 Sheet：上方是安靜的搜尋動畫（一台電視，三個圓環在 2.4 s 內慢慢散開並淡出；減少動態時它們靜止），下面是「這部手機」以及每一個找到的裝置，帶名稱與型號，電視用電視圖示，揚聲器（依 TXT 的 `ca` 沒有影像輸出）用揚聲器圖示。列至少 55 dp 高。輕觸就連線（該列顯示「正在連線…」），然後 Sheet 關閉。串流期間，標題上方有一顆膠囊「正在 Wohnzimmer 上播放」；它的 × 結束串流，輕觸再打開 Sheet。「播放到…」仍打開系統的輸出選擇（藍牙、有線）。
- **搜尋：** `NsdManager` 找 `_googlecast._tcp`；名稱、型號與裝置 ID 來自 TXT 項目 `fn`、`md`、`id`。mDNS 跑在系統服務裡，Ordo 不需要 MulticastLock，也不需要新權限（`INTERNET` 與 `ACCESS_WIFI_STATE` 本來就有）。
- **連線與真偽：** 連接埠 8009 上的 TLS。Cast 裝置的 TLS 憑證是自我簽署且有效期短（Chromium openscreen 的 `cast_auth_util.cc`：最多四天；實測：48 小時），所以它什麼都證明不了，也不做釘選。Ordo 的 `TrustManager` 只接受現在有效、而且最多活四天的憑證，否則就丟出（不是「全部信任」，Play 說明 6346016）。然後是像 Chromium 發送端那樣的 Device Auth（openscreen，BSD-3-Clause，讀過並用 Kotlin 重寫，`CastDeviceAuth`）：用 16 個隨機位元組做 Challenge，裝置以裝置憑證、中繼憑證，以及對 `Nonce || DER(這次連線的 TLS 憑證)` 的簽章回應。Ordo 檢查回應帶著我們的 Nonce，把鏈建到 Chromium 附帶的兩個公開 Cast 根憑證之一（「Cast Root CA」與「Eureka Root CA」，在 `CastRoots.kt` 裡位元組相同，來源在檔案頭），規則與 openscreen 相同（除了根以外現在都要有效、CA 位元與路徑長度、金鑰用途、RSA ≥ 2048 位元、沒有未知的關鍵擴充），並用裝置憑證的金鑰驗證簽章（SHA-256 或 SHA-1，依裝置的回應）。有任何失敗，Ordo 就不連（「無法證明自己是正版 Cast 裝置」）。過期憑證像 openscreen 一樣沒有例外地拒絕；09.03.2025 過期的第 2 代 Chromecast 與 Chromecast Audio 中繼憑證也不例外，Google 已用韌體 1.56.467165 換掉它。撤銷清單（CRL，openscreen 裡是選擇性的）Ordo 不檢查。另外 Ordo 按裝置名稱記住裝置 ID 與已確認的裝置憑證金鑰（SharedPreferences `cast_device_pins`）：名稱可以自取，所以選擇清單把已知名稱配上不同 ID 顯示為「與之前不同的裝置」；若有另一個裝置用已知名稱出現，Ordo 在連線前先問（「這真的是 Wohnzimmer 嗎？」、「仍然連線」）。
- **協定：** 自己的 Cast V2 發送端（`CastClient`），Protobuf 的 `CastMessage` 用手寫（`CastMessage.kt`，4 位元組長度 + Protobuf，每則訊息最多 64 KiB），JSON 用 `org.json`。命名空間 connection（CONNECT／CLOSE）、heartbeat（每 5 s PING，20 s 沒有回應就中止）、receiver（LAUNCH Default Media Receiver `CC1AD845`、STOP、SET_VOLUME）與 media（LOAD，帶 URL、Content-Type 與 `MusicTrackMediaMetadata`（metadataType 3：標題、演出者、專輯、專輯演出者、曲目編號、`images` 裡的封面；沒有標題標籤就放檔名）、PLAY、PAUSE、SEEK、STOP、GET_STATUS）。參考：pychromecast 與 node-castv2（兩者都是 MIT），只讀過。
- **檔案伺服器**（`CastFileServer`，自己的程式碼）：只聽手機用來連到電視的那個位址上的一個空閒連接埠；只接受所選裝置 IP 的連線（其他的立刻關閉）；每個檔案拿到一個新的隨機 128 位元路徑，其他一律 404，沒有目錄。它正好提供正在播的那首和它的封面（內嵌的，否則是資料夾裡的 `cover.jpg`／`folder.jpg`／`front.jpg`／`album.jpg`，做成最長邊最多 1024 px 的 JPEG，放在自己的隨機路徑上，IP 規則相同），帶 `Range`（206、`Content-Range`、檔案範圍外 416）、`Content-Type`、`Content-Length` 與 CORS。讀取走 Ordo 的 `Path` 層，所以 SD 卡、SMB、SFTP 與 WebDAV 也可以；其他應用程式的 `content://` 走 `ContentResolver`。它只在串流期間運行。
- **播放：** 連上時，`CastPlayer`（一個帶 `DeviceInfo.PLAYBACK_TYPE_REMOTE` 的 Media3 `SimpleBasePlayer`）經 `PlayerTransferState` 接手播放佇列、曲目、位置、重複播放與隨機播放，工作階段經 `MediaSession.setPlayer` 拿到它。通知、鎖定畫面、媒體鍵與音量鍵（20 級，`SET_VOLUME`）然後控制電視；電視的 MEDIA_STATUS 作為播放器狀態回來。曲目結束時，Ordo 載入播放佇列的下一首。結束時（膠囊、Sheet、電視關閉、連線消失）Ordo 關掉電視上的應用程式（連線已經消失時除外），並在手機上以暫停接手曲目與位置。串流期間，一個 WifiLock 與一個 Partial-WakeLock 讓 Wi-Fi 與 CPU 保持清醒，因為 `WAKE_MODE_NETWORK` 只在 ExoPlayer 自己播放時有效。
- **串流時沒有作用的：** 均衡器、音效、平衡、ReplayGain 正規化、單聲道、速度、跳過靜音，以及睡眠定時器的淡出，都掛在已暫停的本機 ExoPlayer 上；Sheet 會說出來（「音效僅在這部手機上有效。」）。隨機播放在切換時保留：`CastPlayer` 接手手機的隨機順序（來自 ExoPlayer 的時間軸），並嚴格照這個順序繼續；交回時 ExoPlayer 拿到同一個順序（`DefaultShuffleOrder`）、目前曲目與位置。串流期間打開隨機播放會重新洗牌，正在播的那首排第一。
- **格式：** 依副檔名給 Cast 列出的格式 Content-Type（MP3、AAC／MP4、FLAC、Ogg／Opus／Vorbis、WAV、WebM），否則用 `MediaMetadataRetriever` 的 MIME 類型。Receiver 拒絕檔案時，播放器回報錯誤。
- **隱私：** 沒有東西離開這個 Wi-Fi，中間沒有 Google 服務。電視拿到正在播的檔案、有封面就給封面、標題（否則是檔名）、演出者、專輯、專輯演出者與曲目編號（檔案裡有的那些），以及你改動時的音量。沒有其他檔案。這些都不會送到開發者。
- **從 targetSdk 37（Android 17）起：** 那時 `ACCESS_LOCAL_NETWORK` 對 NSD、連到裝置的外出連線，以及電視向檔案伺服器的進入擷取成為必要（和 FTP 伺服器一樣）。在那之前 Ordo 既不可以宣告、也不可以要求它；`targetSdk` 維持 36。
- **在實機上測量（17.11.2026，Chromecast with Google TV「Wohnzimmer」，發送端在同一個 Wi-Fi 的 pop-os 上，`CastRealDeviceCheck`）：** Device Auth 完整通過：裝置憑證（由「Chromecast ICA 21 (ATV)」簽發）鏈到一個內建的 Cast 根憑證，回應帶著我們的 Nonce，對這次連線 TLS 憑證的 SHA-256 簽章正確；第二次連線顯示同一個憑證釘選。TLS 憑證正好活了 48 小時（16.11. 13:14 到 18.11. 13:14 UTC，自我簽署）。LAUNCH 到 Receiver 就緒 4.9 s；從自己的檔案伺服器 LOAD 一首 MP3（44.1 kHz、立體聲、192 kbit/s）到 PLAYING 1.1 s；PAUSE、SEEK 到 10 s、PLAY（2 s 後為 11.99 s）、STOP 與關閉應用程式都已確認；音量設為 0.1。Receiver 對 LOAD 先回一個沒有原因的純 IDLE，然後 BUFFERING 與 PLAYING；因此 `CastPlayer` 等到第一個有內容的狀態。那個晚上 Cast 連接埠 8009 有時連不上（裝置在休眠），mDNS 那時也不報這個裝置；有一次它接受了 TCP 連線卻始終不完成 TLS，所以交握與 Device Auth 帶連線逾時（8 s）。
- **測試：** `CastMessageTest`（Protobuf 位元組、框架、未知欄位、過大的訊息）、`CastShuffleTest`（隨機順序從手機到電視再回來）、`CastProtocolTest`（LOAD 的 JSON、Receiver 與媒體狀態、狀態對應、位置、音量、Content-Type、TXT 項目）、`CastFileServerTest`（整個檔案、範圍、416、HEAD、錯誤權杖 404、別人的 IP、停止）、`CastDeviceAuthTest`（測試憑證鏈到根、對另一個 TLS 憑證的簽章、別人的金鑰、別人的 Nonce、未知的根、缺少中繼憑證、過期的裝置憑證與中繼憑證、沒有 CA 位元的中繼憑證、沒有簽署權的裝置憑證、1024 位元金鑰、內建根的指紋、已知名稱配上另一個裝置、TrustManager）。`CastRealDeviceCheck` 在真正的 Chromecast 上播放一個檔案，只有帶 `CAST_HOST` 與 `CAST_TEST_FILE` 才跑。

- **媒體庫以外的迷你播放器（#258）：** 首頁與檔案清單在播放工作階段有曲目時，顯示同一條列（封面、標題、演出者、播放／暫停、關閉）。它只在服務已經在跑時詢問，絕不會去啟動服務。關閉（X，48 dp）停止播放，清空工作階段與通知，並把列淡出；輕觸打開播放器。這一列蓋在系統列、選擇列與快速選單按鈕之上；清單在下方為它留位置。

<sub>[About me](https://beko2210.github.io/ordo/en/about.html)</sub>
