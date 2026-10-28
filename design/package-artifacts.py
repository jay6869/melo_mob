"""Package checked source and renderer evidence without local SDK paths, caches or user data."""
from pathlib import Path
import hashlib
import json
import shutil
import xml.etree.ElementTree as ET
import zipfile

root = Path(__file__).resolve().parents[1]
artifacts = root / "artifacts"
evidence = artifacts / "liner-notes"
logs = evidence / "logs"
logs.mkdir(parents=True, exist_ok=True)
hashfile = lambda path: hashlib.sha256(path.read_bytes()).hexdigest()

results = list((root / "app/build/test-results/testDebugUnitTest").glob("TEST-*.xml"))
totals = {key: sum(int(ET.parse(file).getroot().get(key, "0")) for file in results) for key in ("tests", "failures", "errors", "skipped")}
assert totals["tests"] >= 122 and totals["failures"] == totals["errors"] == 0, totals
assert "BUILD SUCCESSFUL" in (root / ".tools/liner-android-final.log").read_text(encoding="utf-8-sig")
assert "WINDOWS_UI_PASS" in (root / ".tools/liner-windows-packaged-ui.log").read_text(encoding="utf-8-sig")
signature = (root / ".tools/liner-android-signature.log").read_text(encoding="utf-8-sig")
assert "c9aaa92fabf737fd94a1fa06960f9a97b49dafb9032a99ba927db0c43592f512" in signature

changed = []
baseline = json.loads((root / ".tools/liner-notes-protected.json").read_text(encoding="utf-8-sig"))
for entry in baseline:
    path = Path(entry["path"])
    if hashfile(path).lower() != entry["hash"].lower(): changed.append(path.relative_to(root).as_posix())
assert changed == ["app/src/main/java/app/melo/data/LibraryStore.kt"], changed
(evidence / "protected-services.json").write_text(json.dumps({"checked": len(baseline), "changed": changed, "reason": "Recent-search deletion required by the removable search chip; no schema or service algorithm changes."}, indent=2) + "\n", encoding="utf-8")

previous = artifacts / "Melo.apk"
rollback = artifacts / "Melo-0.7.0-preview.apk"
if previous.exists() and not rollback.exists(): shutil.copy2(previous, rollback)
old_source = artifacts / "Melo-source.zip"
source_rollback = artifacts / "Melo-source-0.7.zip"
if old_source.exists() and not source_rollback.exists(): shutil.copy2(old_source, source_rollback)
apk = root / "app/build/outputs/apk/preview/app-preview.apk"
shutil.copy2(apk, artifacts / "Melo.apk")
shutil.copy2(apk, artifacts / "Melo-0.8.0-preview.apk")

for name in ("liner-android-final.log", "liner-android-signature.log", "liner-windows-unit-final.log", "liner-windows-ui-final.log", "liner-windows-packaged-ui.log", "liner-windows-package.log"):
    shutil.copy2(root / ".tools" / name, logs / name)
shutil.copy2(root / "app/build/reports/lint-results-debug.html", logs / "android-lint.html")
shutil.copy2(root / "app/build/reports/lint-results-debug.txt", logs / "android-lint.txt")
with zipfile.ZipFile(artifacts / "android-test-results.zip", "w", zipfile.ZIP_DEFLATED) as target:
    for file in results: target.write(file, file.name)

files = []
fixed = ["README.md", "LICENSE", "THIRD_PARTY_NOTICES.md", "build.gradle.kts", "settings.gradle.kts", "gradle.properties", "gradlew", "gradlew.bat", ".gitignore", ".gitattributes", "app/build.gradle.kts", "app/proguard-rules.pro", "desktop/package.json", "desktop/package-lock.json", "desktop/vite.config.mjs", "desktop/README.md", "desktop-bridge/build.gradle.kts", "desktop-bridge/settings.gradle.kts"]
for name in fixed:
    if (root / name).is_file(): files.append(root / name)
for name in ["app/src", "gradle/wrapper", "desktop/ui", "desktop/src", "desktop/test", "desktop/scripts", "desktop/resources/licenses", "desktop-bridge/src", "design", "artifacts/liner-notes"]:
    for file in (root / name).rglob("*"):
        if file.is_file() and "__pycache__" not in file.parts and file.suffix != ".pyc" and file.name != "build-manifest.json": files.append(file)
for name in ("icon.png", "icon.ico", "after-pack.cjs", "runtime-lock.json"):
    if (root / "desktop/resources" / name).is_file(): files.append(root / "desktop/resources" / name)
files += [artifacts / "VALIDATION.md", artifacts / "android-test-results.zip"]
with zipfile.ZipFile(artifacts / "Melo-source.zip", "w", zipfile.ZIP_DEFLATED, compresslevel=6) as target:
    for file in sorted(set(files)): target.write(file, file.relative_to(root).as_posix())
with zipfile.ZipFile(artifacts / "Melo-source.zip") as source:
    assert source.testzip() is None
    assert "design/tokens.json" in source.namelist()
    assert not any(name.startswith((".tools/", ".git/")) or name.endswith("local.properties") for name in source.namelist())

delivered = ["Melo.apk", "Melo-0.8.0-preview.apk", "Melo-source.zip", "android-test-results.zip", "windows/Melo-0.8.0-Windows-x64.exe", "windows/Melo-0.8.0-Windows-x64.zip"]
(artifacts / "SHA256SUMS").write_text("".join(f"{hashfile(artifacts / name)}  {name}\n" for name in delivered), encoding="utf-8")
manifest = {"version": "0.8.0", "android": totals, "windowsUnitPassed": 13, "windowsPackagedUi": "passed", "androidSignature": "same development key as 0.7", "sourceFiles": len(set(files)), "sha256": {name: hashfile(artifacts / name) for name in delivered}}
(evidence / "build-manifest.json").write_text(json.dumps(manifest, indent=2) + "\n", encoding="utf-8")
print(json.dumps({"android": totals, "sourceFiles": len(set(files)), "apkBytes": apk.stat().st_size, "sourceZipBytes": (artifacts / "Melo-source.zip").stat().st_size}))
