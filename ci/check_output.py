from pathlib import Path
import subprocess,sys,wave,json
import imageio_ffmpeg as im
out=Path(sys.argv[1])
movie=next(out.glob('*.avi'),None) or next(out.glob('*.mp4'))
cmd=[im.get_ffmpeg_exe(),'-loglevel','error','-xerror','-i',str(movie)]
subprocess.run(cmd+['-map','0:a:0','-ar','16000','-ac','1','-f','s16le','-y',str(out/'movie.pcm')],check=True)
subprocess.run([im.get_ffmpeg_exe(),'-loglevel','error','-xerror','-i',str(out/'remote.flv'),
    '-map','0:a:0','-ar','16000','-ac','1','-f','s16le','-y',str(out/'rtmp.pcm')],check=True)
raw=subprocess.check_output(cmd+['-map','0:v:0','-vf','fps=1,scale=48:32','-pix_fmt','gray','-f','rawvideo','-'])
frames=[raw[i:i+1536] for i in range(0,len(raw),1536)]
print('VIDEO',movie,'length',len(frames),'s,',len(set(frames)),'distinct frames')
assert len(frames)>=30 and len(set(frames))>3, 'missing or frozen screen'
(out/'video.json').write_text(json.dumps(dict(format=movie.suffix,seconds=len(frames),distinct=len(set(frames)))))
pcm=(out/'received.pcm').read_bytes()
with wave.open(str(next(out.glob('*.wav'))),'rb') as f:
    assert f.getframerate()==16000 and f.getnchannels()==1
    assert f.readframes(f.getnframes())==pcm,'stream differs from voice track'
subprocess.run([sys.executable,'ci/measure.py',str(out/'received.pcm'),str(out/'movie.pcm'),str(out/'rtmp.pcm'),'--require'],check=True)
