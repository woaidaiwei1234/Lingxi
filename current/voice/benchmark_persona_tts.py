"""Generated program text only; no microphone, network or user content."""
import hashlib,json,pathlib,time,wave,os,argparse
from persona_tts import PersonaTts

root=pathlib.Path(__file__).resolve().parent.parent
os.chdir(root/'voice')
parser=argparse.ArgumentParser();parser.add_argument('--threads',type=int,default=4);args=parser.parse_args()
start=time.monotonic();engine=PersonaTts(args.threads);loaded=round((time.monotonic()-start)*1000)
rows=[]
for speaker,profile in [(3,'girl'),(9,'soft'),(14,'gentle')]:
    start=time.monotonic();first=[];chunks=[]
    def chunk(samples,progress):
        at=round((time.monotonic()-start)*1000)
        if not first:first.append(at)
        chunks.append({'atMs':at,'samples':len(samples)})
        return 1
    pcm=engine.generate('你好，我是灵犀。今天也陪你慢慢聊。',speaker,callback=chunk)
    elapsed=round((time.monotonic()-start)*1000)
    with wave.open(str(root/'outputs'/('persona-'+profile+'.wav')),'wb') as out:
        out.setnchannels(1);out.setsampwidth(2);out.setframerate(16000);out.writeframes(pcm)
    rows.append({'profile':profile,'speaker':speaker,'firstChunkMs':first[0] if first else None,'totalMs':elapsed,'audioMs':len(pcm)/32,'sha256':hashlib.sha256(pcm).hexdigest(),'chunks':chunks})
result={'source':'existing bundled Kokoro v1.1 int8 and NativeTts speaker/rate mapping','threads':args.threads,'loadedMs':loaded,'speakers':engine.engine.num_speakers,'rows':rows,'scope':'three generated phrases; not real call latency or subjective sound QA'}
(root/('outputs/persona-voice-benchmark-'+str(args.threads)+'.json')).write_text(json.dumps(result,ensure_ascii=False,indent=2),'utf8')
print(json.dumps(result,ensure_ascii=True))
