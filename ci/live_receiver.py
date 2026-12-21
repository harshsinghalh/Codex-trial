"""Local broadcast receiver. Reject delayed file dumps, gaps and cut-off sessions."""
from pathlib import Path
import socket, time, json, sys
out=Path(sys.argv[1])
out.mkdir(exist_ok=True)
source=Path('fixtures/test.pcm').stat().st_size
with socket.socket() as sock:
    sock.bind(('127.0.0.1',0))
    sock.listen(1)
    sock.settimeout(165)
    (out/'port').write_text(str(sock.getsockname()[1]))
    peer,_=sock.accept()
    with peer, (out/'received.pcm').open('wb') as f:
        peer.settimeout(35)
        marks=[]
        while True:
            chunk=peer.recv(2560)
            if not chunk:break
            f.write(chunk)
            marks.append((time.monotonic(),f.tell()))
    assert marks and marks[-1][1]==source, ('truncated stream',marks[-1:],source)
    duration=marks[-1][0]-marks[0][0]
    gap=max(b[0]-a[0] for a,b in zip(marks,marks[1:]))
    print('RECEIVER',len(marks),'reads,',source,'bytes in',round(duration,2),'s, longest gap',round(gap,3),'s')
    (out/'delivery.json').write_text(json.dumps(dict(bytes=source,duration=duration,max_gap=gap)))
    assert abs(duration-source/32000)<2, 'unexpected playback rate'
    assert gap<2, 'stream stalled'
