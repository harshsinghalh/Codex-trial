"""Compare decoded audio to independent voiced reference windows, including AAC encoder priming."""
import sys,json,hashlib
from pathlib import Path
import numpy as np
from scipy.signal import correlate
source=np.fromfile('fixtures/test.pcm','<i2').astype(float)
words=json.loads(Path('fixtures/words.json').read_text())
def level(y):
    return np.sqrt(np.mean(np.square(y))) if len(y) else 0.
def stats(x,y):
    rms=level(x)
    return round(float(level(y)/max(.01,rms)),3),round(float(np.dot(x,y)/max(1,np.linalg.norm(x)*np.linalg.norm(y))),3),round(float(rms),1)
def check(path):
    y=np.fromfile(path,'<i2').astype(float)
    lag=correlate(y,source,method='fft').argmax()-len(source)+1
    print('AUDIO',path,'length',len(y)/16000,'offset_ms',lag/16)
    assert abs(lag)<=3200 and abs(len(source)-len(y))<=4800
    y=np.pad(y,(max(0,-lag),3200))[max(lag,0):][:len(source)]
    assert len(y)==len(source)
    good=0
    checks=[]
    excluded=np.zeros(len(y),bool)
    for word,a,b,kind in words:
        excluded[max(0,a-1280):b+1280]=True
        n=min(640,round((b-a)*.14))
        mid=(a+b)//2
        l=min(240,(b-a)//20)
        head=stats(source[a:a+n],y[a:a+n])
        tail=stats(source[b-n:b],y[b-n:b])
        center=stats(source[mid-l:mid+l],y[mid-l:mid+l])
        keep=all(.72<e[0]<1.28 and e[1]>.73 and e[2]>10 for e in (head,tail))
        mute=center[0]<.06 and center[2]>12
        good+=int(keep and mute)
        checks.append(dict(kind=kind,word=word,start_ms=a/16,end_ms=b/16,edge_window_ms=n/16,
                     center_window_ms=l/8,head=head,tail=tail,center=center,passed=bool(keep and mute)))
        print('PASS' if keep and mute else 'FAIL',kind,word,a/16000,b/16000,head,tail,center,flush=True)
    marker=stats(source[-960:],y[-960:])
    print('END MARKER',marker)
    guard=stats(source[~excluded],y[~excluded])
    print('CONTROL',guard,'VERIFIED',good,'/',len(words))
    report=dict(samples=len(source),reference_sha256=hashlib.sha256(Path('fixtures/test.pcm').read_bytes()).hexdigest(),
                rate=16000,offset_ms=float(lag)/16,control=guard,end_marker=marker,passed=good,expected=len(words),
                metrics=['RMS ratio','normalized correlation','original RMS (PCM16)'],measurements=checks)
    Path(path).with_suffix('.json').write_text(json.dumps(report,indent=2)+'\n')
    if '--require' in sys.argv:
        return (good==len(words) and guard[1]>.9 and marker[1]>.95 and
                (Path(path).stem=='rtmp' or abs(lag)<=320))
    return True
results=[check(path) for path in sys.argv[1:] if not path.startswith('--')]
assert results and all(results),results
