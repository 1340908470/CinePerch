"""Package the matching Java API, reduced ARM64 runtime and JNI bridge."""
from pathlib import Path
from zipfile import ZipFile, ZIP_DEFLATED
import argparse

parser = argparse.ArgumentParser()
parser.add_argument("aar", type=Path)
parser.add_argument("source", type=Path)
parser.add_argument("libs", type=Path)
args = parser.parse_args()
abi = args.libs.name
with ZipFile(args.aar) as upstream, ZipFile("app/libs/onnxruntime-zipdepth-1.30.0.aar", "w", ZIP_DEFLATED) as out:
    for name in upstream.namelist():
        if not name.endswith("/") and not name.startswith(("jni/", "headers/")):
            out.writestr(name, upstream.read(name))
    for name in ["libonnxruntime.so", "libonnxruntime4j_jni.so"]:
        out.writestr(f"jni/{abi}/{name}", (args.libs / name).read_bytes())
    for name in ["LICENSE", "ThirdPartyNotices.txt"]:
        out.writestr(f"assets/onnxruntime/{name}", (args.source / name).read_bytes())
