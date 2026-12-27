"""Desktop tests for the same streaming engine as the APK. Requires ffmpeg/ffprobe."""
import os, pathlib, subprocess, json, wave, sys, tempfile
root=pathlib.Path(__file__).resolve().parents[1]
exe=root/'build/host/test'
def call(*args, env=None, ok=True):
 r=subprocess.run(list(map(str,args)),stdout=subprocess.PIPE,stderr=subprocess.PIPE,env=env)
 if ok and r.returncode!=0: raise AssertionError((args,r.stderr.decode()[-500:]))
 if not ok: assert r.returncode!=0
 return r.stdout
def convert(src,fmt=0,mb=95,kb=0,ch=0,hz=0,trim=0,keep=500,db=-45,sec=0,err=False,env=None):
 for f in out.iterdir(): f.unlink()
 b=call(exe,src,out,fmt,mb,kb,ch,hz,trim,keep,db,sec,ok=not err,env=env)
 if err:return
 r=list(map(int,b.split()))
 files=sorted(out.iterdir(),key=lambda x:int(x.stem))
 assert len(files)==r[2] and all(0<f.stat().st_size<mb*1000000 for f in files)
 duration=0
 for f in files:
  info=json.loads(call('ffprobe','-v','error','-of','json','-show_streams',f))['streams'][0]
  assert info['codec_name']==('aac','mp3','opus','flac')[fmt]
  duration+=float(info['duration'])
  call('ffmpeg','-v','error','-xerror','-i',f,'-f','null','-')
 assert abs(duration-r[1]/1000)<.14*len(files),(r,duration)
 print('ok',src,fmt,r, 'sizes', [f.stat().st_size for f in files],flush=True)
 return r,files
with tempfile.TemporaryDirectory(dir=root/'build') as tmp:
 os.chdir(tmp);out=pathlib.Path('out');out.mkdir()
 def render(file,src,*args): call('ffmpeg','-v','error','-f','lavfi','-i',src,*args,file)
 render('test.wav','sine=frequency=480:sample_rate=44100:duration=12','-af',"volume=enable='between(t,2,7)+between(t,9,9.8)':volume=0",'-ac',2)
 for i in range(4):
  r,files=convert('test.wav',i,trim=3000)
  assert 7460<=r[1]<=7550
  sample='source'+files[0].suffix
  files[0].rename(sample)
  r,_=convert(sample)
  assert abs(r[0]-7520)<80
 r,files=convert('test.wav',3)
 assert r[0]==r[1]==12000
 def pcm(f):return call('ffmpeg','-v','error','-i',f,'-f','s16le','-')
 assert pcm('test.wav')==pcm(files[0])
 render('silent.wav','anullsrc=r=16000:cl=mono:d=6')
 convert('silent.wav',trim=3000,err=True)
 convert('silent.wav',trim=0)
 convert('test.wav',env=dict(os.environ,CANCEL='1'),err=True)
 pathlib.Path('bad').write_bytes(b'x'*10000)
 convert('bad',err=True)
 render('voice.wav','anoisesrc=d=103:c=pink:r=48000:a=0.45','-ac',2,'-c:a','pcm_s24le')
 for i in range(4):
  r,files=convert('voice.wav',i,mb=1,kb=112 if i!=3 else 0,ch=1,hz=24000 if i==3 else 0)
  assert r[2]>1 and r[0]==r[1]==103000
 r,files=convert('voice.wav',3,sec=30)
 assert r[2]==4 and r[0]==r[1]==103000
 assert pcm('voice.wav')==b''.join(map(pcm,files))
 r,files=convert('voice.wav',0,mb=1)
 assert r[3]==64
 if '--long' in sys.argv:
  render('long.wav','anoisesrc=d=7500:c=pink:r=24000:a=0.2')
  r,files=convert('long.wav')
  assert len(files)==1 and r[0]==r[1]==7500000
  r,files=convert('long.wav',1,kb=128)
  assert len(files)==2 and r[0]==r[1]==7500000
print('ALL TESTS PASSED')
