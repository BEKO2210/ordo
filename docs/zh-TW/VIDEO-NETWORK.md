<sub>[Deutsch](../VIDEO-NETWORK.md) · [English](../en/VIDEO-NETWORK.md) · [简体中文](../zh-CN/VIDEO-NETWORK.md) · [繁體中文](../zh-TW/VIDEO-NETWORK.md)</sub>

# Ordo Video：來自網路的影片，以及在電視上播放

狀態：19.11.2026。描述程式碼（`viewer/video/network/`、`viewer/video/cast/`），不是裝置測試。
補充 `VIDEO-PLAYER.md`（階段 1）和 `AUDIO-PLAYER.md`（音樂串流，此處沿用其 Cast 堆疊）。

## 來自 SMB、SFTP、WebDAV、FTP 的大型影片

- **依來源緩衝**（`VideoBuffering`，在 `VideoBufferingTest` 測試）：由播放佇列的第一部影片決定（scheme 為 `smb`、`sftp`、`ftp`、`ftps`、`ftpes`、`dav`、`davs`）。本機維持 Media3 的預設值（50 s，1 s 後開始）。網路：至少 60 s、最多 180 s，2.5 s 後開始；卡住後要到 5 s 才繼續（減少卡頓），另有 30 s 後方緩衝：往回跳 10 s 不會重新讀取。向前跳進已經載入的範圍時，Media3 從緩衝區提供（`seekInsideBuffer`）。位元組上限維持 Media3 的預設，以免記憶體較少的裝置吃虧。
- **預讀**（`ReadAheadDataSource`，在 `ReadAheadDataSourceTest` 測試）：Media3 的提取器以小段讀取；沒有緩衝的話，每一段都要往返伺服器一次。網路來源時，Ordo 一次最多讀 512 KiB（讀到 128 KiB 就先往下送），並計算位元組，用來顯示速度。
- **重試**（`ServerRetryPolicy`）：12 次嘗試，間隔逐漸加長（1、2、3、4，之後各 5 s），大約一分鐘後才會出現錯誤。短暫的 Wi-Fi 中斷因此會變成緩衝。
- **緩衝時的膠囊：** 要過 700 ms 才出現（避免閃爍），位於中間按鈕下方，「正在載入… 42% · 3.1 MB/s」（百分比 = 可繼續播放前的儲備）；載入失敗後為「連線已中斷。正在重新連線…」，TalkBack 只唸一次。僅適用於網路來源。
- **錯誤：** 網路影片的輸入或輸出錯誤顯示為「無法連線伺服器。網路恢復後，Ordo 會立即重試。」（檔案不存在：「此影片已不在伺服器上。」）。Ordo 每 10 s 重試一次（最多 30 次），並在 Android 回報有網路時立刻重試（`registerDefaultNetworkCallback`）；`prepare()` 從同一位置繼續。
- **影片庫中的「網路」**（`VideoNetworkLibrary`）：只有存在指向伺服器資料夾的書籤時，才會出現「網路」標籤（透過書籤選擇加入，沒有新增設定）。點一下才會讀取資料夾和一層子資料夾（最多 2000 部影片）；沒有回應的伺服器會略過；結果在處理程序內有效 5 分鐘。沒有預覽和片長（那表示必須讀取每個檔案），長按也不會有「影片資訊」。點一下會播放該影片，並把同一資料夾裡的其他影片（依名稱）組成播放佇列。

## 在 Chromecast 和 Google TV 上

- **操作：** 播放器頂端列的電視按鈕（「在電視上播放」），與音樂相同的 Sheet（`CastChooserSheet` 搭配 `Controller`/`Host`；音樂仍使用 `CastManager`），有自己的隱私說明，沒有音效提示。沒有螢幕的揚聲器會被拒絕。
- **格式**（`VideoCastFormats.contentType`，已測試）：MP4/M4V/MOV 為 `video/mp4`，WebM、MKV（`video/x-matroska`）。其餘（AVI、WMV、FLV、MPEG、TS、3GP）在連線前顯示「電視無法播放 AVI 影片。支援 MP4、WebM 和 MKV。」若電視仍拒絕該影片（編解碼器），遙控介面上會顯示「電視無法播放此影片…」。
- **流程**（`VideoCastSession`）：連線、Device Auth 和裝置釘選 與音樂相同（`CastClient`、同一組 `cast_device_pins`），然後使用 Google 的 Default Media Receiver（Ordo 自己的 Receiver 是為音樂設計的）。`CastFileServer.serveAll` 以各自的隨機路徑提供影片和字幕，只發給電視的 IP，並帶有 Range 和 CORS。LOAD（`VideoCastProtocol`，已測試）使用 `MovieMediaMetadata`，開始時間 = 手機上的位置，自動播放與手機相同。
- **字幕：** 影片旁的 SRT/VTT（`Film.srt`、`Film.de.srt`、`Film.ger.forced.srt` …），裝置語言優先，最多 8 條、每條 4 MiB。傳送時把 SRT 轉成 WebVTT（逗號 → 句點、小時改為兩位數、移除位置資訊和 ASS 標籤如 `{\an8}`），字元集與播放器相同（`TextCharset`：BOM、UTF-8，否則使用檔案語言對應的字碼頁）。第一條軌為開啟。
- **遙控：** 影片在電視上播放時，一層畫面蓋住播放器（TalkBack 只讀這一層）：裝置、標題、狀態、時間搭配 `PlayerSeekSlider`（輕觸即跳至，否則先按住再拖曳），−/+ 跳躍（距離和圖示與播放器相同），播放／暫停，降低音量／提高音量共 20 級（沒有滑桿），並顯示「音量 40%」，音量鍵也一樣，以及「在這部手機上觀看」。橫向時這一層可捲動。
- **交接：** 手機 → 電視從目前位置開始，手機暫停。電視 → 手機從電視上的位置開始，處於暫停，並把該位置存下來供「繼續觀看」使用。影片在電視上播完時，Ordo 會關閉那邊的應用程式，並在手機上顯示結尾（「再看一遍」）。連線期間手機會先暫停，好讓位置正確。若連線失敗（格式、裝置無法連線、已取消），且先前正在播放，手機會從同一位置繼續，並附上原因和「影片將在本機繼續播放。」凡是涉及網路或外部提供者的部分（`content://` 檔案的檔名、格式檢查、連線、關閉）都不在主執行緒上執行。連線中斷：「與 X 的連線已中斷。影片已在本機暫停。」關閉播放器也會結束電視上的播放（沒有播放器就沒有東西能控制它）。Wi-Fi Lock 和 Wake-Lock 與音樂相同。

## 哪些 AI 做了什麼

codex：審閱一輪（7 項發現，6 項已實作；未完成：`CastFileServer.close()` 不會自行關閉進行中的連線，音樂程式碼維持不變），`VideoCastFormats`（SRT→WebVTT、字元集、影片旁的字幕、Content-Type），`VideoBuffering`（緩衝選擇、停頓、百分比、速度）及其測試。Claude：其餘全部，並檢查 codex 的部分。

## 未完成／手動

`e2e/video-network.sh`（`--write`）檢查按鈕和 Sheet；加上 `CAST_TV=<Name>` 和 `E2E_ALLOW_VOLUME=1`（電視會大聲播放聲音）時，也檢查遙控、暫停、音量和交回；只有 `CAST_TV` 時會顯示「SKIP casting」。需手動，因為測試環境沒有 SMB/SFTP 伺服器：透過 SMB/SFTP 播放大型影片（膠囊、往回跳而不重新載入、Wi-Fi 關／開）、「網路」標籤、電視上的字幕、在搭載 Google TV 的 Chromecast 上播放使用 HEVC 的 MKV。尚未實作：投放時切換字幕、在電視上播放佇列中的下一部、網路影片的預覽圖。

<sub>[About me](https://beko2210.github.io/ordo/en/about.html)</sub>
