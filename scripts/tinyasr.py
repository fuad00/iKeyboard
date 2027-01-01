"""Prepare pinned speech assets for Gradle, or verify the APK produced by CI."""

import argparse
import gzip
import hashlib
import os
from pathlib import Path
import shutil
import subprocess
import tempfile
from zipfile import ZipFile, ZIP_STORED

REVISION = "f485418f3326d2b9c07fa233f4f529b9678b3b40"
URL = f"https://huggingface.co/alesha-pro/TinyASR-RU-IT/resolve/{REVISION}/en-ru-uk.tzf.gz"
ARCHIVE = (33390946, "958637b6342deec87e18c991a19368440772367447c94f438f2d05c27f0515cf")
WEIGHTS = (38257705, "4edfacbfdcdc84450510b517172ef2244b6e1562eb85afbcb9e7c2ba3f05c8a8")
VAD = (2204103, "f6f4407b41e05e277e7f5cfd9b9ae957b1dfe763c6076a934734c0b448e09b31")
MODEL_PATH = "speech/tinyasr-ru-it.tzf"


def verify(stream, expected, label):
    digest = hashlib.sha256()
    size = 0
    while block := stream.read(128 * 1024):
        digest.update(block)
        size += len(block)
    if (size, digest.hexdigest()) != expected:
        raise SystemExit(f"Unexpected size or SHA-256 for {label}")
    print(f"Verified {label}, {size} bytes, SHA-256 {digest.hexdigest()}")


def prepare(output, archive, offline):
    target = output / MODEL_PATH
    target.parent.mkdir(parents=True, exist_ok=True)
    with tempfile.TemporaryDirectory(dir=output.parent) as tmp:
        if not archive:
            if offline:
                raise SystemExit("Set TINYASR_RU_IT_ARCHIVE to the pinned .tzf.gz for an offline build")
            archive = Path(tmp) / "en-ru-uk.tzf.gz"
            subprocess.run(["curl", "--fail", "--show-error", "--silent", "--location",
                            "--proto", "=https", "--retry", "3", "--connect-timeout", "30",
                            "--max-time", "300", "--output", str(archive), URL], check=True)
        with archive.open("rb") as source:
            verify(source, ARCHIVE, "alesha-pro/TinyASR-RU-IT v2")
            source.seek(0)
            raw = Path(tmp) / "weights"
            with gzip.GzipFile(fileobj=source, mode="rb") as data, raw.open("wb") as out:
                shutil.copyfileobj(data, out)
        with raw.open("rb") as data:
            verify(data, WEIGHTS, MODEL_PATH)
        os.replace(raw, target)


def check_apk(path):
    with ZipFile(path) as apk:
        for name, expected in [(MODEL_PATH, WEIGHTS), ("speech/silero_vad.onnx", VAD)]:
            entry = "assets/" + name
            if apk.namelist().count(entry) != 1 or apk.getinfo(entry).compress_type != ZIP_STORED:
                raise SystemExit(f"Expected exactly one uncompressed {entry}")
            with apk.open(entry) as stream:
                verify(stream, expected, entry)
        for abi in ("arm64-v8a", "x86_64"):
            if not apk.getinfo(f"lib/{abi}/libhcvoice.so").file_size:
                raise SystemExit(f"Missing speech runtime for {abi}")


if __name__ == "__main__":
    cli = argparse.ArgumentParser(description=__doc__)
    operation = cli.add_mutually_exclusive_group(required=True)
    operation.add_argument("--prepare", type=Path)
    operation.add_argument("--check-apk", type=Path)
    cli.add_argument("--archive", type=Path)
    cli.add_argument("--offline", action="store_true")
    args = cli.parse_args()
    if args.prepare:
        prepare(args.prepare, args.archive, args.offline)
    else:
        check_apk(args.check_apk)
