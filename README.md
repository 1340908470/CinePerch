<p align="center">
  <img src="design/assets/landscape-brand.jpg" width="100%" alt="CinePerch · 随处入座，自成影院。暮色中的座椅面向悬浮在云海上的弧形银幕。">
</p>

# <img src="design/assets/app-icon/icon_preview.png" width="44" align="center" alt=""> CinePerch

**随处入座，自成影院。**

CinePerch 是为 PICO 打造的沉浸式哔哩哔哩客户端，基于 [BiCoBiCo](https://github.com/toorux/BiCoBiCo) 开发。注视卡片任意位置，捏合即可播放。想边看边聊，可以让简介和评论环绕在两侧。想躺下看一部电影，打开「正对我（躺看）」，把银幕拖到视线中央，再切换到聚焦模式。

**[下载 1.4.11 · ARM64 APK](https://github.com/1340908470/CinePerch/releases/download/v1.4.11/CinePerch-1.4.11-release-arm64.apk)**　·　[校验文件](https://github.com/1340908470/CinePerch/releases/download/v1.4.11/CinePerch-1.4.11-release-arm64.apk.sha256)　·　[更新记录](CHANGELOG.md)　·　[所有版本](https://github.com/1340908470/CinePerch/releases)

[界面预览](#界面预览)　·　[安装与登录](#安装与登录)　·　[观看指南](#观看指南)　·　[常见问题](#常见问题)　·　[构建与运行](#构建与运行)　·　[来源与许可](#来源与许可)

## 界面预览

前四张展示推荐、热门、番剧和影视。图中保留了早期的导航布局，当前版本的「热门」已移到顶部「推荐」右侧。后四张用同一帧冰岛瀑布对比普通播放、聚焦模式、自适应曲面屏和三联屏。点击图片可查看大图。

<p align="center">
  <a href="design/assets/screenshots/home.jpg"><img src="design/assets/screenshots/home.jpg" width="49%" alt="推荐页的整张视频卡片都可以捏合播放"></a>
  <a href="design/assets/screenshots/popular.jpg"><img src="design/assets/screenshots/popular.jpg" width="49%" alt="全站热门的横向视频卡片与顶部导航"></a>
</p>

<p align="center">
  <a href="design/assets/screenshots/anime.jpg"><img src="design/assets/screenshots/anime.jpg" width="49%" alt="番剧页的追番时间表和人气榜"></a>
  <a href="design/assets/screenshots/cinema.jpg"><img src="design/assets/screenshots/cinema.jpg" width="49%" alt="影视页的分类、筛选条件和封面列表"></a>
</p>

<p align="center">
  <a href="design/assets/screenshots/player.jpg"><img src="design/assets/screenshots/player.jpg" width="49%" alt="普通播放时左侧显示简介，右侧显示评论，下方悬浮播放控件"></a>
  <a href="design/assets/screenshots/focus.jpg"><img src="design/assets/screenshots/focus.jpg" width="49%" alt="聚焦播放时收起两侧面板和控制栏，放大同一段冰岛瀑布画面"></a>
</p>

<p align="center">
  <a href="design/assets/screenshots/cylinder.jpg"><img src="design/assets/screenshots/cylinder.jpg" width="49%" alt="自适应曲面屏，视频沿弧线展开，简介和评论顺着两端环绕"></a>
  <a href="design/assets/screenshots/wings.jpg"><img src="design/assets/screenshots/wings.jpg" width="49%" alt="三联屏，中央视频保持平直，简介和评论向观看者内转"></a>
</p>

<details>
<summary>查看 PICO 真机原图与预览图制作说明</summary>

**[自适应曲面屏原图](design/assets/screenshots/curved.jpeg)　·　[三联屏原图](design/assets/screenshots/three-panel.jpeg)**

两张原图截自 PICO B3110 上的 CinePerch 1.4.2 游客测试版，片源为 CineRove 的[《沉浸式漫步三清山云海》](https://www.bilibili.com/video/BV1Bg316pESh/)。曲面屏的圆心角为 40°，两侧面板各内转约 29°。三联屏的中央画面保持平直，两侧各内转 27°。

上方八张预览图共用一间示意客厅。应用窗口、视频帧、简介、评论和控制栏采自同一台头显上的 CinePerch 1.3.1 游客取图版。播放画面选自 Scenic Relaxation 的[冰岛风光影片](https://www.bilibili.com/video/BV1aK4y1H72U/)，已关闭弹幕。最后一排按 1.4.2 的布局参数投影这些图层，分别展示 56° 曲面和两侧内转 30° 的三联屏。

为便于在网页上看清透明窗口，预览图使用浅色底，补绘了顶部导航、个人入口、底部应用图标和部分原生控件的材质。系统窗口栏、玻璃反射和空间距离以头显内的实际效果为准。

</details>

## 安装与登录

1. 在 [GitHub Releases](https://github.com/1340908470/CinePerch/releases/latest) 下载适用于 **PICO Space Pro** 的 ARM64 APK。已安装 CinePerch 正式版的用户可以直接覆盖升级，保留登录状态和本地记录。
2. 将 APK 安装到头显，在应用库中打开 **CinePerch**。作为游客就能浏览和播放公开内容。
3. 想看关注动态、收藏、稍后再看和追番时，打开顶部的个人入口，扫码或用中国大陆手机号验证码登录。

CinePerch 使用独立包名 `app.cineperch.player`，可以和 BiCoBiCo 一起安装。两个应用各自保存账号、偏好和本地记录。如果你已经在 BiCoBiCo 登录，首次使用 CinePerch 时还需重新登录。登录凭据使用 Android Keystore 管理的密钥加密后保存在本机。

<details>
<summary>在电脑上校验安装包并使用 PICO CLI 安装</summary>

将 APK 和同一版本的 `.sha256` 文件放在同一目录，在该目录打开 PowerShell。以下命令以 1.4.11 为例。

```powershell
$apk = 'CinePerch-1.4.11-release-arm64.apk'
$expected = ((Get-Content "$apk.sha256" -Raw) -split '\s+')[0]
if ((Get-FileHash $apk -Algorithm SHA256).Hash -ne $expected) { throw "校验失败，请重新下载" }
```

校验通过后，连接已开启调试的头显，使用 [PICO CLI](https://developer.picoxr.com/zh/document/pico-cli/pico-cli-overview/) 安装。首次安装与覆盖升级使用同一个包。

```powershell
pico-cli device list
$serial = Read-Host "请输入目标头显的 ADB 序列号"
pico-cli app install $apk --device $serial
pico-cli app launch app.cineperch.player --device $serial
```

更新相同签名的版本时，在安装命令末尾加上 `--replace`。调试包和正式包签名不同，无法相互覆盖。卸载会清除应用的本地数据。

</details>

## 观看指南

### 选片与互动

从顶部导航直接进入「推荐」「热门」「直播」「番剧」「影视」或「动态」。在「推荐」和「热门」之间切换时，两个列表会各自保留浏览位置。再次点按当前频道可回到顶部，已在顶部时则刷新列表。

点按左侧的搜索图标，可以查找视频、UP 主或直播间。点按视频标签也能找到相关内容。

**选片时，注视卡片任意位置并捏合即可播放。** 封面、标题、作者名和留白都指向同一个播放页。搜索结果、动态和个人库里的可播放卡片也一样。

「动态」默认打开「投稿」。切到「全部」可以继续看图文和转发，点开图文详情就能同时阅读正文和评论。评论、动态和私信里的图片都可以用[图片查看器](IMAGE_GALLERY.md)放大、翻页或转为空间照片。

进入播放页后，从左侧「简介」访问 UP 主空间，或为视频点赞、投币、收藏和分享。标题旁的更多菜单会根据视频来源提供稍后再看、推荐反馈等选项。右侧可以在评论和弹幕列表之间切换，查看置顶评论、回复或发送弹幕。

<details>
<summary>使用私信和管理会话</summary>

「我的 → 消息 → 私信」支持收发文字和图片、复制文字、撤回和举报。会话菜单可以置顶、设置免打扰、标为已读或删除会话。显示最新消息后会同步已读，翻看历史时点击新消息提示可回到底部。同步失败可以重试，在消息页内切换会话会保留文字草稿。

</details>

### 调整窗口与画面

播放器默认沿用主窗口的高度，宽度跟随片源比例。横屏、竖屏和宽银幕视频都能完整显示。左右面板与画面等高，底部控制栏单独悬浮，给视频留出完整的显示区域。

在「我的 → 设置」开启「打开播放器时隐藏主窗口」后，选片时主页会收起，约 3 秒无操作后主页下方的系统图标也会隐藏。普通播放时，控制栏下方保留播放器自己的图标。关闭播放器后，主页和顶部导航恢复，拖动主页下方的 PICO 原生图标即可移动窗口，也可以用两侧的按钮关闭或最小化窗口。

| 想调整什么 | 在哪里操作 |
| --- | --- |
| 整个应用的大小 | 在「我的 → 设置 → 主窗口」拖动滑杆，或选择「缩小」「还原」「放大」。100% 对应默认高度 816 dp。 |
| 当前播放窗口 | 打开底栏齿轮，进入「画面与声音 → 播放窗口」。聚焦时这个选项叫「聚焦窗口」。100% 对应打开播放器时的主窗口高度。松开滑杆后应用新尺寸，也可以拖动系统窗口边缘调整宽高。 |
| 视频比例 | 默认使用「跟随视频」和「完整显示」。手动改变窗口比例时，完整显示可能留边。「拉伸」会改变比例，「裁切」会截去边缘。 |
| 恢复默认画面 | 窗口旁的「还原」将当前模式恢复到 100%，并恢复跟随视频和完整显示。「画面与声音」底部的「重置」会同时清除两种模式的缩放偏好和本页其他设置。 |

### 选择大屏布局

在「我的 → 设置」或播放器齿轮的「画面与声音」里选择**大屏布局**。偏好保存在这台头显上，播放时也能切换。

| 布局 | 放大或推远窗口时的效果 |
| --- | --- |
| 平面（默认） | 画面保持平直。可在「其他设置」手动调整左右面板角度。 |
| [自适应曲面](design/assets/screenshots/cylinder.jpg) | 小窗保持平直，放大后视频两端逐渐向内弯曲，最大圆心角为 56°。简介和评论沿同一圆弧调整位置与朝向，面板内的文字保持平直。 |
| [三屏环抱（三联屏）](design/assets/screenshots/wings.jpg) | 中央视频保持平面，简介和评论分别绕靠近视频的一边向内转动。小窗时平放，放大后每侧最多内转 30°。退出该模式后恢复原先的手动设置。 |

即使播放窗口仍显示 100%，PICO 也会在推远和拉近窗口时[改变它在空间里的实际大小](https://developer.picoxr.com/document/spatial-design/unit/)。自适应曲面和三屏环抱都会跟着调整。播放器的「画面与声音」会显示当前角度。全景、立体片源和实时 3D 使用各自的渲染方式，切回普通视频后恢复曲面偏好。调整曲率时沿用当前解码器。

**画面亮度**可以在「画面与声音」里调节。亮度按账号保存，设为 100% 即可移除调光层。普通视频调暗时，调光范围跟随画面边缘和曲率，弹幕、字幕和控件保持原来的亮度。

### 半躺或平躺观看

1. 在「我的 → 设置」或播放器的「画面与声音」中开启 **正对我（躺看）**。这个选项默认关闭，对新开的 CinePerch 窗口生效。
2. 重新打开视频。想让主页也跟着倾斜，请关闭并重新打开应用。
3. 把窗口上下拖到视线中央。[PICO 的倾斜模式](https://developer.picoxr.com/document/spatial-sdk/register-window-containers/)会根据窗口高度调整朝向。换姿势后，再上下轻拖一次即可重新对准。

躺看时，主页、顶部导航和头像与底部系统图标使用同一深度。UP 主空间和图片查看器也沿用这套布局。使用曲面屏时，播放控件和应用图标位于银幕中央的下方。

### 聚焦观看

**聚焦播放器**默认选择 CinePerch。轻点底栏的「聚焦模式」收起两侧面板，首次进入时保持当前画面大小。单击画面唤出控制栏，约 3 秒无操作后自动隐藏。再点一次聚焦按钮即可恢复两侧面板。底部系统窗口栏的显示时机由 PICO 控制。

手动调整聚焦窗口后，普通模式和聚焦模式会分别记住缩放比例。比如平时用 100%，聚焦时调到 120%，退出聚焦会回到 100%，下次聚焦仍为 120%。换片和重启后保留偏好。超宽片源可能触及系统宽度上限，临时缩小的画面不会覆盖已保存的比例。

选择「PICO 系统播放器」后，下次聚焦时，CinePerch 会暂停本地播放，向系统播放器临时提供一条可读取的音视频合流。播放地址和账号凭据留在 CinePerch 内。系统播放器自行管理窗口朝向、控制栏和画面设置，可能从头播放，画质也可能不同。返回 CinePerch 后，可从交接前的进度继续。

直播、全景、立体视频和没有可用合流的点播仍在应用内聚焦。系统播放器不可用或未能读取数据时，CinePerch 也会在应用内继续播放。

### 试用豆包语音控制

这是**默认关闭的实验功能**。在支持 AppFunctions 的 PICO 系统上，打开「我的 → 设置 → 豆包语音控制」，保持 CinePerch 已打开。系统助手能否识别口语并调用侧载应用取决于固件，以下指令供试用。

| 想做的事 | 可以这样说 |
| --- | --- |
| 播放与跳转 | 「继续播放」「快进 30 秒」「跳到第 2 分钟」「切到下一集」「调成 1.5 倍速」 |
| 调整画面 | 「关掉弹幕」「把窗口放大 20%」「切换三屏环抱」「进入聚焦模式」 |
| 搜索与选片 | 「在 CinePerch 搜索黑神话悟空」「播放搜索结果第三个」 |
| 查找 UP 主 | 「打开影视飓风的个人空间」「播放关注动态里最新的投稿」 |
| 一次完成多步 | 「在 CinePerch 播放影视飓风最新的投稿，关弹幕，进入聚焦模式」 |

选片按已加载的搜索结果从 1 开始计数。查找 UP 主需要完整昵称或 UID，关注动态需要登录。B 站限制搜索或投稿查询时，尝试使用完整 BV 号。交给系统播放器后，请使用它的播放控制。CinePerch 没有开放语音投币、私信或支付操作。

CinePerch 通过 [Android AppFunctions](https://developer.android.com/ai/appfunctions) 提供 13 个功能，并附带[助手技能说明](app/src/main/assets/skills/skill.md)。B3110 的系统接口已能发现并调用这些功能。语音识别由系统助手负责，CinePerch 不申请录音权限。系统不支持时，眼追和手势操作照常可用。

### 播放与手势

在「我的 → 设置」或点播播放器的「画面与声音」里可以调整以下三个开关。它们在这台头显的各个账号间共用。

| 设置 | 默认 | 使用效果 |
| --- | --- | --- |
| 播完自动关闭播放窗口 | 开启 | 点播结束后关闭播放窗口。连播时会继续播放下一条，最后一条播完才关闭。想留在片尾看评论或重播时可关闭此项。直播不受影响。 |
| 左侧滑动调亮度 | 关闭 | 开启后，在画面左半边上下滑动或滚动即可调节亮度。 |
| 右侧滑动调音量 | 关闭 | 开启后，在画面右半边上下滑动或滚动即可调节音量。 |

切换手势开关会保留当前亮度和音量。手势关闭时，仍可使用播放器滑杆或 PICO 系统设置。

| 操作 | 效果 |
| --- | --- |
| 双击画面 | 暂停或继续播放 |
| 横向拖动画面或进度条 | 调整点播进度，有预览图的片源会显示对应画面 |
| 长按画面 | 临时加速，松开后恢复原倍速 |
| 点击底栏音量图标 | 展开或收起竖向音量滑杆 |

直播不支持拖动进度或长按快进。需要避免误触时，在「播放与弹幕设置 → 其他设置」开启「锁定播放控制」。这里也能调整长按倍速。

底栏可以切换画质和倍速，分 P 视频和合集支持选集。弹幕可调整字号、透明度、显示区域和滚动时长。手动翻看弹幕列表会暂停自动跟随，点击跟随按钮即可回到当前进度。

<details>
<summary>实时 2D 转 3D（实验功能）</summary>

单击底栏的 **3D** 图标打开设置，双击快速开关。立体强度可调至画面宽度的 0%～2%，建议从 0.4% 开始。景深调节前后层次，出屏程度让画面整体向内或向外移动。

画面居中显示，四周留出透明空隙。边缘虚化控制失焦，边缘羽化控制透明过渡，两项都能单独调至 0。羽化默认值为 50%，对应画面短边的 7.5%，拉满时为 25%。「重置为默认值」会保留当前开关状态。

应用在本机使用 [ZipDepth Base](app/ZipDepth.md) 估计深度，通过 OpenGL ES 生成左右眼画面。转换过程无需相机，也无需上传视频帧。快速运动、切镜和物体边缘可能出现深度滞后或重影。如感到不适，请关闭实时 3D。

</details>

## 常见问题

**为什么换了设备，观看进度没有跟过来？**

在「我的 → 设置」打开「同步播放进度」。观看历史会合并本机和云端记录，标有「本机」的条目可能尚未同步。

**为什么部分投稿或画质选项没有显示？**

用户空间的投稿接口偶尔会返回 HTTP 412，此时会展示可用的视频动态，列表可能不完整。可选画质取决于片源、账号和设备。HDR、杜比视界等标签表示片源提供的规格，实际效果也取决于设备支持。自动降档只影响当前播放，手动选择的画质偏好会保留。

**遇到卡顿或播放失败，怎样排查？**

在「我的 → 设置 → 关于 → 运行诊断」点击「开始自检」。选择「导出诊断包」后，可在下载目录找到 `CinePerch-Diagnostics-*.zip`，先查看 `01-summary.txt`。诊断包仅保存在本机，分享前请检查内容，反馈问题时请勿附上登录二维码、验证码或 Cookie。

<details>
<summary>自检范围、诊断文件和隐私</summary>

自检会查看网络、内存、存储、热状态、解码和 3D 支持情况。快速和稳定性测试分别执行 10 次和 60 次 Ping，对比系统 DNS 和阿里公共 DNS 的解析结果，测试 IPv4、IPv6 的 TCP 443 和 HTTPS，并在系统允许时显示 Wi-Fi 状态。

- 基础网络测试不带登录凭据，最多读取 2 MiB 封面、两个 1 MiB 视频片段和一个 64 KiB 备用线路片段。下载过快时可能无法比较空闲和下载期间的 TCP 建连中位数。
- 登录后还会获取公开样片的 DASH 播放信息，按画质偏好测试可用的 AVC、HEVC、AV1 和音轨。每轨在主线和首条可用备用线路各读取最多 64 KiB。游客跳过此项。
- 若配置了系统 HTTP 代理，自检会对照忽略该代理的接口请求，VPN 状态保持不变。排查代理问题时，可在同一 Wi-Fi 下分别关闭代理、开启代理直连模式进行比较。ICMP 无回包时还需结合 HTTPS 判断。

| 文件 | 用途 |
| --- | --- |
| `quality.csv` | 核对请求画质、实际画质、编码、切换原因和会员状态 |
| `play.csv`、`track.csv` | 按会话开始时间排查缓冲、超时和分轨读取异常 |
| `media.csv` | 按 `sessionStartMs` 关联选源、解码器、CDN 主机名、响应码和失败阶段 |
| `probe.csv` | 对比网络测试历史。抖动为相邻成功回包的延迟差绝对值均值 |

日志时间使用 UTC。兼容播放和实时 3D 可查看最近一次会话的首帧时间、掉帧率和缓冲占比。首帧以渲染回调为准，缓冲计入就绪后跳转产生的等待，排除暂停。原生引擎不提供这些指标。

应用在本机滚动保留最近 72 小时的记录。导出时仅检查本机并附上已有测速结果。诊断包包含设备型号、运行时间等信息，不保存账号、凭据、网址、IP 地址、视频标题、截图、系统全量日志或设备序列号。只有主动选择「分享」后才会通过系统分享面板发送文件。打开「项目主页」不会附带诊断包。

</details>

## 构建与运行

项目使用 Kotlin、Jetpack Compose 和 PICO Spatial SDK。准备 JDK 21、Android SDK Platform 36 和 Build Tools 35.0.0，将 `JAVA_HOME` 指向 JDK，通过 `ANDROID_HOME` 或 `local.properties` 中的 `sdk.dir` 指定 Android SDK 路径。Windows 建议选用纯英文路径。首次构建需联网下载依赖。

```powershell
git clone --branch pico-adaptive https://github.com/1340908470/CinePerch.git
cd CinePerch
.\gradlew.bat assembleDebug testDebugUnitTest --console=plain
```

macOS 和 Linux 将最后一行的 `.\gradlew.bat` 换成 `./gradlew`。默认生成 ARM64 调试包 `app/build/outputs/apk/debug/app-debug.apk`，可按[安装步骤](#安装与登录)将命令中的 APK 路径换成此文件。

<details>
<summary>模拟器、发布构建与测试记录</summary>

- 使用 Gradle Wrapper 8.13，默认以 PICO Spatial SDK BOM 6.3.4 编译。应用没有设置 PICO 系统版本上限。升级 SDK 时可用 `"-PpicoSpatialVersion=<版本号>"` 试编译，再在真机复测曲面、窗口缩放、系统播放器与语音控制。版本及依赖见[版本目录](gradle/libs.versions.toml)和[构建脚本](app/build.gradle.kts)。
- 在模拟器上运行时，先启动模拟器，再执行 `.\gradlew.bat assembleDebug -PpicoEmulator=true`，安装时选择模拟器的序列号。[dev.ps1](dev.ps1) 依赖特定开发机的 `.local` 布局和模拟器配置。
- `.\gradlew.bat assembleRelease` 会生成启用 R8 和资源裁剪的未签名 APK，需自行签名。Debug 和 Release 都压缩 DEX。真机包仅包含 B3110 所用的 QNN HTP V81 库，其他 HTP 版本可能回退到 CPU。
- 1.4.11 通过 395 项单元测试和 7 项时间轴测试。后者可用 `node --test design/timeline-demo/model.test.cjs` 运行。Android 设备测试可用 `./gradlew :app:connectedDebugAndroidTest` 单独执行。
- 1.4 系列在 PICO B3110 上分阶段验证了窗口缩放与推拉、曲面和三屏布局、躺看时的主页与系统图标位置、播放键加载状态和系统播放器首帧。已通过系统接口测试选片和播放控制，登录后的关注动态选片及豆包口语唤起仍需实测。

</details>

<details>
<summary>代码入口与渲染方式</summary>

| 模块 | 入口与职责 |
| --- | --- |
| 空间窗口 | [Main.kt](app/src/main/java/ink/tooru/bicobico/Main.kt) 注册窗口，[AppWindows.kt](app/src/main/java/ink/tooru/bicobico/content/AppWindows.kt) 管理导航、窗口状态和播放会话。 |
| 大屏与躺看 | [ScreenLayout.kt](app/src/main/java/ink/tooru/bicobico/player/ScreenLayout.kt) 按画面宽度和空间缩放计算曲率、侧栏位置及朝向。[FacingWindows.kt](app/src/main/java/ink/tooru/bicobico/content/FacingWindows.kt) 注册可倾斜窗口，统一内容与系统图标的深度。 |
| 界面与交互 | [content](app/src/main/java/ink/tooru/bicobico/content) 包含选片、用户空间、面板和手势。[Glass.kt](app/src/main/java/ink/tooru/bicobico/content/Glass.kt) 为主窗口、控制栏和文字面板分别使用 Regular、Thin 和 Thick 材质。卡片复用渐变与描边，注视时显示高光。 |
| 播放与缩放 | [player](app/src/main/java/ink/tooru/bicobico/player) 负责解码和双目渲染。[PlayerSize.kt](app/src/main/java/ink/tooru/bicobico/player/PlayerSize.kt) 计算窗口尺寸，[PictureFit.kt](app/src/main/java/ink/tooru/bicobico/player/PictureFit.kt) 处理画面比例与裁切。缩放时复用解码器并更新视频网格。 |
| 系统集成 | [SystemCinema.kt](app/src/main/java/ink/tooru/bicobico/platform/SystemCinema.kt) 处理向 PICO 系统播放器的临时授权。[assistant](app/src/main/java/ink/tooru/bicobico/assistant) 提供 AppFunctions、选片和命令处理。 |
| 数据与测试 | [data](app/src/main/java/ink/tooru/bicobico/data) 直接请求哔哩哔哩服务，处理账号、分页、分段弹幕与进度同步。[单元测试](app/src/test/java/ink/tooru/bicobico) 覆盖数据解析、播放状态和交互逻辑。 |

PICO Cypress 负责原生播放。[AndroidX Media3 / ExoPlayer](https://developer.android.com/media/media3/exoplayer) 处理 DASH 分轨、兼容播放和实时 3D。ONNX Runtime 优先通过 Qualcomm QNN 使用 NPU 估深，有性能和均衡两种模式，按帧率、倍速和耗时调整分辨率。NPU 不可用时回退到 CPU 256 × 256。网络与直播弹幕连接使用 OkHttp，图片加载使用 Coil，登录二维码使用 ZXing。

</details>

## 来源与许可

Cine 代表电影，Perch 意为栖息之处。CinePerch 由 [@1340908470](https://github.com/1340908470) 独立维护，源码来自 [@toorux](https://github.com/toorux) 的 [BiCoBiCo 1.3.1](https://github.com/toorux/BiCoBiCo/tree/8ed5639d287159a2257fb45dda3951dba361fe8f)（构建号 22，提交 [`8ed5639`](https://github.com/toorux/BiCoBiCo/commit/8ed5639d287159a2257fb45dda3951dba361fe8f)）。项目保留了上游的 Git 历史，沿用原客户端的账号、内容接口、播放器、弹幕、评论、空间窗口和实时 3D 实现。感谢原作者和所有贡献者。

CinePerch 使用独立的名称、图标、包名和签名，并围绕眼追选片、画面适配、空间布局和聚焦观影持续改进。各版本的改动及日期见[更新记录](CHANGELOG.md)，也可以[查看与上游基线的完整差异](https://github.com/1340908470/CinePerch/compare/8ed5639d287159a2257fb45dda3951dba361fe8f...pico-adaptive)。

### 参考与致谢

| 领域 | 参考资料 |
| --- | --- |
| 空间设计 | [Designing for visionOS](https://developer.apple.com/design/human-interface-guidelines/designing-for-visionos) 的层次与留白、[PICO Spatial SDK Samples](https://github.com/Pico-Developer/PICO-Spatial-SDK-Samples) 的窗口与渲染示例，以及 PICO 系统播放器的面板交互。性能分析参考 [PICO Spatial Profiler](https://developer.picoxr.com/document/spatial-toolkit/pico-spatial-profiler/)。 |
| 大屏交互 | [PiliPlus](https://github.com/bggRGjQaUbCoE/PiliPlus) 的 Pad 布局、播放设置、评论、动态、消息及[用户空间请求](https://github.com/bggRGjQaUbCoE/PiliPlus/blob/main/lib/http/member.dart)和[动态分页](https://github.com/bggRGjQaUbCoE/PiliPlus/blob/main/lib/models/dynamics/result.dart)。 |
| 数据与播放 | [BiliPai](https://github.com/jay3-yy/BiliPai) 的 Kotlin 数据层、Media3 播放和大屏适配，[bilimiao2](https://github.com/10miaomiao/bilimiao2) 的接口与弹幕引擎组织方式，以及 [bili-progress-reset](https://github.com/lazyfury/bili-progress-reset) 的[推荐反馈字段](https://github.com/lazyfury/bili-progress-reset/blob/HEAD/utils/home.ts)。 |
| 立体视频 | [Thru3D Media Player](https://github.com/zerochocobo/Thru3D-Media-Player) 的处理流程与[深度模型说明](https://github.com/zerochocobo/Thru3D-Media-Player/blob/main/docs/MODELS.md)。实际估深采用 [ZipDepth Base](https://github.com/fabiotosi92/ZipDepth)。 |

<details>
<summary>原项目资料与 CinePerch 视觉素材</summary>

上表合并了[原项目 README](https://github.com/toorux/BiCoBiCo/blob/8ed5639d287159a2257fb45dda3951dba361fe8f/README.md) 中的致谢与本版设计参考。上游素材可在 [BiCoBiCo 设计目录](https://github.com/toorux/BiCoBiCo/tree/8ed5639d287159a2257fb45dda3951dba361fe8f/design/assets) 查看。

CinePerch 的封面、磨砂小电视图标和预览图客厅背景使用 OpenAI 图像生成工具制作。仓库已包含[图标源文件](design/source/)和[分层资源](design/assets/app-icon/)，构建时无需重新生成。

修改图标时，使用 Node.js 22 或更高版本，安装 `@napi-rs/canvas@0.1.80`，运行 `node design/source/render-icon.cjs`。将 `icon_bg.png`、`icon_fg2.png` 按由后向前的顺序交给 `pico-cli project icon create`，目标模块为 `:app`。

</details>

### 开源许可

BiCoBiCo 的原创代码和 CinePerch 的修改均采用 [GNU 通用公共许可证第 3 版](LICENSE)（`GPL-3.0-only`）。再分发时请保留版权和许可声明，发布修改版时注明改动和日期。分发 APK 时请按许可证第 6 条提供与该构建对应的完整源代码。完整条款与无担保声明见 [LICENSE](LICENSE)。

第三方组件和资源遵循各自许可。随应用分发的 [ZipDepth ONNX 模型](app/src/main/assets/zipdepth.onnx) 保留 [MIT 许可与版权声明](app/src/main/assets/zipdepth-LICENSE.txt)，来源、转换过程和校验值见[模型说明](app/ZipDepth.md)。

CinePerch 是独立的开源项目，与哔哩哔哩及 PICO 官方无隶属关系。商标、标识、接口服务和视频、音频、封面、弹幕、评论等内容的权利归各自权利人所有。代码许可不授予访问平台接口或使用这些内容的权限。使用服务时请遵守[《哔哩哔哩弹幕网用户使用协议》](https://www.bilibili.com/blackboard/protocal/licence.html)及适用的平台规则。
