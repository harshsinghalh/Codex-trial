"""Refuse to publish mismatched or incomplete QA results."""
from pathlib import Path
import json,os
root=Path('downloads/checks')
def read(path):
    return json.loads((root/path).read_text())
reference=read('clean.json')
before=read('baseline.json')
assert before['reference_sha256']==reference['reference_sha256']
def require(item):
    assert item['expected']==item['passed']==22
    assert item['reference_sha256']==reference['reference_sha256']
    assert len([r for r in item['measurements'] if r['kind']=='human'])==10
    assert item['control'][1]>.90 and item['end_marker'][1]>.95
require(reference)
for osname in ('windows','android'):
    for item in ('received','movie','rtmp'):
        test=read(osname+'/'+item+'.json')
        require(test)
        print(osname,item,'tested',test['passed'],'minimum edge RMS ratio',
            min(min(r['head'][0],r['tail'][0]) for r in test['measurements']),
            'max. center RMS ratio',max(r['center'][0] for r in test['measurements']))
    stream=read(osname+'/delivery.json')
    assert stream['bytes']==reference['samples']*2
    assert stream['max_gap']<2 and stream['live_rtmp_bytes']>8192
    video=read(osname+'/video.json')
    assert video['seconds']>=30 and video['distinct']>3
(root/'build.json').write_text(json.dumps(dict(commit=os.environ['GITHUB_SHA'],
    run_id=os.environ['GITHUB_RUN_ID'],baseline_commit='56abbc1e814249c26ac62487fe447867b0b3ca8a'),indent=2)+'\n')
