#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""生成手机端 App 图标（X 系列风格：黑色圆角方块 + 白色 OBS + 青绿 helper）。

与 scripts/gen_x_appicon.py 同一套视觉语言；输出 Android 各密度 launcher 图标。
用法：python NOBS/scripts/gen_mobile_appicon.py
"""
from __future__ import annotations

from pathlib import Path

from PIL import Image, ImageDraw, ImageFont

ROOT = Path(__file__).resolve().parents[1]
RES = ROOT / "OBS_Helper.Mobile" / "app" / "src" / "main" / "res"

BG = (11, 15, 20, 255)
TEXT = (245, 248, 250, 255)
ACCENT = (80, 220, 190, 255)

DENSITIES = {"mdpi": 48, "hdpi": 72, "xhdpi": 96, "xxhdpi": 144, "xxxhdpi": 192}


def font(size: int, bold: bool = True) -> ImageFont.FreeTypeFont:
    candidates = [
        "C:/Windows/Fonts/arialbd.ttf" if bold else "C:/Windows/Fonts/arial.ttf",
        "C:/Windows/Fonts/segoeuib.ttf" if bold else "C:/Windows/Fonts/segoeui.ttf",
    ]
    for path in candidates:
        if Path(path).exists():
            try:
                return ImageFont.truetype(path, size)
            except OSError:
                pass
    return ImageFont.load_default()


def render(size: int) -> Image.Image:
    ss = 8
    big = Image.new("RGBA", (size * ss, size * ss), (0, 0, 0, 0))
    d = ImageDraw.Draw(big)
    r = int(size * ss * 0.22)
    d.rounded_rectangle([0, 0, size * ss - 1, size * ss - 1], radius=r, fill=BG)

    # 左侧青绿弧线（与 X 系列一致）
    pad = int(size * ss * 0.16)
    d.arc([pad, pad, size * ss - pad, size * ss - pad], start=120, end=330, fill=ACCENT,
          width=max(2, int(size * ss * 0.035)))

    # OBS 大字
    f_main = font(int(size * ss * 0.34))
    text = "OBS"
    bbox = d.textbbox((0, 0), text, font=f_main)
    tw, th = bbox[2] - bbox[0], bbox[3] - bbox[1]
    d.text(((size * ss - tw) / 2 - bbox[0], size * ss * 0.30 - bbox[1]), text, font=f_main, fill=TEXT)

    # helper 小字
    f_sub = font(int(size * ss * 0.15), bold=False)
    sub = "helper"
    sbox = d.textbbox((0, 0), sub, font=f_sub)
    sw = sbox[2] - sbox[0]
    d.text(((size * ss - sw) / 2 - sbox[0], size * ss * 0.62 - sbox[1]), sub, font=f_sub, fill=ACCENT)

    return big.resize((size, size), Image.LANCZOS)


def main() -> None:
    for density, size in DENSITIES.items():
        folder = RES / f"mipmap-{density}"
        folder.mkdir(parents=True, exist_ok=True)
        render(size).save(folder / "ic_launcher.png")
        render(size).save(folder / "ic_launcher_round.png")
    out = ROOT / "PAKE" / "android" / "icon-512.png"
    out.parent.mkdir(parents=True, exist_ok=True)
    render(512).save(out)
    print("icons written to", RES, "and", out)


if __name__ == "__main__":
    main()
