#!/usr/bin/env python3
"""ci-api-screen: will a plugin build made for ATAK A still find every ATAK
method, field and class it calls on ATAK B? (ops #1959)

A tak.gov-signed 5.8 plugin LOADS on ATAK 5.9, so a "loads" check passes. The
crash comes later, the first time a feature calls an ATAK method that 5.9 removed
(FOBS 0.7: Marker.setMarkerHitBounds, NoSuchMethodError). This reads every call a
plugin APK makes into ATAK's own classes and looks each one up in the newer ATAK.

    ci-api-screen.py --old OLD_ATAK.apk --new NEW_ATAK.apk PLUGIN.apk [PLUGIN.apk ...]
    ci-api-screen.py --old OLD_ATAK.apk --new NEW_ATAK.apk --json PLUGIN.apk ...

Exit: 0 no missing ATAK call in any plugin; 1 at least one plugin calls
something the new ATAK lacks; 2 usage or tool error.

What a clean result proves: every ATAK class, method and field the plugin names
in its code exists in the new ATAK. It does NOT cover calls made by reflection
or by a string name (not in the dex references), a method whose behaviour
changed, or layout and resource changes. Those need the plugin run on the new
ATAK (scripts/ci-load-smoke.sh --cross plus the feature itself).

Method: "ATAK-owned" means a class defined in the OLD ATAK's dex and not in the
plugin's own dex. Calls to anything else (Android, Java, Kotlin, the plugin's own
code) are ignored, so a call that never resolved on the old ATAK is not blamed on
the new one. A method resolves if it is declared on the class, a superclass or an
interface up the chain, inside the ATAK dex files.
"""
import argparse
import json
import os
import re
import shutil
import subprocess
import sys
import tempfile
import zipfile

DEXDUMP = os.environ.get("DEXDUMP") or shutil.which("dexdump") or (
    os.path.expanduser("~/android-sdk-takdev/build-tools/35.0.0/dexdump"))

CLASS_RE = re.compile(r"^\s+Class descriptor\s+: '(L[^']+;)'")
SUPER_RE = re.compile(r"^\s+Superclass\s+: '(L[^']+;)'")
IFACE_RE = re.compile(r"^\s+#\d+\s+: '(L[^']+;)'$")
MEMBER_IN_RE = re.compile(r"^\s+#\d+\s+: \(in (L[^;]+;)\)")
NAME_RE = re.compile(r"^\s+name\s+: '([^']*)'")
TYPE_RE = re.compile(r"^\s+type\s+: '([^']*)'")
REF_RE = re.compile(r", (L[^;\s]+;)\.([^:\s]+):(\S+) // (method|field)@")
SECTION_RE = re.compile(r"^\s+(Static fields|Instance fields|Direct methods|Virtual methods|Interfaces)\s+-")


def extract_dex(apk, dest):
    out = []
    with zipfile.ZipFile(apk) as z:
        for n in z.namelist():
            if re.fullmatch(r"classes\d*\.dex", n):
                p = os.path.join(dest, "%s-%s" % (os.path.basename(apk), n))
                with open(p, "wb") as f:
                    f.write(z.read(n))
                out.append(p)
    if not out:
        raise SystemExit("no classes.dex in %s" % apk)
    return out


def dexdump(args):
    try:
        return subprocess.Popen([DEXDUMP] + args, stdout=subprocess.PIPE,
                                text=True, errors="replace", bufsize=1 << 20)
    except OSError as e:
        raise SystemExit("dexdump not found (%s): set DEXDUMP" % e)


class Model:
    """Class table of one ATAK: super, interfaces, methods, fields."""

    def __init__(self):
        self.sup = {}
        self.ifaces = {}
        self.members = {}   # class -> set of ("m"|"f", name, type)

    def load(self, dexes):
        for dx in dexes:
            p = dexdump([dx])
            self.load_lines(p.stdout)
            p.wait()

    def load_lines(self, lines):
        cls = None
        section = None
        name = None
        for line in lines:
            m = CLASS_RE.match(line)
            if m:
                cls = m.group(1)
                self.sup.setdefault(cls, None)
                self.ifaces.setdefault(cls, [])
                self.members.setdefault(cls, set())
                section = None
                continue
            if cls is None:
                continue
            m = SUPER_RE.match(line)
            if m:
                self.sup[cls] = m.group(1)
                continue
            m = SECTION_RE.match(line)
            if m:
                section = m.group(1)
                name = None
                continue
            if section == "Interfaces":
                m = IFACE_RE.match(line)
                if m:
                    self.ifaces[cls].append(m.group(1))
                continue
            if section is None:
                continue
            m = NAME_RE.match(line)
            if m:
                name = m.group(1)
                continue
            m = TYPE_RE.match(line)
            if m and name is not None:
                kind = "m" if section.endswith("methods") else "f"
                self.members[cls].add((kind, name, m.group(1)))
                name = None

    def has_class(self, c):
        return c in self.members

    def resolves(self, cls, kind, name, typ, _seen=None):
        """Declared on cls, a superclass or an interface (any depth), within this ATAK."""
        seen = _seen if _seen is not None else set()
        stack = [cls]
        while stack:
            c = stack.pop()
            if c in seen or c not in self.members:
                continue
            seen.add(c)
            if (kind, name, typ) in self.members[c]:
                return True
            if self.sup.get(c):
                stack.append(self.sup[c])
            stack.extend(self.ifaces.get(c, []))
        return False

    def reaches_outside(self, cls):
        """True when the chain leaves this ATAK (Android/Java supertype): a missing
        method may live there, so the result is unknown rather than missing."""
        seen = set()
        stack = [cls]
        while stack:
            c = stack.pop()
            if c in seen:
                continue
            seen.add(c)
            if c not in self.members:
                return True
            if self.sup.get(c):
                stack.append(self.sup[c])
            stack.extend(self.ifaces.get(c, []))
        return False


def parse_refs(lines, own, refs):
    for line in lines:
        m = CLASS_RE.match(line)
        if m:
            own.add(m.group(1))
            continue
        m = REF_RE.search(line)
        if m:
            kind = "m" if m.group(4) == "method" else "f"
            refs.add((m.group(1), kind, m.group(2), m.group(3)))


def plugin_refs(apk, work):
    """(own classes, set of (class, kind, name, type)) the plugin's code references."""
    dexes = extract_dex(apk, work)
    own = set()
    refs = set()
    for dx in dexes:
        p = dexdump(["-d", dx])
        parse_refs(p.stdout, own, refs)
        p.wait()
    return own, refs


def pretty(cls, kind, name, typ):
    c = cls[1:-1].replace("/", ".")
    return "%s.%s%s" % (c, name, typ if kind == "m" else " (field %s)" % typ)


def screen(old, new, apk, work):
    own, refs = plugin_refs(apk, work)
    return judge(old, new, os.path.basename(apk), own, refs)


def judge(old, new, label, own, refs):
    missing = []
    checked = 0
    for cls, kind, name, typ in sorted(refs):
        if cls in own:
            continue
        if not old.has_class(cls):
            continue                      # not an ATAK class (Android, Java, Kotlin, ...)
        if not old.resolves(cls, kind, name, typ):
            continue                      # never resolved on the old ATAK: not ours to blame
        checked += 1
        if not new.has_class(cls):
            missing.append({"what": "class removed", "ref": pretty(cls, kind, name, typ)})
        elif not new.resolves(cls, kind, name, typ):
            # same method with a different signature or a gone method; a chain that
            # leaves ATAK (an Android supertype) could still supply it
            note = "method or field gone"
            if new.reaches_outside(cls):
                note += " (chain leaves ATAK: check by hand)"
            missing.append({"what": note, "ref": pretty(cls, kind, name, typ)})
    return {"apk": label, "atak_refs_checked": checked, "missing": missing}


def main():
    ap = argparse.ArgumentParser(description=__doc__.split("\n")[0])
    ap.add_argument("--old", required=True, help="ATAK APK the plugins were built for")
    ap.add_argument("--new", required=True, help="ATAK APK to check them against")
    ap.add_argument("--json", action="store_true")
    ap.add_argument("plugins", nargs="+")
    a = ap.parse_args()
    for f in [a.old, a.new] + a.plugins:
        if not os.path.isfile(f):
            print("not a file: %s" % f, file=sys.stderr)
            return 2
    work = tempfile.mkdtemp(prefix="apiscreen-")
    try:
        old, new = Model(), Model()
        old.load(extract_dex(a.old, work))
        new.load(extract_dex(a.new, work))
        if len(old.members) < 1000 or len(new.members) < 1000:
            print("ATAK class table looks empty (old %d, new %d): dexdump failed?"
                  % (len(old.members), len(new.members)), file=sys.stderr)
            return 2
        results = [screen(old, new, p, work) for p in a.plugins]
    finally:
        shutil.rmtree(work, ignore_errors=True)
    bad = [r for r in results if r["missing"]]
    if a.json:
        print(json.dumps(results, indent=1))
    else:
        for r in results:
            if r["missing"]:
                print("FAIL %s: %d ATAK call(s) the new ATAK lacks (of %d checked)"
                      % (r["apk"], len(r["missing"]), r["atak_refs_checked"]))
                for m in r["missing"][:20]:
                    print("    %s: %s" % (m["what"], m["ref"]))
            else:
                print("ok   %s: all %d ATAK calls exist on the new ATAK"
                      % (r["apk"], r["atak_refs_checked"]))
    return 1 if bad else 0


if __name__ == "__main__":
    sys.exit(main())
