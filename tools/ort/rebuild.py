"""Rebuild the checked-in AAR on Windows from a recursive ONNX Runtime v1.30.0 checkout."""
from pathlib import Path
import os
import subprocess as sp
import sys
from zipfile import ZipFile

r = Path(sys.argv[1]).resolve()
aar = Path(sys.argv[2]).resolve()
assert (r / "VERSION_NUMBER").read_text().strip() == "1.30.0"
sdk = Path(os.environ["ANDROID_HOME"])
ndk = sdk / "ndk/28.2.13676358"
bin = ndk / "toolchains/llvm/prebuilt/windows-x86_64/bin"
l = Path(".local/ort-zipdepth").resolve()
b = l / "build/MinSizeRel"
inc = l / "headers"
inc.mkdir(parents=True, exist_ok=True)
with ZipFile(aar) as upstream:
    abi = next(n.split("/")[1] for n in upstream.namelist() if n.startswith("jni/arm64") and n.endswith("/libonnxruntime.so"))
    (l / "ort.jar").write_bytes(upstream.read("classes.jar"))
d = l / abi
d.mkdir(exist_ok=True)
os.environ["CMAKE_POLICY_VERSION_MINIMUM"] = "3.5"
sp.run([sys.executable, r / "tools/ci_build/build.py", "--build_dir", b.parent,
        "--config", "MinSizeRel", "--android", "--android_abi", abi, "--android_api", "35",
        "--android_sdk_path", sdk, "--android_ndk_path", ndk, "--cmake_generator", "Ninja",
        "--skip_tests", "--skip_submodule_sync", "--build_shared_lib", "--disable_ml_ops",
        "--include_ops_by_config", Path("tools/ort/ops.config").resolve(), "--update",
        "--cmake_extra_defines", "CMAKE_POLICY_VERSION_MINIMUM=3.5", "onnxruntime_ENABLE_LTO=OFF"], check=True)
sp.run(["cmake", "--build", b, "--target", "onnxruntime", "--parallel", "10"], check=True)
sp.run([bin / "llvm-strip.exe", "--strip-unneeded", "-o", d / "libonnxruntime.so", b / "libonnxruntime.so"], check=True)
# Stock JNI references NNAPI symbols absent in this build. Compile both from the same tag.
sp.run(['javac','--release','11','-cp',l/'ort.jar','-h',inc,'-d',l/'classes',*sorted((r/'java/src/main/java').rglob('*.java'))],check=True)
sp.run([bin/'clang.exe','--target=aarch64-linux-android35','-std=gnu11','-Os','-shared','-fPIC','-DNDEBUG','-ffunction-sections','-fdata-sections','-Wl,-z,max-page-size=16384,--gc-sections,--no-undefined,-soname,libonnxruntime4j_jni.so','-s',*[f'-I{p}' for p in [r/'include',r/'include/onnxruntime/core/session',r/'orttraining/orttraining/training_api/include',inc,b]],*sorted((r/'java/src/main/native').glob('*.c')),f'-L{d}','-lonnxruntime','-ldl','-llog','-o',d/'libonnxruntime4j_jni.so'],check=True)
sp.run([sys.executable, "tools/ort/package_aar.py", aar, r, d], check=True)
