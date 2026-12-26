#!/usr/bin/env python3
"""Import the verified GitHub release's four original model files and Cubism Core."""

import argparse
from hashlib import file_digest, sha256
from pathlib import Path
from zipfile import ZipFile

RELEASE_HASH = "6e147fb4fe80c1186a2a8511e162a3d8873b8bbdf390bbca0fc69c21d52b59f1"
CORE_HASH = "8741f739779b5d5210872bd3d7d99f0f1e56e6c87409e7d26d6bb4b80aa1ef47"
MODEL_DIR = "outputs/live2d-model-v4/"
VENDOR_DIR = "outputs/live2d-preview-v4/vendor/"
MODEL_FILES = (
    "dragon-working.model3.json",
    "dragon-working.moc3",
    "dragon-working.cdi3.json",
    "dragon-working.2048/texture_00.png",
)
VENDOR_FILES = {
    "Core/live2dcubismcore.min.js": "live2dcubismcore.min.js",
    "Core/LICENSE.md": "CUBISM-CORE-LICENSE.md",
    "provenance.json": "CUBISM-CORE-PROVENANCE.json",
}


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("release_zip", type=Path)
    args = parser.parse_args()
    www = Path(__file__).resolve().parents[1] / "android/assets/www"
    if not (www / "model-catalog.json").is_file():
        parser.error("Place the script in the Lingxi project's tools directory.")
    with args.release_zip.open("rb") as source:
        if file_digest(source, "sha256").hexdigest() != RELEASE_HASH:
            parser.error("SHA-256 does not match the author’s v1.0.0 portable release.")
    with ZipFile(args.release_zip) as archive:
        files = {
            www / "models/Oliya" / name: archive.read(MODEL_DIR + name)
            for name in MODEL_FILES
        }
        files.update({
            www / "vendor" / target: archive.read(VENDOR_DIR + source)
            for source, target in VENDOR_FILES.items()
        })
    if sha256(files[www / "vendor/live2dcubismcore.min.js"]).hexdigest() != CORE_HASH:
        parser.error("Cubism Core SHA-256 does not match.")
    for target, data in files.items():
        target.parent.mkdir(parents=True, exist_ok=True)
        temporary = target.with_suffix(target.suffix + ".import-tmp")
        temporary.write_bytes(data)
        temporary.replace(target)
    print(f"Imported {len(files)} verified files.")


if __name__ == "__main__":
    main()

