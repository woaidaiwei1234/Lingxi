"""Extract existing program models with provenance checks; no user data is read."""
import hashlib, json, pathlib, zipfile
root = pathlib.Path(__file__).resolve().parent
source = root.parent / 'android/assets/private'
target = root / 'models'
target.mkdir(exist_ok=True)
asr = next(x for x in json.loads((source/'asr-provenance.json').read_text('utf-8')) if x['file']=='vosk-model-small-cn-0.22.zip')
tts=json.loads((source/'tts-provenance.json').read_text('utf-8'))
for name, digest in [('vosk-model-small-cn-0.22.zip', asr['sha256']),('kokoro-model.zip',tts['model_zip_sha256'])]:
    archive = source / name
    if hashlib.file_digest(archive.open('rb'), 'sha256').hexdigest() != digest:
        raise RuntimeError('Program model checksum mismatch')
    marker = target / (name+'.verified')
    if marker.exists() and marker.read_text('ascii') == digest:
        continue
    with zipfile.ZipFile(archive) as z:
        total = 0
        for info in z.infolist():
            dest = (target / info.filename).resolve()
            if not dest.is_relative_to(target.resolve()):
                raise RuntimeError('Invalid model path')
            total += info.file_size
            if total > 500_000_000 or info.file_size > 300_000_000:
                raise RuntimeError('Model size limit')
        z.extractall(target)
    marker.write_text(digest, 'ascii')
print('Existing Vosk and Kokoro persona program models verified and prepared on E drive.')
