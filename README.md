<p align="center">
  <img src="design/assets/landscape-brand.jpg" width="100%" alt="CinePerch，随处入座，自成影院。暮色中的座椅面向悬浮在云海上的弧形银幕。">
</p>

# <img src="design/assets/app-icon/icon_preview.png" width="44" align="center" alt=""> CinePerch

**为 PICO 打造的沉浸式哔哩哔哩客户端**　「随处入座，自成影院。」

**[下载最新版 APK](https://github.com/1340908470/CinePerch/releases/latest) · [界面预览](#界面预览) · [窗口与画面](#调整窗口与画面) · [构建与运行](#构建与运行) · [GPL-3.0-only](LICENSE)**

Cine 代表电影，Perch 是栖息之处。戴上 PICO，注视一张视频卡片并捏合，就能在自己喜欢的位置看一场电影。画面跟随片源比例，简介和评论在两侧展开。想专心看时，进入聚焦模式，轻点画面就能找回控制栏。

## 安装

从 [GitHub Releases](https://github.com/1340908470/CinePerch/releases) 下载适用于 **PICO Space Pro** 的 ARM64 APK。安装后在应用库打开 **CinePerch**。安装前可把 APK 的 SHA-256 与发布页中的校验值进行比对。

- 独立包名为 `app.cineperch.player`，可以与 BiCoBiCo（`ink.tooru.bicobico`）并存。原应用的账号、偏好和本地记录保留在原应用，浏览公开内容无需登录。若要使用账号功能，请在 CinePerch 中重新登录。
- 使用 PICO CLI 侧载时，将下载的 APK 放在当前目录并运行以下命令。更新同一签名的版本时可在安装命令末尾添加 `--replace`。

```powershell
pico-cli device list
$serial = Read-Host "请输入目标 PICO 真机的 ADB 序列号"
pico-cli app install .\CinePerch-1.3.1-release-arm64.apk --device $serial
pico-cli app launch app.cineperch.player --device $serial
```

## 界面预览

点击图片可查看大图。中央内容来自 PICO B3110 上实际运行的 CinePerch 1.3.1。展示图为透明窗口补上浅色底，顶部导航和个人入口按应用布局还原，底部采用新版启动图标。客厅背景为场景示意，系统窗口栏和玻璃反射效果以头显为准。

<p align="center">
  <a href="design/assets/screenshots/home.jpg"><img src="design/assets/screenshots/home.jpg" width="49%" alt="推荐页整张卡片均可捏合播放"></a>
  <a href="design/assets/screenshots/popular.jpg"><img src="design/assets/screenshots/popular.jpg" width="49%" alt="全站热门列表与选中的热门标签"></a>
</p>

<p align="center">
  <a href="design/assets/screenshots/anime.jpg"><img src="design/assets/screenshots/anime.jpg" width="49%" alt="番剧追番时间表和人气榜"></a>
  <a href="design/assets/screenshots/cinema.jpg"><img src="design/assets/screenshots/cinema.jpg" width="49%" alt="影视分类、筛选条件与封面列表"></a>
</p>

## 项目背景

CinePerch 使用 Kotlin、Jetpack Compose 和 PICO Spatial SDK 开发。本项目基于 [@toorux](https://github.com/toorux) 的 [BiCoBiCo](https://github.com/toorux/BiCoBiCo) 二次开发，由 [@1340908470](https://github.com/1340908470) 独立维护。感谢原作者及所有上游贡献者。本项目与哔哩哔哩及 PICO 官方无隶属关系。

**[源码来源](#源码来源) · [定制改动](#本分支改了什么) · [构建与运行](#构建与运行) · [参考与致谢](#参考项目与致谢) · [GPL-3.0-only](LICENSE)**

## 源码来源

| 内容 | 来源与范围 |
| --- | --- |
| 原始版本 | [toorux/BiCoBiCo 1.3.1，构建号 22](https://github.com/toorux/BiCoBiCo/tree/8ed5639d287159a2257fb45dda3951dba361fe8f)，对应 2026 年 12 月 21 日的提交 [`8ed5639`](https://github.com/toorux/BiCoBiCo/commit/8ed5639d287159a2257fb45dda3951dba361fe8f)。保留原始 Git 提交历史和[许可全文](LICENSE)。 |
| 继承的实现 | 基于原项目的 [Kotlin 客户端源码](https://github.com/toorux/BiCoBiCo/tree/8ed5639d287159a2257fb45dda3951dba361fe8f/app/src/main/java/ink/tooru/bicobico) 继续开发，沿用账号与数据接口、视频解码、弹幕与评论、空间窗口、实时 3D 和构建工具。 |
| 视觉素材 | CinePerch 封面、小电视图标与预览图的客厅背景使用 OpenAI 图像生成工具制作。粉蓝渐变底与小电视分层，使用 PICO CLI 生成空间图标。见[图标源文件](design/source/)和[图层](design/assets/app-icon/)。上游设计见 [BiCoBiCo 设计目录](https://github.com/toorux/BiCoBiCo/tree/8ed5639d287159a2257fb45dda3951dba361fe8f/design/assets)。 |
| 本版修改 | 2026 年 12 月 23–24 日，在 `pico-adaptive` 分支调整眼追交互、画面适配、聚焦控制和空间界面，补充回归测试，并启用 CinePerch 名称、独立包名与签名。[对比基线与当前实现](https://github.com/1340908470/CinePerch/compare/8ed5639d287159a2257fb45dda3951dba361fe8f...pico-adaptive)。 |

原项目代码及本版修改均遵循 [GNU GPL 第 3 版（GPL-3.0-only）](LICENSE)。模型及其他第三方资源的授权说明见[开源许可与第三方权利](#开源许可与第三方权利)。

## 本分支改了什么

| 场景 | 操作与效果 |
| --- | --- |
| 动态 | 默认打开「投稿」。切到「全部」仍能看图文和转发，纯图文可进入动态详情。 |
| 眼追选片 | 推荐、热门、动态、直播、番剧、影视、搜索和个人库里的可播放卡片各只有一个播放入口。点封面、标题、作者名或卡片留白都会打开对应内容。 |
| 查看作者与更多操作 | 在播放页左侧「简介」中打开 UP 主主页。标题旁的更多菜单按内容来源提供稍后再看、推荐反馈等操作。 |
| 自适应播放 | 默认用主窗口当前高度和视频的显示比例计算画面尺寸。左右面板与画面区域等高，底部控制栏独立悬浮。 |
| 聚焦模式 | 收起侧栏并放大画面。单击视频唤出控制栏，空闲约 3 秒后自动收起。PICO 系统窗口栏使用系统自动隐藏模式，显示时机由系统控制。 |
| 玻璃材质与动效 | 主窗口、控制栏和文字面板分别使用 PICO 的 Regular、Thin 和 Thick 材质。卡片共享背景、缓存渐变和描边，注视时显示高光。导航选中状态平滑移动。 |
| 播放负载 | 调整尺寸时复用解码器并更新视频网格。弹幕按分段变化触发加载，减少播放进度更新引起的页面重组。 |

### 调整窗口与画面

- **主窗口**　在「我的 → 设置 → 主窗口」拖动滑杆，或选择「缩小」「还原」「放大」。100% 对应默认高度 816 dp。
- **播放窗口**　在底栏齿轮「播放与弹幕设置 → 画面与声音 → 播放窗口」调整大小。100% 以打开播放器时的主窗口高度为准。松开滑杆后应用新尺寸，也可以用系统窗口边缘分别调整宽高。
- **窗口比例**　「跟随视频」会按横屏、竖屏或宽银幕片源自动调整。手动改变窗口形状后，「完整显示」保留全部画面，必要时留边。「拉伸」会改变画面比例，「裁切」会截去部分边缘。
- **一键恢复**　点播放窗口的「还原」，即可同时恢复起始高度、「跟随视频」和「完整显示」。普通和聚焦模式分别记录高度，同一窗口切换视频时保留当前模式和高度。

## 功能

| 场景 | 可以做什么 |
| --- | --- |
| 找视频 | 在推荐与热门之间切换，浏览直播、番剧和影视，搜索视频、用户或直播间。点击视频标签可直接搜索。 |
| 看视频 | 切换画质、倍速、画面比例和显示方式。多分 P 视频可选集，UP 主编排了合集时可查看播放列表。 |
| 看弹幕 | 调整字号、透明度、显示区域与滚动时长。弹幕列表跟随播放进度，手动滚动后暂停跟随，点击跟随按钮恢复。 |
| 参与互动 | 发送弹幕，查看置顶评论和图片，点赞、回复评论，也可给视频点赞、投币、收藏或分享。 |
| 逛动态 | 浏览关注动态，打开转发原文，放大查看图片。动态详情左侧显示正文，右侧显示评论。 |
| 管理账号 | 扫码或使用中国大陆手机号验证码登录，查看消息、历史、稍后再看、收藏和追番。 |

## 播放操作

| 操作 | 效果 |
| --- | --- |
| 双击画面 | 暂停或继续播放 |
| 横向拖动画面或拖动进度条 | 调整点播进度。有预览图的片源可在拖动时预览。 |
| 长按画面 | 临时加速，松开恢复原倍速。长按速度可在「其他设置」中调整。 |
| 在画面左半边或右半边上下滑动、滚动 | 左侧调亮度，右侧调音量 |
| 点击底部音量图标 | 展开或收起竖向音量滑杆 |
| 聚焦时单击画面 | 显示底部控制栏 |
| 拖动系统窗口边缘 | 在系统允许的尺寸范围内调整宽高，默认按片源比例完整显示 |

直播不支持拖动进度或长按快进。开启「播放与弹幕设置 → 其他设置 → 锁定播放控制」可防止误调进度和音量。

### 实时 2D 转 3D

单击播放栏的 **3D** 图标打开设置，双击快速开关实时转换。立体强度可调至画面宽度的 0%～2%，建议从 0.4% 开始。景深调节前后层次，出屏程度让整体画面向内或向外移动。

3D 视频在窗口内居中显示，四周留出透明空隙。边缘虚化让画面边缘失焦，边缘羽化控制透明过渡的宽度。羽化默认 50%，对应可见画面短边的 7.5%，拉满时为 25%。两项都可以拉到 0 单独关闭。浮窗底部的「重置为默认值」会恢复 3D 参数，保留当前开关状态。

CinePerch 在设备上使用 [ZipDepth Base](app/ZipDepth.md) 估计视频帧的相对深度，通过 OpenGL ES 生成左右眼画面，再交给 PICO 双目视频材质显示。转换过程无需相机，也无需把视频帧上传到推理服务。当前实现独立于 PICO 系统播放器的转换算法。

此功能仍在实验阶段。快速运动、切镜和物体边缘可能出现深度滞后或重影。模拟器可检查双目输出，佩戴舒适度和帧率仍需真机验证。如感到不适，请关闭实时 3D。

## 构建与运行

本项目使用 Android SDK 35、PICO Spatial SDK BOM 6.3.4 和 Gradle Wrapper 8.13。Windows 构建已在 JDK 21 环境验证。版本配置见 [Gradle 版本目录](gradle/libs.versions.toml) 和 [应用构建脚本](app/build.gradle.kts)。

获取本分支的源码和上游历史，建议使用仅含英文和数字的本地目录。

```sh
git clone --branch pico-adaptive https://github.com/1340908470/CinePerch.git
cd CinePerch
```

1. 安装 JDK 21、Android SDK Platform 35 和 Build Tools 35.0.0。将 `JAVA_HOME` 指向 JDK 安装目录。Android SDK 路径可通过 `ANDROID_HOME` 或本机 `local.properties` 中的 `sdk.dir` 指定。
2. 在项目根目录运行构建和单元测试。首次构建需要联网下载依赖。

   ```powershell
   .\gradlew.bat assembleDebug testDebugUnitTest --console=plain
   ```

   macOS 或 Linux 使用 `./gradlew assembleDebug testDebugUnitTest --console=plain`。调试包输出至 `app/build/outputs/apk/debug/app-debug.apk`。默认构建 ARM64 真机包，QNN 仅保留 B3110 使用的 HTP V81 版本库。其他 HTP 版本的设备可能回退到 CPU。

   Debug 和 Release 都压缩 DEX。运行 `./gradlew assembleRelease` 可生成启用 R8 和资源裁剪的未签名 APK，安装前需签名。

3. 安装 [PICO CLI](https://developer.picoxr.com/zh/document/pico-cli/pico-cli-overview/)，连接已开启调试的 PICO 真机，在 PowerShell 中确认序列号并安装调试包。调试包与发布包使用相同包名、不同签名。无法直接互相覆盖，卸载会清除本地数据。

   ```powershell
   pico-cli device list
   $serial = Read-Host "请输入目标 PICO 真机的 ADB 序列号"
   pico-cli app install app/build/outputs/apk/debug/app-debug.apk --device $serial --replace
   pico-cli app launch app.cineperch.player --device $serial
   ```

4. 如需在 PICO 模拟器上运行，启动模拟器后另行构建模拟器版本。

   ```powershell
   .\gradlew.bat assembleDebug -PpicoEmulator=true
   $serial = Read-Host "请输入目标 PICO 模拟器的 ADB 序列号"
   pico-cli app install app/build/outputs/apk/debug/app-debug.apk --device $serial --replace
   pico-cli app launch app.cineperch.player --device $serial
   ```

仓库中的 [dev.ps1](dev.ps1) 适用于原开发机的 `.local` 目录布局和指定模拟器。其他环境建议直接使用上面的 Gradle Wrapper 和 PICO CLI 命令。

### 复现应用图标

应用资源已经随源码提交，构建 APK 时无需重新绘制图标。若需修改，可在项目根目录使用 Node.js 22 或更高版本，安装 `@napi-rs/canvas@0.1.80` 后运行 `node design/source/render-icon.cjs`。将生成的 `icon_bg.png` 和 `icon_fg2.png` 按由后向前的顺序传给 `pico-cli project icon create`，目标模块为 `:app`。

### 本分支验证记录

2026 年 12 月 24 日，CinePerch 1.3.1 的 ARM64 Release 已通过签名校验，并在 PICO B3110 安装、启动及检查访客界面。342 项单元测试和 7 项时间轴演示测试通过。PICO 图标的透明度、轮廓和合成检查通过。静态样式检查仍有 11 处悬停、配色和字体提示。

2026 年 12 月 23 日，改名前的 ARM64 Release 通过了以下窗口测试。在 PICO B3110 上播放 3840 × 2160 的视频时，应用报告初始画面为 1451 × 816 dp，放大一档后为 1596 × 898 dp。切换至 4∶3 窗口时仍使用完整显示，还原后返回初始尺寸。4 秒采样只获得系统运行时的帧率，应用自身帧率和长时间播放表现仍需验证。

## 运行诊断

在「我的 → 设置 → 关于 → 运行诊断」选择「开始自检」查看当前网络状态、内存、存储、热状态、解码和 3D 支持情况。「导出诊断包」会重新检查，将 `CinePerch-Diagnostics-*.zip` 保存到「下载」根目录。先看 `01-summary.txt`，再按故障发生时间（UTC）核对明细。

导出成功后，可点击文件名旁的「分享」，通过系统分享面板自行发送 ZIP。「项目主页」打开 CinePerch 的 GitHub 仓库，不会附带诊断文件。请勿在公开页面发布含个人信息的日志。


遇到画质回退时，在 `quality.csv` 里按时间查看请求画质、切换前后的画质和编码、原因、错误码及大会员有效状态（有效、无效或未知）。结合 `play.csv` 和 `track.csv` 判断是否发生解码失败、连接超时或分轨读取异常。原因编号见 `01-summary.txt`。自动降档只影响本次播放，手动选择的画质偏好会保留。

手动自检可选快速（10 次 Ping）或稳定性（60 次 Ping）。两者都会对比系统 DNS 与阿里公共 DNS 的 B 站接口域名解析结果，分别测试 IPv4/IPv6 的 TCP 443 和 HTTPS，并显示 Wi-Fi 信号、频率与协商速率（系统提供时）。读取最多 2 MiB 封面和两个 1 MiB 视频片段，另取最多一个 64 KiB 片段验证普通视频备用线路。对比空闲与视频下载期间同一目标的 TCP 建连中位数，下载过快时可能无样本。基础网络测试不带登录凭据。游客跳过 DASH。登录后通过播放器接口获取公开样片的播放信息，按当前清晰度偏好测试可用的 AVC、HEVC、AV1 和音轨，每轨各读主线及首条可用备用线路最多 64 KiB。播放期间实际分轨异常另存于 `track.csv`，可用会话开始时间关联 `play.csv`。若配置了系统 HTTP 代理，还会对照忽略 HTTP 代理的接口请求。此操作不会关闭 VPN。单独导出只检查本机并附上已有的网络测试结果。

兼容播放和实时 3D 的最近一次会话会显示首帧时间、掉帧率、缓冲占比。首帧按渲染回调统计，缓冲包含就绪后跳转造成的等待，排除暂停。原生引擎不提供这些指标。

排查代理问题时，请在同一 Wi-Fi 下先关闭代理自检一次，再打开代理的直连模式复测。两次结果会并列显示，完整历史位于 `probe.csv`。ICMP 无回包可能是网络限制，需结合 HTTPS 结果判断。抖动取相邻成功回包的延迟差绝对值均值。

应用在本机滚动保留最近 72 小时的事件、请求状态、网络实测、播放与估深指标。设备状态在启动时和有记录写入时采样，运行期间间隔至少 5 分钟。播放明细 media.csv 按 sessionStartMs 关联 play.csv，包含选源规格、实际输入格式、解码器、已知 CDN 主机名、分轨响应码、失败阶段、异常类型链和白名单消息片段。升级前未采集的数据无法补录。诊断包不保存账号、凭据、网址、IP 地址、视频标题、截图、系统全量日志或设备序列号。导出的 ZIP 包含设备型号和运行时间等信息，不自动上传，分享后请自行管理下载目录中的副本。

## 账号与已知限制

- 可用游客模式浏览公开内容。登录状态通过 Android Keystore 管理的密钥加密保存在本机。请勿在问题反馈中附上登录二维码、短信验证码或 Cookie。
- 「我的 → 设置 → 同步播放进度」控制登录后的点播进度上报。观看历史会合并本机和云端记录，标有「本机」的条目不代表云端已经收到进度。
- 「我的 → 消息 → 私信」支持发送文字和图片、复制文字、撤回和举报。会话菜单可置顶、设为免打扰、标为已读或删除会话。聊天窗口显示最新消息后同步已读，翻看历史时可点击新消息提示回到底部。同步失败可手动重试，在消息页内切换会话会保留文字草稿。
- 接口可用性受哔哩哔哩服务端和账号权限影响。用户主页的动态与投稿分开加载。投稿接口偶尔返回 HTTP 412，此时页面会展示可用的视频动态，列表可能不完整。
- 画质选项取决于片源、账号和设备。HDR、杜比视界等标签表示片源提供的规格，实际显示效果仍需在支持的设备上验证。

## 参考项目与致谢

### CinePerch 设计与实现参考

| 资料 | 与本版的关系 |
| --- | --- |
| [Apple · Designing for visionOS](https://developer.apple.com/design/human-interface-guidelines/designing-for-visionos) | 空间层次、界面留白和观看时减少遮挡的设计参考。窗口材质、描边和注视反馈由 PICO Spatial SDK 与 Compose 实现，见 [Glass.kt](app/src/main/java/ink/tooru/bicobico/content/Glass.kt)。 |
| [PICO Spatial SDK Samples](https://github.com/Pico-Developer/PICO-Spatial-SDK-Samples) | 空间窗口、面板布局和原生交互示例。本版的窗口注册见 [Main.kt](app/src/main/java/ink/tooru/bicobico/Main.kt)，窗口状态见 [AppWindows.kt](app/src/main/java/ink/tooru/bicobico/content/AppWindows.kt)。 |
| [AndroidX Media3 / ExoPlayer](https://developer.android.com/media/media3/exoplayer) | 兼容播放及解码尺寸信息。窗口尺寸由 [PlayerSize.kt](app/src/main/java/ink/tooru/bicobico/player/PlayerSize.kt) 计算，画面几何和裁切坐标由 [PictureFit.kt](app/src/main/java/ink/tooru/bicobico/player/PictureFit.kt) 处理。 |
| [PICO Spatial Profiler](https://developer.picoxr.com/document/spatial-toolkit/pico-spatial-profiler/) | 真机性能分析参考。调试时需分别查看应用和系统运行时指标，尤其关注快速滚动、窗口缩放和弹幕密集的播放场景。 |

### 原项目的参考与致谢

以下保留[原项目 README](https://github.com/toorux/BiCoBiCo/blob/8ed5639d287159a2257fb45dda3951dba361fe8f/README.md) 记录的参考资料和致谢。客户端使用自己的 Kotlin 数据层直接请求哔哩哔哩服务。

| 项目 | 参考内容 |
| --- | --- |
| [PiliPlus](https://github.com/bggRGjQaUbCoE/PiliPlus) | 主要功能和交互参考。对照 Pad 模式下的播放设置、评论、动态、个人空间和消息，并核对[用户空间请求](https://github.com/bggRGjQaUbCoE/PiliPlus/blob/main/lib/http/member.dart)与[动态分页](https://github.com/bggRGjQaUbCoE/PiliPlus/blob/main/lib/models/dynamics/result.dart)。 |
| [BiliPai](https://github.com/jay3-yy/BiliPai) | 早期 Kotlin 技术选型，参考视频数据层、Media3 播放、分段弹幕和大屏适配思路。 |
| [bilimiao2](https://github.com/10miaomiao/bilimiao2) | 调研阶段对照接口分组与弹幕引擎的组织方式。 |
| [bili-progress-reset](https://github.com/lazyfury/bili-progress-reset) | 核对首页推荐中「不感兴趣」等[反馈请求的字段](https://github.com/lazyfury/bili-progress-reset/blob/HEAD/utils/home.ts)。 |
| [PICO Spatial SDK Samples](https://github.com/Pico-Developer/PICO-Spatial-SDK-Samples) | 参考 PICO 官方空间应用示例中的视频播放与空间渲染方式。播放器面板和控件交互也对照了 PICO 系统播放器。 |
| [Thru3D Media Player](https://github.com/zerochocobo/Thru3D-Media-Player) | 调研实时单目转立体视频的处理流程，参考其[深度模型说明](https://github.com/zerochocobo/Thru3D-Media-Player/blob/main/docs/MODELS.md)。 |

### 随应用使用的模型与组件

- [ZipDepth Base](https://github.com/fabiotosi92/ZipDepth) 用于实时 2D 转 3D。APK 随附 [ONNX 模型](app/src/main/assets/zipdepth.onnx)（大权重以 FP16 保存，输入输出为 FP32，opset 17）和 [MIT 许可证](app/src/main/assets/zipdepth-LICENSE.txt)。模型来源、校验值及输入输出格式见 [ZipDepth 说明](app/ZipDepth.md)。
- PICO Spatial UI 提供窗口和控件，Cypress 负责原生播放。音视频分离的 DASH 流、实时 3D 和兼容播放使用 AndroidX Media3 / ExoPlayer。
- ONNX Runtime 优先通过 Qualcomm QNN 在 NPU 上估计深度。视频提供性能（默认）和均衡两种推理模式，按帧率、倍速和处理耗时调整分辨率。NPU 不可用时自动降为 CPU 256×256。OkHttp 处理网络请求和直播弹幕连接，Coil 加载图片，ZXing 生成登录二维码。

## 代码入口

| 路径 | 内容 |
| --- | --- |
| [Main.kt](app/src/main/java/ink/tooru/bicobico/Main.kt) · [AppWindows.kt](app/src/main/java/ink/tooru/bicobico/content/AppWindows.kt) | 空间窗口注册、导航与播放会话 |
| [content/](app/src/main/java/ink/tooru/bicobico/content) | 首页、用户空间、播放器面板和手势 |
| [data/](app/src/main/java/ink/tooru/bicobico/data) | 账号、内容接口、动态分页、弹幕与进度同步 |
| [player/](app/src/main/java/ink/tooru/bicobico/player) | 解码、画面适配、深度估计与双目渲染 |
| [单元测试](app/src/test/java/ink/tooru/bicobico) | 数据解析、分页、播放状态与交互逻辑的回归测试 |

## 开源许可与第三方权利

BiCoBiCo 的原创代码和 CinePerch 的修改均采用 [GNU 通用公共许可证第 3 版](LICENSE)（`GPL-3.0-only`，仅第 3 版）。再分发时请保留版权与许可声明。发布修改版时，请注明修改及相关日期。分发 APK 时，请按许可证第 6 条提供与该构建对应的完整源代码。完整条款及无担保声明见 [LICENSE](LICENSE)。

第三方依赖、模型及其他资源分别遵循各自的许可条款。随附的 ZipDepth 模型保留其 [MIT 许可与版权声明](app/src/main/assets/zipdepth-LICENSE.txt)，来源与转换过程见 [ZipDepth 说明](app/ZipDepth.md)。

哔哩哔哩（bilibili）的商标、标识及 API 服务相关权利归哔哩哔哩或相应权利人所有。通过客户端访问的视频、音频、封面、弹幕和评论等内容，其权利归各自权利人所有。

本项目的开源许可不授予访问哔哩哔哩 API 或使用上述内容的权限。使用相关服务时，请遵守[《哔哩哔哩弹幕网用户使用协议》](https://www.bilibili.com/blackboard/protocal/licence.html)及适用的平台规则。
