"""Isolated PyAV MP3->PCM16 stream decoder. No models or device I/O."""
import pathlib,sys
sys.path.insert(0,str(pathlib.Path(__file__).resolve().parent/'deps'))
import av

class StreamDecoder:
    def __init__(self):
        self.codec=av.CodecContext.create('mp3','r')
        self.resampler=av.AudioResampler(format='s16',layout='mono',rate=16000)
        self.samples=0;self.closed=False
    def _frames(self,frames):
        for frame in frames:
            if frame.sample_rate!=24000:raise ValueError('unexpected_online_sample_rate')
            for output in self.resampler.resample(frame):
                pcm=output.to_ndarray().astype('<i2',copy=False).tobytes()
                self.samples+=len(pcm)//2
                if self.samples>560000:raise ValueError('speech_duration_limit')
                if pcm:yield pcm
    def feed(self,data):
        if self.closed:raise ValueError('decoder_closed')
        for packet in self.codec.parse(data):yield from self._frames(self.codec.decode(packet))
    def finish(self):
        if self.closed:return
        for packet in self.codec.parse(b''):yield from self._frames(self.codec.decode(packet))
        yield from self._frames(self.codec.decode(None))
        for frame in self.resampler.resample(None):
            pcm=frame.to_ndarray().astype('<i2',copy=False).tobytes();self.samples+=len(pcm)//2
            if pcm:yield pcm
        self.closed=True
    def cancel(self):
        self.closed=True;self.codec=None;self.resampler=None
