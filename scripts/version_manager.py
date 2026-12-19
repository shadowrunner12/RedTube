#!/usr/bin/env python3
"""
RedTube Version Manager CLI
Manages VERSION_NAME and VERSION_CODE in version.properties (and keeps app/build.gradle.kts fallback synced).

Usage examples:
  python3 scripts/version_manager.py show
  python3 scripts/version_manager.py bump patch
  python3 scripts/version_manager.py bump minor
  python3 scripts/version_manager.py bump major
  python3 scripts/version_manager.py set 1.2.0
  python3 scripts/version_manager.py set 1.2.0 --code 25
  python3 scripts/version_manager.py sync --github-output
"""

from __future__ import annotations

import argparse
import os
import re
import subprocess
import sys
from pathlib import Path

ROOT_DIR = Path(__file__).resolve().parent.parent
VERSION_FILE = ROOT_DIR / "version.properties"
GRADLE_FILE = ROOT_DIR / "app" / "build.gradle.kts"
SEMVER_RE = re.compile(r"^v?(\d+)\.(\d+)\.(\d+)$")


def parse_semver(raw: str) -> tuple[int, int, int]:
    match = SEMVER_RE.match(raw.strip())
    if not match:
        raise ValueError(f"Invalid semantic version '{raw}'. Expected format: X.Y.Z (e.g. 1.1.4)")
    return int(match.group(1)), int(match.group(2)), int(match.group(3))


def read_props_text(text: str) -> dict[str, str]:
    data: dict[str, str] = {}
    for line in text.splitlines():
        stripped = line.strip()
        if not stripped or stripped.startswith("#") or "=" not in stripped:
            continue
        k, v = stripped.split("=", 1)
        data[k.strip()] = v.strip()
    return data


def read_current_version() -> tuple[str, int]:
    if VERSION_FILE.exists():
        props = read_props_text(VERSION_FILE.read_text(encoding="utf-8"))
        name = props.get("VERSION_NAME", "").lstrip("v")
        code_str = props.get("VERSION_CODE", "")
        if name and code_str.isdigit():
            parse_semver(name)
            return name, int(code_str)

    if GRADLE_FILE.exists():
        gradle_text = GRADLE_FILE.read_text(encoding="utf-8")
        code_m = re.search(r"versionCode\s*=\s*(\d+)", gradle_text)
        name_m = re.search(r'versionName\s*=\s*"([^"]+)"', gradle_text)
        if code_m and name_m:
            return name_m.group(1).lstrip("v"), int(code_m.group(1))

    raise RuntimeError("Could not read current version from version.properties or app/build.gradle.kts")


def git_existing_tags() -> set[str]:
    try:
        out = subprocess.check_output(
            ["git", "tag", "--list"],
            cwd=ROOT_DIR,
            stderr=subprocess.DEVNULL,
            text=True,
        )
        return {line.strip() for line in out.splitlines() if line.strip()}
    except Exception:
        return set()


def previous_git_version() -> tuple[str, int] | None:
    try:
        prev_text = subprocess.check_output(
            ["git", "show", "HEAD~1:version.properties"],
            cwd=ROOT_DIR,
            stderr=subprocess.DEVNULL,
            text=True,
        )
        props = read_props_text(prev_text)
        name = props.get("VERSION_NAME", "").lstrip("v")
        code_str = props.get("VERSION_CODE", "")
        if name and code_str.isdigit():
            return name, int(code_str)
    except Exception:
        return None
    return None


def write_version(version_name: str, version_code: int) -> None:
    major, minor, patch = parse_semver(version_name)
    clean_name = f"{major}.{minor}.{patch}"
    if version_code < 1:
        raise ValueError(f"VERSION_CODE must be >= 1, got {version_code}")

    VERSION_FILE.write_text(
        f"VERSION_NAME={clean_name}\nVERSION_CODE={version_code}\n",
        encoding="utf-8",
    )

    if GRADLE_FILE.exists():
        text = GRADLE_FILE.read_text(encoding="utf-8")
        text = re.sub(
            r'(val\s+appVersionCode\s*=\s*versionProps\.getProperty\("VERSION_CODE"\)\?\.trim\(\)\?\.toIntOrNull\(\)\s*\?:\s*)\d+',
            rf"\g<1>{version_code}",
            text,
        )
        text = re.sub(
            r'(val\s+appVersionName\s*=\s*versionProps\.getProperty\("VERSION_NAME"\)\?\.trim\(\)\?\.takeIf\s*\{\s*it\.isNotBlank\(\)\s*\}\s*\?:\s*)"[^"]+"',
            rf'\g<1>"{clean_name}"',
            text,
        )
        GRADLE_FILE.write_text(text, encoding="utf-8")


def emit_output(version_name: str, version_code: int, changed: bool, write_gh: bool) -> None:
    tag = f"v{version_name}"
    print(f"VERSION_NAME={version_name}")
    print(f"VERSION_CODE={version_code}")
    print(f"TAG={tag}")
    print(f"CHANGED={'true' if changed else 'false'}")
    if write_gh:
        gh_out = os.environ.get("GITHUB_OUTPUT")
        if gh_out:
            with open(gh_out, "a", encoding="utf-8") as fh:
                fh.write(f"version_name={version_name}\n")
                fh.write(f"version_code={version_code}\n")
                fh.write(f"tag={tag}\n")
                fh.write(f"changed={'true' if changed else 'false'}\n")


def next_free_version(major: int, minor: int, patch: int, bump_kind: str) -> str:
    tags = git_existing_tags()
    while True:
        cand = f"{major}.{minor}.{patch}"
        if f"v{cand}" not in tags:
            return cand
        if bump_kind == "major":
            major += 1
        elif bump_kind == "minor":
            minor += 1
        else:
            patch += 1


def main() -> int:
    parser = argparse.ArgumentParser(description="RedTube Version Manager")
    sub = parser.add_subparsers(dest="command", required=True)

    p_show = sub.add_parser("show", help="Show current version")
    p_show.add_argument("--github-output", action="store_true")

    p_bump = sub.add_parser("bump", help="Bump semantic version and increment VERSION_CODE")
    p_bump.add_argument("part", nargs="?", choices=["patch", "minor", "major"], default="patch")
    p_bump.add_argument("--github-output", action="store_true")

    p_set = sub.add_parser("set", help="Set an explicit semantic version X.Y.Z")
    p_set.add_argument("version", help="Target semantic version (e.g. 1.2.0)")
    p_set.add_argument("--code", type=int, default=None, help="Explicit Android versionCode")
    p_set.add_argument("--github-output", action="store_true")

    p_sync = sub.add_parser(
        "sync",
        help="Ensure VERSION_CODE is incremented if VERSION_NAME was manually edited without updating VERSION_CODE",
    )
    p_sync.add_argument("--github-output", action="store_true")

    args = parser.parse_args()
    cur_name, cur_code = read_current_version()

    if args.command == "show":
        emit_output(cur_name, cur_code, changed=False, write_gh=args.github_output)
        return 0

    if args.command == "bump":
        major, minor, patch = parse_semver(cur_name)
        if args.part == "major":
            major, minor, patch = major + 1, 0, 0
        elif args.part == "minor":
            major, minor, patch = major, minor + 1, 0
        else:
            major, minor, patch = major, minor, patch + 1
        new_name = next_free_version(major, minor, patch, args.part)
        new_code = cur_code + 1
        write_version(new_name, new_code)
        emit_output(new_name, new_code, changed=True, write_gh=args.github_output)
        return 0

    if args.command == "set":
        major, minor, patch = parse_semver(args.version)
        new_name = f"{major}.{minor}.{patch}"
        if args.code is not None:
            new_code = args.code
        else:
            new_code = cur_code if new_name == cur_name else cur_code + 1
        changed = (new_name != cur_name) or (new_code != cur_code)
        write_version(new_name, new_code)
        emit_output(new_name, new_code, changed=changed, write_gh=args.github_output)
        return 0

    if args.command == "sync":
        prev = previous_git_version()
        changed = False
        new_code = cur_code
        if prev is not None:
            prev_name, prev_code = prev
            if cur_name != prev_name and cur_code <= prev_code:
                new_code = prev_code + 1
                write_version(cur_name, new_code)
                changed = True
        emit_output(cur_name, new_code, changed=changed, write_gh=args.github_output)
        return 0

    return 1


if __name__ == "__main__":
    sys.exit(main())
