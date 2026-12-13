"""Check the Android identity and emit this build's Play metadata."""
from pathlib import Path
import json
import os
import re

gradle = Path("app/build.gradle").read_text()
version = re.search(r'versionName = "([^"]+)"', gradle)[1]
build = re.search(r'versionCode = (\d+)', gradle)[1]
tag = f"v{version}+{build}"
notes = Path(f"docs/releases/{version}.md").read_text().strip().splitlines()
if notes[0] != f"# Discuz Hub {version} ({build})" or (os.getenv("RELEASE_TAG") or tag) != tag:
    raise SystemExit("Version, tag and release notes must match")
body = "\n".join(notes[1:]).strip()
if not 0 < len(body) <= 500:
    raise SystemExit("Expected 1–500 characters for Google Play")
if 'applicationId = "com.kidozh.discuzhub"' not in gradle:
    raise SystemExit("Unexpected Android package")
print(json.dumps(dict(version=version, build=build, notes=body), ensure_ascii=False))
