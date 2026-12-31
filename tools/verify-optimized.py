#!/usr/bin/env python3
"""Check a locally signed APK and the foreground activity on an isolated test emulator."""
import hashlib
import pathlib
import re
import subprocess
import sys
import time

def run(*argv):
    return subprocess.check_output(argv,timeout=60,stdin=subprocess.DEVNULL).decode().strip()

def shell(*args):
    return run("adb", "shell", "-n", *args)

def main():
    if not __debug__ or shell('getprop','ro.product.model')!='Tinydroid':
        raise RuntimeError('Select one disposable TinyDroid device. Enable Python assertions.')
    apk=pathlib.Path(sys.argv[1])
    pkg='io.openworkspace.android'
    full=pkg+'/'+pkg+'.MainActivity'
    short=pkg+'/.MainActivity'
    origin=hashlib.sha256(apk.read_bytes()).hexdigest()
    manifest=run('aapt2','dump','xmltree',str(apk),'--file','AndroidManifest.xml')
    assert 'package="'+pkg+'"' in manifest
    assert not re.search(r':debuggable\([^)]*\)=true',manifest)
    for setting in ('allowBackup','usesCleartextTraffic'):
        attr=re.search(fr':{setting}\([^)]*\)=(\w+)',manifest)
        assert attr and attr[1]=='false'
        print("PASS compiled manifest",setting,attr[1])
    key=re.search(r':networkSecurityConfig\([^)]*\)=@(0x\w+)',manifest)[1]
    table=run('aapt2','dump','resources',str(apk))
    name=re.search(r'resource '+key+r' xml/network\s+\(\) \(file\) (\S+)',table)[1]
    xml=run('aapt2','dump','xmltree',str(apk),'--file',name)
    print(xml)
    assert 'E: base-config' in xml and 'E: domain-config' not in xml
    assert re.findall(r'cleartextTrafficPermitted=(\w+)',xml)==['false']
    print('PASS compiled release policy refuses cleartext without a domain exception')
    path=shell('pm','path',pkg)
    assert path.startswith('package:') and '\n' not in path
    assert shell('sha256sum',path[8:]).split()[0]==origin
    print('PASS installed test copy matches',origin,flush=True)
    shell('am','force-stop',pkg)
    shell('am','start','-n',full)
    began=time.monotonic()
    deadline=began+55
    while time.monotonic()<deadline:
        acts=shell('dumpsys','activity','activities')
        wins=shell('dumpsys','window','windows')
        resumed=any('ResumedActivity:' in line and (short in line or full in line) for line in acts.splitlines())
        focused=any('mCurrentFocus=' in line and (full in line or short in line) for line in wins.splitlines())
        if resumed and focused and time.monotonic()-began>8:
            print('PASS optimized MainActivity resumed and focused after cold launch')
            print('SCOPE process and manifest only. Release UI remains unverified.')
            return
        time.sleep(1)
    raise RuntimeError('Optimized activity did not resume with focus')

if __name__=='__main__':
    main()
