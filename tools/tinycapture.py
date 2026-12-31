#!/usr/bin/env python3
"""Record an authorized, single local TinyDroid screen. Optional disposable fixture consent only."""
import argparse, os, pathlib, subprocess, sys, time, struct, queue, threading, urllib.parse
from websockets.sync.client import connect

pkg = 'io.openworkspace.android.debug'
callback = pkg+'://oauth/callback'
def consent(url, root):
    u=urllib.parse.urlsplit(url)
    params=urllib.parse.parse_qs(u.query)
    assert (u.scheme,u.netloc,u.path,u.fragment)==('http','127.0.0.1:4999','/workspace-api/oauth/authorize','')
    assert params['redirect_uri']==[callback] and params['scope']==['read write']
    assert params['code_challenge_method']==['S256']
    result=root/'callback.tmp'
    result.unlink(missing_ok=True)
    assert not (root/'fixture.in').exists()
    p=root/'pending.url'
    p.write_text(url)
    p.replace(root/'fixture.in')
    for _ in range(300):
        if result.exists(): break
        time.sleep(.1)
    uri=result.read_text().strip()
    result.unlink()
    assert uri.startswith(callback+'?') and "'" not in uri and '\n' not in uri
    q=urllib.parse.parse_qs(urllib.parse.urlsplit(uri).query)
    assert q.get('state')==params['state'] and len(q['code'])==1
    time.sleep(4)
    cmd="am start -a android.intent.action.VIEW -n "+pkg+"/io.openworkspace.android.MainActivity -d '"+uri+"'"
    with subprocess.Popen(['adb','shell','-n',cmd],stdout=subprocess.DEVNULL,stderr=subprocess.DEVNULL) as p:
        assert p.wait(timeout=60)==0
    print('Submitted disposable owner callback',flush=True)

def update(raw,pixels,W,H):
    dw,dh,x,y,w,n=struct.unpack_from('<6H',raw)
    if not dw: return
    if (dw,dh)!=(W,H): raise ValueError('Screen dimensions changed')
    if x+w>W or y+n>H or len(raw)%4: raise ValueError('Invalid screen update')
    d=memoryview(raw)[12:].cast('I')
    i=0
    for row in range(y,y+n):
        p=row*W+x
        z=p+w
        while p<z:
            k=d[i];i+=1
            literal=k&0x80000000
            count=k&0xffff if literal else k
            if count==0 or p+count>z: raise ValueError('Invalid run length')
            if literal:
                data=d[i:i+count].cast('B');i+=count
            else:
                data=d[i:i+1].tobytes()*count;i+=1
            if len(data)!=count*4: raise ValueError('Short screen data')
            pixels[4*p:4*(p+count)]=data
            p+=count
    if i!=len(d): raise ValueError('Excess screen data')

def main():
    ap=argparse.ArgumentParser()
    ap.add_argument('output',type=pathlib.Path)
    ap.add_argument('--port',type=int,default=8087)
    ap.add_argument('--fixture',type=pathlib.Path)
    ap.add_argument('--seconds',type=int,default=180)
    args=ap.parse_args()
    os.umask(0o077)
    if args.fixture and not __debug__: raise RuntimeError('Assertions are required')
    if sys.byteorder!='little': raise RuntimeError('Use a little-endian recorder')
    stop=args.output.with_suffix('.stop')
    assert not stop.exists() and not args.output.exists()
    site='127.0.0.1:'+str(args.port)
    started=None
    sample=None
    ended=threading.Event()
    encoder=None
    events=queue.SimpleQueue()
    def approve(url):
        try: consent(url,args.fixture)
        except Exception as e: events.put(type(e).__name__)
    def write():
        index=0
        while not ended.is_set():
            encoder.stdin.write(sample)
            index+=1
            ended.wait(max(.0,started+index/4-time.monotonic()))
        print('Frames',index,flush=True)
    try:
        with connect('ws://'+site+'/ws',origin='http://'+site,compression=None,proxy=None,ping_interval=None,open_timeout=18,close_timeout=1,max_size=16000000) as ws:
            print('Connected',flush=True)
            approved=False
            while not stop.exists() and (not started or time.monotonic()-started<args.seconds):
                if not events.empty():raise RuntimeError('Consent failed: '+events.get())
                try: raw=ws.recv(1 if started else 30)
                except TimeoutError:
                    if not started: raise
                    continue
                if isinstance(raw,str):
                    if raw.startswith('url ') and args.fixture and not approved:
                        print('Received browser request',flush=True)
                        approved=True
                        threading.Thread(target=approve,args=(raw[4:],),daemon=True).start()
                    continue
                if not raw[:2].strip(b'\0'): continue
                if not started:
                    W,H=struct.unpack_from('<HH',raw)
                    print('Capture',W,H,flush=True)
                    if not 1<=W*H<=9000000: raise ValueError('Invalid size')
                    pixels=bytearray(W*H*4)
                update(raw,pixels,W,H)
                sample=bytes(pixels)
                ws.send('ok')
                if not started:
                    encoder=subprocess.Popen(['ffmpeg','-loglevel','error','-nostdin','-f','rawvideo','-pixel_format','rgba','-video_size',str(W)+'x'+str(H),'-framerate','4','-i','pipe:0','-an','-c:v','libvpx','-deadline','realtime','-cpu-used','8','-threads','2','-b:v','850k','-pix_fmt','yuv420p',str(args.output)],stdin=subprocess.PIPE)
                    started=time.monotonic()
                    writer=threading.Thread(target=write)
                    writer.start()
    finally:
        ended.set()
        if encoder:
            writer.join()
            encoder.stdin.close()
            if encoder.wait():raise RuntimeError('ffmpeg error')
if __name__=='__main__':main()
