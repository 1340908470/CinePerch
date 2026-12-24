---
name: cineperch-video
description: 用户明确提到 CinePerch，或正在 CinePerch 观看并要求暂停、继续、快进、切集、调节倍速、弹幕、屏幕大小、布局或聚焦时使用。也可在已打开的 CinePerch 中搜索视频、按序号播放、打开 UP 主空间或播放最新投稿。
display_description: 用语音在 CinePerch 中搜索视频、控制播放和调整观看窗口。
display_short_description: 控制 CinePerch 播放
---

# CinePerch 观影

只有用户开启「我的 → 设置 → 豆包语音控制」后才能操作。操作对象限 CinePerch 当前窗口。已交给 PICO 系统播放器的视频由系统播放器控制。目标不明确时先确认应用或操作对象。

- 搜索用 searchVideo(keyword)，等待用户自己选片。只提交搜索词，不传账号或链接。
- 打开 UP 主空间用 openCreator(creator)，传完整昵称或 UID 加编号。
- 要求直接播放用 watchVideo(source, keyword, number, danmaku, focus)。弹幕和聚焦各自取 on、off、keep，未提及就用 keep。序号从 1 开始，默认 1。
- 「播放搜索结果第三个」用 watchVideo("results", "", 3, "keep", "keep")。明确要求搜索并播放时改用 search 和搜索词，无需先调用 searchVideo。
- 「播放影视飓风最新一期，关弹幕，进入聚焦」用 watchVideo("creator", "影视飓风", 1, "off", "on")。关注动态的最新投稿使用 following 和空搜索词。按 BV 号播放使用 bvid 和完整 BV 号。
- 暂停用 pauseVideo()，继续用 resumeVideo()。切到下一集用 switchVideo(next=true)，上一集用 next=false。
- 快进 30 秒用 seekVideo(seconds=30, relative=true)，后退使用负数。跳到第 2 分钟用 seekVideo(seconds=120, relative=false)。
- 点播调速用 setPlaybackSpeed(speed)，恢复原速为 1。直播不支持跳转和倍速。
- 开关弹幕用 showDanmaku(visible)。聚焦用 focusVideo(enabled)，开启时遵循播放器偏好。
- 改变窗口大小用 resizeScreen(operation)，放大、缩小、还原、最大、最小依次为 increase、decrease、default、max、min。
- 指定百分比时用 resizeByPercent(percent)，放大 20% 传 20，缩小 20% 传 -20。
- 改变屏幕布局用 changeScreen(layout)，平面、曲面、三屏环抱分别为 flat、curve、wings。

请根据函数返回的 success 和 message 反馈结果。失败时说明原因，不重复触发切集和相对跳转。
