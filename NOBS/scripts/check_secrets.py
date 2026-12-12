#!/usr/bin/env python3
"""密钥扫描闸门。

规则：明文 API Key、私钥、Android 签名密码/keystore 一律不得进入提交。
只报告文件与行号，不打印命中的值，避免扫描日志二次泄露。

用法：
  python NOBS/scripts/check_secrets.py            # 扫描已跟踪文件
  python NOBS/scripts/check_secrets.py --staged   # 扫描暂存区（pre-commit）
  python NOBS/scripts/check_secrets.py --all      # CI / pre-push
"""

from __future__ import annotations

import argparse
import re
import subprocess
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
SELF = Path(__file__).resolve()

SKIP_EXTENSIONS = {
    ".png", ".jpg", ".jpeg", ".gif", ".webp", ".ico", ".svg", ".pdf",
    ".zip", ".7z", ".gz", ".exe", ".dll", ".pdb", ".mp4", ".mp3", ".wav",
    ".woff", ".woff2", ".ttf", ".otf", ".bin", ".pak", ".nupkg",
}
FORBIDDEN_NAMES = {
    "free_ai_key.json", "free_ai_key.txt",
    "keystore.properties", "local.properties",
}
FORBIDDEN_SUFFIXES = {".jks", ".keystore", ".p12", ".pfx"}

PLACEHOLDER_HINTS = (
    "...", "${", "$env:", "<", ">", "your", "YOUR", "example", "sample",
    "placeholder", "dummy", "fake", "redacted", "changeme", "xxxx",
)

# 单元测试里用来验证脱敏/诊断包的固定假值；它们不是可用凭据。
SAFE_TEST_VALUES = {
    "eyJhbGciOiJIUzI1NiJ9.payload.sig",
    "QUJDREVGR0hJSktMTU5PUFFSU1RVVldYWVo+/=",
    "abc123",
}

PATTERNS = [
    ("private-key", re.compile(r"-----BEGIN (?:RSA |EC |OPENSSH |DSA )?PRIVATE KEY-----")),
    ("openai-style-key", re.compile(r"\bsk-[A-Za-z0-9_-]{24,}\b")),
    # 智谱 Key 形如 <id>.<secret>，两段都足够长且只含 URL 安全字符。
    ("zhipu-style-key", re.compile(r"\b[0-9a-fA-F]{16,32}\.[A-Za-z0-9]{24,}\b")),
    ("bearer-token", re.compile(r"\bBearer\s+([A-Za-z0-9._~+/-]{32,}=*)")),
]

ASSIGN_RE = re.compile(
    r"(?i)\b(api[_-]?key|apikey|secret|token|password)\b\s*[:=]\s*[\"']([^\"'\s]{20,})[\"']"
)
ANDROID_PASSWORD_RE = re.compile(r"(?i)\b(store|key)Password\s*=\s*([^\s#]+)")


def is_placeholder(value: str) -> bool:
    if value in SAFE_TEST_VALUES:
        return True
    lowered = value.lower()
    return any(hint.lower() in lowered for hint in PLACEHOLDER_HINTS)


def run_git(args: list[str]) -> bytes:
    return subprocess.check_output(["git", *args], cwd=ROOT)


def candidate_files(staged: bool, all_files: bool, paths: list[str]) -> list[str]:
    if paths:
        return [p.replace("\\", "/") for p in paths]
    if staged and not all_files:
        raw = run_git(["diff", "--cached", "--name-only", "-z", "--diff-filter=ACMR"])
    else:
        raw = run_git(["ls-files", "-z"])
    return [p for p in raw.decode("utf-8", "replace").split("\0") if p]


def read_blob(path: str, staged: bool) -> str | None:
    if path.endswith(tuple(SKIP_EXTENSIONS)):
        return None
    try:
        if staged:
            data = subprocess.check_output(["git", "show", f":{path}"], cwd=ROOT)
        else:
            data = (ROOT / path).read_bytes()
    except (OSError, subprocess.CalledProcessError):
        return None
    if len(data) > 2 * 1024 * 1024:
        return None
    try:
        return data.decode("utf-8")
    except UnicodeDecodeError:
        return None


def scan(path: str, text: str) -> list[tuple[int, str]]:
    hits: list[tuple[int, str]] = []
    for lineno, line in enumerate(text.splitlines(), 1):
        for name, pattern in PATTERNS:
            match = pattern.search(line)
            if not match:
                continue
            value = match.group(1) if match.groups() else match.group(0)
            if is_placeholder(value):
                continue
            hits.append((lineno, name))

        match = ASSIGN_RE.search(line)
        if match and not is_placeholder(match.group(2)):
            hits.append((lineno, f"generic-{match.group(1).lower()}"))

        match = ANDROID_PASSWORD_RE.search(line)
        # Gradle 从 keystore.properties / CI secret 读密码是正确做法（值本身不在仓库里），
        # 只有直接写死的字面量才算泄露。
        if match and not is_placeholder(match.group(2)) and not _reads_secret_source(match.group(2)):
            hits.append((lineno, f"android-{match.group(1).lower()}"))
    return hits


def _reads_secret_source(value: str) -> bool:
    """判断赋值右侧是不是「从别处读取」，而不是写死的密码。"""
    lowered = value.lower()
    return (
        "keystoreprops" in lowered
        or "getproperty" in lowered
        or "system.getenv" in lowered
        or "env." in lowered
        or value.startswith("$")
    )


def main() -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument("--staged", action="store_true", help="只扫描暂存区")
    parser.add_argument("--all", action="store_true", help="扫描全部已跟踪文件（与默认相同）")
    parser.add_argument("paths", nargs="*", help="显式文件列表")
    args = parser.parse_args()

    files = candidate_files(args.staged, args.all, args.paths)
    problems: list[str] = []
    scanned = 0

    for path in files:
        if Path(path).resolve() == SELF:
            continue
        name = Path(path).name
        suffix = Path(path).suffix.lower()
        if name in FORBIDDEN_NAMES or suffix in FORBIDDEN_SUFFIXES:
            problems.append(f"{path}: 禁止提交的密钥/签名文件")
            continue

        text = read_blob(path, args.staged and not args.all)
        if text is None:
            continue
        scanned += 1
        for lineno, kind in scan(path, text):
            problems.append(f"{path}:{lineno}: {kind}")

    if problems:
        print("[FAIL] 发现疑似明文密钥/签名材料，已拒绝继续：")
        for problem in problems:
            print("  " + problem)
        print("处理：删除明文并改用 GitHub Actions Secrets；若已推送，先轮换智谱 Key，再评估是否重写历史。")
        return 1

    print(f"[OK] 密钥扫描通过：{scanned} 个文本文件，0 个命中。")
    return 0


if __name__ == "__main__":
    sys.exit(main())
