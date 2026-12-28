"""Verify the three GitHub APKs after assembleGithubRelease (Python 3.9+)."""
import json
import os
from pathlib import Path
import subprocess
import zipfile

ROOT = Path(__file__).resolve().parents[1]
OUT = ROOT / "app/build/outputs/apk/github/release"
TOOLS = Path(os.environ["ANDROID_HOME"]) / "build-tools/37.0.0"
ARCH = {"arm64": ("arm64-v8a", 102), "armv7": ("armeabi-v7a", 101), "universal": (None, 100)}
ELF = {"arm64-v8a": (2, 183), "armeabi-v7a": (1, 40), "x86": (1, 3), "x86_64": (2, 62)}


def require(condition, message):
    if not condition:
        raise SystemExit(message)


def verify():
    outputs = json.loads((OUT / "output-metadata.json").read_text())["elements"]
    expected = {f"TyumenWay-v1.4.0-{label}-release.apk" for label in ARCH}
    require({item["outputFile"] for item in outputs} == expected, "Unexpected APK names")
    require({file.name for file in OUT.glob("*.apk")} == expected, "Missing or stale APK")
    signers = set()
    for label, (abi, code) in ARCH.items():
        apk = OUT / f"TyumenWay-v1.4.0-{label}-release.apk"
        badging = subprocess.check_output([TOOLS / "aapt", "dump", "badging", apk], text=True)
        package = badging.splitlines()[0]
        require("name='io.github.dumoks.tyumenway'" in package and "versionName='1.4.0'" in package
                and f"versionCode='{code}'" in package, package)
        cert = subprocess.check_output([TOOLS / "apksigner", "verify", "--print-certs", apk], text=True)
        signers.add(next(line for line in cert.splitlines() if "certificate SHA-256 digest:" in line))
        with zipfile.ZipFile(apk) as archive:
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
            required = {"armeabi-v7a", "arm64-v8a"}
            require(set(libs) == {abi} if abi else required <= set(libs), str(libs))
            require(all("libmaplibre.so" in names for names in libs.values()), str(libs))
            print(apk, code, {cpu: len(names) for cpu, names in libs.items()})
    require(len(signers) == 1, "Different APK signing certificates")


if __name__ == "__main__":
    verify()
