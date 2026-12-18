"""Chinese labels for the ZipDepth comparison charts."""
import os
from functools import lru_cache

from PIL import ImageFont


@lru_cache(maxsize=16)
def font(size):
    override = os.getenv("ZIPBENCH_FONT")
    if override:
        return ImageFont.truetype(override, size)
    # Pillow searches the system font directories when given a filename.
    for name in ("msyh.ttc", "NotoSansCJK-Regular.ttc", "NotoSansSC-Regular.otf", "PingFang.ttc"):
        try:
            return ImageFont.truetype(name, size)
        except OSError:
            continue
    raise OSError("未找到中文字体，请将 ZIPBENCH_FONT 设为可用中文字体文件的路径。")
