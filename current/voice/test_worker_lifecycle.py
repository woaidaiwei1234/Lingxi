"""Exercise the actual worker command loop with fake ASR and a synchronous pool; no model/device/network."""
import concurrent.futures, contextlib, io, json, os, pathlib, runpy, sys, tempfile, types, unittest
from unittest.mock import patch

class Pool:
    def __init__(self, **kwargs): pass
    def submit(self, fn, *args): fn(*args)
    def shutdown(self, **kwargs): pass

class Recognizer:
    def __init__(self, *args): pass
    def AcceptWaveform(self, pcm): return False
    def PartialResult(self): return '{"partial":""}'
    def FinalResult(self): return '{"text":"fixture"}'

class LifecycleTest(unittest.TestCase):
    def run_worker(self, commands):
        source=pathlib.Path(__file__).with_name('worker.py')
        fake_vosk=types.SimpleNamespace(SetLogLevel=lambda _:None,Model=lambda _:object(),KaldiRecognizer=Recognizer)
        fake_tts=types.SimpleNamespace(OnlineTts=lambda:object())
        output=io.StringIO(); cwd=os.getcwd()
        try:
            with tempfile.TemporaryDirectory() as root, patch.dict(os.environ, {'LINGXI_MODEL_ROOT':root}), patch.dict(sys.modules, {'vosk':fake_vosk,'online_tts':fake_tts}), patch.object(concurrent.futures,'ThreadPoolExecutor',Pool), patch.object(sys,'stdin',io.StringIO(''.join(json.dumps(c)+'\n' for c in commands))), contextlib.redirect_stdout(output):
                state=runpy.run_path(str(source))
            return state, [json.loads(x) for x in output.getvalue().splitlines()]
        finally:os.chdir(cwd)

    def test_dispose_is_exact_id_and_idempotent(self):
        state, events=self.run_worker([
            {'id':'old','type':'asr.begin','stream':'old'},
            {'id':'new','type':'asr.begin','stream':'new'},
            {'id':'dispose-old','type':'asr.dispose','stream':'old'},
            {'id':'dispose-old-again','type':'asr.dispose','stream':'old'}])
        self.assertEqual(set(state['streams']), {'new'})
        self.assertTrue(all(e.get('ok', True) for e in events))

    def test_failed_end_releases_recognizer_and_pcm(self):
        state,events=self.run_worker([{'id':'owned','type':'asr.begin','stream':'owned'}, {'id':'end','type':'asr.end','stream':'owned','pcm':'invalid base64!'}])
        self.assertEqual(state['streams'], {})
        self.assertFalse(events[-1]['ok'])

if __name__=='__main__':unittest.main()
