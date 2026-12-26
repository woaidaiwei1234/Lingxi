"""Reuse the app's existing Kokoro model and speaker IDs on the PC.
No cloud, voice cloning, downloads, pitch-only substitute or playback here.
"""
import pathlib
import numpy as np
import sherpa_onnx

# The Windows native FST reader requires ASCII relative paths; the worker's cwd
# is already voice/. Keep the model itself in the user's existing E: project.
ROOT=pathlib.Path('models/kokoro-int8-multi-lang-v1_1')

class PersonaTts:
    def __init__(self,threads=4):
        p=lambda name:str(ROOT/name)
        config=sherpa_onnx.OfflineTtsConfig(
            model=sherpa_onnx.OfflineTtsModelConfig(
                kokoro=sherpa_onnx.OfflineTtsKokoroModelConfig(
                    model=p('model.int8.onnx'),voices=p('voices.bin'),tokens=p('tokens.txt'),
                    lexicon=p('lexicon-us-en.txt')+','+p('lexicon-zh.txt'),
                    data_dir=p('espeak-ng-data')),
                num_threads=threads,provider='cpu',debug=False),
            rule_fsts=','.join(p(x) for x in ['phone-zh.fst','date-zh.fst','number-zh.fst']),
            max_num_sentences=1,silence_scale=.15)
        if not config.validate():raise RuntimeError('Existing persona voice model unavailable')
        self.engine=sherpa_onnx.OfflineTts(config)
        if self.engine.num_speakers<15:raise RuntimeError('Existing persona speakers missing')

    def generate(self,text,speaker,speed=1,callback=None):
        if speaker not in (3,9,14):raise ValueError('Unknown persona speaker')
        # Exactly the mapping/rate factors already used by NativeTts.java.
        rate=max(.85,min(1.3,float(speed)))*(.95 if speaker==14 else 1.02)
        audio=self.engine.generate(text,sid=speaker,speed=rate,callback=callback)
        samples=np.asarray(audio.samples,dtype=np.float32)
        if not samples.size or not np.isfinite(samples).all():raise RuntimeError('Invalid persona voice output')
        if audio.sample_rate!=16000:
            samples=np.interp(np.arange(int(samples.size*16000/audio.sample_rate))*audio.sample_rate/16000,np.arange(samples.size),samples)
        return (np.clip(samples,-1,1)*32767).astype('<i2').tobytes()
