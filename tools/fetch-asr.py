"""Fetch pinned optional speech dependencies. Requires Python 3.9+."""
import argparse
import hashlib
import os
from pathlib import Path
from tempfile import NamedTemporaryFile
from urllib.request import urlopen

ROOT = Path(__file__).resolve().parents[1]
ENGINE = "https://github.com/k2-fsa/sherpa-onnx/releases/download/v1.12.23/"
MODEL = ("https://huggingface.co/csukuangfj/sherpa-onnx-streaming-zipformer-zh-14M-2023-02-23/"
         "resolve/204ad334e2e683fd295359930cc16fc0432a23ac/")


def fetch(path, expected, url):
    if path.is_file() and hashlib.sha256(path.read_bytes()).hexdigest() == expected:
        print("Verified", path.name)
        return
    path.parent.mkdir(parents=True, exist_ok=True)
    digest = hashlib.sha256()
    with NamedTemporaryFile(dir=path.parent, delete=False) as out:
        tmp = Path(out.name)
    try:
        print("Downloading", path.name)
        with urlopen(url, timeout=90) as stream, tmp.open("wb") as output:
            while chunk := stream.read(256 * 1024):
                digest.update(chunk)
                output.write(chunk)
        if digest.hexdigest() != expected:
            raise ValueError(f"SHA-256 mismatch for {path.name}")
        os.replace(tmp, path)
    finally:
        tmp.unlink(missing_ok=True)


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--engine-only", action="store_true", help="For the standard APK")
    args = parser.parse_args()
    for line in (ROOT / "tools/asr-sha256.txt").read_text().splitlines():
        checksum, name = line.split()
        target = ROOT / name
        if target.suffix == ".aar":
            fetch(target, checksum, ENGINE + target.name)
        elif not args.engine_only:
            fetch(target, checksum, MODEL + target.name + "?download=true")
