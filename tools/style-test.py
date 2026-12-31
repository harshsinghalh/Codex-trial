#!/usr/bin/env python3
"""Exercise the signed-in debug UI on a disposable TinyDroid. Pass a scenario and an output directory."""
from tinydroid import check, cold, hit, memory, shell, snap, find, tree, PKG
import sys, time, random

def scene():
    check('Your workspace')
    snap('workspace')
    hit('Settings')
    hit('Style studio')
    check('Accent color')
    snap('colors')
    hit('Sakura accent')
    check('Sakura   #FFA9C8')
    hit('Bar')
    check('Navigation bar')
    hit('Frosted')
    hit('Compact')
    snap('frosted')
    hit('Solid')
    hit('Tall')
    snap('solid')
    hit('Liquid glass')
    hit('Regular')
    hit('Drive')
    hit('Chat')
    snap('glass')
    hit('Effects')
    check('Seasonal effects')
    for name in ('Snow','Stars','Off','Sakura'):
        hit(name)
        snap(name.lower())
    hit('Close studio')
    hit('Go back')
    check('Your workspace')
    snap('blossom')
    cold()
    check('Your workspace')
    hit('Settings')
    hit('Style studio')
    check('Sakura   #FFA9C8')
    print('PASS custom accent persisted after process restart')
    hit('Close studio')
    hit('Go back')
    check('Your workspace')

def cycle():
    memory('before-studio')
    hit('Settings')
    hit('Style studio')
    check('Accent color')
    positions = {n:find(n) for n in ('Style','Bar','Effects','Home','Drive','Chat','Tasks','Apps','Citron accent','Ocean accent','Sakura accent')}
    hit('Bar')
    for n in ('Frosted','Liquid glass','Solid','Tall','Regular','Compact'):
        positions[n]=find(n)
    hit('Effects')
    for n in ('Snow','Off','Stars','Sakura'):
        positions[n]=find(n)
    rng=random.Random(9141)
    count=0
    for i in range(12):
        for name in ['Style',rng.choice(['Ocean accent','Sakura accent','Citron accent']),'Bar',
                rng.choice(['Liquid glass','Frosted','Solid']),rng.choice(['Regular','Compact','Tall']),
                'Effects',rng.choice(['Off','Snow','Stars','Sakura']),rng.choice(['Home','Chat','Apps','Drive','Tasks'])]:
            shell('input','tap',*positions[name])
            count+=1
        check('Seasonal effects')
        print('PASS visible Effects after',count,'dispatched taps')
    hit('Reset')
    hit('Cancel')
    check('Seasonal effects')
    hit('Reset')
    hit('Restore defaults')
    hit('Style')
    check('Citron   #EFF47E')
    snap('reset')
    hit('Close studio')
    hit('Go back')
    check('Your workspace')
    memory('after-studio')

def tabs():
    memory('before-tabs')
    for i in range(3):
        for name, expected in [('Drive','Design reviews'),('Tasks','Review launch notes'),('Chat','Design studio'),('Apps','Calendar'),('Home','Your workspace')]:
            hit(name)
            check(expected)
            if i == 0: snap('tab-'+name.lower())
        print('PASS five signed-in destinations, round',i+1)
    memory('after-tabs')

def dragging():
    check('Your workspace')
    x,y=find('Home')
    x1,y1=find('Chat')
    shell('input','swipe',x,y,x1,y1,700)
    check('Design studio')
    print('PASS sliding from Home to Chat')
    snap('drag')
    hit('Home')
    check('Your workspace')

if __name__=='__main__':
    if not __debug__ or shell('getprop','ro.product.model')!='Tinydroid' or not shell('pm','path',PKG).startswith('package:'):
        raise RuntimeError('Select a disposable TinyDroid with the debug build')
    try:
        {'scene':scene,'cycle':cycle,'tabs':tabs,'drag':dragging}[sys.argv[1]]()
    except Exception:
        snap('failure')
        raise
