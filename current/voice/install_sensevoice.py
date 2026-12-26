"""Optional free offline ASR, from the sherpa maintainer; pinned upstream LFS digest."""
import hashlib,json,pathlib,urllib.request
root=pathlib.Path(__file__).resolve().parent/'models/sensevoice';root.mkdir(parents=True,exist_ok=True)
repo='csukuangfj/sherpa-onnx-sense-voice-zh-en-ja-ko-yue-2024-07-17'
meta=json.load(urllib.request.urlopen('https://huggingface.co/api/models/'+repo+'/tree/main?expand=true',timeout=30))
report=[]
for name in ['model.int8.onnx','tokens.txt','LICENSE']:
    item=next(x for x in meta if x['path']==name);dest=root/name
    if name=='model.int8.onnx' and item['lfs']['oid']!='c71f0ce00bec95b07744e116345e33d8cbbe08cef896382cf907bf4b51a2cd51':raise RuntimeError('Upstream model changed')
    if not dest.exists() or dest.stat().st_size!=item['size']:
        part=dest.with_suffix(dest.suffix+'.part')
        with urllib.request.urlopen('https://huggingface.co/'+repo+'/resolve/main/'+name,timeout=60) as response,part.open('wb') as out:
            size=0
            while chunk:=response.read(1024*1024):
                size+=len(chunk)
                if size>item['size']:raise RuntimeError('Download size exceeded')
                out.write(chunk)
        if size!=item['size']:raise RuntimeError('Incomplete model')
        part.replace(dest)
    data=dest.read_bytes();sha=hashlib.sha256(data).hexdigest()
    expected=item.get('lfs',{}).get('oid')
    if expected and sha!=expected:raise RuntimeError('Model checksum mismatch')
    if not expected and hashlib.sha1(b'blob '+str(len(data)).encode()+b'\0'+data).hexdigest()!=item['oid']:raise RuntimeError('File checksum mismatch')
    report.append({'file':name,'bytes':len(data),'sha256':sha,'upstream':repo})
(root/'provenance.json').write_text(json.dumps(report,indent=2),'utf-8')
print('Pinned free offline SenseVoice model verified on E drive.')
