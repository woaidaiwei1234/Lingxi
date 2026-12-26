"""Run Android call logic on a JVM with synthetic device inputs. No Android SDK needed.

Set JAVA_HOME to JDK 17+ and LINGXI_JSON_JAR to org.json:json:20240303.
The test-only JSON dependency is never included in the APK.
"""
from pathlib import Path
from tempfile import TemporaryDirectory
import os, subprocess, sys, shutil

root=Path(__file__).resolve().parents[1]
package=Path('cn/lingxi/companion')
src=root/'android/src'/package
tests=root/'android/test'/package
hosts=root/'tools/mobile-host/src'
jar=Path(os.environ.get('LINGXI_JSON_JAR',''))
if not jar.is_file():
    raise SystemExit('Provide a local org.json jar with LINGXI_JSON_JAR')
def executable(name):
    base=os.environ.get('JAVA_HOME')
    return str(Path(base)/'bin'/(name+('.exe' if os.name=='nt' else ''))) if base else shutil.which(name)
sources=['InstallVariant','ApiEngine','ChatSseParser','CallSpeechGate','SpeechQueue','MobileCall','PcmCallAudio','OfflineAsr','SessionGate']
suites=['RouteTest','ChatSseParserTest','CallSpeechGateTest','SpeechQueueTest','CaptureTest','CatCallTest','InstallVariantTest','SessionGateTest']
files=[src/(s+'.java') for s in sources]+sorted(hosts.rglob('*.java'))
files+=[tests/(s+'.java') for s in suites if (tests/(s+'.java')).is_file()]
with TemporaryDirectory(prefix='lingxi-host-') as temp:
    subprocess.run([executable('javac'),'-proc:none','-encoding','UTF-8','--release','8','-Xlint:-options',
                    '-cp',str(jar),'-d',temp,*map(str,files)],check=True,timeout=60)
    # Satisfy the on-device installation marker without reading or installing a real model.
    model=Path(temp)/'asr-vosk-cn-0.22'
    (model/'vosk-model-small-cn-0.22/am').mkdir(parents=True)
    (model/'vosk-model-small-cn-0.22/am/final.mdl').touch()
    (model/'.ready-v1').touch()
    results=[]
    for name in (sys.argv[1:] or suites):
        if name not in suites: raise SystemExit('Unknown suite '+name)
        result=subprocess.run([executable('java'),'-ea','-Dfile.encoding=UTF-8','-cp',os.pathsep.join((temp,str(jar))),
                              'cn.lingxi.companion.'+name,str(root/'android/assets'),temp],
                              timeout=45,cwd=temp)
        if result.returncode: results.append(name)
    if results: raise SystemExit('Failed suites: '+', '.join(results))
