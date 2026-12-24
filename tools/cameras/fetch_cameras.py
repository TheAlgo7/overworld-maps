#!/usr/bin/env python3
"""
A country's road cameras from OpenStreetMap, as one small file the app carries and refreshes weekly:
India's, and Italy's with --speed-only.

Why a file, not Overpass on each drive (as the app did up to 0.7.1): on 16 Dec 2026 every public
Overpass server was at capacity or broken, and overpass-api.de asks automated users to stop. So
this reads Geofabrik's daily India extract (download.geofabrik.de/asia/india-latest.osm.pbf)
with pyosmium, and the app works with no signal.

What counts as a camera, per SpeedLimitBot's finding for India (github.com/chitranshjoshi99/SpeedLimitBot):
most enforcement cameras are mapped as man_made=surveillance (surveillance:zone=traffic or
surveillance:type=ALPR), not highway=speed_camera, which alone finds about a tenth of them.
  S  highway=speed_camera, or a device in an enforcement relation
  T  surveillance tagged for traffic (zone=traffic, type=ALPR, or a traffic/ANPR camera:type)
  C  surveillance with no traffic tag, kept only beside a main road (tertiary and up), since
     colonies' own CCTV on residential lanes would otherwise chime all day
With --speed-only just S, from relations that check speed or red lights: in Europe number-plate
cameras mostly guard city centres' no-entry zones (690 around Milan against 25 speed cameras).
Every camera must be within 25 m of a road; its nearest roads give the limit (the camera's own
maxspeed, else the road's), the road class (for a likely limit) and the road's axis (so a camera
on the other carriageway, or the cross street, isn't announced).

Output (CSV, one camera per line, '#' lines are comments):
  lat,lon,kind,limit,road_limit,class,axes
  limit: the camera's own maxspeed in km/h, 0 when unmapped
  road_limit: the nearest road's maxspeed, 0 when unmapped
  class: m motorway, t trunk, p primary, s secondary, r tertiary, u other
  axes: the nearest roads' bearings in degrees, ';'-separated (a one-way road gives one)

Usage: fetch_cameras.py IN.osm.pbf OUT.csv [--speed-only]        needs: pip install osmium
"""
import math
import sys
import time

import osmium

ROADS = {"motorway", "trunk", "primary", "secondary", "tertiary", "unclassified", "residential", "living_street", "service",
         "motorway_link", "trunk_link", "primary_link", "secondary_link", "tertiary_link"}
MAIN = {"motorway", "trunk", "primary", "secondary", "tertiary", "motorway_link", "trunk_link", "primary_link", "secondary_link", "tertiary_link"}
CLASS = {"motorway": "m", "motorway_link": "m", "trunk": "t", "trunk_link": "t", "primary": "p", "primary_link": "p", "secondary": "s", "secondary_link": "s", "tertiary": "r", "tertiary_link": "r"}
NEAR_M = 25.0
FINE = 500     # cells per degree for the road check (about 220 m)
COARSE = 50    # cells per degree for the quick "is this way anywhere near a camera" test (about 2.2 km)


def metres(a, b):
    kx = 111_320.0 * math.cos(math.radians((a[0] + b[0]) / 2))
    return math.hypot((b[1] - a[1]) * kx, (b[0] - a[0]) * 111_320.0)


def bearing(a, b):
    kx = math.cos(math.radians((a[0] + b[0]) / 2))
    return (math.degrees(math.atan2((b[1] - a[1]) * kx, b[0] - a[0])) + 360) % 360


def to_segment(p, a, b):
    """Metres from p to segment ab."""
    kx = 111_320.0 * math.cos(math.radians(p[0]))
    ax, ay = (a[1] - p[1]) * kx, (a[0] - p[0]) * 111_320.0
    bx, by = (b[1] - p[1]) * kx, (b[0] - p[0]) * 111_320.0
    dx, dy = bx - ax, by - ay
    t = 0.0 if dx == dy == 0 else max(0.0, min(1.0, -(ax * dx + ay * dy) / (dx * dx + dy * dy)))
    return math.hypot(ax + t * dx, ay + t * dy)


def speed(v):
    """km/h from an OSM maxspeed ('50', '50 km/h', '30 mph'); 0 when it isn't a number."""
    if not v:
        return 0
    v = v.split(";")[0].strip().lower()
    try:
        if v.endswith("mph"):
            return round(float(v[:-3]) * 1.609)
        return int(float(v.replace("km/h", "").replace("kmh", "").strip()))
    except ValueError:
        return 0


def kind_of(tags):
    if tags.get("highway") == "speed_camera":
        return "S"
    zone = tags.get("surveillance:zone", "")
    stype = tags.get("surveillance:type", "").lower()
    ctype = tags.get("camera:type", "").lower()
    if zone == "traffic" or stype in ("alpr", "anpr") or "traffic" in tags.get("surveillance", "") or ctype in ("anpr", "alpr"):
        return "T"
    return "C"


def enforcement_devices(path, speed_only):
    """Node ids of enforcement devices, with the relation's maxspeed."""
    devices = {}
    for r in osmium.FileProcessor(path, osmium.osm.RELATION).with_filter(osmium.filter.TagFilter(("type", "enforcement"))):
        if speed_only and r.tags.get("enforcement") not in ("maxspeed", "average_speed", "traffic_signals"):
            continue
        limit = speed(r.tags.get("maxspeed"))
        for m in r.members:
            if m.type == "n" and m.role in ("device", ""):
                devices[m.ref] = max(limit, devices.get(m.ref, 0))
    return devices


def cells_around(at, per_degree, reach=1):
    cy, cx = int(math.floor(at[0] * per_degree)), int(math.floor(at[1] * per_degree))
    return [(cy + dy, cx + dx) for dy in range(-reach, reach + 1) for dx in range(-reach, reach + 1)]


def build(path, speed_only):
    devices = enforcement_devices(path, speed_only)
    print(f"{len(devices)} enforcement devices", file=sys.stderr)
    cams = []
    fine = set()
    coarse = set()
    near_segments = {}   # fine cell -> [(tags, a, b)]
    started = time.time()
    # Locations of every node are kept (in C++), so ways come with coordinates. Nodes come before
    # ways in a sorted extract, so every camera is known by the time the first road arrives.
    proc = (osmium.FileProcessor(path, osmium.osm.NODE | osmium.osm.WAY)
            .with_locations(osmium.index.create_map("sparse_mem_array"))
            .with_filter(osmium.filter.KeyFilter("highway", "man_made")))
    ways = 0
    for o in proc:
        if o.is_node():
            tags = o.tags
            if o.id in devices:
                kind, own = "S", speed(tags.get("maxspeed")) or devices[o.id]
            elif tags.get("highway") == "speed_camera" or tags.get("man_made") == "surveillance":
                kind, own = kind_of(tags), speed(tags.get("maxspeed"))
                if speed_only and kind != "S":
                    continue
                if kind == "C" and tags.get("surveillance") in ("indoor", "private"):
                    continue
            else:
                continue
            at = (o.location.lat, o.location.lon)
            cams.append((at, kind, own))
            fine.update(cells_around(at, FINE))
            coarse.update(cells_around(at, COARSE))
            continue
        hw = o.tags.get("highway")
        if hw not in ROADS:
            continue
        try:
            pts = [(n.lat, n.lon) for n in o.nodes]
        except osmium.InvalidLocationError:
            pts = [(n.lat, n.lon) for n in o.nodes if n.location.valid()]
        if len(pts) < 2 or not any((int(math.floor(p[0] * COARSE)), int(math.floor(p[1] * COARSE))) in coarse for p in pts):
            continue
        ways += 1
        tags = {"highway": hw, "maxspeed": o.tags.get("maxspeed", ""), "oneway": o.tags.get("oneway", ""), "junction": o.tags.get("junction", ""), "id": o.id}
        for a, b in zip(pts, pts[1:]):
            # Every fine cell the segment crosses, sampled every ~100 m, so a long straight
            # highway segment still finds a camera in its middle.
            steps = max(1, int(metres(a, b) / 100))
            seen = set()
            for i in range(steps + 1):
                f = i / steps
                c = (int(math.floor((a[0] + (b[0] - a[0]) * f) * FINE)), int(math.floor((a[1] + (b[1] - a[1]) * f) * FINE)))
                if c in fine and c not in seen:
                    seen.add(c)
                    near_segments.setdefault(c, []).append((tags, a, b))
    print(f"{len(cams)} cameras, {ways} roads near them, {time.time() - started:.0f} s", file=sys.stderr)
    out = []
    for at, kind, own in cams:
        cy, cx = int(math.floor(at[0] * FINE)), int(math.floor(at[1] * FINE))
        near = {}
        for dy in (-1, 0, 1):
            for dx in (-1, 0, 1):
                for tags, a, b in near_segments.get((cy + dy, cx + dx), []):
                    d = to_segment(at, a, b)
                    if d <= NEAR_M:
                        key = tags["id"]
                        if key not in near or d < near[key][0]:
                            near[key] = (d, bearing(a, b), tags)
        if not near:
            continue
        ranked = sorted(near.values(), key=lambda x: x[0])
        if kind == "C" and not any(t["highway"] in MAIN for _, _, t in ranked):
            continue
        main = next((x for x in ranked if x[2]["highway"] in MAIN), ranked[0])
        road_limit = speed(main[2]["maxspeed"])
        cls = CLASS.get(main[2]["highway"], "u")
        axes = []
        for _, axis, tags in ranked[:3]:
            oneway = tags["oneway"] in ("yes", "1", "true") or tags["highway"] in ("motorway", "motorway_link") or tags["junction"] == "roundabout"
            for b in ([axis] if oneway else [axis, (axis + 180) % 360]):
                b = int(round(b)) % 360
                if all(min(abs(b - x), 360 - abs(b - x)) > 15 for x in axes):
                    axes.append(b)
        out.append((round(at[0], 6), round(at[1], 6), kind, own, road_limit, cls, ";".join(map(str, axes[:4]))))
    return out


def main():
    speed_only = "--speed-only" in sys.argv[3:]
    src, path = sys.argv[1], sys.argv[2]
    rows = sorted({(r[0], r[1]): r for r in build(src, speed_only)}.values())
    kinds = {k: sum(1 for r in rows if r[2] == k) for k in "STC"}
    with open(path, "w", encoding="utf-8", newline="\n") as f:
        f.write(f"# Overworld Maps cameras, {time.strftime('%Y-%m-%d')}, {len(rows)} cameras (S {kinds['S']}, T {kinds['T']}, C {kinds['C']})\n")
        f.write("# Data (c) OpenStreetMap contributors, ODbL 1.0, https://www.openstreetmap.org/copyright\n")
        f.write("# lat,lon,kind,limit,road_limit,class,axes\n")
        for r in rows:
            f.write(",".join(map(str, r)) + "\n")
    print(f"{len(rows)} cameras: {kinds}, {sum(1 for r in rows if r[4])} with a road limit, {sum(1 for r in rows if r[3])} with their own", file=sys.stderr)


if __name__ == "__main__":
    main()
