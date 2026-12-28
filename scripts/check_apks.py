"""Verify the GitHub APKs or both channels after assembleRelease (Python 3.9+)."""
import argparse
import json
import os
from pathlib import Path
import re
import subprocess
import zipfile

ROOT = Path(__file__).resolve().parents[1]
APK_DIR = ROOT / "app/build/outputs/apk"
PACKAGE = "io.github.dumoks.tyumenway"
TOOLS = Path(os.environ["ANDROID_HOME"]) / "build-tools/37.0.0"
CONFIG = (ROOT / "app/build.gradle.kts").read_text(encoding="utf-8")
VERSION = re.search(r'appVersionName = "([0-9.]+)"', CONFIG)[1]
BASE = int(re.search(r"versionCode = (\d+)", CONFIG)[1]) * 10
ARCH = {"arm64": ("arm64-v8a", BASE + 2), "armv7": ("armeabi-v7a", BASE + 1), "universal": (None, BASE)}
RELEASE_CERT = "e3bcc0b570c68f20c87589917a006529c2bea824ec4e43aed2a5297ca802144a"
ELF = {"arm64-v8a": (2, 183), "armeabi-v7a": (1, 40), "x86": (1, 3), "x86_64": (2, 62)}


def require(condition, message):
    if not condition:
        raise SystemExit(message)


def check_manifest(apk, github):
    manifest = subprocess.check_output([TOOLS / "aapt", "dump", "xmltree", apk, "AndroidManifest.xml"], encoding="utf-8")
    authorities = re.findall(r'android:authorities\([^)]*\)="([^"]+)"', manifest)
    require(all(name.startswith(PACKAGE + ".") for name in authorities), str(authorities))
    require(("android.permission.REQUEST_INSTALL_PACKAGES" in manifest) == github, f"Install permission in {apk}")
    require((PACKAGE + ".updates" in authorities) == github, f"Update authority in {apk}")
    require(("androidx.core.content.FileProvider" in manifest) == github, f"FileProvider in {apk}")


def verify(channel):
    out = APK_DIR / channel / "release"
    prefix = f"TyumenWay-v{VERSION}" + ("" if channel == "github" else "-galaxystore")
    outputs = json.loads((out / "output-metadata.json").read_text())["elements"]
    expected = {f"{prefix}-{label}-release.apk" for label in ARCH}
    require({item["outputFile"] for item in outputs} == expected, "Unexpected APK names")
    require({file.name for file in out.glob("*.apk")} == expected, "Missing or stale APK")
    signers = set()
    for label, (abi, code) in ARCH.items():
        apk = out / f"{prefix}-{label}-release.apk"
        check_manifest(apk, channel == "github")
        badging = subprocess.check_output([TOOLS / "aapt", "dump", "badging", apk], encoding="utf-8")
        package = badging.splitlines()[0]
        require(f"name='{PACKAGE}'" in package and f"versionName='{VERSION}'" in package
                and f"versionCode='{code}'" in package, package)
        cert = subprocess.check_output([TOOLS / ("apksigner.bat" if os.name == "nt" else "apksigner"), "verify", "--print-certs", apk], encoding="utf-8")
        hashes = set(re.findall(r"certificate SHA-256 digest: ([0-9a-f]+)", cert))
        require(len(hashes) == 1, f"Unexpected signers in {apk}")
        signers.update(hashes)
        with zipfile.ZipFile(apk) as archive:
            for asset in ("tyumen_places.bin", "tyumen_walk_graph.bin"):
                expected_data = (ROOT / "app/src/main/assets" / asset).read_bytes()
                require(archive.read("assets/" + asset) == expected_data, f"Incorrect {asset} in {apk}")
            libs = {}
            for name in archive.namelist():
                if not name.endswith(".so"):
                    continue
                folder, cpu, lib = name.split("/")
                with archive.open(name) as stream:
                    header = stream.read(20)
                require(folder == "lib" and header[:4] == b"\x7fELF", name)
                require((header[4], int.from_bytes(header[18:20], "little")) == ELF[cpu], name)
                libs.setdefault(cpu, set()).add(lib)
            require(set(libs) == ({abi} if abi else set(ELF)), str(libs))
            require(all("libmaplibre.so" in names for names in libs.values()), str(libs))
            print(apk, code, {cpu: len(names) for cpu, names in libs.items()})
    require(len(signers) == 1, "Different APK signing certificates")
    return signers.pop()


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--release", action="store_true", help="Require the published release certificate")
    parser.add_argument("--both", action="store_true", help="Also verify Galaxy Store APKs")
    args = parser.parse_args()
    signer = verify("github")
    if args.release:
        require(signer == RELEASE_CERT, "Unexpected release certificate")
    if args.both:
        require(signer == verify("galaxystore"), "Channel signing certificates differ")
    print(signer)
