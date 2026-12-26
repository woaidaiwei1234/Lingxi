"""Private stdio worker. Local ASR + existing Microsoft online reply reading.
No recordings or persisted reply text; speech synthesis receives reply fragments.
"""
import os
os.environ['OMP_NUM_THREADS']='4'
import asyncio, base64, concurrent.futures, json, pathlib, sys, threading, time
import vosk

os.chdir(pathlib.Path(__file__).resolve().parent)
vosk.SetLogLevel(-1)
model_root=pathlib.Path(os.environ.get('LINGXI_MODEL_ROOT','models'))
def native_model_path(file):
    # Some Windows native loaders do not accept UTF-8 absolute paths. A relative
    # path also works through a program-model junction without renaming user folders.
    try:return os.path.relpath(file,pathlib.Path.cwd())
    except ValueError:return str(file)
asr = vosk.Model(native_model_path(model_root/'vosk-model-small-cn-0.22'))
refiner=None
if (model_root/'sensevoice/model.int8.onnx').is_file():
    import numpy as np, sherpa_onnx
    refiner=sherpa_onnx.OfflineRecognizer.from_sense_voice(model=native_model_path(model_root/'sensevoice/model.int8.onnx'),tokens=native_model_path(model_root/'sensevoice/tokens.txt'),num_threads=4,language='zh',use_itn=True,provider='cpu')
from online_tts import OnlineTts
online_tts=OnlineTts()
lock = threading.Lock()
cancelled = set()
jobs = set()
pool = concurrent.futures.ThreadPoolExecutor(max_workers=1)
streams={}

def clean(text):
    import re
    return re.sub(r'(?<=[\u4e00-\u9fff])\s+(?=[\u4e00-\u9fff])','',text).strip()

def refine(pcm,fallback):
    if refiner is None:return fallback
    stream=refiner.create_stream();stream.accept_waveform(16000,np.frombuffer(pcm,dtype='<i2').astype(np.float32)/32768)
    refiner.decode_stream(stream)
    return clean(stream.result.text) or fallback
def emit(data):
    with lock:
        sys.stdout.write(json.dumps(data, ensure_ascii=True, separators=(',', ':'))+'\n')
        sys.stdout.flush()
def run(job):
    ident=job['id']; started=time.monotonic()
    try:
        if ident in cancelled: return
        if job['type']=='asr.dispose':
            streams.pop(job.get('stream'),None);data={}
        elif job['type']=='asr.begin':
            stream_id=job.get('stream',ident)
            if not isinstance(stream_id,str) or not 1<=len(stream_id)<=80:raise ValueError()
            streams.clear();streams[stream_id]={'rec':vosk.KaldiRecognizer(asr,16000),'parts':[],'pcm':bytearray()};data={'stream':stream_id}
        elif job['type'] in ('asr.feed','asr.end'):
            state=streams.get(job['stream'])
            if state is None:raise ValueError()
            pcm=base64.b64decode(job.get('pcm',''),validate=True)
            if len(state['pcm'])+len(pcm)>384000 or len(pcm)%2:raise ValueError()
            state['pcm'].extend(pcm)
            endpoint=False
            if pcm and state['rec'].AcceptWaveform(pcm):
                completed=json.loads(state['rec'].Result()).get('text','');state['parts'].append(completed);endpoint=bool(clean(completed))
            partial=clean(''.join(state['parts'])+json.loads(state['rec'].PartialResult()).get('partial',''))
            if job['type']=='asr.feed':data={'partial':partial[:500],'endpoint':endpoint}
            else:
                final=clean(''.join(state['parts'])+json.loads(state['rec'].FinalResult()).get('text',''));data={'text':refine(bytes(state['pcm']),final)[:500],'draft':final[:500],'engine':'sensevoice-local' if refiner else 'vosk-local'};streams.pop(job['stream'],None)
        elif job['type']=='asr':
            pcm=base64.b64decode(job['pcm'],validate=True)
            if len(pcm)>384000 or len(pcm)%2: raise ValueError()
            rec=vosk.KaldiRecognizer(asr,16000)
            parts=[]
            for at in range(0,len(pcm),4096):
                if ident in cancelled: return
                if rec.AcceptWaveform(pcm[at:at+4096]): parts.append(json.loads(rec.Result()).get('text',''))
            parts.append(json.loads(rec.FinalResult()).get('text',''))
            text=clean(''.join(parts))
            data={'text':refine(pcm,text)[:500],'draft':text[:500],'engine':'sensevoice-local' if refiner else 'vosk-local'}
        elif job['type']=='tts.stream':
            from online_stream import generate_stream
            def output(pcm,sequence):
                if ident not in cancelled:emit({'id':ident,'type':'pcm','rate':16000,'sequence':sequence,'pcm':base64.b64encode(pcm).decode('ascii')})
            data=generate_stream(job['text'],job.get('speaker',9),job.get('speed',1),output,lambda:ident in cancelled)
            data.update(engine='microsoft-online-stream',speaker=job.get('speaker',9))
        elif job['type']=='tts':
            text=job['text']
            if not isinstance(text,str) or not 1<=len(text)<=180: raise ValueError()
            if job.get('speaker')==-1:
                import wave,numpy as np
                with wave.open('../android/assets/www/audio/tororo.wav','rb') as wav:
                    raw=wav.readframes(wav.getnframes());rate=wav.getframerate();channels=wav.getnchannels();width=wav.getsampwidth()
                if width!=2:raise ValueError()
                values=np.frombuffer(raw,dtype='<i2').reshape(-1,channels).mean(axis=1);values=np.interp(np.arange(int(len(values)*16000/rate))*rate/16000,np.arange(len(values)),values).astype('<i2')
                data={'pcm':base64.b64encode(values.tobytes()).decode('ascii'),'rate':16000,'engine':'existing-cat-sample','speaker':-1}
            else:
                speaker=job.get('speaker',9)
                pcm,metadata=online_tts.generate(text,speaker,job.get('speed',1),lambda:ident in cancelled)
                data={'pcm':base64.b64encode(pcm).decode('ascii'),'rate':16000,'engine':'microsoft-online','speaker':speaker,**metadata}
            # Trim only excess fragment-edge silence; keep natural release.
            import array
            samples=array.array('h');samples.frombytes(base64.b64decode(data['pcm']))
            first=next((i for i,x in enumerate(samples) if abs(x)>180),len(samples))
            last=next((len(samples)-i for i,x in enumerate(reversed(samples)) if abs(x)>180),0)
            if last>first:samples=samples[max(0,first-320):min(len(samples),last+640)]
            data['pcm']=base64.b64encode(samples.tobytes()).decode('ascii');data['audio_ms']=len(samples)/16
        else: raise ValueError()
        if ident not in cancelled: emit({'id':ident,'ok':True,'elapsed_ms':round((time.monotonic()-started)*1000),**data})
    except asyncio.CancelledError:
        pass
    except Exception as error:
        if ident not in cancelled:
            # Error class/status only: never log reply text, audio or credentials.
            info={'id':ident,'ok':False,'error':'online_voice_failed' if job.get('type') in ('tts','tts.stream') else 'offline_voice_failed','error_kind':type(error).__name__[:64]}
            status=getattr(error,'status',None)
            if isinstance(status,int) and 100<=status<=599:info['http_status']=status
            emit(info)
    finally:
        # End (including malformed input / refine failures) releases owned PCM.
        # A failed feed cannot be resumed safely, so release that stream too.
        if job.get('type')=='asr.end' or job.get('type')=='asr.feed' and ('data' not in locals() or ident in cancelled):
            streams.pop(job.get('stream'),None)
        jobs.discard(ident);cancelled.discard(ident)
emit({'type':'ready','asr':'sensevoice-local' if refiner else 'vosk-local','tts':'microsoft-online','rate':16000})
for line in sys.stdin:
    if len(line)>600000: break
    try:
        job=json.loads(line); ident=job.get('id','')
        if not isinstance(ident,str) or not 1<=len(ident)<=80: break
        if job.get('type')=='cancel':
            if ident in jobs: cancelled.add(ident)
        elif job.get('type')=='asr.dispose' or job.get('type') in ('asr','tts','tts.stream','asr.begin','asr.feed','asr.end') and len(jobs)<16:
            jobs.add(ident);pool.submit(run,job)
        else: emit({'id':ident,'ok':False,'error':'offline_queue_full'})
    except Exception: break
pool.shutdown(wait=False,cancel_futures=True)
