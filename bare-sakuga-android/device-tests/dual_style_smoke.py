#!/usr/bin/env python3
"""Smoke test exact runtime-theme artifact on disposable API 33 emulator.
ARM64 runs through the emulator's native bridge; not a ColorOS performance test.
Never run against a physical device or a pre-existing browser profile.
"""
import pathlib, re, subprocess, sys, time, xml.etree.ElementTree as ET
ROOT=pathlib.Path("device-report")
ROOT.mkdir(exist_ok=True)
PKG="org.barebrowser"
def call(*args, check=True, timeout=60):
    p=subprocess.run(args,stdout=subprocess.PIPE,stderr=subprocess.STDOUT,text=True,timeout=timeout)
    if check and p.returncode: raise RuntimeError("Command failed: "+" ".join(args)+"\n"+p.stdout[-4000:])
    return p.stdout
devices=[line.split()[0] for line in call("adb","devices").splitlines()[1:] if line.endswith("\tdevice")]
assert len(devices)==1 and devices[0].startswith("emulator-"), "Only a fresh disposable emulator is permitted"
SERIAL=devices[0]
def adb(*args,**kwargs):return call("adb","-s",SERIAL,*args,**kwargs)
def shell(*args,**kwargs):return adb("shell",*args,**kwargs)
def prop(n):return shell("getprop",n).strip()
assert prop("ro.kernel.qemu")=="1" and prop("ro.build.version.sdk")=="33", "Requires disposable Android 13 emulator"
abis=prop("ro.product.cpu.abilist")
print("API 33 ABIs:",abis,"native bridge:",prop("ro.dalvik.vm.native.bridge"),flush=True)
assert "arm64-v8a" in abis,"Emulator lacks ARM64 native bridge; no runtime verdict"
def screen(name):
    with open(ROOT/(name+".png"),"wb") as f:
        subprocess.run(["adb","-s",SERIAL,"exec-out","screencap","-p"],stdout=f,check=True,timeout=30)
def hierarchy():
    for _ in range(4):
        try:
            shell("uiautomator","dump","/sdcard/bare-sakuga-test.xml",timeout=25)
            xml=adb("exec-out","cat","/sdcard/bare-sakuga-test.xml",timeout=10)
            (ROOT/"last-ui.xml").write_text(xml)
            return list(ET.fromstring(xml).iter("node"))
        except Exception as e:
            print("UI dump retry:",str(e)[-300:],flush=True);time.sleep(1)
    raise RuntimeError("Unable to obtain stable UI hierarchy")
def norm(x):return " ".join(x.lower().split())
def tap(labels,nodes=None):
    want={norm(x) for x in labels}
    for n in nodes or hierarchy():
        if not {norm(n.get("text","")),norm(n.get("content-desc",""))}.intersection(want):continue
        bounds=list(map(int,re.findall(r"\d+",n.get("bounds",""))))
        if len(bounds)!=4:continue
        x1,y1,x2,y2=bounds
        if x2<=x1 or y2<=y1:continue
        shell("input","tap",str((x1+x2)//2),str((y1+y2)//2))
        print("Tapped",n.get("text") or n.get("content-desc"),flush=True)
        time.sleep(.9);return True
    return False
def contains(labels,nodes=None):
    want={norm(x) for x in labels}
    return any(norm(n.get("text","")) in want or norm(n.get("content-desc","")) in want for n in nodes or hierarchy())
def foreground():
    t=shell("dumpsys","activity","activities")
    return any(PKG in line for line in t.splitlines() if "mResumedActivity" in line or "topResumedActivity" in line)
def launch():
    shell("am","force-stop",PKG)
    shell("monkey","-p",PKG,"-c","android.intent.category.LAUNCHER","1")
    for _ in range(35):
        time.sleep(1)
        if shell("pidof",PKG,check=False).strip() and foreground():
            time.sleep(8)
            if shell("pidof",PKG,check=False).strip() and foreground():return
    raise RuntimeError("Browser did not sustain foreground activity")
def welcome():
    for _ in range(15):
        nodes=hierarchy()
        if contains(["More options","Menu","Customize and control Bare","App menu","Settings","Search or type URL","Search or type web address"],nodes):
            return
        if tap(["Get started","Next","Start","Continue","Done","Skip","Not now","No thanks","Later","Cancel"],nodes):
            continue
        time.sleep(1.5)
    print("Welcome flow ended at current screen",flush=True)
def settings():
    for i in range(14):
        nodes=hierarchy()
        if contains(["UI style"],nodes):return
        if tap(["Appearance","Look & feel"],nodes):continue
        if tap(["Settings"],nodes):continue
        if tap(["More options","Menu","Customize and control Bare","App menu","Open menu","More"],nodes):continue
        # Scroll only inside the settings screen, never enter unrelated browser data.
        if contains(["Privacy and security","Search engine","About Bare","Appearance"],nodes):
            shell("input","swipe","350","1500","350","450","450")
            time.sleep(.8);continue
        if tap(["Get started","Next","Start","Continue","Done","Skip","Not now","No thanks"],nodes):continue
        time.sleep(.8)
    raise RuntimeError("Could not locate real Appearance > UI style row")
def choose(label,name):
    assert tap(["UI style"]), "UI style row missing"
    assert tap([label]),"Requested style option not shown"
    time.sleep(1)
    screen(name)
    assert tap(["Done"]),"Style dialog Done missing"
    nodes=hierarchy()
    assert any(norm(label) in norm(n.get("text","")) for n in nodes), "Style summary did not update"
    assert foreground(), "Settings no longer foreground"
def assert_saved(label):
    nodes=hierarchy()
    assert any(norm(label) in norm(n.get("text","")) for n in nodes), "Persisted style summary not found"
def fatal_check():
    t=adb("logcat","-d","-v","threadtime",timeout=60)
    (ROOT/"logcat.txt").write_text(t)
    if re.search(r"FATAL EXCEPTION[^\n]*\n[^\n]*Process: org\.barebrowser(?:,|:)",t):
        raise RuntimeError("Bare process reported a fatal Java exception")
    if "Unable to install pinned appearance preference" in t:
        raise RuntimeError("Appearance native hook reported a compatibility failure")
def install(apk):
    print(adb("install","--abi","arm64-v8a",str(apk),timeout=180),flush=True)
try:
    assert PKG not in shell("pm","list","packages",PKG),"Emulator is not clean"
    # Baseline first: distinguish native bridge limitations from a modified APK regression.
    install(sys.argv[1]);launch();screen("official-baseline");print("PASS: official Bare launch",flush=True)
    adb("uninstall",PKG,timeout=60)
    adb("logcat","-c")
    install(sys.argv[2]);launch();screen("experimental-launch");welcome()
    settings();screen("appearance-initial")
    shell("settings","put","global","window_animation_scale","1")
    shell("settings","put","global","transition_animation_scale","1")
    shell("settings","put","global","animator_duration_scale","1")
    shell("dumpsys","gfxinfo",PKG,"reset",check=False)
    choose("Liquid Glass Sakuga","liquid-glass-selection")
    choose("Original Sakuga","original-selection")
    choose("Liquid Glass Sakuga","liquid-glass-final")
    (ROOT/"gfxinfo-framestats.txt").write_text(shell("dumpsys","gfxinfo",PKG,"framestats",check=False))
    launch();welcome();settings();assert_saved("Liquid Glass Sakuga")
    screen("persisted-glass")
    shell("cmd","uimode","night","yes",check=False);time.sleep(2)
    settings();choose("Original Sakuga","dark-original")
    choose("Liquid Glass Sakuga","dark-glass")
    shell("cmd","uimode","night","no",check=False);time.sleep(2)
    settings();assert_saved("Liquid Glass Sakuga");screen("light-glass")
    fatal_check()
    print("PASS: installed, launched, real UI style switching, process-restart persistence, light/dark settings on API 33 emulator.",flush=True)
    print("This does not certify ColorOS 13 hardware performance or the full Sakuga library.",flush=True)
    (ROOT/"PASS.txt").write_text("API 33 emulator with ARM64 native translation: startup, selector, persistence and day/night checks passed.\n")
finally:
    try:
        screen("last-screen")
        (ROOT/"logcat.txt").write_text(adb("logcat","-d","-v","threadtime",timeout=60,check=False))
        (ROOT/"activity.txt").write_text(shell("dumpsys","activity","activities",check=False))
    except Exception as e: print("Diagnostic capture:",e,flush=True)
