#!/usr/bin/env python3
"""Lists as JSON what each version of an app brought, newest first. Usage: list-releases.py android|mac <version>

A file in release-notes/ is about both apps, one in release-notes/android/ or release-notes/mac/ about that app only. It
belongs to the first version of the app that had it, which git knows because CI tags what it publishes.
"""
import json
import re
import subprocess
import sys
from pathlib import Path

# What the tags of an app's versions start with, and the commits to look at. The versions before those are in before-tags.tsv.
APPS = {"android": ("", "HEAD"), "mac": ("mac-", "5e7a6cb76366..HEAD")}

app, version = sys.argv[1:]
tag_start, commits = APPS[app]
root = Path(__file__).resolve().parent.parent
log = subprocess.run(
    ["git", "log", "--first-parent", "--diff-merges=first-parent", "--no-renames", "--name-status", "--format=%D"]
    + [f"--decorate-refs=refs/tags/{tag_start}1.*", commits],
    cwd=root, check=True, capture_output=True, text=True,
).stdout

releases = {version: []}
notes = releases[version]
for line in log.splitlines():
    if tag := re.match(rf"tag: {tag_start}(1\.\d+)", line):
        notes = releases.setdefault(tag[1], [])
    # The text comes from the file as it is now, so that it can still be corrected.
    if (added := re.match(rf"A\t(release-notes/(?:{app}/)?[^/]+\.txt)$", line)) and (root / added[1]).exists():
        notes += filter(str.strip, (root / added[1]).read_text().splitlines())
for notes in releases.values():
    if not notes:
        notes.append("Minor bug fixes")
for line in (root / "release-notes" / app / "before-tags.tsv").read_text().splitlines():
    old_version, note = line.split("\t")
    releases.setdefault(old_version, []).append(note)
print(json.dumps([{"version": version, "notes": notes} for version, notes in releases.items()], ensure_ascii=False))
