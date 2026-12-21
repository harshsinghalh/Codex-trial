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
    for prefix in ['En-us-','En-uk-']:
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
x=np.zeros(6400)
for w,y in voices:
    if y is None:continue
    a,b=edges(y)
    print('WORD',w,round((len(x)+a)/RATE,3),round((len(x)+b)/RATE,3))
    x=np.concatenate([x,y,np.zeros(10400)])
pre='https://huggingface.co/rhasspy/piper-voices/resolve/main/en/en_US/lessac/medium/en_US-lessac-medium.onnx'
for ext in ['','.json']:
    get(pre+ext,root/('voice.onnx'+ext))
import onnx
m=onnx.load(root/'voice.onnx')
print('DURATION',[(n.name,list(n.output)) for n in m.graph.node if n.op_type=='Ceil'])
from piper import PiperVoice,SynthesisConfig
p=PiperVoice.load(root/'voice.onnx')
for line in ['What the hell just happened? That was the best damn game of the season.',
             'This is a fucking mess. What the fuck is wrong with this shit?',
             'Damn, damn, damn. What the hell is going on?',
             'We went to the class to assess the damage. Hello everyone, the shipment is ready.',
             'That bastard really pissed me off. This is bullshit.']:
    path=root/'line.wav'
    with wave.open(str(path),'wb') as f:
        p.synthesize_wav(line,f,syn_config=SynthesisConfig(length_scale=1.05,noise_scale=.35,noise_w_scale=.3))
    y=read(path)
    print('LINE',len(x)/RATE,line, p.phonemize(line))
    x=np.concatenate([x,y,np.zeros(11200)])
np.rint(x*30000).astype('<i2').tofile(root/'test.pcm')
print('INPUT',len(x)/RATE)
