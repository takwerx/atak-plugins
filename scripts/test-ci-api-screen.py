#!/usr/bin/env python3
"""Tests for ci-api-screen.py (ops #1959). No emulator or APK needed: the parser
and the judge are fed small dexdump-style text.

    python3 -I scripts/test-ci-api-screen.py
"""
import importlib.util
import os
import unittest

HERE = os.path.dirname(os.path.abspath(__file__))
spec = importlib.util.spec_from_file_location("screen", os.path.join(HERE, "ci-api-screen.py"))
screen = importlib.util.module_from_spec(spec)
spec.loader.exec_module(screen)


def dump(cls, sup="Ljava/lang/Object;", methods=(), fields=(), ifaces=()):
    out = ["Class #0            -",
           "  Class descriptor  : '%s'" % cls,
           "  Superclass        : '%s'" % sup,
           "  Interfaces        -"]
    for i, f in enumerate(ifaces):
        out.append("    #%d              : '%s'" % (i, f))
    out.append("  Static fields     -")
    for n, t in fields:
        out += ["    #0              : (in %s)" % cls, "      name          : '%s'" % n,
                "      type          : '%s'" % t]
    out.append("  Virtual methods   -")
    for n, t in methods:
        out += ["    #0              : (in %s)" % cls, "      name          : '%s'" % n,
                "      type          : '%s'" % t]
    return out


def atak(*blocks):
    m = screen.Model()
    lines = []
    for b in blocks:
        lines += b
    m.load_lines(lines)
    return m


MARKER = "Lcom/atakmap/android/maps/Marker;"
BASE = "Lcom/atakmap/android/maps/Base;"


def plugin(*calls):
    """dexdump -d style lines: calls are (class, name, sig)."""
    lines = ["  Class descriptor  : 'Lcom/me/Mine;'"]
    for c, n, s in calls:
        lines.append("0010: 6e20 0100 1000 |0000: invoke-virtual {v0, v1}, %s.%s:%s // method@0001" % (c, n, s))
    own, refs = set(), set()
    screen.parse_refs(lines, own, refs)
    return own, refs


class ScreenTest(unittest.TestCase):
    old = atak(dump(MARKER, methods=[("setMarkerHitBounds", "(IIII)V"), ("getTitle", "()Ljava/lang/String;")]))

    def judge(self, new, *calls):
        own, refs = plugin(*calls)
        return screen.judge(self.old, new, "p.apk", own, refs)

    def test_removed_method_is_flagged(self):
        # the FOBS case: the method is on the old ATAK, gone on the new one
        new = atak(dump(MARKER, methods=[("getTitle", "()Ljava/lang/String;")]))
        r = self.judge(new, (MARKER, "setMarkerHitBounds", "(IIII)V"))
        self.assertEqual(len(r["missing"]), 1)
        self.assertIn("setMarkerHitBounds", r["missing"][0]["ref"])

    def test_kept_method_passes(self):
        new = atak(dump(MARKER, methods=[("setMarkerHitBounds", "(IIII)V")]))
        r = self.judge(new, (MARKER, "setMarkerHitBounds", "(IIII)V"))
        self.assertEqual(r["missing"], [])
        self.assertEqual(r["atak_refs_checked"], 1)
        self.assertEqual(r["apk"], "p.apk")

    def test_changed_signature_is_flagged(self):
        new = atak(dump(MARKER, methods=[("setMarkerHitBounds", "(II)V")]))
        r = self.judge(new, (MARKER, "setMarkerHitBounds", "(IIII)V"))
        self.assertEqual(len(r["missing"]), 1)

    def test_removed_class_is_flagged(self):
        new = atak(dump("Lcom/atakmap/Other;"))
        r = self.judge(new, (MARKER, "getTitle", "()Ljava/lang/String;"))
        self.assertEqual(r["missing"][0]["what"], "class removed")

    def test_method_moved_to_superclass_passes(self):
        new = atak(dump(MARKER, sup=BASE),
                   dump(BASE, methods=[("setMarkerHitBounds", "(IIII)V")]))
        r = self.judge(new, (MARKER, "setMarkerHitBounds", "(IIII)V"))
        self.assertEqual(r["missing"], [])

    def test_non_atak_call_is_ignored(self):
        new = atak(dump(MARKER))
        r = self.judge(new, ("Landroid/util/Log;", "d", "(Ljava/lang/String;)I"))
        self.assertEqual(r["missing"], [])
        self.assertEqual(r["atak_refs_checked"], 0)

    def test_call_that_never_resolved_on_old_atak_is_not_blamed(self):
        new = atak(dump(MARKER))
        r = self.judge(new, (MARKER, "neverExisted", "()V"))
        self.assertEqual(r["missing"], [])

    def test_plugins_own_class_is_ignored(self):
        own, refs = plugin((MARKER, "getTitle", "()Ljava/lang/String;"))
        own.add(MARKER)          # the plugin ships its own class of that name
        new = atak(dump(MARKER))
        r = screen.judge(self.old, new, "p.apk", own, refs)
        self.assertEqual(r["missing"], [])


if __name__ == "__main__":
    unittest.main()
