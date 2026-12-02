"""Optional firmware parity vectors. Generated files stay in ignored build output."""
from pathlib import Path
import importlib,io,json,random,sys,zipfile
ROOT=Path(__file__).resolve().parent.parent
sys.path.insert(0,str(ROOT/'firmware-tool'))
from d11patch import core

def create(out,source):
 out=Path(out);out.mkdir(parents=True,exist_ok=True)
 owner=core.load_snapshot(source);cases=[]
 def archive(raw,**updates):
  m=dict(owner.manifest);m.update(data_file_sha256=core.sha(raw),verified_range_sha256=core.sha(raw));m.update(updates)
  stream=io.BytesIO()
  with zipfile.ZipFile(stream,'w',compression=zipfile.ZIP_DEFLATED) as z:z.writestr('manifest.json',json.dumps(m));z.writestr('flash-range.bin',raw)
  return stream.getvalue()
 def coherent(raw):
  b=bytearray(raw);b[0x40000:]=b[:0x30000];return bytes(b)
 def add(name,data,expected):
  (out/(name+'.zip')).write_bytes(data);cases.append(dict(name=name,expected=expected))
  if expected=='stock':(out/(name+'.native')).write_bytes(core.prepare(core.snapshot_from_bytes(data)).native)
 add('owner',owner.archive,'stock');rng=random.Random(73591)
 for i in range(32):
  record=bytes(rng.randrange(1,255) for _ in range(6));raw=bytearray(owner.raw)
  for a,b in core.RECORDS:raw[a:b]=record
  add('unit-%02d'%i,archive(coherent(raw)),'stock')
 raw=bytearray(owner.raw);raw[0x37000:0x37080]=bytes(range(128));add('external-settings',archive(bytes(raw)),'stock')
 p=core.prepare(owner);raw=bytearray(owner.raw);raw[core.START:core.END]=p.native;add('already-native',archive(coherent(raw)),'native')
 offsets=set()
 while len(offsets)<160:
  at=rng.randrange(core.START,core.END)
  if not any(a<=at<b for a,b in core.RECORDS):offsets.add(at)
 for i,at in enumerate(sorted(offsets)):
  raw=bytearray(owner.raw);raw[at]^=1;add('code-%03d'%i,archive(coherent(raw)),'reject')
 for i,at in enumerate([0,1,2,3,4,0x2000,0x5900,0x48030]):
  raw=bytearray(owner.raw);raw[at]^=1;add('header-%d'%i,archive(bytes(raw)),'reject')
 for i,update in enumerate([{'verified_start':1},{'verified_bytes':1},{'scope_start':False},{'metadata_gate_known':False},
   {'range_finished':False},{'data_file_sha256':'0'*64},{'device_binding_sha256':'invalid'}]):add('manifest-%d'%i,archive(owner.raw,**update),'reject')
 add('truncated-zip',owner.archive[:-22],'reject');add('not-zip',b'not a zip','reject')
 (out/'cases.json').write_text(json.dumps(dict(cases=cases),indent=2)+'\n')
 return len(cases)
