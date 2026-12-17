#!/usr/bin/env python3
"""Read GlobalQuake's classes out of its launcher, to compile the agent against them.

GlobalQuake ships as an exe4j launcher: a PE image with a plain ZIP archive appended.
Python's zipfile locates the end-of-central-directory record and allows for the prepended
bytes itself; .NET's ZipFile does not, and reports an empty archive.

    extract-classes <GlobalQuake.exe> <out-dir>

Only the classes are taken, and nothing is executed: they are reference material for javac.
"""

import os
import sys
import zipfile


def main() -> None:
    if len(sys.argv) != 3:
        raise SystemExit(__doc__)
    exe, out = sys.argv[1], sys.argv[2]
    if not os.path.isfile(exe):
        raise SystemExit("no such executable: %s" % exe)
    os.makedirs(out, exist_ok=True)
    count = 0
    with zipfile.ZipFile(exe) as archive:
        for name in archive.namelist():
            if not name.endswith(".class"):
                continue
            target = os.path.join(out, *name.split("/"))
            os.makedirs(os.path.dirname(target), exist_ok=True)
            with open(target, "wb") as handle:
                handle.write(archive.read(name))
            count += 1
    print("extracted %d classes -> %s" % (count, out))


main()
