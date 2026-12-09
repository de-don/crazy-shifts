#!/usr/bin/env python3
"""Binary compatibility check for the ONE-JAR rule.

Takes the mod jar (built on one Minecraft version) and checks that every Minecraft/Mojang member it references
(methods, fields, constructors) exists, with the same descriptor, in the game jar of another version. A missing
member is a NoSuchMethodError / NoSuchFieldError waiting to happen on that version, which a source-level build
for that version cannot show (it recompiles against the new jar).

Usage: check_binary_compat.py <mod.jar> <minecraft-merged.jar> [more game jars...]
  game jars: ~/.gradle/caches/fabric-loom/<version>/minecraft-merged.jar
Needs `javap` (JAVA_HOME or PATH). Prints one line per problem, exit code 1 if any.
"""
import os
import re
import subprocess
import sys
import zipfile

JAVAP = os.path.join(os.environ.get("JAVA_HOME", ""), "bin", "javap") if os.environ.get("JAVA_HOME") else "javap"
OURS = ("io/github/dedon/crazyshifts/",)
# Brigadier, DataFixerUpper etc. are separate libraries (not in the game jar): only the game itself is checked.
GAME = ("net/minecraft/", "com/mojang/blaze3d/")
JDK_INHERITED = {"toString", "hashCode", "equals", "getClass", "notify", "notifyAll", "wait", "clone", "finalize",
                 "run", "execute", "get", "apply", "accept", "test", "compareTo", "close", "iterator", "forEach", "size", "isEmpty"}


def run(cmd):
    return subprocess.run(cmd, capture_output=True, text=True).stdout


def mod_references(mod_jar):
    """(owner, name, descriptor, kind) for every game member the mod's classes reference."""
    refs = set()
    with zipfile.ZipFile(mod_jar) as z:
        classes = [n for n in z.namelist() if n.endswith(".class") and n.startswith(OURS)]
    out = run([JAVAP, "-c", "-p", "-cp", mod_jar] + [c[:-6].replace("/", ".") for c in classes])
    # javap -c prints:  invokevirtual #12 // Method net/minecraft/x/Y.name:(I)V   (also Field, InterfaceMethod)
    pat = re.compile(r"//\s*(Method|InterfaceMethod|Field)\s+([^\s:]+)\.([^\s:.]+):(\S+)")
    for line in out.splitlines():
        m = pat.search(line)
        if not m:
            continue
        kind, owner, name, desc = m.groups()
        owner = owner.strip('"')
        name = name.strip('"')  # constructors are printed as "<init>" in quotes
        if owner.startswith(GAME):
            refs.add((owner, name, desc, "field" if kind == "Field" else "method"))
    return refs


class GameJar:
    def __init__(self, path):
        self.path = path
        self.cache = {}

    def info(self, owner):
        """members {(name, descriptor)} and the supertypes of a game class (None if the class is missing)."""
        if owner in self.cache:
            return self.cache[owner]
        text = run([JAVAP, "-p", "-s", "-cp", self.path, owner.replace("/", ".")])
        if not text.strip() or "Error" in text.splitlines()[0]:
            self.cache[owner] = None
            return None
        members, supers = set(), []
        head = text.split("{")[0]
        for kw in ("extends", "implements"):
            m = re.search(kw + r"\s+(.+?)(?:\s+implements|\s*$)", head)
            if m:
                supers += [s.strip().split("<")[0].replace(".", "/") for s in re.split(r",\s*(?![^<]*>)", m.group(1))]
        name = None
        for line in text.splitlines():
            line = line.strip()
            m = re.match(r".*?\b([\w$<>]+)\(.*\);$", line)
            if m:
                name = m.group(1)
                continue
            m = re.match(r".*?\b([\w$]+);$", line)
            if m and not line.startswith("descriptor"):
                name = m.group(1)
                continue
            m = re.match(r"descriptor:\s*(\S+)", line)
            if m and name:
                members.add((name, m.group(1)))
        # constructors print as the class name
        self.cache[owner] = (members, supers)
        return self.cache[owner]

    def has(self, owner, name, desc, depth=0):
        if depth > 8:
            return False
        if owner.startswith(("java/", "javax/")):
            # A JDK class referenced DIRECTLY is not what changes between Minecraft versions. A JDK class reached as a
            # SUPERTYPE of a game class only vouches for the common inherited methods (never "everything").
            return depth == 0 or name in JDK_INHERITED
        info = self.info(owner)
        if info is None:
            return False
        members, supers = info
        ctor_name = owner.split("/")[-1]  # javap prints a nested class ctor as Outer$Inner(...)
        if (name, desc) in members or (name == "<init>" and (ctor_name, desc) in members):
            return True
        return any(self.has(s, name, desc, depth + 1) for s in supers if s)


def main():
    if len(sys.argv) < 3:
        print(__doc__)
        return 2
    refs = mod_references(sys.argv[1])
    print(f"{len(refs)} game members referenced by the mod")
    bad = 0
    for jar in sys.argv[2:]:
        game = GameJar(jar)
        missing = sorted(r for r in refs if not game.has(r[0], r[1], r[2]))
        label = jar.split("fabric-loom/")[-1].split("/")[0]
        print(f"[{label}] {len(missing)} missing")
        for owner, name, desc, kind in missing:
            print(f"   MISSING {kind}: {owner.replace('/', '.')}.{name} {desc}")
        bad += len(missing)
    return 1 if bad else 0


if __name__ == "__main__":
    sys.exit(main())
