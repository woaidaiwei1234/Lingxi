"""Existing chat's Microsoft voices, adapted to the call's 16k mono PCM.
Only the reply fragment is sent to speech synthesis. No keys/history/recordings.
"""
import asyncio, io, math, time
import edge_tts
import numpy as np
import soundfile as sf
from aiohttp import ClientConnectionError, ClientResponseError
from edge_tts.exceptions import NoAudioReceived


def voice_settings(speaker, speed=1):
    if speaker not in (3, 9, 14):
        raise ValueError('Unknown persona voice')
    speed=float(speed)
    if not math.isfinite(speed):
        raise ValueError('Invalid speech rate')
    # Exact voice/rate/pitch mapping from Android OnlineTts.ssml.
    rate=math.floor((max(.85,min(1.3,speed))-1)*100+.5)+(-8 if speaker==14 else 3)
    return dict(voice='zh-CN-XiaoyiNeural' if speaker==3 else 'zh-CN-XiaoxiaoNeural',
                rate=f'{rate:+d}%',pitch=f'{8 if speaker==3 else 12 if speaker==9 else 0:+d}Hz')


class OnlineTts:
    def __init__(self, communicate=edge_tts.Communicate):
        self.communicate=communicate

    async def _collect(self,text,settings,cancelled):
        started=time.monotonic();audio=bytearray();first=None
        speech=self.communicate(text,**settings,connect_timeout=5,receive_timeout=8)
        async for packet in speech.stream():
            if cancelled():
                raise asyncio.CancelledError()
            if packet['type']=='audio':
                if first is None:first=round((time.monotonic()-started)*1000)
                audio.extend(packet['data'])
                if len(audio)>1000000:raise ValueError('Speech audio limit')
        if not audio:raise ValueError('Empty speech')
        return bytes(audio),first

    async def _request(self,text,settings,cancelled):
        async def collect_bounded():
            # PCM is not returned until a fragment is complete, so retrying a
            # stalled fragment cannot repeat audio already heard by the user.
            # Share the existing 12-second outer deadline; never retry auth or
            # decode errors, and never change the selected voice.
            reason=None
            for attempt in (1,2):
                try:
                    audio,first=await asyncio.wait_for(self._collect(text,settings,cancelled),6 if attempt==1 else 5.4)
                    return audio,first,attempt,reason
                except (TimeoutError,ClientConnectionError,NoAudioReceived,ClientResponseError) as error:
                    status=getattr(error,'status',None)
                    if attempt==2 or isinstance(error,ClientResponseError) and status not in (408,429,500,502,503,504):raise
                    if cancelled():raise asyncio.CancelledError()
                    reason=type(error).__name__
                    await asyncio.sleep(.3)
        async def watch():
            while not cancelled():await asyncio.sleep(.025)
        task=asyncio.create_task(collect_bounded())
        cancel=asyncio.create_task(watch())
        try:
            done,_=await asyncio.wait((task,cancel),timeout=12,return_when=asyncio.FIRST_COMPLETED)
            if cancelled():raise asyncio.CancelledError()
            if task not in done:raise TimeoutError('Online speech timeout')
            return await task
        finally:
            for pending in (task,cancel):
                if not pending.done():pending.cancel()
            await asyncio.gather(task,cancel,return_exceptions=True)

    def generate(self,text,speaker,speed=1,cancelled=lambda:False):
        if not isinstance(text,str) or not 1<=len(text)<=180:raise ValueError('Speech text limit')
        if cancelled():raise asyncio.CancelledError()
        settings=voice_settings(speaker,speed)
        mp3,first,attempts,retry_reason=asyncio.run(self._request(text,settings,cancelled))
        if cancelled():raise asyncio.CancelledError()
        values,rate=sf.read(io.BytesIO(mp3),dtype='float32',always_2d=True)
        if rate!=24000 or len(values)>rate*35:raise ValueError('Unexpected speech format')
        mono=values.mean(axis=1)
        if not len(mono) or not np.isfinite(mono).all():raise ValueError('Invalid speech audio')
        samples=np.interp(np.arange(int(len(mono)*16000/rate))*rate/16000,np.arange(len(mono)),mono)
        pcm=(np.clip(samples,-1,1)*32767).astype('<i2').tobytes()
        return pcm,{'voice':settings['voice'],'pitch':settings['pitch'],'speech_rate':settings['rate'],'first_mp3_ms':first,'synthesis_attempts':attempts,'retry_reason':retry_reason}
