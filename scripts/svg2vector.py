#!/usr/bin/env python3
"""把 lobe-icons 单色 SVG 转成 Android VectorDrawable。
用法: python3 scripts/svg2vector.py <svg_dir> [out_drawable_dir]
依赖 Python fonttools 和 lobehub/lobe-icons (@lobehub/icons-static-svg, MIT)。
"""
import os, sys
from xml.etree import ElementTree
from fontTools.pens.svgPathPen import SVGPathPen
from fontTools.svgLib.path import parse_path

MAP = {
    "openai": "openai",
    "anthropic": "anthropic",
    "dashscope": "bailian",
    "deepseek": "deepseek",
    "kimi": "kimi",
    "mimo": "xiaomimimo",
    "minimax": "minimax",
    "stepfun": "stepfun",
    "siliconflow": "siliconcloud",
    "openrouter": "openrouter",
    "xai": "xai",
    "gemini": "gemini",
    "volcengine": "volcengine",
    "zhipu": "zhipu",
    "tencent": "hunyuan",
    "qianfan": "baiducloud",
}

def convert(svg: str) -> str:
    root = ElementTree.fromstring(svg)
    vx, vy, vw, vh = root.attrib["viewBox"].split()
    if float(vx) or float(vy):
        raise ValueError("nonzero viewBox origin")
    paths = root.findall("{*}path")
    if not paths or any(e.tag.split("}")[-1] not in ("title", "path") for e in root):
        raise ValueError("expected a path-only icon")
    out = ['<?xml version="1.0" encoding="utf-8"?>',
           '<vector xmlns:android="http://schemas.android.com/apk/res/android"',
           '    android:width="24dp"',
           '    android:height="24dp"',
           f'    android:viewportWidth="{vw}"',
           f'    android:viewportHeight="{vh}">']
    for path in paths:
        if "transform" in path.attrib:
            raise ValueError("unsupported transform")
        # Android cannot reliably parse packed SVG arc flags such as 0 01-4.45.
        pen = SVGPathPen(None, ntos=lambda n: str(round(n, 5)))
        parse_path(path.attrib["d"], pen)
        line = '    <path\n        android:fillColor="#FF000000"'
        if path.get("fill-rule", root.get("fill-rule")) == "evenodd":
            line += '\n        android:fillType="evenOdd"'
        alpha = float(path.get("fill-opacity", "1")) * float(path.get("opacity", "1"))
        if alpha != 1:
            line += f'\n        android:fillAlpha="{alpha}"'
        line += f'\n        android:pathData="{pen.getCommands()}" />'
        out.append(line)
    out.append('</vector>')
    return "\n".join(out) + "\n"

def main():
    src = sys.argv[1]
    dst = sys.argv[2] if len(sys.argv) > 2 else os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "app/src/main/res/drawable")
    os.makedirs(dst, exist_ok=True)
    for pid, name in MAP.items():
        p = os.path.join(src, name + ".svg")
        xml = convert(open(p, encoding="utf-8").read())
        out = os.path.join(dst, f"ic_provider_{pid}.xml")
        open(out, "w", encoding="utf-8").write(xml)
        print(f"{pid} <- {name}.svg -> {out}")

if __name__ == "__main__":
    main()
