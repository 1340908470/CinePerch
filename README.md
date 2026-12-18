<p align="center">
  <img src="design/assets/landscape-brand.jpg" width="100%" alt="BiCoBiCo 粉色封面，白色小电视图标和品牌字样">
</p>

# BiCoBiCo

面向 **PICO Space Pro** 的非官方哔哩哔哩客户端，使用 Kotlin、Jetpack Compose 和 PICO Spatial SDK 开发。项目独立维护，与哔哩哔哩及 PICO 官方无隶属关系。

从首页打开视频，播放器会出现在独立窗口中。你可以一边看视频，一边在左侧查简介、选集，在右侧看弹幕、回复评论。点击 UP 主头像会打开新的个人空间窗口，视频继续播放。想专心看时，开启**聚焦模式**即可收起两侧面板并放大画面。

## 应用截图

<p align="center">
  <a href="design/assets/screenshots/popular.jpg"><img src="design/assets/screenshots/popular.jpg" width="49%" alt="首页全站热门视频列表，显示播放量和弹幕数"></a>
  <a href="design/assets/screenshots/chapters.jpg"><img src="design/assets/screenshots/chapters.jpg" width="49%" alt="播放器顶部显示章节和空降助手标注，左右两侧分别显示章节列表和评论"></a>
</p>
<p align="center">
  <a href="design/assets/screenshots/search.jpg"><img src="design/assets/screenshots/search.jpg" width="49%" alt="搜索何同学，按视频、番剧、影视、用户或直播筛选结果"></a>
  <a href="design/assets/screenshots/anime.jpg"><img src="design/assets/screenshots/anime.jpg" width="49%" alt="番剧页的追番时间表和人气榜"></a>
</p>
<p align="center">
  <a href="design/assets/screenshots/cinema.jpg"><img src="design/assets/screenshots/cinema.jpg" width="49%" alt="影视页按类型、风格和付费类型筛选片源"></a>
  <a href="design/assets/screenshots/focus.jpg"><img src="design/assets/screenshots/focus.jpg" width="49%" alt="聚焦模式收起两侧面板，放大视频画面"></a>
</p>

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
| 使用系统窗口缩放 | 等比调整播放器大小 |

直播不支持拖动进度或长按快进。开启「播放与弹幕设置 → 其他设置 → 锁定播放控制」可防止误调进度和音量。

### 实时 2D 转 3D

单击播放栏的 **3D** 图标打开设置，双击快速开关实时转换。立体强度可调至画面宽度的 0%～2%，建议从 0.4% 开始。景深调节前后层次，出屏程度让整体画面向内或向外移动。图片查看器的「转空间照片」也提供这三项滑块，生成时独立记住照片设置。

3D 视频在窗口内居中显示，四周留出透明空隙。边缘虚化让画面边缘失焦，边缘羽化控制透明过渡的宽度。羽化默认 50%，对应可见画面短边的 7.5%，拉满时为 25%。两项都可以拉到 0 单独关闭。浮窗底部的「重置为默认值」会恢复 3D 参数，保留当前开关状态。

BiCoBiCo 在设备上使用 [ZipDepth Base](app/ZipDepth.md) 估计视频帧的相对深度，通过 OpenGL ES 生成左右眼画面，再交给 PICO 双目视频材质显示。转换过程无需相机，也无需把视频帧上传到推理服务。当前实现独立于 PICO 系统播放器的转换算法。

此功能仍在实验阶段。快速运动、切镜和物体边缘可能出现深度滞后或重影。模拟器可检查双目输出，佩戴舒适度和帧率仍需真机验证。如感到不适，请关闭实时 3D。

## 构建与运行

本项目使用 Android SDK 35、PICO Spatial SDK BOM 6.3.4 和 Gradle Wrapper 8.13。Windows 构建已在 JDK 21 环境验证。版本配置见 [Gradle 版本目录](gradle/libs.versions.toml) 和 [应用构建脚本](app/build.gradle.kts)。

1. 安装 JDK 21、Android SDK Platform 35 和 Build Tools 35.0.0。将 `JAVA_HOME` 指向 JDK 安装目录。Android SDK 路径可通过 `ANDROID_HOME` 或本机 `local.properties` 中的 `sdk.dir` 指定。
2. 在项目根目录运行构建和单元测试。首次构建需要联网下载依赖。

   ```powershell
   .\gradlew.bat assembleDebug testDebugUnitTest --console=plain
   ```

   macOS 或 Linux 使用 `./gradlew assembleDebug testDebugUnitTest --console=plain`。调试包输出至 `app/build/outputs/apk/debug/app-debug.apk`。默认构建 ARM64 真机包，QNN 仅保留 B3110 使用的 HTP V81 版本库。其他 HTP 版本的设备可能回退到 CPU。

   Debug 和 Release 都压缩 DEX。运行 `./gradlew assembleRelease` 可生成启用 R8 和资源裁剪的未签名 APK，安装前需签名。

3. 安装 [PICO CLI](https://developer.picoxr.com/zh/document/pico-cli/pico-cli-overview/)，启动 PICO 模拟器。确认目标序列号后，在 PowerShell 中执行以下命令。多台设备同时连接时，请核对目标，避免覆盖其他设备上的应用。

   ```powershell
   .\gradlew.bat assembleDebug -PpicoEmulator=true
   $serial = Read-Host "请输入目标 PICO 模拟器的 ADB 序列号"
   pico-cli app install app/build/outputs/apk/debug/app-debug.apk --device $serial --replace
   pico-cli app launch ink.tooru.bicobico --device $serial
   ```

仓库中的 [dev.ps1](dev.ps1) 适用于原开发机的 `.local` 目录布局和指定模拟器。其他环境建议直接使用上面的 Gradle Wrapper 和 PICO CLI 命令。

## 账号与已知限制

- 可用游客模式浏览公开内容。登录状态通过 Android Keystore 管理的密钥加密保存在本机。请勿在问题反馈中附上登录二维码、短信验证码或 Cookie。
- 「我的 → 设置 → 同步播放进度」控制登录后的点播进度上报。观看历史会合并本机和云端记录，标有「本机」的条目不代表云端已经收到进度。
- 「我的 → 消息 → 私信」支持发送文字和图片、复制文字、撤回和举报。会话菜单可置顶、设为免打扰、标为已读或删除会话。聊天窗口显示最新消息后同步已读，翻看历史时可点击新消息提示回到底部。同步失败可手动重试，在消息页内切换会话会保留文字草稿。
- 接口可用性受哔哩哔哩服务端和账号权限影响。用户主页的动态与投稿分开加载。投稿接口偶尔返回 HTTP 412，此时页面会展示可用的视频动态，列表可能不完整。
- 画质选项取决于片源、账号和设备。HDR、杜比视界等标签表示片源提供的规格，实际显示效果仍需在支持的设备上验证。

## 参考项目与致谢

下表列出开发过程中查阅或对照过的项目，以及它们对 BiCoBiCo 的具体帮助。客户端使用自己的 Kotlin 数据层直接请求哔哩哔哩服务。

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
- ONNX Runtime 优先通过 Qualcomm QNN 在 NPU 上估计深度。视频提供性能（默认）和均衡两种推理模式，按帧率、倍速和处理耗时调整分辨率，空间照片使用高画质档。NPU 不可用时自动降为 CPU 256×256。OkHttp 处理网络请求和直播弹幕连接，Coil 加载图片，ZXing 生成登录二维码。

## 代码入口

| 路径 | 内容 |
| --- | --- |
| [Main.kt](app/src/main/java/ink/tooru/bicobico/Main.kt) · [AppWindows.kt](app/src/main/java/ink/tooru/bicobico/content/AppWindows.kt) | 空间窗口注册、导航与播放会话 |
| [content/](app/src/main/java/ink/tooru/bicobico/content) | 首页、用户空间、播放器面板和手势 |
| [data/](app/src/main/java/ink/tooru/bicobico/data) | 账号、内容接口、动态分页、弹幕与进度同步 |
| [player/](app/src/main/java/ink/tooru/bicobico/player) | 解码、画面适配、深度估计与双目渲染 |
| [单元测试](app/src/test/java/ink/tooru/bicobico) | 数据解析、分页、播放状态与交互逻辑的回归测试 |

## 开源许可与第三方权利

BiCoBiCo 的原创代码采用 [GNU 通用公共许可证第 3 版](LICENSE)（`GPL-3.0-only`）。第三方依赖、模型及其他第三方资源保留各自的许可条款。

哔哩哔哩（bilibili）的商标、标识及 API 服务相关权利归哔哩哔哩或相应权利人所有。通过客户端访问的视频、音频、封面、弹幕和评论等内容，其权利归各自权利人所有。

本项目的开源许可不授予访问哔哩哔哩 API 或使用上述内容的权限。使用相关服务时，请遵守[《哔哩哔哩弹幕网用户使用协议》](https://www.bilibili.com/blackboard/protocal/licence.html)及适用的平台规则。
