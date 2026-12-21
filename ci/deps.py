"""Stage only the model and runtime libraries needed by the target platform."""
from pathlib import Path
import hashlib, zipfile, subprocess, sys

def download(url, dest):
    p = Path(dest)
    p.parent.mkdir(parents=True,exist_ok=True)
    subprocess.run(['curl','--fail','--location','--retry','4','--silent','--show-error',url,'-o',str(p)],check=True)
    digest=hashlib.sha256(p.read_bytes()).hexdigest()
    expected={"cache/model.zip":"30f26242c4eb449f948e42cb302dd7a686cb29a3423a8367f99ff41780942498","input/vosk.jar":"9e38e96e4448a41d889bb254b2f8424945554945c6e77e1cd97a3d8633fac2ba","input/jna.jar":"66d4f819a062a51a1d5627bffc23fac55d1677f0e0a1feba144aabdd670a64bb","input/json.jar":"3cf6cd6892e32e2b4c1c39e0f52f5248a2f5b37646fdfbb79a66b46b618414ed","cache/test.wav":"dcfea5712c43a43ba7ae8083afb39d36993e5a69c46e88b68aaa72b65cb615bb"}
    if p.as_posix() in expected and digest!=expected[p.as_posix()]:
        raise ValueError(str(p)+' failed the integrity check')
    print(p,p.stat().st_size,digest,flush=True)
    return p

target=sys.argv[1]
base='vosk-model-small-en-us-0.15'
z=download('https://alphacephei.com/vosk/models/'+base+'.zip','cache/model.zip')
with zipfile.ZipFile(z) as archive:
    assert archive.testzip() is None
    archive.extractall('cache')
model=Path('cache')/base
assert (model/'am/final.mdl').is_file()
if target=='android':
    dst=Path('android/app/src/main/assets/model')
    dst.parent.mkdir(parents=True,exist_ok=True)
    model.rename(dst)
    sys.exit(0)
dest=Path('input')
dest.mkdir(exist_ok=True)
model.rename(dest/'model')
def jar(group,artifact,version):
    name=artifact+'-'+version+'.jar'
    return download('https://repo.maven.apache.org/maven2/'+group.replace('.','/')+'/'+artifact+'/'+version+'/'+name,dest/(artifact+'.jar'))
vosk=jar('com.alphacephei','vosk','0.3.45')
jna=jar('net.java.dev.jna','jna','5.13.0')
jar('org.json','json','20240303')
if target=='windows':
    for lib in [vosk,jna]:
        with zipfile.ZipFile(lib) as old, zipfile.ZipFile(lib.with_suffix('.tmp'),'w',compression=zipfile.ZIP_DEFLATED) as new:
            for entry in old.infolist():
                name=entry.filename
                if name.endswith(('.so','.jnilib','.dylib','.a','.dll')) and 'win32-x86-64' not in name: continue
                if name.endswith(('.SF','.RSA','.DSA')): continue
                new.writestr(name,old.read(entry))
        lib.with_suffix('.tmp').replace(lib)
download('https://raw.githubusercontent.com/alphacep/vosk-api/62eff59f481bed86f32c16f0b5748902fee6a8f6/python/example/test.wav','cache/test.wav')
