"""Create test speech independently of the recognition engine. Nothing is sent to a TTS service."""
import hashlib,io,json,subprocess,wave,os,sys
from pathlib import Path
import numpy as np
import soundfile as sf
from scipy.signal import resample_poly
from concurrent.futures import ThreadPoolExecutor
RATE=16000
root=Path('cache')
root.mkdir(exist_ok=True)
def get(url,path):
    if not path.exists():
        subprocess.run(['curl','-A','VoxAegis-audio-QA/1.0 (https://github.com/harshsinghalh/Codex-trial)','-fsSL','--retry','2','--max-time','90',url,'-o',str(path)],check=True)
    return path
def read(p):
    y,r=sf.read(p)
    if y.ndim>1:y=np.mean(y,axis=1)
    if r!=RATE:y=resample_poly(y,RATE,r)
    return y/max(.01,np.amax(np.abs(y))) * .82
def edges(y):
    energy=np.sqrt(np.mean(y[:len(y)//80*80].reshape(-1,80)**2,axis=1))
    active=np.where(energy>np.max(energy)*.032)[0]
    return int(active[0]*80),int((active[-1]+1)*80)
def spoken(w):
    for prefix in (['En-uk-'] if w=='bastard' else ['En-us-']):
        filename=prefix+w+'.ogg'
        h=hashlib.md5(filename.encode()).hexdigest()
        url='https://upload.wikimedia.org/wikipedia/commons/'+h[0]+'/'+h[:2]+'/'+filename
        try:
            y=read(get(url,root/filename))
            a,b=edges(y)
            print('HUMAN',filename,a/RATE,b/RATE,flush=True)
            return (w,y[max(0,a-960):b+960])
        except Exception as e: print('No recording',filename,str(e)[:60])
    return (w,None)
words=['fuck','shit','damn','hell','bitch','bastard','asshole','bullshit','crap','fucking']
with ThreadPoolExecutor(max_workers=3) as pool:
    voices=list(pool.map(spoken,words))
refs=[]
x=np.zeros(6400)
for w,y in voices:
    if y is None:continue
    a,b=edges(y)
    refs.append([w,int(len(x)+a),int(len(x)+b),'human'])
    print('WORD',w,round((len(x)+a)/RATE,3),round((len(x)+b)/RATE,3))
    x=np.concatenate([x,y,np.zeros(10400)])
pre='https://huggingface.co/rhasspy/piper-voices/resolve/main/en/en_US/lessac/medium/en_US-lessac-medium.onnx'
for ext in ['','.json']:
    get(pre+ext,root/('voice.onnx'+ext))
import onnx,onnxruntime as ort
from piper import PiperVoice
p=PiperVoice.load(root/'voice.onnx')
m=onnx.load(root/'voice.onnx')
# Return Piper's frame counts together with the waveform. These are
# independent reference boundaries, never supplied to the app.
m.graph.output.append(onnx.helper.make_tensor_value_info('/Ceil_output_0',onnx.TensorProto.FLOAT,[1,1,None]))
for node in m.graph.node:
    if node.op_type in ('RandomNormalLike','RandomNormal'):
        node.attribute.append(onnx.helper.make_attribute('seed',42.0))
synth=ort.InferenceSession(m.SerializeToString(),providers=['CPUExecutionProvider'])
labels={'hˈɛl':'hell','dˈæm':'damn','fˈʌk':'fuck','fˈʌkɪŋ':'fucking','ʃˈɪt':'shit',
        'bˈæstɚd':'bastard','pˈɪst':'pissed','bˈʊlʃɪt':'bullshit'}
def sentence(phones):
    global x
    ids=p.phonemes_to_ids(phones)
    samples,times=synth.run(None,{'input':np.array([ids],dtype=np.int64),'input_lengths':np.array([len(ids)],dtype=np.int64),
             'scales':np.array([.35,1.05,.3],dtype=np.float32)})
    y=resample_poly(samples.flatten(),320,441)
    y=.82*y/max(.01,np.amax(np.abs(y)))
    edges_by_id=np.rint(np.r_[0,times.flatten().cumsum()]*256*320/441).astype(int)
    assert abs(edges_by_id[-1]-len(y))<5
    import re
    for match in re.finditer('[^ .,?!]+',''.join(phones)):
        if match.group() not in labels:continue
        word=labels[match.group()]
        begin,finish=match.span()
        a=edges_by_id[2+begin*2]
        b=edges_by_id[min(len(ids),2+finish*2)]
        left,right=edges(y[a:b])
        refs.append([word,int(len(x)+a+left),int(len(x)+a+right),'sentence'])
    x=np.concatenate([x,y])
for line in ['What the hell just happened? That was the best damn game of the season.',
             'This is a fucking mess. What the fuck is wrong with this shit?',
             'Damn, damn, damn. What the hell is going on?',
             'We went to the class to assess the damage. Hello everyone, the shipment is ready.',
             'That bastard really pissed me off. This is bullshit.']:
    for group in p.phonemize(line):sentence(group)
    x=np.concatenate([x,np.zeros(11200)])
assert len(refs)==22,refs
x=np.concatenate([x,np.zeros(-len(x)%1280)])
out=Path('fixtures');out.mkdir(exist_ok=True)
np.rint(x*30000).astype('<i2').tofile(out/'test.pcm')
(out/'words.json').write_text(json.dumps(refs))
print('INPUT',len(x)/RATE,'REFS',refs)
