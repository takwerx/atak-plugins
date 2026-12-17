#!/usr/bin/env python3
"""Make app/src/main/assets/state-outlines.json from the Census cartographic boundary
state file (cb_<year>_us_state_500k: shp + dbf, public domain).

    python3 -I tools/make-state-outlines.py SHAPEFILE_STEM OUT.json

SHAPEFILE_STEM is the path without .shp/.dbf. Pure standard library: the file is read as
bytes, never run. The lower 48 and DC only (LANDFIRE CONUS covers nothing else).

The outlines are simplified (Douglas-Peucker, TOLERANCE degrees) so the asset stays small.
A simplified line can cut a corner off, so the app asks which tiles touch a state with
the state grown by the same TOLERANCE, which makes the answer a superset of the true
one: a tile too many is a little disk, a tile too few is a hole in the offline ground.
"""
import json
import struct
import sys

TOLERANCE = 0.004  # degrees, about 440 m
MIN_RING_AREA = 0.0004  # square degrees; a speck smaller than ~4 km2 is dropped
LOWER48 = set("""AL AZ AR CA CO CT DE DC FL GA ID IL IN IA KS KY LA ME MD MA MI MN MS MO MT NE NV NH NJ NM NY
NC ND OH OK OR PA RI SC SD TN TX UT VT VA WA WV WI WY""".split())


def read_dbf(path):
    with open(path, "rb") as f:
        d = f.read()
    n, hlen, rlen = struct.unpack("<IHH", d[4:12])
    fields, off = [], 32
    while d[off] != 0x0D:
        name = d[off:off + 11].split(b"\0")[0].decode("ascii")
        fields.append((name, d[off + 16]))
        off += 32
    rows = []
    for i in range(n):
        rec = d[hlen + i * rlen: hlen + (i + 1) * rlen]
        pos, row = 1, {}
        for name, ln in fields:
            row[name] = rec[pos:pos + ln].decode("utf-8", "replace").strip()
            pos += ln
        rows.append(row)
    return rows


def read_shp(path):
    with open(path, "rb") as f:
        d = f.read()
    off, out = 100, []
    while off + 8 <= len(d):
        clen = struct.unpack(">i", d[off + 4:off + 8])[0] * 2
        rec = d[off + 8:off + 8 + clen]
        off += 8 + clen
        if struct.unpack("<i", rec[:4])[0] != 5:
            out.append([])
            continue
        nparts, npts = struct.unpack("<ii", rec[36:44])
        parts = list(struct.unpack("<%di" % nparts, rec[44:44 + 4 * nparts])) + [npts]
        pts = struct.unpack("<%dd" % (2 * npts), rec[44 + 4 * nparts:44 + 4 * nparts + 16 * npts])
        rings = []
        for a, b in zip(parts, parts[1:]):
            rings.append([(pts[2 * i], pts[2 * i + 1]) for i in range(a, b)])
        out.append(rings)
    return out


def area(ring):
    s = 0.0
    for (x1, y1), (x2, y2) in zip(ring, ring[1:] + ring[:1]):
        s += x1 * y2 - x2 * y1
    return abs(s) / 2


def dp(pts, tol):
    """Douglas-Peucker on an open polyline, iterative."""
    keep = [False] * len(pts)
    keep[0] = keep[-1] = True
    stack = [(0, len(pts) - 1)]
    while stack:
        a, b = stack.pop()
        (x1, y1), (x2, y2) = pts[a], pts[b]
        dx, dy = x2 - x1, y2 - y1
        norm = (dx * dx + dy * dy) ** 0.5
        far, fi = -1.0, -1
        for i in range(a + 1, b):
            x, y = pts[i]
            if norm == 0:
                dist = ((x - x1) ** 2 + (y - y1) ** 2) ** 0.5
            else:
                dist = abs(dy * (x - x1) - dx * (y - y1)) / norm
            if dist > far:
                far, fi = dist, i
        if far > tol:
            keep[fi] = True
            stack.append((a, fi))
            stack.append((fi, b))
    return [p for p, k in zip(pts, keep) if k]


def simplify_ring(ring):
    ring = ring[:-1] if ring[0] == ring[-1] else ring
    # Split the closed ring at its two farthest-apart points so DP has real ends.
    i0 = 0
    j = max(range(len(ring)), key=lambda k: (ring[k][0] - ring[i0][0]) ** 2 + (ring[k][1] - ring[i0][1]) ** 2)
    a = dp(ring[i0:j + 1], TOLERANCE)
    b = dp(ring[j:] + ring[:1], TOLERANCE)
    return a[:-1] + b[:-1]


def main(stem, out):
    rows = read_dbf(stem + ".dbf")
    shapes = read_shp(stem + ".shp")
    states = []
    for row, rings in zip(rows, shapes):
        code = row["STUSPS"]
        if code not in LOWER48:
            continue
        kept = []
        for ring in rings:
            if area(ring) < MIN_RING_AREA:
                continue
            s = simplify_ring(ring)
            if len(s) >= 4:
                kept.append([round(v, 4) for p in s for v in p])
        states.append({"c": code, "n": row["NAME"], "r": kept})
    states.sort(key=lambda s: s["n"])
    if len(states) != 49:
        raise SystemExit("expected 48 states and DC, got %d" % len(states))
    with open(out, "w") as f:
        json.dump({"v": 1, "tol": TOLERANCE, "states": states}, f, separators=(",", ":"))
    print("wrote %s: %d states, %d bytes" % (out, len(states), len(json.dumps(states, separators=(",", ":")))))


if __name__ == "__main__":
    if len(sys.argv) != 3:
        raise SystemExit(__doc__)
    main(sys.argv[1], sys.argv[2])
