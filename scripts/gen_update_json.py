#!/usr/bin/env python3
"""
根据已构建好的 APK 生成 docs/update.json。

只在 CI 打 v* 标签时调用，本地一般不用跑。
把「读版本号、算大小、拼下载链接、写清单」收在一个脚本里，
是为了让 CI 里那段 YAML 保持简单，也方便单独测试。

用法：
    python3 scripts/gen_update_json.py app/build/outputs/apk/release/yinjue-1.0.6.apk
"""

from __future__ import annotations

import glob
import json
import os
import re
import subprocess
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent


def run(cmd: list[str]) -> str:
    return subprocess.check_output(cmd, cwd=ROOT, text=True).strip()


def find_aapt2() -> str:
    sdk = os.environ.get("ANDROID_SDK_ROOT") or os.environ.get("ANDROID_HOME") or ""
    hits = sorted(glob.glob(os.path.join(sdk, "build-tools", "*", "aapt2"))) if sdk else []
    if not hits:
        raise SystemExit("找不到 aapt2，请确认 CI 里 Android SDK 环境变量已设置")
    return hits[-1]


def build_changelog(tag: str) -> str:
    """用两个 tag 之间的提交标题当更新说明，省得每次手写。"""
    try:
        tags = run(["git", "tag", "--sort=-v:refname"]).splitlines()
        idx = tags.index(tag)
        previous = tags[idx + 1] if idx + 1 < len(tags) else None
        rev_range = f"{previous}..{tag}" if previous else tag
        lines = run(["git", "log", "--pretty=format:- %s", rev_range]).splitlines()
    except (subprocess.CalledProcessError, ValueError):
        lines = []

    lines = [line for line in lines if line and not line.startswith("- chore:")]
    return "\n".join(lines[:15]) or "常规更新"


def main() -> None:
    if len(sys.argv) != 2:
        raise SystemExit("用法: gen_update_json.py <apk路径>")

    apk = Path(sys.argv[1]).resolve()
    if not apk.is_file():
        raise SystemExit(f"APK 不存在: {apk}")

    tag = os.environ.get("GITHUB_REF_NAME", "")
    if not tag.startswith("v"):
        raise SystemExit("只能在 v* 标签下生成 update.json")

    badging = run([find_aapt2(), "dump", "badging", str(apk)])
    code_match = re.search(r"versionCode='(\d+)'", badging)
    if code_match is None:
        raise SystemExit("aapt2 没能读出 versionCode")

    repository = os.environ.get("GITHUB_REPOSITORY", "")
    if not repository:
        raise SystemExit("缺少 GITHUB_REPOSITORY 环境变量")

    # GitHub Release 在国内经常连不上，套一层 gh-proxy 加速。
    # 格式就是把完整的 GitHub 直链拼在代理地址后面：
    #   https://v4.gh-proxy.org/https://github.com/.../releases/download/.../x.apk
    # 前缀写成可配置的环境变量，以后换代理（或改回直链）不用动代码：
    #   MIRROR_PREFIX=""  → 清单里就是原始 GitHub 直链
    mirror = os.environ.get("MIRROR_PREFIX", "https://v4.gh-proxy.org/").strip()
    github_url = f"https://github.com/{repository}/releases/download/{tag}/{apk.name}"
    download_url = f"{mirror}{github_url}" if mirror else github_url

    info = {
        "versionCode": int(code_match.group(1)),
        "versionName": tag[1:],
        "url": download_url,
        "size": apk.stat().st_size,
        "changelog": build_changelog(tag),
        "force": False,
        "minVersionCode": 0,
    }

    target = ROOT / "docs" / "update.json"
    target.parent.mkdir(parents=True, exist_ok=True)
    target.write_text(
        json.dumps(info, ensure_ascii=False, indent=2) + "\n", encoding="utf-8"
    )
    print(
        f"已写入 {target.relative_to(ROOT)}: "
        f"{info['versionName']} (build {info['versionCode']}), {info['size']} 字节"
    )


if __name__ == "__main__":
    main()
