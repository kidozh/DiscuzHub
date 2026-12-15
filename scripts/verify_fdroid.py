"""Check the unsigned F-Droid APK and the resolved release classpath."""
from pathlib import Path
import re
import sys
import zipfile

apk, dependencies = map(Path, sys.argv[1:])
graph = dependencies.read_text()
if "releaseRuntimeClasspath" not in graph or " FAILED" in graph:
    raise SystemExit("Missing or unresolved F-Droid runtime classpath")
for group in ("com.google.mlkit", "com.google.firebase", "com.google.android.gms", "com.google.android.play"):
    if group + ":" in graph:
        raise SystemExit(f"Unexpected dependency: {group}")
with zipfile.ZipFile(apk) as bundle:
    dex = [name for name in bundle.namelist() if re.fullmatch(r"classes[0-9]*\.dex", name)]
    if not dex:
        raise SystemExit("Missing dex files")
    for name in dex:
        if re.search(rb"Lcom/google/(?:mlkit|firebase|android/gms|android/play)/", bundle.read(name)):
            raise SystemExit(f"Google-only code in {name}")
print(f"Verified F-Droid classpath and {len(dex)} dex files")
