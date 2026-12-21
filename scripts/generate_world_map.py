#!/usr/bin/env python3
"""Regenerates ``app/src/main/assets/world_map_paths.json`` from Natural Earth.

Usage::

    python scripts/generate_world_map.py ne_50m_admin_0_map_units.geojson
    python scripts/generate_world_map.py ne_50m_admin_0_map_units.geojson --verify-only
    python scripts/generate_world_map.py ne_50m_admin_0_map_units.geojson --output /tmp/world_map_paths.json

The source is the pinned Natural Earth Vector release below, which is public
domain (https://www.naturalearthdata.com/about/terms-of-use/). Download the raw
GeoJSON from ``SOURCE_URL``; the catalog codes come from
``countries_metadata.json`` and the output is sorted by code so the result is
deterministic. The input digest is verified before any transformation, so a
different snapshot cannot silently change the committed map.

Projection: plate carree (equirectangular), fitted to the world-map viewport
width and centred vertically. Rings are split at the antimeridian and simplified
with Douglas-Peucker. Every ring is kept, so holes (enclaves) are subtracted;
simplification adapts to the ring size so small territories are not collapsed.
"""

from __future__ import annotations

import argparse
import hashlib
import json
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
METADATA = ROOT / "app/src/main/assets/countries_metadata.json"
OUTPUT = ROOT / "app/src/main/assets/world_map_paths.json"

# Pinned upstream snapshot. The digest covers the raw GeoJSON file, not a ZIP
# archive, and is the reproducibility contract for the committed asset.
SOURCE_VERSION = "v5.1.2"
SOURCE_URL = (
    "https://raw.githubusercontent.com/nvkelso/natural-earth-vector/"
    f"{SOURCE_VERSION}/geojson/ne_50m_admin_0_map_units.geojson"
)
SOURCE_SHA256 = "b8d421aca6e9e08e8cdf09cc26af111cc3e0deba4fe915611d58ade71e8a4db0"


def read_verified_source(source: Path) -> bytes:
    """Reads the source once and returns it only when it matches the pinned digest."""
    data = source.read_bytes()
    digest = hashlib.sha256(data).hexdigest()
    if digest != SOURCE_SHA256:
        raise ValueError(
            f"{source.name}: unexpected SHA-256\n"
            f"  expected: {SOURCE_SHA256}\n"
            f"  actual:   {digest}",
        )
    return data


# Must match WorldMapViewport.
VIEW_WIDTH = 1008.0
VIEW_HEIGHT = 651.0
SCALE = VIEW_WIDTH / 360.0
TOP = (VIEW_HEIGHT - 180.0 * SCALE) / 2.0

# Degrees. 0.05 deg is about 0.14 px at this scale, well below one screen pixel.
TOLERANCE = 0.05

# Codes whose Natural Earth ISO field is -99 but whose identity is known.
SPECIAL_CODES = {"Kosovo": "XK"}


def project(lon: float, lat: float) -> tuple[float, float]:
    return (lon + 180.0) * SCALE, TOP + (90.0 - lat) * SCALE


def simplify(points: list[tuple[float, float]], tolerance: float) -> list[tuple[float, float]]:
    """Douglas-Peucker with an explicit stack (rings can be very long)."""
    if len(points) < 3:
        return points
    keep = [False] * len(points)
    keep[0] = keep[-1] = True
    stack = [(0, len(points) - 1)]
    while stack:
        start, end = stack.pop()
        ax, ay = points[start]
        bx, by = points[end]
        dx, dy = bx - ax, by - ay
        length = (dx * dx + dy * dy) ** 0.5
        farthest, farthest_distance = -1, tolerance
        for index in range(start + 1, end):
            px, py = points[index]
            if length == 0:
                distance = ((px - ax) ** 2 + (py - ay) ** 2) ** 0.5
            else:
                distance = abs(dy * px - dx * py + bx * ay - by * ax) / length
            if distance > farthest_distance:
                farthest, farthest_distance = index, distance
        if farthest != -1:
            keep[farthest] = True
            stack.append((start, farthest))
            stack.append((farthest, end))
    return [point for point, kept in zip(points, keep) if kept]


def split_antimeridian(ring: list[tuple[float, float]]) -> list[list[tuple[float, float]]]:
    """Splits a ring where consecutive longitudes jump across the date line.

    Each piece is shifted into [-180, 180] so it stays inside the viewport
    instead of drawing a line across the whole map.
    """
    pieces: list[list[tuple[float, float]]] = []
    current = [ring[0]]
    for point in ring[1:]:
        if abs(point[0] - current[-1][0]) > 180.0:
            pieces.append(current)
            current = [point]
        else:
            current.append(point)
    pieces.append(current)

    shifted: list[list[tuple[float, float]]] = []
    for piece in pieces:
        if len(piece) < 3:
            continue
        average = sum(point[0] for point in piece) / len(piece)
        shift = 0.0
        while average + shift > 180.0:
            shift -= 360.0
        while average + shift < -180.0:
            shift += 360.0
        shifted.append([(lon + shift, lat) for lon, lat in piece])
    return shifted


def ring_path(ring: list[tuple[float, float]]) -> str:
    xs = [point[0] for point in ring]
    ys = [point[1] for point in ring]
    diagonal = ((max(xs) - min(xs)) ** 2 + (max(ys) - min(ys)) ** 2) ** 0.5
    # A fixed tolerance collapses small islands into a line; scale it to the
    # ring so every territory keeps its shape.
    tolerance = min(TOLERANCE, diagonal / 200.0)
    simplified = simplify(ring, tolerance)
    # Fewer than three distinct vertices cannot be filled or hatched.
    if len({(round(lon, 6), round(lat, 6)) for lon, lat in simplified}) < 3:
        return ""
    commands = []
    for index, (lon, lat) in enumerate(simplified):
        x, y = project(lon, lat)
        commands.append(f"{'M' if index == 0 else 'L'}{x:.2f},{y:.2f}")
    return "".join(commands) + "Z"


def geometry_paths(geometry: dict) -> str:
    if geometry["type"] == "Polygon":
        polygons = [geometry["coordinates"]]
    elif geometry["type"] == "MultiPolygon":
        polygons = geometry["coordinates"]
    else:
        return ""
    paths = []
    for polygon in polygons:
        # Every ring, not only the exterior: holes (for example Lesotho inside
        # South Africa) must be subtracted so enclaves stay visible. GeoJSON
        # gives holes the opposite winding, which non-zero filling honours.
        for ring in polygon:
            for piece in split_antimeridian(ring):
                path = ring_path(piece)
                if path:
                    paths.append(path)
    return "".join(paths)


def feature_code(properties: dict) -> str | None:
    name = properties.get("NAME") or ""
    if name in SPECIAL_CODES:
        return SPECIAL_CODES[name]
    for key in ("ISO_A2_EH", "ISO_A2", "WB_A2"):
        value = properties.get(key)
        if value and value not in ("-99", "-1", ""):
            return value
    postal = properties.get("POSTAL")
    if postal and len(postal) == 2 and postal.isalpha():
        return postal.upper()
    return None


def parse_args(argv: list[str]) -> argparse.Namespace:
    parser = argparse.ArgumentParser(
        description="Generate world map SVG paths from the pinned Natural Earth GeoJSON.",
        epilog=(
            f"Pinned release: Natural Earth Vector {SOURCE_VERSION}\n"
            f"Download: {SOURCE_URL}\n"
            f"SHA-256: {SOURCE_SHA256}"
        ),
        formatter_class=argparse.RawDescriptionHelpFormatter,
    )
    parser.add_argument(
        "source",
        type=Path,
        help="path to the downloaded ne_50m_admin_0_map_units.geojson file",
    )
    parser.add_argument(
        "--verify-only",
        action="store_true",
        help="validate the input digest without generating output",
    )
    parser.add_argument(
        "--output",
        type=Path,
        default=OUTPUT,
        help=f"output path (default: {OUTPUT.relative_to(ROOT)})",
    )
    return parser.parse_args(argv)


def display_path(path: Path) -> str:
    """Repository-relative when possible; absolute for temporary verification output."""
    try:
        return str(path.resolve().relative_to(ROOT))
    except ValueError:
        return str(path)


def main(argv: list[str]) -> int:
    args = parse_args(argv[1:])
    source: Path = args.source
    if not source.is_file():
        print(f"error: input GeoJSON not found: {source}", file=sys.stderr)
        print(f"download it from {SOURCE_URL}", file=sys.stderr)
        return 2

    try:
        data = read_verified_source(source)
    except OSError as error:
        print(f"error: cannot read {source}: {error}", file=sys.stderr)
        return 2
    except ValueError as error:
        print(f"error: {error}", file=sys.stderr)
        return 2

    if args.verify_only:
        print(f"verified {source.name} against SHA-256 {SOURCE_SHA256}")
        return 0

    try:
        features = json.loads(data)["features"]
    except (json.JSONDecodeError, KeyError, TypeError) as error:
        print(f"error: invalid GeoJSON in {source}: {error}", file=sys.stderr)
        return 2

    metadata = json.loads(METADATA.read_text(encoding="utf-8"))
    catalog = set(metadata)

    paths: dict[str, str] = {}
    for feature in features:
        code = feature_code(feature["properties"])
        if code is None or code not in catalog:
            continue
        geometry = feature.get("geometry")
        if not geometry:
            continue
        path = geometry_paths(geometry)
        if not path:
            continue
        # Several features can share a code (for example sovereign states with
        # detached parts); concatenating keeps every part.
        paths[code] = paths.get(code, "") + path

    output: Path = args.output
    output.parent.mkdir(parents=True, exist_ok=True)
    with output.open("w", encoding="utf-8", newline="\n") as handle:
        handle.write(json.dumps(dict(sorted(paths.items())), separators=(",", ":")) + "\n")
    missing = sorted(catalog - set(paths))
    print(f"wrote {len(paths)} paths to {display_path(output)}")
    print(f"catalog entries without a path ({len(missing)}): {' '.join(missing)}")
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv))
