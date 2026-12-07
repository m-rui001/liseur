# 本仓库相对上游的改动（技术说明）

> 面向想读代码的人。仓库的门面介绍见 [`README.md`](../README.md)；
> 配套的书稿转换管线见 [`stem-pdf-to-epub.zh-CN.md`](stem-pdf-to-epub.zh-CN.md)；
> 更细的架构与协议约定见 [`DEVELOPER.md`](../DEVELOPER.md)。
>
> 本仓库是 [chmouel/liseur](https://github.com/chmouel/liseur) 的一个分支，基于上游 **v0.18.0**
> （提交 `b00ee78`）。上游的提交历史完整保留，因此 GitHub 上的 **Compare / Files changed**
> 能直接看出本仓库改了什么；上游的英文原版说明存档在
> [`UPSTREAM-README.en.md`](UPSTREAM-README.en.md)。原作者是
> [Chmouel Boudjnah](https://github.com/chmouel)，许可证仍是 MIT，
> 我不对上游代码主张任何额外权利。
>
> 本文只讲**我在原作者基础上做了哪些改动、为什么做、解决了什么问题**。

## 改动一览

| # | 改动 | 类型 | 主要文件 |
|---|------|------|----------|
| 1 | 书页内的数学公式排版（KaTeX）+ 可拖动的公式 | 新功能 | `reader/MathTypesetting.kt`、`reader/FormulaPan.kt` |
| 2 | 局域网判定从"读路由"改为"读链路地址" | 缺陷修复（#241） | `data/remote/OnLinkPrefixes.kt` |
| 3 | 翻页卷曲动画等到页面真的到了才揭开 | 缺陷修复 | `reader/chrome/PageCurlOverlay.kt` |
| 4 | 书被外部删除后不再每次启动都崩溃 | 缺陷修复 | `MainActivity.kt`、`reader/ReaderViewModel.kt` |
| 5 | 默认阅读字体改为出版方自带字体 | 偏好调整 | `data/settings/ReaderPrefs.kt` |
| 6 | 三种护眼纸张：柠檬绿 / 松绿 / 浅蓝 | 新功能 | `data/settings/ReaderPrefs.kt`、`ui/reading/ReadingAppearanceControls.kt` |
| 7 | 快速一划时卷曲动画仍会揭开未到达的那一页 | 缺陷修复 | `reader/chrome/PageCurlOverlay.kt` |
| 8 | 被外部删除的书仍被判为"可读" | 缺陷修复 | `MainActivity.kt` |
| 9 | 公式拖动会认领一个不存在的句柄，吞掉翻页 | 缺陷修复 | `reader/FormulaPan.kt` |
| 10 | 发布工作流在没有签名密钥的仓库上直接失败 | 缺陷修复 | `.github/workflows/release.yml`、`hack/generate-release-notes` |

---

## 1. 数学公式：把 LaTeX 排回书页里，并让它能拖动

**ADR 见 [`adr/0037-katex-mathematics-and-a-dragged-formula.md`](adr/0037-katex-mathematics-and-a-dragged-formula.md)。**
**为什么书里放的是 LaTeX 源码而不是 MathML**，见
[`stem-pdf-to-epub.zh-CN.md`](stem-pdf-to-epub.zh-CN.md) 第二节。

### 问题

从 LaTeX 转换过来的 EPUB，公式在文件里就是**字面文本**——`$$\int_0^1 \frac{x^4}{1+x^2}dx$$`。
读者花钱买了一本数学书，看到的却是一页反斜杠：页面上他唯一需要的东西恰好没有到位。
另外两类常见载荷也不行：MathJax 要**联网**抓自己的渲染脚本（地铁上没有），MathML 浏览器能画
但**没有任何东西按栏宽去排版它**。

公式**真的被画出来**之后还有第二个问题：一个独立公式是**不可折行的一行**，而手机的栏宽只有
40 个字符左右——几乎每一个有价值的公式都比它所在的那一页宽。

### 为什么不能"交给浏览器处理"

这是整个功能的核心判断，三条事实决定了后面所有设计：

- **重排本身处理得很糟。** 分页书里，多栏盒子会把一行过宽的公式**断到下一栏**，于是公式的
  后半截出现在下一页，且没有任何东西告诉读者它属于刚才那一页。滚动书里，这一行会把**整个文档
  撑宽**，于是整页在拇指底下横向滑走，右边超出部分从此看不见，直到读者自己想起来怎么拖回来。
- **滚动框根本拿不到触摸。** `overflow-x: auto` 确实是个真的滚动容器，鼠标能拖它的滚动条，
  但触屏那一下落在哪里由下一条决定。
- **Readium 决定翻页时从不询问文档。** 读其自带的 3.3.0 源码可知：`R2WebView.onTouchEvent`
  只要有超过 `getScaledPagingTouchSlop()` 的横向拖动，抬手时 `determineTargetPage` 见到超过
  25dp 位移、400dp/秒速度就翻页。这条路径上没有任何一步会执行一行 JavaScript、问一句
  "手指下面是什么"、或者看文档本来能不能自己滚动。两种阅读模式都一样。

所以答案不可能是"放个滚动框进去让浏览器接管"——在分页模式下，浏览器压根拿不到那个触摸。

### 做了什么

1. **KaTeX 打包进应用，运行时注入。** `MathTypesetting` 通过 Readium 的资源服务器
   （`https://readium_assets/…`，由 `servedAssets` 开放，带宽松的 CORS 头）往书页自己的文档里
   加一张样式表和两个脚本。**不下载任何东西**，所以数学书在地铁上照样读；**依赖图没有新增**：
   KaTeX 只是 assets（600KB，字体只有 `woff2`），MIT 许可证已列进设置页的开源许可清单，
   应用仍可离线构建、仍可上 F-Droid。
2. **注入而非改写资源**，理由和上游的 `WideContentFit` 一样：Readium 是靠"资源里有没有
   `<style`"来决定要不要挂它自己的样式表，抢在它前面改写资源会让一本无样式书**丢掉整个排字系统**。
3. **把这一趟挂进 `repairPage` 并且最先跑。** 它是所有修复里唯一可能"造出过宽盒子"的一趟，也是
   唯一可能让原本过宽的盒子变得合适的（公式渲染后，一行字面文本变成了有形状的东西）。它留下的结果
   正是宽度适配下一步要量的东西，所以顺序不是随意的。
4. **给公式所在的块打上 pan box 标记**（`overflow-x: auto`，无滚动条）。独立公式自己就是一个块，
   那就是这个盒子；正文里内联的公式无法折行，会把**整个段落**撑宽，所以段落才是盒子——只框住公式
   等于任由段落把文档撑横，是同一个毛病换了个名字。两者也不同治：纯公式框额外左对齐、钉住
   `direction: ltr`、禁止跨栏断开；含正文的框一样都不加——否则阿拉伯语书的文字会反着出来，
   而拒绝跨栏的段落会留出一页空白。
5. **`FormulaPan`：起于 pan box 的横向拖动移动这个盒子，而不是翻页。** 手指落下时问文档"这里是
   什么"，一旦拖动读作横向且在可平移的东西上，就在读者已有的 `pointerInput` 循环里、
   `PointerEventPass.Initial` 这个位置**先于 WebView 和 Readium 自己的手势代码**接管这一下
   （和上游 ADR-22 接管双指缩放是同一个位置）。含正文的框要求**先停一下**才接管：从一行文字上
   起手的快滑是读者要去别处，为探测而扣住每一次这样的滑动，会让数学书在最像正常阅读的页面上
   变得翻页发涩。
6. **两种阅读模式一条规则。** 这个认领发生在导航器之上的读者侧，所以拖动公式在分页和滚动模式下
   表现一致，中途切换模式不需要读者重新学一遍。
7. **其他一切保持原样。** 纵向拖动仍属于章节；已经拖到边缘、周围没有可接管东西的公式，横向继续
   拖仍然是翻页；第二根手指放下公式、双指缩放仍是 ADR-22 的；点击仍是阅读方式。

### 几个值得单说的实现点

- **哪些定界符算公式**：`$$…$$`、`\[…\]`、`\(…\)`、`\begin{equation|align|alignat|gather|CD}`、
  `<script type="math/tex">`（MathJax 时代的导出常留下这个）。**单个 `$…$` 刻意不支持**：一本用
  美元标价的书会被吃掉正文——`$5 and not $6` 变成一个横跨整句的畸形公式，之后每个数字都在错的
  位置。误判的代价是读者的文字，漏判的代价只是一行仍能当作文字来读的公式。
- **量一个还没画出来的盒子**：KaTeX 的字形晚于请求它们的标记到达，用替代字形量出来的公式偏窄
  （数学字形又宽又叠），于是这个盒子被判定"放得下"、永远不被标记，读者面对的是一个被切断、
  又没东西可拖的公式。所以这一趟会在 `document.fonts` 报告 `loaded` 之后再量一次。
- **能往哪边拖是页面告诉你的，不是算出来的**：`scrollWidth - clientWidth` 只说有多少溢出，不说
  读者还能拖到哪一端——这取决于书写方向（RTL 盒子向左溢出、某些引擎里偏移是负的），也取决于这个
  WebView 版本实现的是哪一套 `scrollLeft` 符号约定（历史上已经变过一次）。所以探测是**在同一个
  同步块里向两边各推 1 像素、看哪个留住了、再放回去**。不管浏览器怎么解释这个属性，它刚刚说了
  真话。
- **拖动写绝对位置，不写增量**：第一版每帧"推一点、再问页面实际走了多少"，于是每帧都卡在
  `evaluateJavascript` 的往返上、回主线程解析 JSON、然后才读手指的下一段位移——触摸事件的频率
  比这个往返快，公式就既慢又顿。现在改成：接管那一刻把盒子 `scrollLeft` 的**整个范围量一次**
  （换到外面那一层盒子时再量一次），之后每帧写一个**绝对位置**。绝对写入只要比上一次到达得晚就
  行，文档自己的线程保证这个顺序，于是发完即忘、每帧不等待，公式跟得上手指本身的速度。
  起点也取手指**当时所在位置**（`FormulaPanDrag` 锚在这里），否则已经拖过的那段位移会变成一个
  读者没有做过的跳跃。
- **一摞盒子，手指指的是哪一个**：一个点下面可能有多个可平移盒子（章节自己的可滚动块，和里面的
  公式），所以探测返回的是**整摞、最里面的在前**，而不是第一个命中。拖动交给还能往那边走的最里面
  那个，到边了就轮到外面那层。
- **120ms 的有界保持**（`PAN_HOLD_MS`）：还没拿到答复的横向拖动会被扣住 120 毫秒，**两种模式都
  扣**。滚动模式下也必须扣：宽页面上一个未被认领的横向拖动的默认结果就是整页移动，那正是上面
  标记要消除的事，也是读者报告的"书从我拇指底下滑走"。这个代价只在**页面上确实有 pan box**
  时才付——一次脱离触摸路径的资源级查询，所以不含数学的小说里，触摸不跑任何脚本，翻页快慢和
  以前一样。文档不回答，就当作没这回事，照常翻页。
- **KaTeX 画到自己盒子外面的墨**：`.katex-display` 里的 `.katex` span 被 KaTeX 的样式表变成了
  块级元素，所以"找公式的容器块"这一步会停在公式自己身上——而这个盒子是给错的东西：根号上那道
  横线、上标的顶，最多有 13px（34px 字号时）画在它上面，而滚动盒子会裁掉一切伸出去的东西
  （读者看到的是缺了顶的字形）。现在这一步恰好跨过那一个 span，到达 display 外层容器。
  `overflow-clip-margin` 救不了：有滚动轴时 `overflow-y: clip` 会算成 `hidden` 而失效。
  可行的是上下各加半 em 内边距、用 `position: relative` 把内容画回来，再用负的下外边距整行还回去
  ——负边距是塌陷吞不掉的那一种。
- **一个撑宽页面的公式**：判断"过宽"是拿**页面**比，而不是拿它的容器比。在自适应宽度的容器里
  （表格单元格、flex 项、`inline-block`）容器会被公式撑大，于是公式"没有溢出"、差值为零、
  永不被标记——代价不只是那一个公式：读者把文字排进一栏，而那一栏等于页面上最宽的东西。
  一个未标记的公式就让整栏变宽，页面上每一行正文在两侧都被裁掉。所以除了标记，还把页面的宽度
  **还给这个盒子**（`--liseur-pan-w`，每趟铸造一次、`!important`），让它滚进页面而不是撑开页面；
  量之前先摘掉这个上限，被取消标记的盒子也一律摘掉。
- **冷启动渲染切片**：渲染一个含 80 个公式的章节原本是一个任务——在按中端手机限流的 CPU 上
  2.4 秒，落在其中的翻页只能等。现在逐块渲染、每 24ms（`SLICE_MS`）让出线程，**最长单个任务从
  483ms 降到 81ms**，整条链还更快。整条链在完成前一直答 `loading`，所以等待要够长
  （`LOAD_BUDGET_MS = 20s`，而不是本地资源加载所需的 4s）：中途放弃会在页面还在动的时候关掉
  重排作用域——那比章节慢更糟，导航器会把后面的移动读成读者没做过的翻页，位置就回不来了。
- **死在半章的渲染必须被捡回来**：这条切片链是唯一由页面**内部**驱动的部分，因此有两种方式留下
  "半渲染半原始 TeX 且没有任何东西会继续渲染"的页面。一是**链与再入之间的竞态**（跳章落在两个
  切片之间时，旧的链已经交还了最后一个切片，渲染就此孤立）——解法是**存活戳**而不是标志位：
  每个切片刷新 `st.alive`， stamps 新鲜的慢设备不去动它，静默超过 `RENDER_STALL_MS` 才重新起链
  （重新起是安全的：旧链按定义已停，而 auto-render 是幂等的）。二是**单个公式抛异常**：原来一个
  块的错误会逃到外层 catch、跳过 `finish()` 的后继、放弃后面所有块——现在每个块有自己的守卫，
  解析不了的公式就留作它本来的文字，链继续走完这一章。修复的另一半在**修复允许在哪里触发**：
  跳转会在读者底下的 WebView 还没加载目标资源时就发布位置，于是第一次看到新 key 的那一趟看的
  是"还在路上"的文档；旧代码对这个过渡文档提交了 once-per-key 的门，真正的资源落地时 key 已用完，
  这页永远不会排版。现在先用 `ResourceAddress.shows(web.url, href)` 问过才提交 key。
  至于**就地重排**（字号、边距变化，view 和 href 都不变）与**分页/滚动切换**，各自有不同的失效
  路径，最后由排版代际 key 与页面内容签名分别解决——`empty` 过去对这个 window 是终身判决，
  而模式切换会就地重排章节，一趟恰好摊上正文"已经 `complete` 却还没填满"的时机，就会把整章永久
  锁成"没有数学"；重开书能恢复只是因为换了个干净的 window。
- **书的 CSP**：一本书可以拒绝被注入样式表，此时数学不排版、页面原样不动，并且**作为失败上报一次**
  而不是当成空章节。用 `evaluateJavascript` 而不是 `addJavascriptInterface`：不向文档脚本暴露任何
  东西，恶意书就再多一样够不着。
- **刻意没有的**：没有开关（它不是偏好而是修复，和脚注、表格那几趟同级——不知道"LaTeX"这个词的
  读者不该为了读数学书去找一个开关，知道的也不该因为开关是关着的而在某本书里丢掉公式）；
  没有渲染器可切换（KaTeX 是唯一以纯资产形式发布的 MIT 库，MathJax 需要浏览器打包和服务器）；
  没有缩放或全屏查看（**能拖就是全部功能**，点击放大会和显示 chrome 的点击、和 ADR-22 的长按打架）。

### 已知限制

固定版式（fixed-layout）的书会被排版但**不可拖动**：`evaluateJavascript` 在固定版式书上不回答
任何内容，这是上游 `ImageAtPoint` 已经记录下的同一个空缺。

---

## 2. 蜂窝网络下连不上任何服务器：局域网判定读错了东西

**ADR 更正见 [`adr/0028-local-network-permission.md`](adr/0028-local-network-permission.md)。**

### 问题

Android 的新版本引入了本地网络权限：拨一个局域网地址之前需要弹一次框。Liseur 的上游实现把
`LocalNetworkAddress` 分成固定的一半（私有地址表 + 广播 + 组播）和**活的一半**——判断某个地址
是否在这台手机**自己所在的链路上**。上游第一版的"活的一半"读的是**路由表**：一条没有网关的路由
命中了某个地址，就把这个地址判为 on-link。

在 Wi-Fi 上这是成立的：默认路由带着路由器的 IP，所以它被过滤掉，只剩真正的子网。
**在蜂窝数据上不成立**：modem 经常**根本不上报网关**，`RouteInfo` 这时会填上未指定地址，
`hasGateway()` 就报"无网关"——于是 `0.0.0.0/0` 和 `::/0` 成了两条"无网关的路由"，
**匹配世界上每一个地址**。

结果：**互联网上的每一台服务器**（不管是不是读者自己的）都被判定为在读者自己的网络上，
并在拨号之前被拒绝。LTE 上的读者打不开 Project Gutenberg，还会看到一句关于某个权限的提示——
而那个权限根本没有拦任何东西（上游 issue **#241**）。这件事是随运营商而变的，所以它躲过了测试：
很多 modem 确实会上报网关。

### 做了什么

新增 `OnLinkPrefixes`，照抄**平台自己实际执行的那条规则**——它写在**链路地址**上，不写在路由上：

- **IPv6 原样取用**：接口持有某个前缀里的地址，就把这个前缀整段放进本地网络（这正是家里有一台
  全局地址服务器、和手机在同一个 /64 时的真实拦法，上游 #195 的场景）。**前缀长度为零什么都不
  启用**——那正是路由版本缺的那个守卫，而平台把这条守卫明确写了下来。
- **IPv4 扩大而不是照字面取**：接口持有 `192.168.1.5/24` 会把**整个 `192.168.0.0/16`** 武装起来，
  不只是它自己的 /24；点对点的 `10.99.61.153/32` 也会扩到所在私有段。
- 读**每一个**符合条件的网络而不是只有默认那个，所以蜂窝为默认路由时 Wi-Fi 上的图书馆依旧可达；
  **VPN 与蜂窝 transport 排除在外**，因为 Android 的限制管不到隧道里承载的东西（Tailscale 地址
  不该为一个它从不需要的权限弹窗）。
- 因为它变成了**对一个列表做算术**，而不是调 `ConnectivityManager`，所以它第一次可以被普通单元测试
  覆盖——路由谓词从来做不到这一点。新增 `OnLinkPrefixesTest.kt`，并补了 `LocalNetworkAddressTest.kt`。

两个已接受的偏差保留在 ADR 里（承载私有段的 VPN 可能多弹一次框；地址是跨所有网络读的而不是按
这条 socket 实际会从哪个网络出去读的）：把它们判准等于在应用里塞一个路由引擎，代价不对称——
多问一次只多一个对话框，少问一次则是当初 #195 那十五秒的沉默。

---

## 3. 翻页卷曲动画揭开了读者还没离开的页

**ADR 更正见 [`adr/0025-page-turn-styles.md`](adr/0025-page-turn-styles.md) 末段。**

### 问题

卷曲（curl）用的快照是**被离开的那一页**，它在动画前期保持平铺，直到卷起来才翻出下面的东西。
但 `goForward` 只是把"滚动这些栏"**排进 WebView 自己的队列**就返回了，远早于它们真的移动。
原来的实现把"平铺保持"写死成**两帧**——那是关于"滚动何时落地并画完"的一个猜测。读者在
**还在排版数学公式的页面**上横向拖动时就会跑赢这个猜测：卷曲剥开的正是他们还没离开的那一页，
然后 WebView 终于重绘，画面猛地一顿。**动画在播，屏幕还没跟上。**

### 做了什么

保持不再是数帧。卷曲保持平铺——**手指照常移动、travel 照常更新，所以拖动本身一点没有变迟钝**——
直到导航器发布的位置**真正**偏离这次翻页开始时的位置。Readium 在栏停止滚动后才发布 locator，
相邻两栏在它的差异是整整一页，所以这个变化就是"下面那页已经是快照所代表的那页了"这个**事实**，
而不是一次押注。它仍然有界（`CURL_ARRIVAL_MS = 400ms`）：落在不移动的边界上时什么都不会发布，
超时后卷曲就揭开它一直站在上面的东西——恰好等价于旧的两帧。手势的认领与应答一切照旧，
只是**揭开的时刻**从帧时钟搬到了真实位置上。

---

## 4. 书在应用外被删除之后，每次启动都崩溃

### 问题

一条恢复阅读的路径：应用记住你上次在读哪本，下次启动直接把你放回书里。如果那本书的文件被
**外部**删了或移走了（文件管理器、存储权限悄悄失效），表格行仍然写着这本书，于是库里仍然看得到它，
但恢复会把你扔进一个**什么都打不开**的阅读器。更糟的是 `ReaderViewModel.open()` 里没有兜底：
逃逸出那个协程的异常会**在任何状态发布之前杀掉进程**，而应用每次启动都打开同一本书——于是
**之后每一次启动都是同一个崩溃**。

### 做了什么

- `MainActivity` 在恢复之前先问一句"这串字节还打得开吗"，并且**问在 IO 线程上、问提供方**：
  `file:` 就是 `File.canRead`，Storage Framework 树就是让提供方回应一个文档描述符。
  只问句柄、不读内容——问的是"这扇门开不开"。打不开就不恢复，库仍然正常显示这本书。
- `ReaderViewModel.open()` 加了一个 `CoroutineExceptionHandler`：上面那些返回 `Either` 的步骤
  没兜住的异常，现在按"打开失败一直以来的样子"呈现——**一个读者能按返回键离开的页面**。

---

## 5. 默认阅读字体：Literata → 出版方自带字体

`ReaderFont.Default` 从 `LITERATA` 改成 `PUBLISHER`。上游给所有新用户默认套上自己打包的
Literata，等于默认改写出版社的排版选择；对**从来没进过设置页**的读者，保留书的原样排版是更保守的
默认。这是一条纯粹的偏好取向改动，随时可以改回：`data/settings/ReaderPrefs.kt` 一行。
已经改过字体的用户不受影响（存的仍是自己的值）。

---

## 6. 三种护眼纸张：柠檬绿 / 松绿 / 浅蓝

**ADR 见 [`adr/0038-tinted-reading-papers.md`](adr/0038-tinted-reading-papers.md)。**

### 问题

阅读页原来只有四种纸：Light、Sepia、Dark、Black。其中两种是**光照条件**，两种是**口味**，而
口味那两种其实是同一个想法的两种深浅。觉得白底刺眼、又觉得米色发闷的读者，没有第三个可选。

中文手机上每个阅读器都带、而西方的都不带的那几种纸，被点名要的就是这三种：淡柠檬绿、柔和的
松绿、浅蓝。它们是作为"护眼"被要的——这个应用没法也不该背这个说法；它能说的只有：页面不再是
屏幕上最亮的东西，而字仍然读得清。这是关灯后看手机时一个真实的差别，而且该由读者自己选。

### 为什么不是"枚举里加三行"

因为这个枚举喂养的东西比它看起来多：

- **`isDarkPage`** 决定 `readingColorScheme` 取哪一整套强调色（ADR 31）。加一张纸却不声明它
  站在这条线的哪一侧，编译得过，答案却是错的。
- **阅读器里所有浮层的底色都是从页面推出来的**（把页面的墨按比例混进纸里）。这些混合值由
  `ReadingColorSchemeTest` 调出来，而那个测试**对枚举里的每一张纸**都量一遍 WCAG 对比度——
  包括直接画在页面上的应用自己的皮革色强调和错误红。一张带色相的纸很容易把它们吃掉。
- **"跟随应用"不能落到带色相的纸上**：那是一个口味，而应用主题不是在要一个口味。
- **Readium 自己没有这三种主题**，页面颜色是通过 `backgroundColor`/`textColor` 送进 WebView 的，
  Black 早就这么搭在 `Theme.DARK` 上。
- 色板行遍历 `ReaderThemeChoice.entries`，名字走字符串资源；六个语言里少一个，lint 直接报错。

### 做了什么

三张**浅色**纸加进 `ReaderTheme` 与 `ReaderThemeChoice`，排在 Sepia 和 Dark 之间：

| 纸张 | 底色 | 墨色 |
|---|---|---|
| 柠檬绿 | `#E8F2C6` | `#25330F` |
| 松绿 | `#CFE5D6` | `#163024` |
| 浅蓝 | `#D8EAF6` | `#15293A` |

- 三个都是浅色页，`isDarkPage` 为 false，所以取浅色方案的强调色，浮层画法与 Sepia 完全一致。
- **每张纸的墨是它自己那个色相往下压到足够暗**，不是共用的灰：绿底配中性黑墨读起来是脏的，
  而绿墨配绿纸才是让纸像一张纸、而不是"文字上蒙了一层色"的那个搭配。
- "跟随应用"仍然只有 Light 和 Dark 两个答案。
- 送进 Readium 时搭 `Theme.LIGHT`，颜色由我们自己送，方式和 Black 搭 `Theme.DARK` 一样。
- 名字只在 `strings.xml` 里，英 / 法 / 西 / 俄 / 意 / 德六种。

### 这些色值是怎么定出来的

不是看出来的。卡住它们的不是"字在纸上清不清楚"——任何深墨都过——而是**直接画在页面上的应用
强调色**（ADR 31 让它们保持调色板原样、不派生）：

- 浅色页上 `primary` 是 `Leather`（`#7A4A2B`）。它要过 WCAG 4.5:1，纸的相对亮度就得**不低于
  0.59**，这一条就排掉了人们说"松绿"时想到的所有中间调绿色。这三张纸分别是 0.86 / 0.74 / 0.80。
- `error` 是 Material 的 `#BA1A1A`；加载圈那个允许保持应用自己的壁纸强调色，得过 3:1。
- 推出来的浮层也得撑住：`outline` 是 65% 的墨混进纸，必须对最高的那层浮层（13% 的墨）过 3:1——
  整个方案里最紧的一对，也是它决定了墨要压到多暗。

这些全部由 `ReadingColorSchemeTest` 对枚举里每一张纸量出来。所以以后再加第四种色调，**是被量
过的，而不是被争论过的**——这也是这些色值值得写进 ADR 的唯一理由。

---

## 7. 快速一划时，卷曲动画仍然会揭开还没到达的那一页

### 问题

第 3 条修的是"手指按着的时候不要揭开"。但闸门只装在**按下**那一下：`settle()`（手指松开后
走的那条路）会 `running?.cancel()`，把 `begin()` 挂上的"等页面到达"那个协程**取消掉**，然后
立刻把 `settled` 置真。于是**手指落下去又马上抬起来**的快划——恰好是最容易跑赢导航器的动作——
照样把快照从还没翻过去的那一页上剥开：动画在播，屏幕还是旧页，然后猛地一顿。闸门只在手指还
按着的时候有效。

### 做了什么

到达等待单独存一个 `arrival` 协程，`settle()` **等它（`join`）而不是取消它**。等待本身已经有界
（调用方那个 `pageReady` 自带 `CURL_ARRIVAL_MS`），这里再加一层 `withTimeoutOrNull` 兜底，
免得一个永不回答的等待把纸永远按平——而那个上限就是被它替掉的"数帧"猜测，不比旧行为差。
`drop()` 两边都取消。回归测试见 `PageCurlStateTest`：到达之前松手，`drawnTravel()` 仍是 0。

---

## 8. 被外部删除的书仍被判为"可读"

### 问题

第 4 条加的那句"这串字节还打得开吗"，写成了 `runCatching { …?.close() }.isSuccess`——问的是
**有没有抛异常**，不是**有没有拿到句柄**。`openFileDescriptor` 和 `openInputStream` 在提供方
拿不出东西时是**返回 null** 的，而 `null` 上调 `close()` 什么也不抛，`isSuccess` 于是为真：
一个提供方已经不再供应的文档被判成可读，读者照样被送进那个什么都打不开的阅读器——正是这道
闸门当初要挡的东西。同一个形状还让文档里写的"退回试流"那条路**根本走不到**：`recoverCatching`
 只在抛异常时才跑。

### 做了什么

`null` 就是拒绝。描述符拿不到就试流，流也拿不到就是不可读、不恢复；两个句柄都在拿到之后显式
关掉。

---

## 9. 公式拖动会认领一个不存在的句柄，白白吞掉一次翻页

### 问题

`parseProbe` 只校验 id `>= 0`，不校验上界。id 是页面自己那个句柄数组的下标（最多
`MAX_CANDIDATES = 12` 个），一个 `{"i": 9999, …}` 这样的回答会让 `FormulaPanDrag` **认领**这次
拖动，而 `rangeScript(id)` 永远只能返回 null——于是 `offset()` 返回 null、`refused()` 为假，
这一下触摸**在整段手势里被吃掉**：既没拖动公式，也翻不了页。文件自己的注释写着"文档的回答是
被检查的，不是被信任的"，这条漏了。

### 做了什么

两个分支都加上界 `id in 0 until MAX_CANDIDATES`。越界的 id 当作没打中，拖动照常落回翻页。

---

## 10. 发布工作流在没有签名密钥的仓库上直接失败

### 问题

`release.yml` 的 "Configure release signing" 无条件地写 `keystore.properties`。没有那几个 secret
的仓库会写出一个空的 `.p12` 和三个空密码，而 `app/build.gradle.kts` 对"存在但为空"的
keystore.properties 是**故意报错**的——于是打标签触发的发布在 `assembleRelease` 这一步就死。
同一个文件里还有两个把仓库写死成上游的地方：`hack/prune-prereleases` 的默认仓库，和
`hack/generate-release-notes` 里写死的 `GH_REPO="chmouel/liseur"`——后者会让发布说明去**上游**
查提交对应的 PR。

### 做了什么

- 四个签名 secret 缺任何一个就**不写** `keystore.properties`，构建一个未签名 APK（与 F-Droid
  构建的是同一个），并在日志里明说"这个 APK 未签名、装不上"。
- 校验步骤在未签名时跳过 `apksigner verify`。
- 两个脚本都改成取 `GH_REPO`，工作流把 `github.repository` 传进去——**删除发布页是破坏性操作，
  仓库名不该靠默认值**。上游自己的行为不变，因为那里的 `github.repository` 就是
  `chmouel/liseur`。

---

## 11. "跟随应用"色板在说谎

### 问题

`ReadingThemeRow` 画 Auto 色板时用的是 `choice.palette ?: resolved`，而调用方传进来的
`resolved` 是**当前所选纸张**（`prefs.themeChoice.resolve(appIsDark)`）。于是：一个应用处于深色、
但显式选了柠檬绿的读者，看到的 Auto 色板是**柠檬绿**——可点下去得到的是深色页。色板回答的是
"你现在选的是什么"，而它该回答的是"点我会得到什么"。

### 做了什么

- `ReadingThemeRow` 不再收 `resolved`，改收 `appIsDark: Boolean`，自己在内部算
  `ReaderThemeChoice.FOLLOW_APP.resolve(appIsDark)`。**把"跟随应用会得到什么"这件事收进唯一
  一处**，调用方就没有机会再传错——两个调用方（设置页与阅读器里的 Aa 面板）都曾传错同一个值。
- `TypographySheet` / `ReaderScreen` / `ReaderActivity` 把 `appIsDark` 一路传下去。

---

## 12. 阅读外观预览卡片现在被像素级测试盯住

### 问题

预览卡片的意义是"选之前先看一眼这张纸长什么样"。它出过一次**纸色正确、字几乎看不见**的
状态——源码里颜色一直是对的，所以任何纯 JVM 测试都看不见，只有截图能发现。

### 做了什么

- 预览卡片从 `Box(Modifier.clip().background(纸色))` 改成
  `Surface(color = 纸色, contentColor = 墨色, shape = …)`，与**唯一渲染正确的**色板走同一个机制：
  墨色既显式写在每个 `Text` 上，也进了 `LocalContentColor`，两条路不会再各自漂走。
- `ReadingPreview` 从 `private` 改成 `internal`，卡片加了一个 `testTag`。
- 新增 `ReadingPreviewRenderTest`：用 Robolectric 的**原生图形**真的把卡片画出来，对
  `ReaderTheme` 的每一项数"接近纸色的像素"和"接近墨色的像素"——**两个都数**，因为只查最暗像素
  会在深色纸上被纸色本身骗过去，只查最亮像素会在浅色纸上被同样的方式骗过去。
- 为此新增了两个**仅测试用**的依赖：`androidx.compose.ui:ui-test-junit4`（测试）与
  `androidx.compose.ui:ui-test-manifest`（debug）。两者都来自 Google Maven，MIT 许可，
  不进 release APK，不影响 F-Droid 的可复现构建。
- 变异验证过：把墨色改成纸色、或把纸色改成墨色，这个测试都会失败。

---

## 13. `WideContentFit` 的 CSP 检查只问一次，之后再也不问

### 问题

`if (!css.sheet) return "blocked"` 写在「装样式表」的分支**里面**，而 `state.styleEl = css`
是**无条件**赋值的。被书的 Content-Security-Policy 拒掉的 `<style>` 仍然是一个元素、仍然
`isConnected`，所以从第二趟开始那个分支整个被跳过，`blocked` 再也不会被问到——后续每一趟都
照常去量、去写 `data-liseur-fit`，而**没有任何样式表会遵守它**：先报一次「页面动了」（触发
一次没必要的重新定位），然后一直报「没变」，而那张表其实仍然画到下一页上。

### 做了什么

把检查提到分支外面，每一趟都问：
`if (!state.styleEl.sheet) return "blocked";`。这正是 `SelectionHandleFix` 与
`FootnoteLayout` 早就写好的形状——三者里只有 `WideContentFit` 是例外。
测试从「脚本里含这串字符」（改前改后都通过）改成断言**位置**：必须在安装分支之后、
`contentWidth` 之前，且安装分支里不能再有 `return "blocked"`。变异回旧写法，测试失败。

---

## 14. 数学排版的预算耗尽时，答的是「没动」

### 问题

渲染是一条**页内**的定时器切片链，一旦武装起来就会自己跑完。`apply` 的等待有 20 秒预算，
预算耗尽时返回 `Result.FAILED`——而 `repairPage` 读 `FAILED` 与读「页面没动」是同一件事。
于是引用域在一条**还在往页面里换公式**的链上关掉了，导航器把这次位移读成读者没翻过的一页，
他们的位置再也不会被放回去。这个类自己的 KDoc 把这种结局称作
「比等着更糟的唯一一种结果」——预算就是为它设的，但超时落在了那个不安全的答案上。

### 做了什么

- 预算耗尽时返回 `Result.CHANGED`（「页面可能动过」，唯一会让调用方重新定位的答案）。
- 把等待循环抽成纯函数 `awaitSettled(budgetMs, pollMs, now, sleep, poll)`，时钟与 delay 都是
  参数，所以「预算用完答什么」可以不靠导航器与 WebView 就测到。新增三条测试：一直 `LOADING`
  → 答 `CHANGED` 且等待确实有界；`LOADING` 后 `DONE` → 答 `DONE`；一上来就 `EMPTY` → 答
  `EMPTY` 且一次都不睡。变异回 `FAILED`，测试失败。

---

## 15. 注入脚本的 `runCatching` 把取消也吞了

### 问题

`MathTypesetting.once` 与 `WideContentFit.apply` 用
`runCatching { navigator.evaluateJavascript(SCRIPT) }.getOrNull()`。`runCatching` 连
`CancellationException` 一起吞，于是「导航器正在被替换」会读成「页面没回答」——前者的
`apply` 还会在一个已死的协程上继续轮询 20 秒。`SelectionHandleFix` 与 `FootnoteLayout`
都专门把取消重新抛出去并写了原因，只有这两个没有。

### 做了什么

两处都改成与那两个同形的 `try / catch (CancellationException) { throw } / catch (Exception) { null }`。

---

## 16. 第二轮复核修的五个

- **`EndpaperContinuation`**：读完的**无系列**书，`shelf` 为空 → `completion` 落到 `IN_PROGRESS`
  → `noNextInLibrary = true`，于是在尾页显示「这个系列在书架上没有下一卷」——一个读者根本没有的
  系列。加 `seriesName != null` 门。
- **`FootnoteResolver.noteAt`**：注入的排版脚本按 `decodeURIComponent(id)` 藏/找注脚，而这里拿到的
  是 URL 的 fragment（**保留转义**）并直接 `getElementById`。中日韩版本里 `id="注 1"` 以
  `#%E6%B3%A8%201` 链接时，注脚被藏起来却永远找不到，点一下就跳章——正是这个文件存在的理由要防的
  事。先按原样查、再按解码后查；解码自己写（`URLDecoder` 会把 `+` 读成空格）。
- **`FormulaPanDrag.give`**：range 为 null 时只清 `range`，`mode` 仍停在 `PANNING`；而 `refused`
  没有 range 就无法交接，所以**没有下一个盒子可等**——这一下触摸的余下部分被吞掉，既不平移、
  也不翻页、也不滚动。改为 null 时释放并置 `PASSED`。
- **`FootnoteLayout.apply(keep)`**：先揭示注脚（摘掉属性）再跑排版脚本，而脚本按属性找「之前标记
  的」与「想要的」两个集合——揭示的那一个两边都不在，于是答 `STABLE`，尽管一个 `display:none`
  的块刚变成可见、它下面的一切都挪了位。抽出纯函数 `settled(revealed, result)`：`revealed &&
  STABLE → CHANGED`。
- **`ReaderScreen` 触摸循环**：`panning` 的门每帧按**总位移**判 `sideways`，所以一次已经成立的
  公式平移在手指斜出去之后会不再像横向，被交给下面的翻页——在读者还在平移的公式上翻了一页。
  改为 `formulaPan.panning || (…)`，与 `FormulaPanDrag` 文档里「定了就不放，直到手指离开」一致。

## 复核过但故意没改：`ResourceAddress.href` 丢origin

`relative()` 对任何带 `://` 的地址都丢掉 origin 再当出版方相对路径用，`href()` 也在内，
所以 `<img src="https://example.com/plate.png">` 会变成 `plate.png`。**没有改**：字节是从
`publication.get()` 读的，不是从网络，所以最坏情况是打开书里一个**重名的本地文件**，不是
「打开读者没点的网络图片」；而 `shows`/`canonicalPath` 共享同一个 `relative()`，收紧它要先拆开
两条语义，风险大于收益。

## 复核过但故意没改：精确锚点分支的 `localDirty`

`domain/ReadingStateMerge.kt` 的精确锚点分支用 `localDirty` 判定冲突，而它上方注释写的是
「如果这台设备也动了」。两者确实对不上，而且 `localDirty && !movedFrom(...)` 是可达的
（`ReadingProgressDao.renameRevision` 会因为一次被拒的重复 id 而推高 `local_revision`，
页面并没有动）。

但**没有改**，因为两个方向的风险不对称：

- 现状（脏但没动 → `Conflict`）：远端位置这次不落地，两边都留着，下次开书时取较远的一个。
  **不丢位置**，只是暂时旧。
- 改成 `localDirty && movedFrom(baseline, local, LOCAL_MOVE_EPSILON)`：本机移动量**小于**
  该阈值时会被判成「没动」→ `Pull` → 那次移动被**丢弃**。这正是精确同步存在的理由要防的事。

而真正「零容差」的写法在这个结构里写不出来：`movedFrom` 比的是 `progression`（`Double`），
`abs(agreed - now) >= 0.0` 恒真，`ReadingBaseline` 也不带精确锚点可比。所以现状是**偏安全
的一侧**，改动需要先有一个能在设备上验证的方案，不该凭推测动同步不变量。

---

## 我没有碰的东西

- **同步不变量**：`domain/ReadingStateMerge.kt`、liseur-sync 的 append-only 日志、
  注释的"先存字节再发送"、账号换钥与按账号清理，全部未改动。
- **依赖与 F-Droid 兼容性**：release 构建没有任何新增依赖（KaTeX 是 `assets/` 里的文件，不是依赖；
  第 12 条新增的两个 `androidx.compose.ui:ui-test-*` 只在 `testImplementation` /
  `debugImplementation` 里，不进 release APK），
  没有加 LCP、追踪、统计、Google Play 服务，也没有新增任何网络端点。
  `dependenciesInfo` 与 `jniLibs.keepDebugSymbols` 这两处可复现构建相关的设置原样保留。
- **服务端契约边界**：`data/remote/` 与 `RemoteRouter` 的分层没有被绕过。
- 上游的英文 `README.md` 保留（顶部加了指向本文的分支说明），
  `DEVELOPER.md`、`fastlane/`、其余 ADR 与截图均未改写。

## 构建与验证

命令和项目一致（详见 [`DEVELOPER.md`](../DEVELOPER.md)）：

```bash
./gradlew testDebugUnitTest
./gradlew lintDebug
./gradlew assembleDebug
make check          # 跨测试 / lint / debug 构建时
```

需要 JDK 17 与 Android SDK（`compileSdk`/`targetSdk` 37，`minSdk` 26）。
新增的可测逻辑尽量保持在 JVM 侧：`OnLinkPrefixes`、`MathTypesetting` 与 `LocalNetworkAddress`
都配了单元测试。

## 许可

[MIT](../LICENSE)，与上游一致。捆绑的字体为 SIL OFL；KaTeX 为 MIT（Copyright (c) 2013-2020
Khan Academy and other contributors），已列在应用内设置 → 开源许可。
上游代码的著作权属于 Chmouel Boudjnah 及其贡献者，本仓库不主张任何额外权利。
