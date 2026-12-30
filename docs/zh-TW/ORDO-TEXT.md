# 作為獨立應用程式的 Ordo Text

Ordo Text 顯示裝置上的所有文字，並在各自的卡片中開啟。它們始終是一般檔案；Ordo 不另建收藏。編輯器本身的運作方式見 [TEXT-EDITOR-SECURITY.md](../TEXT-EDITOR-SECURITY.md)。

**入口：** 獨立圖示（設定 ›「內建應用程式」，八種顏色，預設關閉）、側邊選單，以及主畫面上的「Ordo Text」方塊（預設隱藏）。構造與 Ordo Images 相同：`launcher.TextAlias` 與七種顏色，目標 `viewer.text.home.TextLauncherActivity`，不對外匯出。

**首頁，由上而下：**

- **未儲存：** 未儲存就離開編輯器的文字，即使卡片已被滑掉。點一下即可連同所在行一起還原，長按可「捨棄」。如果多個視窗寫過同一個檔案，每份文字都會單獨列出，任何一份都不會取代或刪除另一份。如果檔案在那之後已變更，Ordo 會詢問要顯示文字還是檔案；兩者都會保留。
- **最近編輯：** 最多八個寫過內容的文字，附上次所在的行。可在 Ordo Text 的設定中關閉；關閉會清空清單。
- **所有文字**，最新的在前，可依筆記、程式碼和資料、記錄檔或資料夾檢視。

搜尋先看名稱，再看內文（`ContentSearch`，與檔案清單相同，檔案不超過 20 MB）。加號透過 Ordo 的檔案清單詢問資料夾和名稱；已有的檔案只會開啟，絕不取代。

**清單的來源：** Android 本來就維護的索引（MediaStore），像主畫面一樣一次讀完（`HomeRepository.loadFiles`）。Ordo 不會為此再走訪所有資料夾。讀取在背景進行。

**不留痕跡：** 「最近編輯」不會列出保險庫中的檔案、隱藏檔案、其他應用程式的檔案，以及伺服器和壓縮檔中的檔案（`mayRemember`）。保險庫之外任何檔案的未儲存文字都會保留，沒有期限，直到被儲存、捨棄或其檔案被刪除。檔案移入保險庫時，其項目隨之消失；帶有未儲存文字的檔案不會被移入，Ordo 會說明原因並帶你找到該文字。在 Ordo 中重新命名、移動、移入垃圾桶和還原時，兩者以及開啟的視窗都會跟隨；徹底刪除時兩者一併刪除。檔案清單不顯示的，Ordo Text 也不顯示（`TextLibrary.isShown`）。

**多個文字：** 從 Ordo Text 開啟的每個文字在最近使用的應用程式中都有自己的卡片；再次開啟同一文字會回到它的卡片。返回鍵回到 Ordo Text 首頁，選單中的「首頁」回到 Ordo。

**測試：** `TextLibraryTest`、`UnsavedTextTest`、`TextHomeLookTest`、`TextEditorPageTest`、`BuiltInAppTest`；裝置：`e2e/text-app.sh`、`e2e/launcher-icons.sh`。
