#!/usr/bin/env python3
"""Exercise a single debug APK on a disposable Tinydroid device over ADB."""
import os, pathlib, re, subprocess, sys, time, xml.etree.ElementTree as XML
PKG = 'io.openworkspace.android.debug'
ACT = PKG + '/io.openworkspace.android.MainActivity'
OUT = pathlib.Path(sys.argv[2] if len(sys.argv)>2 else 'device-artifacts')
OUT.mkdir(exist_ok=True, parents=True)
def adb(*args):
    return subprocess.check_output(['adb',*map(str,args)], timeout=55, stdin=subprocess.DEVNULL)
def shell(*args):
    return adb('shell','-n',*args).decode(errors='replace').strip()
def tree(package=PKG):
    raw=adb('exec-out','uiautomator','dump','/dev/tty')
    if b'<hierarchy' not in raw: return []
    root=XML.fromstring(raw[raw.index(b'<hierarchy'):].split(b'</hierarchy>')[0]+b'</hierarchy>')
    return [n for n in root.iter('node') if n.get('package')==package]
def find(label,timeout=45,package=PKG):
    deadline=time.monotonic()+timeout
    while time.monotonic()<deadline:
        nodes = tree(package)
        # Headings and app tiles may have the same label as the navigation bar.
        if package == PKG and label in ('Home','Drive','Tasks','Chat','Apps'):
            nodes.reverse()
        for n in nodes:
            if label in (n.get('text'),n.get('content-desc')):
                b=list(map(int,re.findall(r'-?[0-9]+',n.get('bounds'))))
                if len(b)==4 and b[2]>b[0] and b[3]>b[1]:
                    return ((b[0]+b[2])//2,(b[1]+b[3])//2)
        time.sleep(.3)
    raise AssertionError('No visible '+label)
def check(label):
    find(label)
    print('PASS',label,flush=True)
def hit(label):
    x,y=find(label)
    shell('input','tap',x,y)
    time.sleep(.85)
def snap(name):
    data=adb('exec-out','screencap','-p')
    assert data.startswith(b'\x89PNG') and len(data)>1000
    (OUT/(name+'.png')).write_bytes(data)
def memory(stage):
    out=shell('dumpsys','meminfo')
    (OUT/(stage+'-memory.txt')).write_text(out)
def cold():
    shell('am','force-stop',PKG)
    started=time.monotonic()
    shell('am','start','-n',ACT)
    return started
def offline():
    adb('reverse','--remove','tcp:4999')
def online():
    adb('reverse','tcp:4999','tcp:4999')
def rotate(n):
    shell('rotate',n)
    time.sleep(1.2)
def baseline():
    hit('Cancel sign-in')
    check('Sign in with browser')
    hit('Use another address')
    check('Check workspace')
    memory('before')
    try:
        offline()
        hit('Check workspace')
        check('Couldn’t reach the workspace. Check your connection and try again.')
        snap('offline')
    finally:
        online()
    hit('Check workspace')
    check('Workspace found')
    snap('restored')
def settings():
    memory('before')
    for cycle in range(10):
        hit('Settings')
        check('Appearance')
        hit(['Pitch Black','Light Sky','Midnight Aurora'][cycle%3])
        if cycle in (0,1,2): snap('theme-'+str(cycle))
        if cycle in (2,6):
            rotate(1)
            check('Appearance')
            snap('landscape-'+str(cycle))
            rotate(0)
        hit('Go back')
        check('Open Workspace')
        print('PASS round trip', cycle+1, flush=True)
    memory('after')
def start():
    t=cold()
    check('Check workspace')
    print('Cold launch to content incl ADB polling, wall seconds',round(time.monotonic()-t,2),flush=True)
    snap('launch')
    hit('Settings')
    hit('Midnight Aurora')
    hit('Go back')
    check('Check workspace')
    shell('input','tap',270,687)
    time.sleep(1.35)
    shell('input','text','http://127.0.0.1:4999')
    check('http://127.0.0.1:4999')
    hit('Check workspace')
    check('Workspace found')
    snap('discovery')
    hit('Sign in with browser')
    check('Finish signing in')
    snap('browser')
    authenticated=time.monotonic()
    find('Your workspace',90)
    print('PASS signed home after fixture handoff, elapsed seconds',round(time.monotonic()-authenticated,2),flush=True)
    check('Live')
    snap('authenticated')
def signed():
    check('Your workspace')
    snap('home')
    hit('Drive')
    check('Design reviews')
    snap('drive')
    hit('Design reviews')
    check('Field report')
    snap('folder')
    tasks()
    chat()
def tasks():
    hit('Tasks')
    check('Review launch notes')
    snap('tasks')
    taskloop()
def taskloop():
    for i in range(int(os.getenv('FIRST_TASK','1'))-1,6):
        title='TinyReview'+str(i+1)
        hit('Add task')
        check('Task title')
        hit('Task title')
        time.sleep(.7)
        shell('input','text',title)
        check(title)
        if i==0:
            rotate(1)
            check(title)
            snap('rotation')
            rotate(0)
            check(title)
        if i==1: snap('task-entry')
        hit('Create')
        check('Task created.')
        check(title)
        if i==0: snap('created')
def chat():
    hit('Chat')
    hit('Design studio')
    check('Write a message')
    snap('chat')
    hit('Write a message')
    hit('Message')
    time.sleep(1.0)
    shell('input','text','DraftOnAndroid')
    check('DraftOnAndroid')
    hit('Keep draft on device')
    check('Draft saved on this device.')
    hit('Write a message')
    check('DraftOnAndroid')
    snap('draft')
    hit('Discard draft')
    check('Draft discarded.')
    memory('signed')
def feed():
    hit('Drive')
    check('Design reviews')
    snap('before-update')
    fixture=pathlib.Path(os.environ['FIXTURE'])
    assert (fixture/'caller.json').exists()
    assert not (fixture/'fixture.in').exists()
    (fixture/'update.tmp').write_text('update')
    (fixture/'update.tmp').replace(fixture/'fixture.in')
    deadline=time.monotonic()+65
    while time.monotonic()<deadline:
        if any(n.get('text','').startswith('Incoming review ') for n in tree()):
            print('PASS independent folder appeared without tapping Refresh')
            snap('incoming')
            return
    raise AssertionError('New folder missing')
def recover():
    try:
        shell('am','force-stop',PKG)
        offline()
        t=time.monotonic()
        shell('am','start','-n',ACT)
        check('Couldn’t reach the workspace. Check your connection and try again.')
        check('Retry')
        print('Offline restore incl polling, wall seconds',round(time.monotonic()-t,2))
        snap('disconnected')
    finally:
        online()
    t=time.monotonic()
    hit('Retry')
    find('Your workspace',90)
    check('Live')
    print('Restored without browser incl polling, wall seconds',round(time.monotonic()-t,2))
    snap('restored')
def reloads():
    memory('before')
    for i in range(3):
        t=cold()
        find('Your workspace',90)
        check('Live')
        print('PASS session restoration',i+1,round(time.monotonic()-t,2),'s incl polling',flush=True)
    memory('after')
def drive():
    hit('Apps')
    check('Calendar')
    snap('launcher')
    hit('Drive')
    check('Design reviews')
    snap('drive')
    hit('Design reviews')
    check('Field report')
    snap('folder')
    hit('Field report')
    check('Open read only')
    snap('detail')
    hit('Open read only')
    check('This editor needs HTTPS and an updated Android System WebView.')
    snap('editor-blocked')
    hit('Close')
    check('Field report')
def search():
    hit('Drive')
    check('Search all files')
    hit('Search all files')
    time.sleep(.85)
    shell('input','text','Field')
    check('Field')
    hit('Search')
    check('Field report')
    snap('search-results')
    hit('Field')
    time.sleep(.85)
    shell('input','keyevent','KEYCODE_MOVE_END')
    shell('input','text','XNoMatchingFiles')
    check('FieldXNoMatchingFiles')
    hit('Search')
    check('No results for this search.')
    snap('no-matches')
def logout():
    hit('Settings')
    check('Sign out or switch workspace')
    snap('settings')
    hit('Sign out or switch workspace')
    check('Remove workspace?')
    snap('remove')
    hit('Remove and sign out')
    check('Check workspace')
    snap('removed')
    shell('input','keyevent','4')
    cold()
    check('Check workspace')
    assert not any(n.get('text')=='Your workspace' for n in tree())
    print('PASS cold restart after sign-out')
def picker(title):
    x,y=find(title,package='android')
    shell('input','tap',x,y)
    time.sleep(1.0)
def transfer():
    # Start in the otherwise fresh and writable Design reviews folder.
    import hashlib
    check('Field report')
    name='Field-check.txt'
    raw=('Open Workspace — synthetic transfer check 生 नमस्ते 2026\n'*16384).encode()
    source='/sdcard/Download/'+name
    dest='/sdcard/Pictures/'+name
    for path in (source,dest):
        assert shell('if test -e '+path+'; then echo exists; else echo free; fi')=='free'
    target=OUT/name
    target.write_bytes(raw)
    digest=hashlib.sha256(raw).hexdigest()
    shell('mkdir','-p','/sdcard/Download')
    adb('push',target,source)
    assert shell('sha256sum',source).split()[0]==digest
    print('Source',digest,len(raw))
    hit('Upload')
    find('Choose a file',package='android')
    picker('Downloads')
    find(name,package='android')
    snap('picker')
    picker(name)
    snap('queued')
    find('Upload complete.',120)
    snap('uploaded')
    hit('Refresh')
    check(name)
    hit(name)
    check('Save a copy')
    hit('Save a copy')
    find('Save to',package='android')
    picker('Pictures')
    find('Storage  ›  Pictures',package='android')
    snap('destination')
    picker('Save')
    check('File saved.')
    snap('saved')
    assert shell('sha256sum',dest).split()[0]==digest
    print('PASS identical source and downloaded file',digest,len(raw))
def lists():
    def typeField(label,value):
        hit(label)
        time.sleep(.8)
        shell('input','text',value)
        check(value)
    hit('Tasks')
    check('TinyReview6')
    hit('Open')
    check('TinyReview6')
    hit('Lists')
    check('Create list')
    hit('Create list')
    typeField('List name','ReleaseDay')
    hit('Create')
    check('Changes saved.')
    check('ReleaseDay')
    snap('lists')
    hit('ReleaseDay')
    check('Nothing to show here yet.')
    hit('Add task')
    typeField('Task title','PlanReview')
    typeField('Notes (optional)','CheckTheFolder')
    hit('Create')
    check('Task created.')
    check('PlanReview')
    snap('parent')
    hit('PlanReview')
    check('CheckTheFolder')
    check('Add subtask')
    snap('details')
    hit('Add subtask')
    typeField('Task title','ReviewBudget')
    hit('Create')
    check('Task created.')
    check('ReviewBudget')
    snap('steps')
    hit('PlanReview')
    hit('Add star')
    hit('Confirm')
    check('Changes saved.')
    hit('PlanReview')
    check('Remove star')
    hit('Go back')
    check('ReviewBudget')
def rotateHome():
    hit('Home')
    check('Your workspace')
    check('Recent files')
    memory('home')
    try:
        rotate(1)
        check('Your workspace')
        snap('landscape')
        hit('Apps')
        check('Calendar')
        snap('launcher-landscape')
    finally:
        rotate(0)
    check('Calendar')
    hit('Home')
    check('Your workspace')
    memory('after')
if __name__=='__main__':
    if not __debug__: raise RuntimeError('Device checks require Python assertions')
    assert shell('getprop','ro.product.model')=='Tinydroid'
    assert shell('pm','path',PKG).startswith('package:')
    try:
        {'first':start,'baseline':baseline,'settings':settings,'signed':signed,'tasks':tasks,'taskloop':taskloop,'chat':chat,'drive':drive,'search':search,'feed':feed,'recover':recover,'reloads':reloads,'logout':logout,'transfer':transfer,'lists':lists,'adaptive':rotateHome}[sys.argv[1]]()
        print('RESULT PASS',flush=True)
    except Exception:
        snap('failed')
        print('RESULT FAIL',flush=True)
        raise
