#!/usr/bin/env python3
"""Copy exact upstream component scripts, and generate local-only demo pages."""
import argparse, hashlib, json, re, shutil, subprocess
from pathlib import Path

PIN="7528b254aad27dbb60273ad37961457139da6680"
IDS=("button","toggle","slider","checkbox","radio","input","tabs","progress",
     "rating","toast","tooltip","dropzone","command","agent-status","select","pull-refresh",
     "swipe-deck","stepper","copy","accordion","segmented","composer","otp","dialog",
     "hold-button","star-rating","notify-stack","popover","sortable","dial")
def sha(p):return hashlib.sha256(p.read_bytes()).hexdigest()
def main():
    p=argparse.ArgumentParser()
    p.add_argument("source",type=Path);p.add_argument("out",type=Path)
    args=p.parse_args();src=args.source.resolve();out=args.out.resolve()
    assert subprocess.check_output(["git","-C",str(src),"rev-parse","HEAD"],text=True).strip()==PIN
    assert not out.exists()
    out.mkdir(parents=True)
    registry=json.loads((src/"registry.json").read_text())
    items={x["name"]:x for x in registry["items"]}
    assert set(items)==set(IDS) and len(items)==30
    records=[]
    for id in IDS:
        entry=items[id]; assert [f["path"] for f in entry["files"]]==[f"{id}/{id}.js"]
        dst=out/id;dst.mkdir()
        original=src/id/(id+".js");target=dst/(id+".js")
        shutil.copyfile(original,target)
        assert sha(original)==sha(target)
        page=(src/id/"index.html").read_text()
        # The original component and all its example event wiring stay intact.
        # Restrict the example document to local assets and no external requests.
        assert page.count("</head>")==1
        assert re.findall(r'<script\s+src="([^"]+)"',page)==[id+".js"],id
        assert not re.search(r'<(?:iframe|object|embed)\b',page,re.I),id
        page=page.replace("</head>",'''<meta http-equiv="Content-Security-Policy" content="default-src 'none'; script-src 'self' file: 'unsafe-inline'; style-src 'self' file: 'unsafe-inline'; img-src 'self' file: data: blob:; font-src 'self' file: data:; connect-src 'none'; object-src 'none'; frame-src 'none'; form-action 'none'">
<link rel="stylesheet" href="../theme.css">
<script src="../theme.js"></script>
</head>''',1)
        (dst/"index.html").write_text(page)
        records.append({"name":id,"script":f"{id}/{id}.js","sha256":sha(target),"page_sha256":sha(dst/"index.html")})
    # Only overrides the material tokens, never rewrites component animation code.
    root=Path(__file__).resolve().parent
    for file in ("theme.css","theme.js"):
        shutil.copyfile(root/file,out/file)
    for name in ("LICENSE","registry.json"):
        shutil.copyfile(src/name,out/name)
    shutil.copyfile(root/"BARE-LICENSE.txt",out/"BARE-LICENSE.txt")
    (out/"manifest.json").write_text(json.dumps({"source":"https://github.com/finktheartist/sakuga-vfx",
        "commit":PIN,"components":records},indent=2)+"\n")
    print("PASS: 30 exact Sakuga scripts, 30 original interactive example pages, MIT attribution and local-only theme assets")
if __name__=="__main__":main()
