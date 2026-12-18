# ZipDepth stereo conversion

The Android player uses a compact version of the FP32 opset 17 export of [ZipDepth Base](https://github.com/fabiotosi92/ZipDepth/tree/91f3fd21e131641f51e8d35736d1958350180e3a) with ONNX Runtime. The model and MIT notice are under src/main/assets.

- [Export and interface](https://huggingface.co/Jens-Duttke/ZipDepth-ONNX/tree/d241f65c06318d4b85d839fa871d489a88f5929d)
- Source file `zipdepth_fp32_opset17.onnx`
- Source SHA-256 `0e95c8bf325efc5adbdf1b34b5cce1958670ca02d9a2042d511fcb253ef95d8f`
- Packaged `zipdepth.onnx` SHA-256 `487b73b63f147a7e4406cf4bd33a84d0ea403aba3b1ed740018cad01994ad9cd`
- RGB float values in [0, 1], NCHW. Larger output values indicate closer objects.

Qualcomm devices use the QNN HTP provider with FP16 and CPU graph fallback disabled. If loading or execution fails the app switches to the dynamic CPU graph at 256×256 for the rest of the process. Video starts from a measured resolution ladder and adjusts based on frame rate, playback speed and elapsed time from GL readback through filtering. Only one estimate can be in flight. Photo export uses 768×768 burst for near-square images, 896×512 balanced for landscape and 512×896 burst for portrait. The seven test inputs produced identical float maps across successful power modes of each size. For this one-shot use, mode selection considers cold session load as well as inference. The four reference depth scenes were landscape images, so portrait quality should be checked on additional native portrait scenes.

Place the original export in `.local/zipdepth_fp32_opset17.onnx`. Run `python tools/zipdepth_qnn.py` from the repository root to regenerate the packaged model and its 14 static graph patches (tested with ONNX 1.24.0, ONNX Runtime 1.32.0 and NumPy 2.5.5). Float initializers of at least 1024 bytes are stored as FP16 and cast back to float in the graph. Input and output types stay unchanged. The patches share weights with the packaged model. The exporter rewrites the stage 3 channel gating convolutions as matrix operations to avoid FP16 errors on HTP. Each reconstructed graph is checked against its SHA-256 digest before session creation.

The player uses the P95 of 30 complete depth samples to step down, with a longer recovery window before stepping up. Android thermal level 2 caps inference at 384×384 for square videos or 448×256 for widescreen and 20 samples per second. Level 3 caps it at 256×256 and 8 samples per second. Level 4 or higher suspends new estimates. A lower thermal level must persist for 30 seconds before recovery. These are depth sample limits, independent of video presentation.

See [the wireless benchmark](../tools/zipbench/README.md) for static graph verification, strict QNN testing and the difference between inference and pipeline timings.

For comparison with 11c6cd8 use the same video, screen size, strength and timestamp. Check a stationary silhouette, a moving hand, subtitles, and a hard cut. Measure time to first depth, sustained frame cadence and heat on the target headset.

## Android runtime

ARM64 builds use the bundled reduced ONNX Runtime 1.30.0 AAR. The x86_64 emulator uses the upstream AAR. The operator list in `tools/ort/ops.config` covers the dynamic and static graphs plus the CPU optimizer's FusedConv and FusedMatMul. Review it when changing models or runtime versions. The AAR includes the upstream license and third-party notices.

For a Windows rebuild, use a recursive checkout of ONNX Runtime v1.30.0, its Python build dependencies, JDK 21 or later, Ninja, CMake and Android NDK 28.2.13676358 under ANDROID_HOME. Run `python tools/ort/rebuild.py PATH_TO_CHECKOUT PATH_TO_OFFICIAL_1.30.0_AAR` at the project root. It builds the shared library and matching JNI bridge for API 35. Run DepthBudgetTest and DepthDeviceTest after rebuilding, including surfacePipeline with the fallback instrumentation argument set to true.

Performance mode is the video default. Balanced mode requests balanced HTP power at the same resolution. Both retain thermal limits and CPU fallback. Photo export chooses its own power mode.
