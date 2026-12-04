# 轻舟浏览器（LiteSail）优化审查文档

> 文档版本：v1.0
> 基准版本：v0.10.0（versionCode 17）
> 审查范围：性能、功能健壮性、代码质量三个维度的静态审查
> 文档用途：记录已发现的优化点、优先级和实施参考；逐项完成后打勾

---

## 1. 审查结论

整体工程质量较好：线程模型严谨（历史、天气、下载、更新均在工作线程执行并回投主线程）、WebView 单实例会话管理清晰、无痕 Profile 有崩溃后重试清理、blob 下载有超时与完整性校验。以下按维度列出值得优化的点，按影响程度排序。每条附代码位置、问题描述和改造建议。

标记说明：

- 影响：**高** 明确缺陷或明显代价 / **中** 值得排期 / **低** 顺手改进
- 性质：【确认】有代码证据的实际问题 / 【疑点】需实测或按产品意图决定

---

## 2. 功能健壮性

### 2.1 更新检查会把旧版当「更新」推送【确认】（中）

- 位置：`app/src/main/java/com/joel/litesail/update/GitHubUpdates.kt`（`AppUpdate.fromTag`、`GitHubUpdates.check`）
- 问题：只判断「标签版本 ≠ 当前版本」，没有版本大小比较；且只取 GitHub 最近推送的一个标签（`tags?per_page=1`）。一旦回滚版本、或在旧版本线补发标签（如 v0.10.0 之后发 v0.9.1），应用会提示降级安装。
- 建议：增加三段数字版本比较，只在远端版本大于当前版本时提示更新。

### 2.2 中文 / IDN 域名无法直接导航【确认】（中）

- 位置：`app/src/main/java/com/joel/litesail/browser/BrowserAddress.kt`（`parseWebUrl`、`bareWebUrl`）
- 问题：Java `java.net.URI` 对含非 ASCII 字符的 host 解析出 `host = null`，`parseWebUrl` 因「host 为空」拒绝，输入「中文.com」最终走搜索而不是打开网站。
- 建议：校验前先用 `java.net.IDN.toASCII` 转换 host，或改用 `android.net.Uri` 解析；在 `BrowserAddressTest` 补中文域名用例。

### 2.3 搜索引擎默认值与产品行为不一致【确认】（低）

- 位置：`BrowserAddress.kt`（`resolve` 的 `searchUrlPrefix` 默认值为百度前缀）、`MainActivity.kt`（实际传 `BrowserAddress.BING_SEARCH_URL_PREFIX`）、`app/src/test/java/com/joel/litesail/browser/BrowserAddressTest.kt`（锚定百度期望）
- 问题：API 默认值指向百度，产品与 README 均为 Bing，测试也按默认值锚定百度，容易误导后续改动。
- 建议：删除默认参数（强制调用方显式传入）或统一为 Bing 并同步修改测试。

### 2.4 广告拦截仅精确域名匹配【确认】（低）

- 位置：`app/src/main/java/com/joel/litesail/browser/BrowserRequestFilter.kt`（`blocksResource`、`adHosts`）
- 问题：35 个精选 host 的 HashSet 精确匹配（匹配性能没有问题），子域名不在列表内即不拦截；与 README「按网页子资源的域名匹配」的表述相比覆盖面偏窄。
- 建议：按产品需要改为后缀匹配（`endsWith(".$domain")`）或扩充列表；若维持现状，可在 README 注明「精选精确域名」。

### 2.5 无痕模式下仍可收藏书签【疑点】（低）

- 位置：`MainActivity.kt`（`bookmarkPage`）
- 问题：无痕模式下不禁用收藏，仅不保存 favicon。是否算缺陷取决于隐私预期。
- 建议：若隐私优先，无痕下禁用收藏按钮或弹二次确认；否则维持现状并知晓即可。

### 2.6 blob 下载同一时刻仅允许一个【确认】（低）

- 位置：`BrowserBlobDownloads.kt`（`start` 中 `active != null` 的 busy 分支）
- 问题：并发 blob 下载直接提示「忙碌」。当前为文档化的取舍，自用场景可接受。
- 建议：如实际遇到排队需求，可改为队列串行执行。

---

## 3. 性能

### 3.1 窗口预览快照在主线程同步绘制【确认】（中）

- 位置：`MainActivity.kt`（`drawWindowPreview`，`MAX_WINDOW_PREVIEW_SIDE = 320`）、`BrowserWindows.kt`（`Window.preview`）
- 问题：打开窗口管理器或切换窗口时同步调用 `WebView.draw(canvas)`，重页面会掉帧；每个窗口常驻一张 ≤320×320 的 ARGB_8888 位图（约 400KB），12 个窗口最坏约 5MB。
- 建议：预览位图改 RGB_565 或进一步缩小；只保留当前及相邻窗口的快照；绘制放到转场动画后或 `post` 到下一帧执行。

### 3.2 浏览历史无上限且全量载入【确认】（中）

- 位置：`app/src/main/java/com/joel/litesail/browser/BrowserHistory.kt`（`record` 只增不裁剪；`read` 一次性读出全部 visits 与全部 favicon BLOB）
- 问题：长期使用后历史表持续膨胀，每次打开书签/历史页都全量载入内存，耗时与内存随使用时长线性上涨。
- 建议：按条数或天数裁剪（如只保留最近 5000 条或 180 天）；favicon 改为进入列表后按需加载。

### 3.3 隐藏下载 id 只增不减【确认】（低）

- 位置：`BrowserDownloads.kt`（`clearHistory` / `visibleHistory` 的 `HIDDEN_DOWNLOADS` StringSet）
- 问题：被隐藏的下载 id 永久累积在 SharedPreferences 中。数据量小，影响有限。
- 建议：清理历史时顺带移除系统下载记录中已不存在的 id，或设上限。

### 3.4 无需改动项（确认过）

- Release 已开启 R8 与资源收缩。扫码使用 ZXing，应用最低支持 Android 15（API 35）。
- `BrowserWebViewSession.saveHistory` 将每个导航历史快照限制在 24 KiB 以内。
- `BrowserData.clear` 的兜底路径临时创建 WebView 清缓存仅发生在清理时，可接受。

---

## 4. 代码质量

### 4.1 MainActivity 承担过多职责（高）

- 位置：`MainActivity.kt`（约 1366 行）
- 问题：内嵌 WebViewClient / WebChromeClient、多窗口编排、搜索框编辑、书签、二维码、退出确认等全部职责，是典型的上帝对象。
- 建议：沿用已有 `MainNavigation` 的拆分范式（纯状态类 + 单测），把 WebView 回调与页面状态（`browserUrl` / `failedUrl` / `recordedVisit`）迁入 `browser/` 独立类，搜索编辑纯逻辑迁入 `search/`。不引入 DI 框架。

### 4.2 核心状态机与 View 耦合、不可测（高）

- 位置：`MainActivity.kt`（`showPage`、`finishDownloadNavigation`、`rememberActiveWindow` 等）
- 问题：现有 11 个单测只覆盖已抽离的纯逻辑；页面切换、下载后导航、窗口记忆等状态机绑死 ViewBinding 无法单测。
- 建议：按 `MainNavigation` 模式抽纯状态类，逐步补齐测试。

### 4.3 跨 Activity 样板重复（中）

- 位置：`MainActivity.kt`（`applyWindowInsets` 为 private）、`DownloadsActivity.kt`、`BrowserLibraryActivity.kt`、`ThemeSettingsActivity.kt`、`FontSettingsActivity.kt` 等
- 问题：insets 监听 6 处手写；`hideKeyboard` 写了 3 份；「持有单个 BottomSheetDialog、dismiss 置空」写了 3 份。
- 建议：提为 `ui/` 公共扩展与小工具，是成本最低的收敛点。

### 4.4 下载页与书签/历史页同构重复（中）

- 位置：`DownloadsActivity.kt`（`downloadHistoryRows` 与配套 Adapter）、`BrowserLibraryActivity.kt`（`browserHistoryRows` 与配套 Adapter）
- 问题：TextWatcher 过滤、BaseAdapter、日期格式化、「过滤 + 按日插入 Day 行」算法两套实现。
- 建议：抽共享的分组纯函数与列表基类。

### 4.5 favicon 与标题清洗两套实现（中）

- 位置：`BrowserFavicon.kt`（PNG BLOB 编码）、`BrowserBookmarks.kt`（Base64 编码与标题清洗）、`MainActivity.kt`（`historyTitle`）
- 问题：同一语义（favicon 编码、标题清洗）存在两份不一致实现。
- 建议：统一到 `BrowserFavicon` 与单一的标题清洗函数。

### 4.6 BrowserMenuDialog 构造参数过多（中）

- 位置：`BrowserMenuDialog.kt`（构造器约 18 个回调参数）
- 问题：调用点易错位、难读。
- 建议：收敛为「开关」「导航」两三个 listener 接口。

### 4.7 细节不一致（低）

- `historyAdapter` 用 `lateinit`，其余视图均为 `lazy`。
- 多处 `@Suppress("DEPRECATION")`（`onBackPressed`、`startActivityForResult`），可随 API 迁移逐步消除。
- Release 无自定义 proguard 规则；当前无反射/JS 接口风险，但建议实测验证 ZXing 混淆后扫码功能正常。

---

## 5. 实施优先级

### 5.1 先做：功能正确性（改动小、收益直接）

- [x] 2.1 更新检查增加版本大小比较，禁止降级提示
- [x] 2.2 支持 IDN / 中文域名导航并补测试
- [x] 2.3 统一搜索默认值（删默认参数或改 Bing + 改测试）

### 5.2 其次：性能

- [x] 3.2 历史按条数/天数裁剪 + favicon 懒加载
- [ ] 3.1 窗口预览降内存、绘制移出关键路径（**暂缓**，若常用设备能稳定复现打开窗口列表的卡顿，再评估）
- [x] 3.3 隐藏下载 id 清理

### 5.3 随迭代渐进：重构与收敛

- [x] 4.3 抽公共 insets / hideKeyboard / BottomSheet 扩展
- [x] 4.5 统一 favicon 编码与标题清洗
- [x] 4.4 收敛两个列表页的过滤与分组
- [x] 4.1 / 4.2 按 MainNavigation 范式拆分 MainActivity 状态机并补测试
- [x] 4.6 收敛 BrowserMenuDialog 参数
- [x] 4.7 细节清理与 release 混淆验证（release 构建 + R8 已验证；建议真机抽查一次扫码）

### 5.4 按产品意图决定

- [x] 2.5 无痕模式书签策略（无痕下提示不可用）
- [x] 2.4 广告拦截匹配范围（改为域名后缀匹配）
- [x] 2.6 blob 下载排队（已支持排队）

---

## 6. 复审记录

### 6.1 复审结论

对照第 5 章清单逐项复审并实施：**15 项中 14 项完成、1 项按计划暂缓（3.1 窗口预览）**；6.3 补充发现中 8 项已修复、2 项评估后接受。`testDebugUnitTest` / `testReleaseUnitTest` 共 75 个用例全部通过（含新增的 `BrowserPageStateTest`、`SearchAddressEditorTest`、`BrowserPageSecurityTest`、`QrScanResolutionTest`，以及 IDN、版本比较、域名后缀匹配等用例）；`assembleRelease`（R8 + lintVital）通过。

已验证的关键实现：

- 版本比较：`GitHubUpdates.kt` 使用三段数字比较，只对已经正式发布且包含对应 APK 的更新版本显示提示。
- 国际化域名由 Android ICU 按 UTS #46 非过渡模式转换为 ASCII。地址栏和扫码复用此逻辑，路径、端口、查询参数和片段由原网址保留。
- 历史：`MAX_VISITS = 5000` 插入后裁剪 + 打开时清理；`readPage` 每页 100 条，favicon 仅查询当页 URL。
- 隐藏下载 id：`retainedHiddenDownloadIds` 随查询剪枝，revision 防止误清并发写入。
- 拆分与收敛：`BrowserPageState`、`BrowserWebViewCallbacks`（Events 接口）、`SearchAddressEditor`、`BrowserWindows.PageMemory`、`ui/ViewExtensions`、`ui/BottomSheetHost`、`ui/ListDates`、`BrowserPageTitle.sanitizePageTitle`、`BrowserMenuDialog` 的 State + Action。
- blob 下载改为队列排队；无痕下收藏提示不可用；广告拦截按域名后缀匹配（`matchesAdHost`）。

### 6.2 未完成 / 部分完成项

1. **3.1 窗口预览（暂缓）**：捕获条件已抽为 `BrowserWindows.PageMemory.shouldCapturePreview`（可测），但位图仍为 ARGB_8888、最长边 320、主线程同步 `view.draw`、换址/关闭时置 null 不 `recycle`、多窗口各持一张；按清单备注暂缓，待卡顿可复现再评估。
2. **4.1 / 4.2（已完成）**：在 `BrowserPageState`、`SearchAddressEditor`、`PageMemory` 之外，又抽出 `BrowserPageSecurity`（连接安全判定）与 `QrScanResolution`（扫码结果解析）并补测试；MainActivity 仅剩 UI 编排。
3. **4.7（已完成）**：自定义 `app/proguard-rules.pro`（ZXing 解码路径 keep）已接入；`startActivityForResult` / `onBackPressed` / `getPackageInfo` / 相机 `createCaptureSession` 等弃用调用已迁移；`assembleRelease`（R8 + lintVital）与 debug/release 全量单测通过。真机扫码建议抽查一次。

### 6.3 补充发现处理结果

| # | 维度 | 影响 | 问题 | 状态 |
| --- | --- | --- | --- | --- |
| 1 | 功能 | 高 | 「清除浏览数据」不清 Cookie | ✅ 已修：`BrowserData.clearSiteData` 显式 `removeAllCookies` + `flush`，与存储清理并行等待完成 |
| 2 | 功能 | 中 | 导航历史超限后恢复到旧网页 | ✅ 已修：历史快照须匹配窗口最后停留的地址，超出 24KB 预算且没有匹配快照时，按最后地址重载 |
| 3 | 功能 | 中 | 无痕会话在系统重建（语言/字体缩放等）时被销毁 | ✅ 已修：`isChangingConfigurations` 时一律经 ViewModel 保留，不再仅限外观重建 |
| 4 | 功能 | 中 | 删除下载记录可能误删文件 | ✅ 已修：`BrowserDownloads.hideHistory` 隐藏所选记录，保留文件和正在进行的下载 |
| 5 | 功能 | 低 | DownloadManager 同名文件冲突 | ✅ 已修（尽力而为）：`uniqueDownloadName` 按 `文件名 (n).ext` 预查重；系统限制下无法保证 100% 检出，待实测 |
| 6 | 功能 | 低 | 多窗口保存状态逼近 Binder 上限 | ✅ 已修：`Window.save()` 不再打包 favicon 位图（进程重建后由页面恢复重新生成），历史仍受 24KB 字节预算约束 |
| 7 | 性能 | 中 | 列表图标每次 bind 重复解码 | ✅ 已修：`BrowserFavicon.decodeCached`（LruCache 48）复用解码结果，favicon 更新时失效 |
| 8 | 性能 | 中 | 书签 `preferences.all` 连带 Base64 图标串 | ✅ 已修：图标拆到独立 `bookmark_favicons` 文件（含旧数据迁移），标题文件不再包含图标 |
| 9 | 性能 | 中 | blob 捕获脚本每页注入 | ⏸ 接受：脚本约 2KB，需在点击前拦截 blob 下载名，无法按需注入；改写 prototype 的开销为每次点击一次 try/catch，暂不重构 |
| 10 | 性能 | 低 | `IncognitoProfile.create` 主线程 `commit()`；Eruda 重复执行 | ⏸ 接受：`commit()` 是为在 Profile 落盘前保证清理标记（崩溃安全），改为 apply 有遗留风险；Eruda 仅调试模式生效 |
