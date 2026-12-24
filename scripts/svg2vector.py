#!/usr/bin/env python3
"""把 lobe-icons 单色 SVG 转成 Android VectorDrawable。
用法: python3 scripts/svg2vector.py <svg_dir> [out_drawable_dir]
依赖 lobehub/lobe-icons (@lobehub/icons-static-svg, MIT)。
"""
import os, re, sys

MAP = {
    "openai": "openai",
    "anthropic": "anthropic",
    "dashscope": "qwen",
    "deepseek": "deepseek",
    "kimi": "kimi",
    "mimo": "xiaomimimo",
    "minimax": "minimax",
    "stepfun": "stepfun",
    "siliconflow": "siliconcloud",
    "openrouter": "openrouter",
    "xai": "xai",
    "gemini": "gemini",
    "volcengine": "doubao",
    "zhipu": "zhipu",
    "tencent": "hunyuan",
    "qianfan": "baidu",
}

def convert(svg: str) -> str:
    vb = re.search(r'viewBox="([\d.\-]+)\s+([\d.\-]+)\s+([\d.\-]+)\s+([\d.\-]+)"', svg)
    if not vb:
        raise ValueError("no viewBox")
    vx, vy, vw, vh = vb.group(1), vb.group(2), vb.group(3), vb.group(4)
    paths = re.findall(r'<path\b([^>]*)/?>', svg, re.S)
    if not paths:
        raise ValueError("no path")
    out = ['<?xml version="1.0" encoding="utf-8"?>',
           '<vector xmlns:android="http://schemas.android.com/apk/res/android"',
           '    android:width="24dp"',
           '    android:height="24dp"',
           f'    android:viewportWidth="{vw}"',
           f'    android:viewportHeight="{vh}">']
    for attrs in paths:
        d = re.search(r'\bd="([^"]*)"', attrs)
        if not d:
            continue
        fr = re.search(r'fill-rule="([^"]*)"', attrs)
        line = '    <path\n        android:fillColor="#FF000000"'
        if fr and fr.group(1) == "evenodd":
            line += '\n        android:fillType="evenOdd"'
        line += f'\n        android:pathData="{d.group(1).strip()}" />'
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
