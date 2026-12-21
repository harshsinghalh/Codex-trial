"""Local broadcast receiver. Reject delayed file dumps, gaps and cut-off sessions."""
from pathlib import Path
import socket, time, json, sys, subprocess
import imageio_ffmpeg as im
out=Path(sys.argv[1])
out.mkdir(exist_ok=True)
source=Path('fixtures/test.pcm').stat().st_size
# Relay app output to a private RTMP publisher, then capture the actual
# compressed feed in a second process. No public server or stream key.
with socket.socket() as port:
    port.bind(('127.0.0.1',0))
    url='rtmp://127.0.0.1:%d/live/voxaegis'%port.getsockname()[1]
ff=[im.get_ffmpeg_exe(),'-hide_banner','-loglevel','warning','-nostdin','-y']
remote=out/'remote.flv'
with socket.socket() as sock:
    sock.bind(('127.0.0.1',0))
    sock.listen(1)
    sock.settimeout(165)
    (out/'port').write_text(str(sock.getsockname()[1]))
    peer,_=sock.accept()
    receiver=subprocess.Popen(ff+['-listen','1','-i',url,'-map','0','-c','copy',
        '-flush_packets','1','-f','flv',str(remote)])
    time.sleep(.5)
    assert receiver.poll() is None,'RTMP receiver stopped'
    publisher=subprocess.Popen(ff+['-f','s16le','-ar','16000','-ac','1','-i','pipe:0',
        '-f','lavfi','-i','testsrc2=size=320x180:rate=12','-shortest',
        '-c:v','libx264','-preset','ultrafast','-tune','zerolatency','-g','24',
        '-c:a','aac','-b:a','80k','-f','flv',url],stdin=subprocess.PIPE)
    live_size=0
    with peer, (out/'received.pcm').open('wb') as f:
        peer.settimeout(35)
        marks=[]
        while True:
            chunk=peer.recv(2560)
            if not chunk:break
            f.write(chunk)
            marks.append((time.monotonic(),f.tell()))
            publisher.stdin.write(chunk)
            publisher.stdin.flush()
            if f.tell()<source*.75 and remote.exists():live_size=remote.stat().st_size
    publisher.stdin.close()
    assert publisher.wait(timeout=20)==0
    code=receiver.wait(timeout=20)
    print('RTMP receiver exit',code,'bytes received before final quarter',live_size)
    assert live_size>8192 and remote.stat().st_size>live_size,'RTMP did not arrive live'
    assert marks and marks[-1][1]==source, ('truncated stream',marks[-1:],source)
    duration=marks[-1][0]-marks[0][0]
    gap=max(b[0]-a[0] for a,b in zip(marks,marks[1:]))
    print('RECEIVER',len(marks),'reads,',source,'bytes in',round(duration,2),'s, longest gap',round(gap,3),'s')
    (out/'delivery.json').write_text(json.dumps(dict(bytes=source,duration=duration,max_gap=gap,live_rtmp_bytes=live_size,rtmp_bytes=remote.stat().st_size)))
    assert abs(duration-source/32000)<2, 'unexpected playback rate'
    assert gap<2, 'stream stalled'
