#!/usr/bin/env python3
"""Accessibility-only smoke test on a disposable TinyDroid device with the optimized test copy installed."""
import time
import tinydroid as device

package = 'io.openworkspace.android'
activity = package + '/' + package + '.MainActivity'

def await_text(label):
    point=device.find(label,timeout=60,package=package)
    print("PASS",label,flush=True)
    return point

def tap(label):
    x,y=await_text(label)
    device.shell("input","tap",x,y)
    time.sleep(1)

def main():
    if not __debug__ or device.shell('getprop','ro.product.model')!='Tinydroid':
        raise RuntimeError("Use a disposable TinyDroid emulator with assertions enabled")
    if not device.shell('pm','path',package).startswith('package:'):
        raise RuntimeError("Install the optimized emulator-only build first")
    start=time.monotonic()
    device.shell('am','force-stop',package)
    device.shell('am','start','-n',activity)
    # v0.11.5 explicitly disallows UI automation of non-debuggable apps.
    # Keep this separate from successful launch and manifest checks.
    time.sleep(2)
    surface=device.adb('exec-out','uiautomator','dump','/dev/tty')
    if b'not debuggable' in surface or b'automates only apps under development' in surface:
        raise SystemExit('BLOCKED: TinyDroid refuses release UI automation. Repeat on a supported test device.')
    await_text('Check workspace')
    print("Time to connection screen with ADB polling, seconds",round(time.monotonic()-start,2))
    tap('Settings')
    await_text('Appearance')
    tap('Go back')
    await_text('Check workspace')
    device.shell('input','tap',270,687)
    time.sleep(1.5)
    value='http://127.0.0.1:4999'
    device.shell('input','text',value)
    await_text(value)
    tap('Check workspace')
    await_text("Enter an HTTPS workspace address without a path, user name or password.")
    if any(n.get('text')=='Sign in with browser' for n in device.tree(package)):
        raise RuntimeError("Loopback should never pass in release")
    print('RESULT PASS')

if __name__=='__main__':
    main()
