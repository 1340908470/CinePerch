# ZipDepth 无线真机评测

生成对比图时会自动查找系统中文字体。也可将 `ZIPBENCH_FONT` 环境变量设为本机中文字体文件的路径。

在仓库根目录运行，依赖 Python、NumPy、ONNX、ONNX Runtime、OpenCV 和 Pillow。构建使用项目的 Android SDK、Gradle 和 JDK 21。独立包 lab.zipmatrix 只请求 QNN HTP，禁用 CPU 图回退。每组启动独立进程，避免后端沿用上一档性能设置。性能模式是传给驱动的请求，不能证明芯片始终维持特定频率。

## 准备

按 [ZipDepth 说明](../../app/ZipDepth.md) 将原始 FP32 模型放在 `.local/zipdepth_fp32_opset17.onnx`。基准测试使用与真机包相同的精简运行库和半精度权重。

- 将同一套本地样本放在 `.local/npu-hi/src/main/assets`。文件名见 Bench.kt，包括 ETH3D、Waymo、meerkat、summer_room 和 [scikit-image astronaut](https://scikit-image.org/docs/stable/api/skimage.data.html#skimage.data.astronaut)。四个同名参考深度 NPZ 放到 `.local/npu/reference`。样本和原始数据不进主应用。
- 依次运行 `python tools/zipbench/matrix.py`、`python tools/zipbench/verify.py`、`python tools/zipbench/prepare.py`。前两个步骤只生成静态图并验证结构、输入输出和校验值。只有在设备上成功加载并输出有效深度图，才算跑通。
- 在项目构建环境运行 `.\gradlew.bat -p .local/zip-matrix assembleDebug`。测速 APK 关闭调试。若播放器的推理代码有改动，需要重新生成测试工程和构建 APK。
- 通过无线 ADB 连接 B3110 后运行 `python tools/zipbench/run.py IP:端口 --port 5041 --cool-wait 180`。仅限私网 IP，ADB 服务器端口可改。运行相同命令续测，成功档位会跳过。不同模型或代码版本用不同的 --output 目录，当前分析脚本默认读取 dist/ZipDepth-Matrix。
- 加上 `--hold` 对各方向每个帧率的候选做至少 60 秒持续验证。完成后运行 `python tools/zipbench/compare.py` 和 `python tools/zipbench/recommend.py`。历史数据使用 `compare.py --legacy` 单独汇总。
- 测完仅卸载测试包 `adb -P 5041 -s IP:端口 uninstall lab.zipmatrix`。

## 数据文件

- verified.csv 汇总成功组和以 _hold 结尾的 60 秒长测。主表按每次采样记录复核，不重复计算早期试跑。samples 文件夹存放逐次耗时，logs 保留温度、内存和系统 CDSP 冷却读数。runs.jsonl 包含历史重试及预检记录，不能直接按行数统计组合数。
- fps.csv 给出各画幅通过 P95 帧预算的最大像素档。长测列采用两轮中较慢的 P95。3 级下额外休息时间未计入单次延迟，长测实际采样率近似为 n/60，见 pacedSamplesPerSecApprox。帧预算达标不保证整机播放帧率。
- quality-ranked.csv 对逆深度相关性、近远排序和突变区域排序取等权平均，作为本次相对排序的辅助指标，非通用画质标准。相同分辨率的模式可通过 sha256.json 对比七张原始深度图的合并哈希。参考深度均为横图，直接缩放到目标尺寸的结果存在比例偏差。照片按画幅分别选档，模式参考单次加载与处理总耗时。
- 4K 的堆预检按 38 字节/像素加 65,000,000 字节预留，与测试进程 256 MiB Java 堆比较，不代表芯片本身的能力上限。memory 表示采样时系统可用内存低于 800 MiB，测试进程已停止。

## 指标

- 按像素数从小到大。实时候选先预热 24 次，正式测至少 300 次。超过 46 万像素的照片档先测 14 次，若平均耗时不超过 52 ms 则扩展到 300 次。超过 75 万像素的照片档先预热 4 次。
- infer 是 session.run、复制结果和有限值检查。full 是 GPU 缩放、PBO 读回、RGBA 转 NCHW、推理、归一化、时序滤波、深度纹理上传及 GPU 同步，单位毫秒。输入使用相同的已上传纹理，按模型宽高缩放。解码、播放器队列、最终双目合成和屏幕显示不计入。理论 FPS 为 1000 除以均值。inferMin、inferMax、fullMin、fullMax 是剔除预热后的逐次实测极值。FpsMin、FpsMax 分别按最慢、最快耗时折算。raw 下每组同名 CSV 保留原始序列，测完自动核对极值。skin、batteryC、freeMiB、status、cdsp、charge 各自的 Min 和 Max 是采样范围，RSS 另列进程峰值。推荐要求完整耗时 P95 不超过帧预算，持续验证另列。
- load 包含估深器初始化、读取权重、还原和校验图、QNN 会话创建。rssKiB 是测试进程的 VmHWM，含图像缓存，不等于独立 NPU 内存。minFreeMiB 是采样时系统最低可用内存。peakSkin 是机身温度采样峰值，单位 °C。maxCdspCooling 来自系统 CDSP 冷却状态。slowdownPct 比较末四分之一与首四分之一耗时，不能单凭它断言降频。
- 3 级时每次采样前额外休息 5 ms，休息不计入处理时间，带 paced 标记的结果不代表无间隔持续吞吐量。4 级暂停负载，5 级紧急终止。温度由系统管理。电量、可用内存、Java 堆预算也有独立保护。coverage.csv 区分已完成、停止和未测，runs.jsonl 保留历次尝试，失败不记为 CPU 成绩。
- 画质指标对四张参考图分别算分后平均。inverse_depth_pearson 是预测与有效逆深度的相关系数。ordering12 检查横纵相隔 12 像素且深度差超过 5% 的点对。edge_ordering_4_to_16 检查相隔 4、8、12、16 像素且深度差超过 10% 的点对，少于 50 对的场景不参与此项。后者是深度突变附近的排序指标，不能代替发丝分割真值。灰度图按单图分位数归一化，亮处近。
