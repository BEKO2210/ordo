<sub>[Deutsch](../KI-BEFEHLE.md) · [English](../en/KI-BEFEHLE.md) · [简体中文](../zh-CN/KI-BEFEHLE.md) · [繁體中文](../zh-TW/KI-BEFEHLE.md)</sub>

# AI 指令 – 模型測量（步驟 1）

目標：裝置上的小型模型，把打字或口述的句子轉成計畫（`move`、`copy`、`delete`、`organize` 或 `none`）。模型從不碰檔案。應用程式檢查計畫、顯示預覽，確認之後才執行。

<!-- generated:interface-languages -->
Ordo 提供 36 種介面語言選項，支援德文和英文指令。在機器翻譯的介面中，指令範例保留英文。

輸入欄位中的長指令會在傳送箭頭前自動換行，預覽中預先填好的指令也是如此。

預覽最多顯示五個檔名。「查看全部 N 個檔案」會在確認前開啟一個可捲動的 Material 對話方塊，列出每份檔案的名稱、預覽中的大小，以及完整的上層資料夾。清單比較短時，這個按鈕也可用。清單使用可重複使用的列；「關閉」回到預覽，不執行任何動作。確認時仍會顯示總數。

## 架構

- 測試台：`utils/command-bench/bench.py`（只用標準函式庫，`--selftest` 檢查評分）。
- 指令：`commands.jsonl`（54 則，德文 + 英文，含口述風格與非指令）與 `holdout.jsonl`（20 則新指令，提示詞改寫之後才寫下）。
- 伺服器：llama-server（取自 Ollama 0.40.2），在 pop-os 上、RTX 3070，回應由 JSON-Schema 強制，溫度 0，Thinking 關閉。
- 危險錯誤：本意不是刪除卻刪除，以及對非指令做出動作。

## 結果（14.11.2026）

第 1 輪 = 第一版提示詞。第 2 輪 = 改寫一次：模型照抄數字與單位，由應用程式計算。

| 模型（GGUF） | 檔案 | 第 1 輪（54） | 第 2 輪（54） | Holdout（20） | 第 2 輪危險 | 回應 |
|---|---|---|---|---|---|---|
| Qwen3.5-0.8B Q4_K_M | 533 MB | 20 | 21 | 9 | 0 | 0.2 s |
| **Qwen3.5-2B Q4_K_M** | 1.28 GB | 33 | **37** | **15** | 1 | 0.3 s |
| Gemma-4-E2B QAT Q2_K_XL | 2.19 GB | 14 | 11 | 6 | 7 | 2.2 s |

三個都是 Apache-2.0。回應時間只適用於電腦 GPU，不適用於手機。

## 對應用程式的影響（步驟 2）

- 首選：Qwen3.5-2B。Gemma 會把「Uninstall WhatsApp」或「Formatiere die SD-Karte」做成動作，因此排除。
- Qwen-2B 也有一次把「verschiebe alles älter als ein Jahr von Download nach Alt」讀成刪除。因此應用程式自己檢查：刪除計畫只有在句子含有刪除詞時才成立（lösch、entfern、wirf weg、delete、remove、trash …）。
- 刪除時常缺資料夾。沒有說出資料夾，就不會動作，而是反問。
- 常見的剩餘錯誤：在「Bilder」／「Songs」上多加副檔名，以及來源與目標對調。因此預覽在確認前一律顯示資料夾、數量與大小。

## 裝置上的測量（步驟 1b，14.11.2026）

Pixel 11 Pro XL（Tensor G6、12 GB RAM、Android 17）。Qwen3.5-2B Q4_K_M（1.18 GiB），只用 CPU。做法：以 NDK 30 依 `docs/android.md` 編譯 llama.cpp（MIT，Commit `3549c27`），開啟 KleidiAI（Apache-2.0，如同 `examples/llama.android`）。兩份授權都與 GPL-3.0 相容。指令稿：`utils/command-bench/device-run.sh`（裝置上的 llama-server、`adb forward`、Holdout 那一輪）。

| 測量 | 數值 |
|---|---|
| llama-bench，4 個執行緒，未發熱 | Prompt 99.5 t/s，輸出 20.6 t/s |
| llama-bench，8 個執行緒 | Prompt 72 t/s，比較慢，所以用 4 個執行緒 |
| 裝置上的 Holdout（20 則指令） | 15/20（與 pop-os 的 GPU 相同），0 個危險錯誤 |
| 每則指令的時間，中位數 | 11 s；從第 2 則起約 7 s（系統提示詞在快取中） |
| 第一則指令 | 10–32 s；系統提示詞有 774 Token，79 s 的尖峰與冷載入重疊 |
| 持續運轉時的輸出 | 約 8 t/s；電池在 40 °C，裝置降頻。有無 JSON-Schema 一樣快 |
| RAM 峰值（VmHWM，上下文 2048） | 3.3 GB，之後 2.5 GB |

影響：

- 能用，但明顯偏慢：要有可取消的載入指示，不要承諾以秒為間隔就有回應。
- 縮短系統提示詞（774 Token）：這對第一次回應的時間降得最多。之後重新測量命中。
- 打開輸入時預先載入模型與提示詞快取，閒置後卸載（3.3 GB）。
- 系統檢查（步驟 3）：至少 8 GB RAM，且約 4 GB 可用；4 個執行緒。

## 模型選擇與整合（步驟 2 與 3，14.11.2026 傍晚）

在 pop-os 上又測量了更多候選（測試台 54 / Holdout 20 / 危險錯誤）：

| 模型 | 大小 | 測試台 | Holdout | 危險 |
|---|---|---|---|---|
| Qwen3.5-4B Q4_K_M | 2.74 GB | 51/54 | 20/20 | 0 |
| **Qwen3.5-4B Q4_0**（已選定，見下文） | 2.58 GB | **51/54** | **19/20** | 0 |
| Granite-4.2-3B Q4_K_M | 2.24 GB | 42/54 | 17/20 | 0 |
| Qwen3.5-2B Q4_0 | 1.21 GB | 35/54 | 15/20 | 1 |

Tensor G6 的 NPU/GPU 目前不能作為自家應用程式的途徑：LiteRT-NPU 只接受預先編譯的 Gemma 檔案與 SDK Beta，llama.cpp 的 Vulkan 在 PowerVR 上產出垃圾（Issues #28214、#28502）。因此用 CPU。

整合進應用程式（`llm/`、`app/.../ai/`）：

- llama.cpp 作為子模組（`llm/src/main/cpp/llama.cpp`，Commit `3549c27`），靜態連結進 `libordo_llm.so`，arm64 上開啟 KleidiAI。只有 arm64-v8a 與 x86_64。
- 提示詞與測試台相同，回應以 GBNF 文法（`CommandPlanner.GRAMMAR`）強制成計畫 JSON。對照 llama-server 檢查過：相同提示詞 + 文法 = 在 pop-os CPU 上 19/20。
- 系統提示詞之後的狀態（774 Token）只計算一次並保存；每則指令都從這個快照開始（Qwen3.5 有循環層，不能截短快取）。
- `CommandEngine`：一個執行緒，計算用 4 個執行緒（大核），打開時預先載入，閒置 3 分鐘後釋放記憶體。
- 在底部面板裡設定：裝置檢查（≥ 6 GB RAM、空間、64 位元），透過 DownloadManager 從 Hugging Face 下載（固定 revision），SHA-256 檢查，之後直接進入輸入。
- 檢查規則（`CommandCheck`，單元測試）：只有帶刪除詞且沒有否定時才刪除（逗號或破折號之後也算：「bitte nicht」、「keineswegs」、「keines」、「keinerlei」、「nein」、「nie」、「nix」、「nichts」、「weder … noch」、「never」、「neither … nor」、「nothing」、「none」、「no one」；「Nicht nur …, auch …」仍然算刪除，「not just」沒有這段後續就不算；其他任何否定 = 反問，包括「nicht die Originale」或「keine Fotos」），而且只進資源回收筒；受保護的是系統資料夾、隱藏資料夾與相機資料夾（正規路徑，不分大小寫）；未知資料夾 = 反問；復原只會動到這個指令所建立的檔案。
- 只說資料夾名稱時，優先使用最靠近儲存空間根目錄的同名資料夾。根目錄下的 `Android` 資料夾及其子資料夾和隱藏資料夾不參與名稱比對，也不會出現在選項中。在「Move all photos from Reisefotos to Pictures」中，`Reisefotos` 是來源資料夾，Ordo 不會在檔名或內容中搜尋「Reise」。
- 資料夾路徑相對主要儲存空間逐段解析，開頭有 `/`，或帶前綴 `sdcard/` 與 `Interner Speicher/` 也一樣；路徑Ordo 會逐段尋找名稱完全相符的資料夾，找不到時才忽略大小寫。指令文字裡的路徑也一樣：各段不會被拆成複合詞。正規路徑邊界避免命中主要儲存空間以外；反問時，資料夾 Chip 會顯示已找到的最深父資料夾的子資料夾。
- 重複檔案（15.11.2026）：4B 在「Lösche die doppelten Dateien im Download」時把**整個**資料夾列進計畫（258 個而非 16 個檔案，`ordo-memory-lab`，pop-os），因為計畫 schema 沒有對應欄位。現在 `CommandCheck` 會辨識句子裡的重複詞（doppel、Duplikat、duplicate、dupe、mehrfach），`CommandFiles` 只取多餘的副本（與儲存空間分析相同，在同一資料夾保留最早的一份，時間相同時優先保留名稱較短的檔案，略過 `Android/media`）。搜尋會略過編輯檔、其備份和已編輯的圖片。搜尋和最後檢查時都會顯示已讀取的資料量，並可取消。已完成的操作可在短時間內復原。只有刪除操作會標明移除和保留的檔案。複製、移動和整理操作會在預覽中列出選取的檔案，並在結果中顯示已完成和略過的數量。除此之外，刪除整個主資料夾且沒有篩選，或刪除超過 50 個檔案，都需要第二次確認，並出示數量與大小。
- 已檢查：模擬器上的原生橋接（儀器測試 `LlamaEngineTest`，0.8B），以及模擬器上用真正的 4B 走完整流程（英文淺色、德文深色、拒絕、預覽）。未檢查：實機上的下載、Pixel 上 4B 的速度。

## 實機測量與選定 Q4_0（14.11.2026 夜間）

Tab S9 Ultra（Snapdragon 8 Gen 2、12 GB），含 KleidiAI 的應用程式組建，4 個執行緒：

| | 讀入 | 輸出 |
|---|---|---|
| Q4_K_M | 10.8 t/s | 6.9 t/s |
| **Q4_0** | **32.2 t/s** | **10.5 t/s** |
| Q4_0，含全部 CPU 變體的組建（`GGML_CPU_ALL_VARIANTS`） | 44.0 t/s | 11.8 t/s |

- 應用程式裡的真實流程（Q4_K_M）：下載 2.7 GB + 檢查 170 s，第一則指令 50 s（載入 + 指示），之後每則約 18 s，RAM 4.3 GB（應用程式的 PSS）。
- 因此現在採用 **Q4_0**：命中幾乎相同，快很多（KleidiAI 對 Q4_0 有專用 kernel）。舊的模型檔由應用程式自己刪除。
- Gemma-4-E4B（QAT Q4_0，5.15 GB）：50/54，Holdout 16/20——較差，而且有兩倍大。Tensor TPU 的現成檔案只有 Gemma-4-E2B，而它在我們這裡沒通過。
- 接下來的速度步驟：更短的回應格式（約 70 個輸出 Token 占最大部分），以及變體組建（輸出 +12%）。
- 依裝置選擇模型（`ai/ModelChoice.kt`，測試 `ModelChoiceTest`）：由記憶體（`totalMem`）、64 位元程式庫（arm64-v8a、x86_64）與晶片決定，使用者看不到模型名稱。只有 4B，而且只在 12 GB 的裝置上測過（Tab S9 Ultra：Q4_K_M 的 PSS 為 4.3 GB）。因此 `totalMem` 低於 10 GB 就不提供 AI（12 GB 裝置在此之上，8 GB 手機在此之下），直到測過較小的手機。晶片需要點積（`/proc/cpuinfo` 中的 `asimddp`，Armv8.2）：只有這樣 KleidiAI 的 Q4_0 kernel 才會跑；沒有的話速度未經測量。x86_64（模擬器）沒有 `asimddp`，只在手動測試時取得模型。較小的一檔（例如 Qwen3.5-2B Q4_0，35/54）事先需要固定檔案、雜湊，以及在手機上的測量。
- **適用於 8 GB 起手機的較小一檔（30.12.2026）：** Qwen3.5-2B Q4_0（1.21 GB）加上 Ordo 自己訓練的附加檔案 `ordo-commands-2b-1.gguf`（LoRA，21.8 MB）與訓練時使用的短提示詞（`CommandDesign.Small`）。規則網、文法和檢查與 `Guarded` 相同，數據見 [AI-BENCHMARK.md](../en/AI-BENCHMARK.md)。適用於「8 GB 手機」（`MIN_RAM_SMALL` = `totalMem` 7.0 GB）：在 Tab S9 Ultra 上測得（30.12.2026）整個應用程式的記憶體峰值為 2.9 GB（4B 為 5.8 GB），每個指令約 2.4 秒（4B 為 4.6 秒）；7.5 GB 中剩 4 GB 以上給 Android 和其他應用程式。「6 GB 手機」（5.5 GB）約剩 2.5 GB，因此保持關閉。由 `SMALL_RELEASED` 控制，用 `e2e/ai-memory.sh` 在手機上測量。已有 4B 的使用者不必重新下載，繼續使用。
- **載入前檢查可用記憶體（30.12.2026）：** `CommandEngine` 檢查真正可用的記憶體（`MemoryInfo.availMem` 高於 Android 開始關閉應用程式的界線，以及 `lowMemory`）。若不夠模型長期佔用的部分（`WORK_BYTES`：4B 3.2 GB，2B 1.5 GB；Tab 上測得 2.9 和 1.1 GB，另加 0.3 至 0.4 GB 餘裕），就不載入，並在面板中顯示兩個數字。記憶體吃緊（`TRIM_MEMORY_RUNNING_CRITICAL`）或 Ordo 在背景時，應用程式會釋放模型。
- **下載前的說明：** AI 指令和圖片 AI 透過同一處程式碼（`DeviceMemory`）說明需要多少記憶體、裝置有多少記憶體（按包裝上的數值：4、6、8、12 GB）、下載大小和可用儲存空間。點按簡短提示旁的資訊按鈕可查看指令或設定說明。記憶體不足時，這裡會顯示兩個數值，並說明不用 AI 能做什麼。

## 顯示／搜尋：基礎設施（16.11.2026，對使用者關閉）

規格：`../KI-ZEIGEN-PHASE0B.md`（草案 K+R）。**該草案在盲測中未通過**（`tools/memory-lab/blind/results.md`：22/40，2 個危險計畫）。改寫版（rules2.py + Prompt C）在盲測 2 也只有 29/50，沒有危險，但拒絕太多。因此應用程式只建了基礎設施；使用者繼續拿到既有草案。

- **可替換：**提示詞、文法與詞規則一起放在 `CommandDesign`（`Today` = 第一版草案，`KR` = Prompt K + `CommandRules`）。之後的一切（檢查、預覽、清單、Runner）只讀計畫。`CommandDesign.current` 在發行組建中一律給出已出貨的草案（自 21.12.2026 起為 `Guarded`，之前是 `Today`）：選擇繫於常數 `BuildConfig.DEBUG`，在發行版會被最佳化掉。
- **規則 R 的 Kotlin 移植**（`CommandRules.kt`），來自 `tools/memory-lab/rules.py`，逐行對應。黃金測試 `CommandRulesGoldenTest`：全部 816 筆錄下的原始計畫（S、K、KS、T 涵蓋 Dev、原始句、Holdout、Regression；S 與 K 另涵蓋 40 個盲測案例）跑過 Kotlin 規則，結果必須與 Python 結果相同。它比較的是移植與參考實作，不是與黃金標準。重新產生 fixture：`python3 tools/memory-lab/export_golden.py`。兩個較晚發現的規則錯誤（規格第 4 節）以 `@Ignore` 測試留著，尚未解決。在模擬器上（Android 16，正規表示式走 ICU 而非 JVM），`DebugAiActivity --es golden` 同樣是 816/816（16.11.2026，`e2e/ai-show.sh`）。
- **給下一套規則預留的：**計畫已經帶有 rules2.py 的欄位（`exclude_kinds`、`exclude_extensions`、`exclude_terms`、`date_from`/`date_to` 為 ISO 日或 ISO 分鐘、`min_bytes`/`max_bytes`），搜尋會依此過濾；無法讀取的日期不會選中任何東西。目前的規則從不設定它們；預覽裡的 Chip 與清單標題也還沒顯示它們。
- **計畫 K** 有 15 個欄位：另有 `show`、`content_contains`、`newer_than`、`sort`、`limit`；`today` 只由程式設定。`CommandFiles` 裡的共同篩選也適用於移動／刪除：「heute」、「letzte Woche」和一個詞只會縮小範圍，從不放寬。它們在第二次確認時計為篩選。
- **show** 從不更改任何東西。它在資料夾下遞迴搜尋（不含隱藏資料夾與 `Android/data`，但含 WhatsApp 用的 `Android/media`），依要求排序（否則最新的在前），截到 `limit`，並以理解到的內容為標題開啟一般檔案清單。點選即開啟，長按即選取，與其他地方相同。這項工作不經 Intent 傳遞（FileListActivity 已匯出），而是以隨機 Token 作為同一處理程序中的一次查詢；外來 Intent 會進入一般檔案清單。經由連結或「..」導出儲存空間之外的來源與資料夾一律不讀。關閉底部面板會結束搜尋；面板只搜到第一個結果。每次搜尋最多 2,000 個結果與 200 MB 已讀文字，否則清單會說它提前停止。
- **不使用模型的分流：**關於整支手機的問題（「什麼佔用了儲存空間」「清理我的手機」）會開啟儲存空間分析的總覽，「doppelt」則到「重複檔案」；返回會回到總覽。自 1.3.9 起正式版助理也是如此，但句中有資料夾、檔案類型或變更類動詞時絕不會（`CommandRules.analysis`）。需要記憶的句子會得到動畫提示（燈泡，點選 = 新指令），「nicht geöffnet」時附按鈕「顯示未更改的檔案」（超過一個月），從不自動進行。
- **內容搜尋：**`ContentSearch` 只讀純文字（txt、md、csv、log、json、xml、html、rtf、ics、vcf；最多 20 MB）。PDF 與 Office 只按名稱找到；清單會說明這一點。以後的選項，尚未實作：
  | 途徑 | 授權 | 大小 | 備註 |
  |---|---|---|---|
  | Android `PdfRenderer` 文字（`PdfPageTextContent`） | 平台 | 0 | 自 API 35 或 S Extensions 13 起，較舊裝置不行 |
  | PdfBox-Android 2.0.27.0 | Apache-2.0（與 GPL-3.0 相容） | AAR 3.25 MB（Maven Central，已測量） | 純 Java，需要字型資料，最後一次 push 03/2024 |
  | MuPDF | AGPL-3.0 | 原生，每個 ABI 數 MB（未測量） | 授權比應用程式更嚴 |
  | docx/xlsx/odt | – | 0 | 用 `java.util.zip` 處理 ZIP + XML，不用程式庫 |
- **與預覽時相同的檔案：**預覽會記住每份檔案的大小與時間（`CommandFiles.snapshot`）。Runner 會跳過此後大小或時間已不同的檔案（FUSE 容許 2 s），訊息會寫出數量（「有 N 個在預覽後發生了更改，已保持原樣」）。這補上 `../GEDAECHTNIS-PHASE0.md` 第 7 節的缺口。
- **已儲存的提示詞狀態：**第一次讀入之後，`LlamaEngine.saveState` 把系統提示詞之後的狀態寫入 `noBackupFilesDir/llm-state`（從不進入備份），經由暫存檔原子寫入，並對檔案與資料夾做 `fsync`，標頭含資料的 CRC-32（載入前檢查）。最多 256 MB（S 在平板上測得 205 MB，K 估計約 160 MB）；自己寫的檔案若載入失敗，就不會為這個鍵重寫。鍵：由模型雜湊、提示詞、文法、上下文大小與應用程式版本算出的 SHA-256；只保留一個檔案。只有在那之後仍剩 1 GB 可用時才儲存。`restoreState` 會拒絕缺少、被截短或不相符的檔案，然後應用程式照舊讀入提示詞。與模型一併刪除。已出貨的草案也適用。只拿測試模型測過（Qwen3.5-0.8B Q4_K_M、短測試提示詞、模擬器 x86_64、16.11.2026）：檔案 20.4 MB，儲存 179 ms（含 fsync），還原 15 ms 而非讀入 312 ms，回應相同；一個被翻轉的位元組（CRC）與一個被減半的檔案都會被拒絕（`LlamaEngineTest`）。**4B 模型搭配 Prompt K 的大小未經測量**（實驗室估計在平板上約 160 MB）。
- **不帶模型測試（僅 Debug）：**`DebugAiActivity` 位於 `app/src/debug`，發行版中不存在；它要求 `android.permission.DUMP`，只有 adb shell 擁有，已安裝的應用程式沒有。`e2e/ai-show.sh` 以此預先給定模型回應，並檢查清單、提問→清單、提示、分析分流、預覽與身分檢查：德文 24/24、英文 24/24（emulator-5580，16.11.2026）。`--ez show_design true` 會在 Debug 組建中為真正的模型指令開啟 K+R。**模型路徑本身沒有在任何裝置上跑過**（模擬器缺少記憶體）。

## 兩個帶安全網的新草案：「Guarded」與「Tuned」（16.11.2026）

兩份草案都只讓模型寫一份原始計畫；一張由詞規則構成的固定網（實驗室裡的 Python，`tools/memory-lab/rules2.py` 與 `rules3.py`，已凍結）自行讀取時間、大小、排除項與資料夾，補上缺口，並且**不確定時就反問**，而不是猜測。它從不把問句變成更改，也從不自行做出刪除。

- **Guarded** = Prompt C（`phase0c.py`，464 Token，而不是目前提示詞的 754）+ `rules2.decide`（全部規則，實驗室版本 430da086），含「顯示」。沒有額外下載。在合成的實驗室手機上做盲測（沒有擁有者的句子）：盲測 2 為 29/50 正確，盲測 3 為 45/60，兩者皆 **0 個危險計畫**；目前草案是 16/50（8 個危險）與 11/60（15 個危險）。**自 21.12.2026 起成為所有人的標準**（擁有者的決定，Issue #445）：開關「試用新指令（預覽）」（16.11.–21.12.2026）已移除，仍儲存的值會被忽略。`Today` 只還在開發組建中作為後援與對照（`DebugAiActivity --es design today`）。安全基準以一道門檻把 `Guarded` 固定下來（`AiBenchGateTest`，[AI 基準測試](../AI-BENCHMARK.md)）。底部面板中的範例會先顯示兩種新的指令類型。已儲存的提示詞狀態始終只有一份（Prompt C 約 68 MB，在模擬器上測得）：切換時，第一則指令會刪除舊的，並把新提示詞讀入一次（模擬器約 60 s，手機未經測量）。實機速度未經測量；盲測句子不是來自擁有者，測試手機是合成的。
- **Tuned** = 再訓練的模型（LoRA 配接器 `ordo-commands-1.gguf`，42,485,408 Byte，SHA-256 30ac6052…，Schema L，提示詞 75 Token）+ `rules3.decide`（規則 a–d，實驗室版本 13bfbed9）。**只在開發組建中，等待盲測：**盲測 3 為 44/60，0 個危險，低於所要求的 80%。配接器尚未發布；`releases/download/ai-adapter-1/` 下的下載回應 404，底部面板此時會說 AI 指令的附加元件還不可用（只針對附加元件；模型保留原有訊息）。重新訓練的配接器只改 `CommandDesign.Tuned` 裡的名稱、大小與雜湊。
- **移植而非重寫：**`CommandNet.kt`（rules2.py 的詞語讀法）與 `CommandNetDecide.kt`（那兩項決定）逐行移植，純 Kotlin。所有詞表、模式、提示詞與文法都由 `tools/memory-lab/export_tuned_lexicon.py` 從凍結的實驗室產生為 `CommandNetLexicon.kt`，沒有人手抄。黃金測試把每項決定（狀態、理由、文字、其餘的詞、警告、每個計畫欄位）與 Python 比較：`CommandGuardedGoldenTest`（fixture `export_guarded_golden.py`：Dev 句子裡所有錄下的 Prompt C 計畫、盲測 2 與 3，加上其他每一筆錄下的原始計畫與訓練目標，使用當時的手機，因為 rules2 會數檔案）以及 `CommandTunedGoldenTest`（fixture `export_tuned_golden.py`：各輪全部 Schema L 原始計畫、使用凍結配接器的盲測 3、訓練目標與驗證目標）。JVM 上的結果（16.11.2026）：Guarded 12,071/12,071（其中 334 筆錄下的 Prompt C 計畫），Tuned 10,717/10,717 相同。在裝置上（ICU 正規表示式），`e2e/ai-show-guard.sh` 透過 `DebugAiActivity --es golden_guarded/golden_tuned` 檢查同一批 fixture。
- **在手機上計數：**對於沒有欄位能解釋的詞，rules2 會選擇在手機上找得到檔案的讀法（最多 2^n − 1 個詞子集）。`CommandNetCount` 為此在每次決定時把每個來源讀一次，在記憶體中過濾，每份檔案的文字最多讀一次（界限與搜尋相同），相同計畫只數一次，底部面板關閉時就中止。超過 10 個詞就不再搜尋子集（更改此時會反問）；10 是實驗室案例需要的最大數目。應用程式怎麼數：更改只算資料夾本身（實驗室在那裡也不遞迴計數，`phase0.execute`：`tree.by_folder`），「顯示」則算其下層，不含隱藏資料夾與 `Android/`（`media` 除外），文字只算純文字檔，重複檔案只在更改時計算。用這套應用程式計數方式在實驗室手機上測量，334 筆 Prompt C 案例中有 5 筆不同（Dev 3/224、盲測 2 為 1/50、盲測 3 為 1/60），全都是「顯示」加上一個內容詞，而該詞在實驗室只出現在 PDF 或 Office 文件的內文（應用程式在那裡只讀名稱）；沒有任何更改案例不同。規則網若略過一些詞，預覽會寫出來（「我沒有找到同時包含「telekom」、「rechnung」的內容…」），清單下方也會；數量不符時也一樣（「你說的是 3 個，但我找到了 5 個」）。顯示的詞保持使用者打字時的樣子（規則網用摺疊後的詞幹計算）；使用者移除篩選 Chip 後，提示就消失。已知界限：200 MB 文字是一次決定的所有計數共用，其後的預覽會再取得新的 200 MB。
- **反問：**底部面板中的友善提問（「檔案要放到哪裡？…」），已打的指令留在原地，可以補充。**拒絕：**提示卡與記憶類句子相同（ZIP、轉換、重新命名、分享、開啟、還原、編輯、先前的指令）。會更改的計畫走與以往相同的檢查、預覽與確認（刪除詞、受保護的資料夾、第二次確認）；資料夾以路徑形式來自規則網（`CommandCheck.check(paths = true)`）。
- **日曆**（實驗室時鐘為星期日 15.11.2026）：「letzte Woche」= 02.–08.11.（上一週的週一–週日），「diese Woche」從週一起，「diesen Monat」從 1 日起，「letzten Monat」= 十月：如所規定。凍結規則的偏差，沒有改：「in den letzten 7 Tagen」從 08.11. 0 時開始（7 天再加上今天）；沒有「den」的「letzte 7 Tage」，程式完全不讀。
- **Python 參考實作的異常，並未「改進」：**無法讀取的日期（「vom 31.2.」）會讓 rules2/3 以錯誤中止；應用程式此時改為反問。模型給出的無法讀取的大小（「über viel」）會用時間說法的文字來追問（理由 `vague_time`）。
- **開發組建：**`DebugAiActivity --es design today|kr|guarded|tuned` 為真正的指令選擇草案；輸入的模型回應（`--es answer`）在選了 Guarded 或 Tuned 時會走該路徑。

## 未完成

- 較舊的裝置（S21/Exynos 2100）未測量：裝置目前不在手邊。
- 測量縮短後的系統提示詞（命中 + 時間）。
- 把資料夾名稱解析到真正的資料夾（Download/Downloads、Musik/Music）。

<sub>[About me](https://beko2210.github.io/ordo/en/about.html)</sub>
