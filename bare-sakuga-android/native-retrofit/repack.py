#!/usr/bin/env python3
"""Modify only pinned DEX and add the explicitly validated offline library."""
import hashlib, json, pathlib, sys, zipfile
source,dexdir,out=map(pathlib.Path,sys.argv[1:4])
assetroot=pathlib.Path(sys.argv[4]) if len(sys.argv)==5 else None
def signature(name):
    return name.upper()=="META-INF/MANIFEST.MF" or (
        name.upper().startswith("META-INF/") and name.upper().endswith((".SF",".RSA",".DSA",".EC")))
replacements={"classes.dex","classes2.dex"}
assets={}
if assetroot is not None:
    manifest=json.loads((assetroot/"manifest.json").read_text())
    assert manifest["commit"]=="7528b254aad27dbb60273ad37961457139da6680"
    assert len(manifest["components"])==30
    permitted={"manifest.json","registry.json","LICENSE","BARE-LICENSE.txt","theme.js","theme.css"}
    for c in manifest["components"]:
        name=c["name"];assert name.replace("-","").isalnum()
        assert c["script"]==f"{name}/{name}.js"
        p=assetroot/c["script"];page=assetroot/name/"index.html"
        assert hashlib.sha256(p.read_bytes()).hexdigest()==c["sha256"]
        assert hashlib.sha256(page.read_bytes()).hexdigest()==c["page_sha256"]
        permitted.update([c["script"],f"{name}/index.html"])
    actual={p.relative_to(assetroot).as_posix() for p in assetroot.rglob("*") if p.is_file()}
    assert actual==permitted
    for name in sorted(permitted):
        assets["assets/baresakuga/"+name]=(assetroot/name).read_bytes()
with zipfile.ZipFile(source) as src,zipfile.ZipFile(out,"w",allowZip64=False) as dst:
    assert replacements<=set(src.namelist())
    assert len(src.namelist())==len(set(src.namelist()))
    assert not set(assets).intersection(src.namelist())
    for info in src.infolist():
        if signature(info.filename):continue
        data=(dexdir/info.filename).read_bytes() if info.filename in replacements else src.read(info)
        dst.writestr(info,data)
    for name,data in assets.items():dst.writestr(name,data,compress_type=zipfile.ZIP_DEFLATED,compresslevel=7)
with zipfile.ZipFile(source) as src,zipfile.ZipFile(out) as dst:
    assert set(dst.namelist())=={n for n in src.namelist() if not signature(n)}|set(assets)
    for n in src.namelist():
        if signature(n):continue
        if n in replacements:assert dst.read(n)!=src.read(n)
        else:assert hashlib.sha256(dst.read(n)).digest()==hashlib.sha256(src.read(n)).digest(),n
    for n,data in assets.items():assert dst.read(n)==data,n
    assert dst.testzip() is None
print("PASS: all original non-DEX/non-signature entries unchanged; "+str(len(assets))+" validated offline Sakuga assets added")
