# 媒源体

多源资讯，一屏浏览。

Android TV 图文阅读 App。应用直连公开来源，先展示条目列表，再按选择读取正文。

## 操作

- 左栏和中栏的底色跟随焦点。停留约半秒后切换来源或条目。列表返回即显示，右栏默认请求第一条正文，之后按选择单独请求。
- 有可用正文时直接显示图文，底部可打开来源网页。只有链接时，右栏自动加载网页。网页无法打开或要求安装应用才能阅读时，从当前列表移除该条目。
- 用左、右键在来源、条目和阅读三列之间切换。上下键留在当前列。右栏按返回回到中栏原条目，再按返回回到左栏。

Activity 负责界面和焦点，ViewModel 管理列表及阅读状态，Repository 负责取数和正文筛选。原生布局使用 1920 设计宽度的 pt 换算，图片使用 Glide 加载与缓存。

使用 JDK 17、Android SDK 36，运行 `gradlew.bat --no-daemon :app:assembleDebug`。APK 位于 `app/build/outputs/apk/debug/app-debug.apk`。本地签名可以通过环境变量 `NEWSNOW_SIGNING_PROPERTIES` 指定项目外的属性文件。
