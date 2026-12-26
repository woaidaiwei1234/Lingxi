"""Same Microsoft persona voices, incremental decoding on the private worker.
Retries are allowed only before PCM emission. An interrupted/partial reply never restarts.
"""
import asyncio,base64,time
import edge_tts
from aiohttp import ClientConnectionError,ClientResponseError
from edge_tts.exceptions import NoAudioReceived
from online_tts import voice_settings
from stream_decoder import StreamDecoder

def generate_stream(text,speaker,speed,on_pcm,cancelled):
 if not isinstance(text,str) or not 1<=len(text)<=180:raise ValueError('speech_text_limit')
 settings=voice_settings(speaker,speed);started=time.monotonic();sent=0;sequence=0;first=None
 async def collect():
  nonlocal sent,sequence,first
  for attempt in (1,2):
   decoder=StreamDecoder();compressed=0;pending=bytearray()
   def output(pcm,final=False):
    nonlocal sent,sequence,first
    pending.extend(pcm)
    while len(pending)>=640 or final and pending:
     if cancelled():raise asyncio.CancelledError()
     piece=bytes(pending[:640]);del pending[:len(piece)];sent+=len(piece)
     if sent>1120000:raise ValueError('speech_duration_limit')
     if first is None:first=round((time.monotonic()-started)*1000)
     on_pcm(piece,sequence);sequence+=1
   try:
    async with asyncio.timeout(6 if attempt==1 else 5.4):
     async for packet in edge_tts.Communicate(text,**settings,connect_timeout=5,receive_timeout=8).stream():
      if cancelled():raise asyncio.CancelledError()
      if packet['type']!='audio':continue
      compressed+=len(packet['data'])
      if compressed>1000000:raise ValueError('compressed_limit')
      for pcm in decoder.feed(packet['data']):output(pcm)
     for pcm in decoder.finish():output(pcm)
     output(b'',True)
     if not sent:raise ValueError('empty_speech')
     return {'rate':16000,'samples':sent//2,'frames':sequence,'first_pcm_ms':first,'synthesis_attempts':attempt,'voice':settings['voice'],'pitch':settings['pitch'],'speech_rate':settings['rate']}
   except asyncio.CancelledError:decoder.cancel();raise
   except (TimeoutError,ClientConnectionError,NoAudioReceived,ClientResponseError) as error:
    decoder.cancel();status=getattr(error,'status',None)
    if sent or attempt==2 or isinstance(error,ClientResponseError) and status not in (408,429,500,502,503,504):raise
    if cancelled():raise asyncio.CancelledError()
    await asyncio.sleep(.3)
 async def watch():
  while not cancelled():await asyncio.sleep(.025)
 async def run():
  task=asyncio.create_task(collect());stop=asyncio.create_task(watch())
  try:
   done,_=await asyncio.wait((task,stop),timeout=12,return_when=asyncio.FIRST_COMPLETED)
   if cancelled():raise asyncio.CancelledError()
   if task not in done:raise TimeoutError('stream_timeout')
   return await task
  finally:
   for item in (task,stop):
    if not item.done():item.cancel()
   await asyncio.gather(task,stop,return_exceptions=True)
 return asyncio.run(run())
