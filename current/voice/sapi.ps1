$ErrorActionPreference='Stop'
[Console]::InputEncoding=[Text.UTF8Encoding]::new($false)
[Console]::OutputEncoding=[Text.UTF8Encoding]::new($false)
Add-Type -AssemblyName System.Speech
$voice=[System.Speech.Synthesis.SpeechSynthesizer]::new()
try{
 $installed=@($voice.GetInstalledVoices() | Where-Object {$_.Enabled -and $_.VoiceInfo.Culture.Name -eq 'zh-CN'})
 if(!$installed.Count){throw 'No installed offline Chinese voice'}
 $voice.SelectVoice($installed[0].VoiceInfo.Name);$voice.Rate=1
 $format=[System.Speech.AudioFormat.SpeechAudioFormatInfo]::new(16000,[System.Speech.AudioFormat.AudioBitsPerSample]::Sixteen,[System.Speech.AudioFormat.AudioChannel]::Mono)
 [Console]::WriteLine('{"ready":true,"tts":"Windows-local"}')
 while($null -ne ($line=[Console]::ReadLine())){
  if($line.Length -gt 6000){break}
  $audio=[IO.MemoryStream]::new()
  try{
   $job=$line|ConvertFrom-Json
   if($job.text -isnot [string] -or $job.text.Length -lt 1 -or $job.text.Length -gt 180){throw 'Invalid input'}
   $speed=1.0;if($job.speed -ge 0.85 -and $job.speed -le 1.3){$speed=[double]$job.speed};$voice.Rate=[int][Math]::Round(1+($speed-1)*10)
   $pitch=if($job.speaker -eq 3){'+8%'}elseif($job.speaker -eq 14){'-4%'}else{'+2%'}
   $escaped=[Security.SecurityElement]::Escape($job.text)
   $ssml='<speak version="1.0" xmlns="http://www.w3.org/2001/10/synthesis" xml:lang="zh-CN"><prosody pitch="'+$pitch+'">'+$escaped+'</prosody></speak>'
   $voice.SetOutputToAudioStream($audio,$format);$voice.SpeakSsml($ssml);$voice.SetOutputToNull();$pcm=$audio.ToArray()
   if($pcm.Length -lt 2 -or $pcm.Length -gt 1120000){throw 'Invalid audio'}
   [Console]::WriteLine((@{ok=$true;pcm=[Convert]::ToBase64String($pcm);rate=16000;audio_ms=$pcm.Length/32.0}|ConvertTo-Json -Compress))
  }catch{[Console]::WriteLine('{"ok":false,"error":"local_tts_failed"}')}finally{$audio.Dispose()}
 }
}finally{$voice.Dispose()}
