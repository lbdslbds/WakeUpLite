"""Verify actual Java and Kotlin compiler outputs before publishing the APK."""
import sys
from pathlib import Path


def verify(variant, root):
    entry = {"lite": "Entry", "yuki": "YukiEntry"}[variant]
    required = {entry, "Rules", "Telemetry", "SplashAds", "VipUnlock"}
    found = set()
    for path in Path(root).rglob("dev/local/wakeuplite/*.class"):
        if path.stem.split("$", 1)[0] == "LocalDisplay":
            raise ValueError(f"Obsolete local display code in {path}")
        if path.stem not in required:
            continue
        with path.open("rb") as stream:
            header = stream.read(8)
        # Class file major version 71, minor 0. Reject preview features.
        if header != bytes.fromhex("cafebabe 0000 0047"):
            raise ValueError(f"Expected Java 27 class file, got {header.hex()} in {path}")
        found.add(path.stem)
    if required != found:
        raise ValueError(f"Missing compiler output: {sorted(required - found)}")
    print(f"PASS - {variant} Java 27 (major 71), {', '.join(sorted(found))}")


if __name__ == "__main__":
    verify(sys.argv[1], sys.argv[2])
