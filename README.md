# 媒源体

多源资讯，一屏浏览。

Android TV 图文阅读 App。应用直连公开来源。来源读取后逐条核对正文，只展示能够在应用里阅读的文章或快讯。

## 操作

- 左栏竖向浏览媒体来源，按确定切换。中栏显示当前来源的条目，右栏显示所选条目的来源、标题和内容。
- 有可用正文时直接显示图文，底部可打开来源网页。只有链接时，右栏自动加载网页。网页无法打开或要求安装应用才能阅读时，从当前列表移除该条目。
- 用左、右键在来源、条目和阅读三列之间切换。条目和内容分别上下滚动。

Activity 负责界面和焦点，ViewModel 管理列表及阅读状态，Repository 负责取数和正文筛选。原生布局使用 1920 设计宽度的 pt 换算，图片使用 Glide 加载与缓存。

使用 JDK 17、Android SDK 36，运行 `gradlew.bat --no-daemon :app:assembleDebug`。APK 位于 `app/build/outputs/apk/debug/app-debug.apk`。本地签名可以通过环境变量 `NEWSNOW_SIGNING_PROPERTIES` 指定项目外的属性文件。
