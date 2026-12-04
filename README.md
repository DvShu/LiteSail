# LiteSail · 轻舟浏览器

基于系统 WebView 的轻量 Android 浏览器。当前版本是 **v0.11.0**。启动后显示轻舟首页，点击「搜索或输入网址」进入搜索页。搜索页可直接打开网址、使用 Bing 搜索关键词，也可点选本机的搜索历史。浏览页支持站内链接、前进、后退和刷新。点地址栏可在搜索页查看当前网页，复制或编辑链接。省略协议的网址默认使用 HTTPS，也可以显式输入 `http://`。底部菜单提供多窗口、收藏/历史、网页二维码和下载管理。系统 WebView 支持配置隔离和数据清理时，可从底部菜单开启无痕浏览。Android 15（API 35）及以上可安装。

## 构建与运行

使用 JDK 17、Android SDK Platform 37.0 和 Build-Tools 36.0.0。在 Android Studio 中打开仓库根目录，完成同步后连接设备，运行 `app`。

也可以先配置 `ANDROID_HOME`（或由 Android Studio 生成 `local.properties`），然后在 Windows PowerShell 中执行：

```powershell
.\gradlew.bat :app:testDebugUnitTest :app:lintDebug :app:assembleDebug
```

在 macOS / Linux 使用 `./gradlew`，参数相同。APK 按 `LiteSail-v<versionName>.apk` 命名，调试包和正式包分别位于 `app/build/outputs/apk/debug/` 和 `app/build/outputs/apk/release/`。连接已启用 USB 调试的设备后，可用 `adb install -r app/build/outputs/apk/debug/LiteSail-v0.11.0.apk` 安装当前版本的调试包。

### 首页天气

在项目根目录的 `local.properties` 中填写腾讯位置服务的 WebService Key。启用签名校验时，同时填写该 Key 对应的 SecretKey（SK）。文件不存在时可以新建。

```properties
LITESAIL_TENCENT_WEATHER_KEY=替换为实际的Key
LITESAIL_TENCENT_WEATHER_SK=替换为对应的SecretKey
```

构建对每项配置优先读取非空的同名环境变量，再读取 `local.properties`。配置 SK 后，应用会按 [腾讯签名规则](https://lbs.qq.com/faq/serverFaq/webServiceKey) 计算并附带 `sig`。Git 会忽略 `local.properties`，构建后的 APK 包含已注入的 Key 和 SK，均可从 APK 中提取。

GitHub Actions 发布时从 `release` 环境读取这两项天气配置。缺少任一项时，工作流会停止发布。

应用获准使用大致位置且设备定位已开启时，普通首页会通过 [腾讯天气查询接口](https://lbs.qq.com/service/webService/webServiceGuide/weatherinfo) 显示当地实时天气。点击天气入口会在应用内打开 Bing 的「天气预报」搜索结果。没有配置 Key 或无法获取定位时，也可以使用该搜索入口。

## 源码结构

- `app/src/main/java/com/joel/litesail/` 按功能组织。`main/` 管理应用入口和页面切换，`browser/` 处理网址，`search/` 管理搜索历史，`scan/` 包含扫码界面、相机和解码器。
- 二维码生成和识别使用 [ZXing Core](https://github.com/zxing/zxing)。

## 手动验收

首页点「扫一扫」，授权后分别扫描网址和文本二维码。扫码结果页的网址显示「立即访问」并在浏览页打开，文本显示「立即搜索」并打开 Bing 搜索。

地址栏和扫码使用同一套国际化域名规则。例如，`faß.example` 会解析为 `xn--fa-hia.example`，`fass.example` 会解析为 `fass.example`。

打开网页后，在底部菜单点「二维码」，用另一台设备扫码，确认读到当前网页的网址。

在普通模式下，点击地址栏的收藏图标可保存当前网页。无痕模式下点击收藏图标会提示无法收藏。在底部菜单打开「书签」，点击条目访问网页，点右侧编辑按钮可改名或删除。

浏览历史保留最近 5,000 条记录。历史列表随滚动分批加载，搜索会匹配全部保留的记录。

点击网页上的文件下载链接，然后在底部菜单打开「下载管理」。列表显示系统为 LiteSail 保存的下载任务，点击已完成的记录可以打开文件。点「系统下载」可进入设备的下载界面。

网页附件可通过 Android 文件选择器上传，支持单选和多选。依赖网页登录态的同源下载由 Android 调度，在「下载管理」可以查看状态。系统重新调度中断的任务时，会从头下载。任务失效后，列表会显示失败。跨源重定向时会停止发送会话 Cookie。登录态下载和网页生成的 `blob:` 文件都保存到 `Download/LiteSail/`。多个 `blob:` 文件按发起顺序下载，等待和传输期间请保留生成文件的网页。

底部菜单的「视频横播」默认开启。点击网页播放器的全屏按钮后，开启时使用横屏，关闭时使用竖屏。退出全屏会恢复进入全屏前的方向设置。

点底栏「窗口」可新建、切换或关闭窗口。普通和无痕模式各支持 12 个窗口，只有当前窗口保留 WebView。切回窗口时优先恢复与最后网址匹配的导航历史。缺少可用快照时，在同一进程中按完整网址重载。系统因语言或字体等配置变化重建界面时，无痕搜索草稿、选区和扫码结果会随会话在内存中恢复。

「广告拦截」默认开启，可在底部菜单关闭。规则选自 [AdAway 域名列表](https://github.com/AdAway/adaway.github.io/blob/7b5368f03b35ec74e3984a8958494c6b88aa256b/hosts.txt)，拦截来自名单域名及其各级子域名的网页子资源。切换开关后可刷新当前页查看效果。

1. 打开应用并点击「搜索或输入网址」。在搜索页输入 `example.org` 后点输入框右侧的放大镜，确认浏览页顶部显示网页标题，点击标题可查看网址。
2. 点击网页链接，确认仍在应用内浏览；验证前进、后退和系统返回键。
3. 从首页重新进入搜索页，输入中文搜索词，确认打开 Bing 搜索结果。再次进入搜索页，确认两条历史可点选。检查浏览页的刷新和首页按钮。
4. 断网后打开一个未缓存的网址，确认出现加载失败提示；恢复网络后点击「重试」，确认能重新加载。

## 常用指令

- 「提交代码」：提交并推送源码，不打包。
- 「打调试包」：生成调试 APK，不提交或推送。
- 「发布版本」：按指定级别升级版本号，提交并推送代码和带中文更新日志的 `vX.Y.Z` 附注标签。GitHub Actions 自动构建、签名和发布 APK，不用本地打正式包或手动创建 GitHub Release。

版本升级规则见[仓库约定](AGENTS.md#发布版本)。

### 配置 GitHub 自动发布

首次使用前，在仓库 **Settings → Environments** 创建 `release` 环境并添加下列 Secrets。建议在该环境的部署规则里仅允许 `v*.*.*` 标签，并限制谁可以创建版本标签。

| Secret | 内容 |
| --- | --- |
| `LITESAIL_RELEASE_KEYSTORE_BASE64` | 现有正式版签名密钥库文件的 Base64 内容 |
| `LITESAIL_RELEASE_KEY_ALIAS` | 正式签名密钥的别名 |
| `LITESAIL_RELEASE_STORE_PASSWORD` | 密钥库密码 |
| `LITESAIL_RELEASE_KEY_PASSWORD` | 密钥密码（仅当与密钥库密码不同时需要） |
| `LITESAIL_TENCENT_WEATHER_KEY` | 首页实时天气使用的腾讯位置服务 WebService Key |
| `LITESAIL_TENCENT_WEATHER_SK` | 与天气 Key 对应的腾讯签名密钥 |

Base64 不是加密：签名材料只放在 Secrets 中，不提交到 Git，也不发到聊天或日志中。继续使用现有正式版的签名密钥，避免已安装的版本无法覆盖升级。

将[发布工作流](.github/workflows/release.yml)合入 `main` 后，向远程推送指向 `main` 上提交的附注标签 `vX.Y.Z` 即可触发。标签必须和 Gradle 版本名一致。构建、签名和校验通过后，APK 与标签中的更新日志会出现在 [GitHub Releases](https://github.com/DvShu/LiteSail/releases)。

后续阶段见[项目计划](docs/plan.md)。
