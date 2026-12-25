"""Create the store feed from the latest public GitHub release on the CI runner."""
import hashlib
import json
from pathlib import Path
import re
import subprocess
import sys

work = Path(sys.argv[1])
release = json.loads((work / "release.json").read_text())
tag = release["tag_name"]
if release["draft"] or release["prerelease"] or not re.fullmatch(r"v\d+\.\d+\.\d+", tag):
    raise ValueError("Expected a stable vX.Y.Z release")

asset, = [a for a in release["assets"] if a["name"].endswith(".apk")]
url = asset["browser_download_url"]
if not url.startswith(f"https://github.com/Vibe-Moments-Technologies/VMTIS-Android/releases/download/{tag}/"):
    raise ValueError("Unexpected APK URL")
apk = work / "store.apk"
subprocess.run(["curl", "-fsSL", "--proto", "=https", "-o", apk, url], check=True)
digest = hashlib.sha256(apk.read_bytes()).hexdigest()
if apk.stat().st_size != asset["size"] or asset.get("digest") != "sha256:" + digest:
    raise ValueError("Release asset mismatch")

badging = subprocess.check_output(["aapt", "dump", "badging", apk], text=True)
package, code, version = re.search(
    r"^package: name='([^']+)' versionCode='(\d+)' versionName='([^']+)'", badging
).groups()
if package != "ru.vibemoments.vmtis" or tag != "v" + version or int(code) <= 0 or "application-debuggable" in badging:
    raise ValueError("Wrong package, version or debuggable APK")
certs = subprocess.check_output(["apksigner", "verify", "--print-certs", apk], text=True)
signer, = re.findall(r"Signer #\d+ certificate SHA-256 digest: ([a-fA-F0-9]{64})", certs)
record = dict(name="VMT Insider Store", developerName="Vibe Moments Technologies",
              packageName=package, version=version, versionCode=int(code), channel="stable",
              minSdk=int(re.search(r"sdkVersion:'(\d+)'", badging)[1]),
              versionDate=release["published_at"], releaseNotes=(release["body"] or "")[:8000],
              downloadURL=url, size=asset["size"], sha256=digest, signingCertificateSha256=signer.lower())
feed = dict(schemaVersion=1, platform="android", name="VMT Insider Store", apps=[record])
(work / "vmtis-android.json").write_text(json.dumps(feed, indent=2, ensure_ascii=False) + "\n")
