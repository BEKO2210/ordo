# 作为独立应用的 Ordo Text

Ordo Text 显示设备上的所有文本，并在各自的卡片中打开。它们始终是普通文件；Ordo 不另建收藏。编辑器本身的工作方式见 [TEXT-EDITOR-SECURITY.md](../TEXT-EDITOR-SECURITY.md)。

**入口：** 独立图标（设置 ›“内置应用”，八种颜色，默认关闭）、侧边菜单，以及主屏幕上的“Ordo Text”磁贴（默认隐藏）。构造与 Ordo Images 相同：`launcher.TextAlias` 与七种颜色，目标 `viewer.text.home.TextLauncherActivity`，不对外导出。

**首页，自上而下：**

- **未保存：** 未保存就离开编辑器的文本，即使卡片已被划掉。点按即可连同所在行一起恢复，长按可“舍弃”。如果多个窗口写过同一个文件，每份文本都单独列出，任何一份都不会替换或删除另一份。如果文件在那之后已更改，Ordo 会询问显示文本还是文件；两者都会保留。
- **最近编辑：** 最多八个写过内容的文本，附上次所在的行。可在 Ordo Text 的设置中关闭；关闭会清空列表。
- **所有文本**，最新的在前，可按笔记、代码和数据、日志或文件夹查看。

搜索先看名称，再看正文（`ContentSearch`，与文件列表相同，文件不超过 20 MB）。加号通过 Ordo 的文件列表询问文件夹和名称；已有文件只会打开，绝不替换。

**列表的来源：** Android 本来就维护的索引（MediaStore），像主屏幕一样一次读完（`HomeRepository.loadFiles`）。Ordo 不会为此再遍历所有文件夹。读取在后台进行。

**不留痕迹：** “最近编辑”不会列出保险库中的文件、隐藏文件、其他应用的文件，以及服务器和压缩包中的文件（`mayRemember`）。保险库之外任何文件的未保存文本都会保留，没有期限，直到被保存、舍弃或其文件被删除。文件移入保险库时，其条目随之消失；带有未保存文本的文件不会被移入，Ordo 会说明原因并带你找到该文本。在 Ordo 中重命名、移动、移入回收站和恢复时，两者以及打开的窗口都会跟随；彻底删除时两者一并删除。文件列表不显示的，Ordo Text 也不显示（`TextLibrary.isShown`）。

**多个文本：** 从 Ordo Text 打开的每个文本在最近应用中都有自己的卡片；再次打开同一文本会回到它的卡片。返回键回到 Ordo Text 首页，菜单中的“主页”回到 Ordo。

**测试：** `TextLibraryTest`、`UnsavedTextTest`、`TextHomeLookTest`、`TextEditorPageTest`、`BuiltInAppTest`；设备：`e2e/text-app.sh`、`e2e/launcher-icons.sh`。
