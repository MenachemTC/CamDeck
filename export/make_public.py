#!/usr/bin/env python3
"""
Builds the public copy of CamDeck from this private checkout.

What it does:
  * copies every tracked file except private ones (signing key, this export kit, internal notes);
  * renames the Android package and app ID from the private one to NEW_PKG
    (Kotlin package lines, imports, manifest, intent actions, adb commands, folder names);
  * points the in-app updater's default repository at the public repository;
  * removes the built-in default signing password;
  * puts the public README, AGENTS.md, NOTICE.md and build workflow from export/public/ in place;
  * refuses to finish if anything personal or secret is still in the output (see LEAK_PATTERNS).

Environment:
  SRC_DIR   private checkout (default: current directory)
  OUT_DIR   where to write the public tree (must not exist or be empty)
  NEW_PKG   new package / application ID (default: app.camdeck)
  NEW_REPO  owner/name of the public repository (used as the updater default)
  REPORT    optional path for a Markdown report of problems
"""
import os
import pathlib
import re
import shutil
import subprocess
import sys

SRC = pathlib.Path(os.environ.get("SRC_DIR", ".")).resolve()
OUT = pathlib.Path(os.environ["OUT_DIR"]).resolve()
NEW_PKG = os.environ.get("NEW_PKG", "app.camdeck").strip()
NEW_REPO = os.environ["NEW_REPO"].strip()
REPORT = os.environ.get("REPORT", "")

OLD_PKG = "com.menachem.camdeck"
OLD_PATH = OLD_PKG.replace(".", "/")
NEW_PATH = NEW_PKG.replace(".", "/")
OLD_REPO = "MenachemTC/CamDeck"

# Never copied to the public tree.
EXCLUDE_PREFIXES = ("keystore/", "export/", ".github/workflows/export-public.yml")
EXCLUDE_FILES = {"STABILIZATION-WORKPLAN.md", "AGENTS.md", "README.md"}
EXCLUDE_NAME_RE = re.compile(r"(\.jks|\.keystore|\.p12|\.jks\.b64)$|^CamDeck-.*\.md$", re.I)

# Anything matching these in the output stops the export (case-insensitive).
LEAK_PATTERNS = [
    r"menachem",
    r"merpss",
    r"onmicrosoft",
    r"techchaver",
    r"brooklyn",
    r"camdeck-kiosk",
    r"BEGIN (RSA |EC |ENCRYPTED )?PRIVATE KEY",
    # Home location defaults (coordinates and ZIP code).
    r"\b40\.6\d",
    r"-73\.9\d",
    r"zZip: String = \"\d",
]

# Text that matches a pattern above but is not personal.
ALLOWED = [
    r"menachem av",  # the Hebrew month name
]

# Plain text replacements applied to every text file, in order.
REPLACEMENTS = [
    (OLD_REPO, NEW_REPO),
    (OLD_PKG, NEW_PKG),
    (OLD_PATH, NEW_PATH),
    # No default signing password in the public build: it must come from secrets.
    ('?: "camdeck-kiosk"', '?: ""'),
    ('"com.menachem"', '"' + NEW_PKG + '"'),
    ("published tables for Brooklyn", "published tables for New York City"),
]

# Regular-expression replacements: no home location as the default for new installs.
REGEX_REPLACEMENTS = [
    (r'(val weatherPlace: String = )"[^"]*"', r'\1""'),
    (r'(val weatherLat: Double\? = )-?[0-9.]+', r'\1null'),
    (r'(val weatherLon: Double\? = )-?[0-9.]+', r'\1null'),
    (r'(val zZip: String = )"[^"]*"', r'\1""'),
    (r'(val zCityId: String = )"[^"]*"', r'\1""'),
    # Hebcal (official, works anywhere) is the public default zmanim source.
    (r'(val zSource: ZSource = )ZSource\.CHABAD', r'\1ZSource.HEBCAL'),
]

problems = []


def fail(msg):
    problems.append(msg)


def tracked_files():
    out = subprocess.run(["git", "ls-files", "-z"], cwd=SRC, capture_output=True, check=True).stdout
    return [p for p in out.decode("utf-8").split("\0") if p]


def public_path(rel):
    return rel.replace(OLD_PATH, NEW_PATH)


def is_excluded(rel):
    if rel in EXCLUDE_FILES:
        return True
    if any(rel.startswith(p) for p in EXCLUDE_PREFIXES):
        return True
    return bool(EXCLUDE_NAME_RE.search(pathlib.PurePosixPath(rel).name))


def copy_file(src_file, dst_file, transform):
    dst_file.parent.mkdir(parents=True, exist_ok=True)
    data = src_file.read_bytes()
    if transform:
        try:
            text = data.decode("utf-8")
        except UnicodeDecodeError:
            dst_file.write_bytes(data)
            return
        for a, b in REPLACEMENTS:
            text = text.replace(a, b)
        for a, b in REGEX_REPLACEMENTS:
            text = re.sub(a, b, text)
        dst_file.write_text(text, encoding="utf-8", newline="")
    else:
        dst_file.write_bytes(data)


def main():
    if OUT.exists() and any(OUT.iterdir()):
        sys.exit(f"OUT_DIR {OUT} is not empty")
    OUT.mkdir(parents=True, exist_ok=True)

    copied = 0
    for rel in tracked_files():
        if is_excluded(rel):
            continue
        src_file = SRC / rel
        if not src_file.is_file():
            continue
        copy_file(src_file, OUT / public_path(rel), transform=True)
        copied += 1

    # Public versions of the docs and the build workflow.
    overlay = SRC / "export" / "public"
    for f in overlay.rglob("*"):
        if f.is_file():
            rel = f.relative_to(overlay).as_posix()
            copy_file(f, OUT / rel, transform=False)

    # Keep signing keys out of the public repository for good.
    gi = OUT / ".gitignore"
    existing = gi.read_text(encoding="utf-8") if gi.exists() else ""
    extra = ["keystore/", "*.jks", "*.keystore", "*.p12", "*.jks.b64"]
    missing = [line for line in extra if line not in existing.splitlines()]
    if missing:
        gi.write_text(existing.rstrip("\n") + ("\n" if existing else "") + "\n".join(missing) + "\n", encoding="utf-8")

    # Sanity: the package moved and nothing of the old one is left.
    if not (OUT / "app/src/main/java" / NEW_PATH).is_dir():
        fail(f"Package folder app/src/main/java/{NEW_PATH} was not created")
    if (OUT / "app/src/main/java" / OLD_PATH).exists():
        fail(f"Old package folder app/src/main/java/{OLD_PATH} is still present")
    for bad in ("keystore",):
        if (OUT / bad).exists():
            fail(f"'{bad}/' must not be in the public tree")

    # Leak check over every text file.
    pats = [re.compile(p, re.I) for p in LEAK_PATTERNS]
    allowed = re.compile("|".join([re.escape(NEW_REPO)] + ALLOWED), re.I)
    for f in sorted(OUT.rglob("*")):
        if not f.is_file():
            continue
        rel = f.relative_to(OUT).as_posix()
        if EXCLUDE_NAME_RE.search(f.name):
            fail(f"{rel}: key or private file type in output")
            continue
        try:
            text = f.read_text(encoding="utf-8")
        except UnicodeDecodeError:
            continue
        for n, line in enumerate(text.splitlines(), 1):
            check = allowed.sub("", line)
            for p in pats:
                if p.search(check):
                    fail(f"{rel}:{n}: matches '{p.pattern}': {line.strip()[:160]}")
                    break

    print(f"Copied {copied} files into {OUT} with package {NEW_PKG}, updater default {NEW_REPO}")
    if problems:
        body = "### Public export stopped\n\nThese lines still look personal or secret:\n\n```\n" + "\n".join(problems[:200]) + "\n```\n"
        print(body)
        if REPORT:
            pathlib.Path(REPORT).write_text(body, encoding="utf-8")
        sys.exit(2)
    print("Leak check passed.")


if __name__ == "__main__":
    main()
