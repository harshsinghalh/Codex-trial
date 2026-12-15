#!/usr/bin/env python3
"""Repack exactly the two modified DEXes, preserving upstream binary resources,
manifest, extension payloads, ARM64 libraries, and all other entry bytes."""
import hashlib
import pathlib
import re
import sys
import zipfile
source,dexdir,out=map(pathlib.Path,sys.argv[1:])
def signature(name):
    return name.upper() == "META-INF/MANIFEST.MF" or (
        name.upper().startswith("META-INF/") and name.upper().endswith((".SF",".RSA",".DSA",".EC")))
replacements={"classes.dex","classes2.dex"}
with zipfile.ZipFile(source) as src,zipfile.ZipFile(out,"w",allowZip64=False) as dst:
    assert set(replacements)<=set(src.namelist())
    assert len(src.namelist())==len(set(src.namelist()))
    for info in src.infolist():
        if signature(info.filename):continue
        data=(dexdir/info.filename).read_bytes() if info.filename in replacements else src.read(info)
        dst.writestr(info,data)
with zipfile.ZipFile(source) as src,zipfile.ZipFile(out) as dst:
    assert set(dst.namelist())==set(n for n in src.namelist() if not signature(n))
    for n in dst.namelist():
        if n in replacements:
            assert dst.read(n)!=src.read(n)
        else:
            assert hashlib.sha256(dst.read(n)).digest()==hashlib.sha256(src.read(n)).digest(),n
    assert dst.testzip() is None
print("PASS: all non-signature, non-DEX entries unchanged, including manifest and Chromium ARM64 libraries.")
