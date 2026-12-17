# ZipDepth stereo conversion

The Android player runs the FP32 opset 17 export of [ZipDepth Base](https://github.com/fabiotosi92/ZipDepth/tree/91f3fd21e131641f51e8d35736d1958350180e3a) with ONNX Runtime CPU. The model and MIT notice are under src/main/assets.

- [Export and interface](https://huggingface.co/Jens-Duttke/ZipDepth-ONNX/tree/d241f65c06318d4b85d839fa871d489a88f5929d)
- Source file `zipdepth_fp32_opset17.onnx` stored as `zipdepth.onnx`
- SHA-256 `0e95c8bf325efc5adbdf1b34b5cce1958670ca02d9a2042d511fcb253ef95d8f`
- RGB float values in [0, 1], NCHW, 256 by 256. Larger output values indicate closer objects.

For comparison with 11c6cd8 use the same video, screen size, strength and timestamp. Check a stationary silhouette, a moving hand, subtitles, and a hard cut. Measure time to first depth, sustained frame cadence and heat on the target headset.
