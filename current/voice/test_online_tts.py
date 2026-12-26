"""Generated audio/fake network only. No microphone or external requests."""
import asyncio,io,threading,unittest
import numpy as np,soundfile as sf
from online_tts import OnlineTts,voice_settings

class Fake:
    calls=[]
    def __init__(self,text,**kwargs):self.calls.append(kwargs)
    async def stream(self):
        data=io.BytesIO();sf.write(data,np.sin(np.arange(2400)*.1)*.1,24000,format='WAV')
        yield {'type':'audio','data':data.getvalue()}

class OnlineTest(unittest.TestCase):
    def test_exact_chat_voice_mapping(self):
        self.assertEqual(voice_settings(3),dict(voice='zh-CN-XiaoyiNeural',rate='+3%',pitch='+8Hz'))
        self.assertEqual(voice_settings(9),dict(voice='zh-CN-XiaoxiaoNeural',rate='+3%',pitch='+12Hz'))
        self.assertEqual(voice_settings(14),dict(voice='zh-CN-XiaoxiaoNeural',rate='-8%',pitch='+0Hz'))
        self.assertEqual(voice_settings(14,1.2)['rate'],'+12%')
    def test_limits(self):
        for speaker,speed in ((-1,1),(100,1),(3,float('nan'))):
            with self.assertRaises(ValueError):voice_settings(speaker,speed)
        with self.assertRaises(ValueError):OnlineTts(Fake).generate('x'*181,3)
    def test_pcm_format(self):
        pcm,meta=OnlineTts(Fake).generate('固定程序测试',3)
        self.assertEqual(len(pcm),3200);self.assertEqual(meta['voice'],'zh-CN-XiaoyiNeural')
        self.assertGreater(np.abs(np.frombuffer(pcm,dtype='<i2')).max(),100)
    def test_precancel_does_not_connect(self):
        count=len(Fake.calls)
        with self.assertRaises(asyncio.CancelledError):OnlineTts(Fake).generate('测试',3,cancelled=lambda:True)
        self.assertEqual(len(Fake.calls),count)
    def test_cancel_closes_waiting_request_and_next_call_works(self):
        closed=[]
        class Waiting(Fake):
            async def stream(self):
                try:
                    await asyncio.sleep(5)
                    yield {'type':'audio','data':b''}
                finally:closed.append(True)
        event=threading.Event();timer=threading.Timer(.05,event.set);timer.start()
        try:
            with self.assertRaises(asyncio.CancelledError):OnlineTts(Waiting).generate('测试',9,cancelled=event.is_set)
        finally:timer.join()
        self.assertEqual(closed,[True]);self.assertTrue(OnlineTts(Fake).generate('下一句',14)[0])
    def test_empty_audio_fails_without_local_fallback(self):
        class Empty(Fake):
            async def stream(self):yield {'type':'metadata'}
        with self.assertRaises(ValueError):OnlineTts(Empty).generate('测试',3)

    def test_transient_empty_turn_retries_once_with_same_voice(self):
        from edge_tts.exceptions import NoAudioReceived
        calls=[]
        class Transient(Fake):
            def __init__(self,text,**kwargs):calls.append(kwargs);super().__init__(text,**kwargs)
            async def stream(self):
                if len(calls)==1:raise NoAudioReceived('generated failure')
                async for packet in super().stream():yield packet
        pcm,meta=OnlineTts(Transient).generate('固定测试',14)
        self.assertTrue(pcm);self.assertEqual(meta['synthesis_attempts'],2)
        self.assertEqual(calls[0]['voice'],calls[1]['voice'])

    def test_authentication_failure_is_not_retried(self):
        from aiohttp import ClientResponseError
        calls=[]
        class Forbidden(Fake):
            def __init__(self,text,**kwargs):calls.append(True)
            async def stream(self):
                raise ClientResponseError(None,(),status=403)
                yield {}
        with self.assertRaises(ClientResponseError):OnlineTts(Forbidden).generate('固定测试',3)
        self.assertEqual(len(calls),1)

if __name__=='__main__':unittest.main(verbosity=2)
