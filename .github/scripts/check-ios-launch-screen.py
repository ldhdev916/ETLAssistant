#!/usr/bin/env python3
"""Check the iOS launch screen image (Info.plist UILaunchScreen) source assets.

iOS shows the UILaunchScreen image at its natural point size and never scales it
down. A 1024 px PNG without a scale is treated as 1x = 1024 pt and fills (and
overflows) the screen with the logo. Require 1x/2x/3x PNGs of one consistent
point size no larger than MAX_POINTS, and an existing background color set.
"""
import json
import plistlib
import struct
import sys
from pathlib import Path

MAX_POINTS = 200
SCALES = {"1x": 1, "2x": 2, "3x": 3}


def png_size(path: Path) -> tuple[int, int]:
    data = path.read_bytes()[:24]
    if data[:8] != b"\x89PNG\r\n\x1a\n" or data[12:16] != b"IHDR":
        raise ValueError(f"{path} is not a PNG")
    return struct.unpack(">II", data[16:24])


def check(app_dir: Path) -> list[str]:
    with (app_dir / "Info.plist").open("rb") as stream:
        launch = plistlib.load(stream).get("UILaunchScreen")
    if not isinstance(launch, dict):
        return ["Info.plist has no UILaunchScreen dictionary"]
    catalog = app_dir / "Assets.xcassets"
    errors = []

    color = launch.get("UIColorName")
    if color and not (catalog / f"{color}.colorset" / "Contents.json").is_file():
        errors.append(f"UIColorName {color!r} has no color set")

    name = launch.get("UIImageName")
    if not name:
        return errors
    imageset = catalog / f"{name}.imageset"
    try:
        images = json.loads((imageset / "Contents.json").read_text())["images"]
    except (OSError, KeyError, ValueError) as exc:
        return errors + [f"UIImageName {name!r}: cannot read {imageset}/Contents.json ({exc})"]

    seen = set()
    points = set()
    for image in images:
        filename = image.get("filename")
        if not filename:
            continue
        scale = image.get("scale")
        if scale not in SCALES:
            errors.append(f"{name}/{filename}: needs scale 1x/2x/3x, got {scale!r}")
            continue
        if not filename.lower().endswith(".png"):
            errors.append(f"{name}/{filename}: launch image must be a PNG")
            continue
        try:
            width, height = png_size(imageset / filename)
        except (OSError, ValueError) as exc:
            errors.append(f"{name}/{filename}: {exc}")
            continue
        factor = SCALES[scale]
        if width % factor or height % factor:
            errors.append(f"{name}/{filename}: {width}x{height} px is not a multiple of {scale}")
            continue
        pt = (width // factor, height // factor)
        if max(pt) > MAX_POINTS:
            errors.append(f"{name}/{filename}: {pt[0]}x{pt[1]} pt at {scale} is larger than {MAX_POINTS} pt")
        points.add(pt)
        seen.add(scale)
    missing = sorted(set(SCALES) - seen)
    if missing:
        errors.append(f"{name}: missing scales {', '.join(missing)}")
    if len(points) > 1:
        errors.append(f"{name}: scales disagree on point size {sorted(points)}")
    return errors


def main() -> int:
    app_dir = Path(sys.argv[1]) if len(sys.argv) > 1 else Path(__file__).resolve().parents[2] / "ios/Youngmin"
    errors = check(app_dir)
    for error in errors:
        print(f"error: {error}", file=sys.stderr)
    if not errors:
        print("launch screen image OK")
    return 1 if errors else 0


if __name__ == "__main__":
    sys.exit(main())
