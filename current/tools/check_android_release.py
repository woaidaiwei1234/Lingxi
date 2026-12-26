"""Check both release identities against the packaged binary, with no device or network."""
import argparse
import hashlib
from pathlib import Path
import re
import struct
import subprocess
import xml.etree.ElementTree as ET
from zipfile import ZipFile

def require(value, message):
    if not value:
        raise SystemExit('FAIL '+message)

def file_hash(stream):
    sha = hashlib.sha256()
    for block in iter(lambda: stream.read(1024*1024), b''):
        sha.update(block)
    return sha.hexdigest()

def classes(dex):
    # DEX class_defs -> type_ids -> string_ids. Descriptor names of the Android classes are ASCII.
    require(dex.startswith(b'dex\n'), 'invalid dex header')
    def read(at):
        return struct.unpack_from('<I',dex,at)[0]
    strings, types, count, definitions = [read(p) for p in (60,68,96,100)]
    for i in range(count):
        descriptor_id=read(types+4*read(definitions+32*i))
        pos=read(strings+4*descriptor_id)
        while dex[pos]&0x80:
            pos+=1
        name=dex[pos+1:dex.index(0,pos+1)]
        if name.startswith(b'Lcn/lingxi/companion/'):
            yield name[1:-1].decode('ascii').replace('/','.')

def inspect(args):
    apk=args.apk.resolve(strict=True)
    sdk=args.build_tools.resolve(strict=True)
    android=Path(__file__).resolve().parents[1]/'android'
    def dump(*flags):
        return subprocess.check_output([sdk/'aapt2.exe','dump',*flags,apk],encoding='utf-8')
    badging=dump('badging')
    xml=dump('xmltree','--file','AndroidManifest.xml')
    original='cn.lingxi.companion'
    parallel=args.variant=='next'
    package=original+'.next' if parallel else original
    app_name='灵犀新版' if parallel else '灵犀'
    require(("package: name='%s' versionCode='72' versionName='1.0.36'" % package) in badging,'package or version')
    require(("application-label:'%s'" % app_name) in badging,'launcher label')
    require(("launchable-activity: name='%s.MainActivity'" % original) in badging,'launchable activity')
    require('application-debuggable' not in badging and re.search(r':debuggable\(.*?\)=false',xml),'debuggable')
    require('E: instrumentation' not in xml,'test instrumentation in manifest')
    require("minSdkVersion:'26'" in badging and "targetSdkVersion:'29'" in badging,'platform version')
    require('cn.lingxi.companion.next.MAINTENANCE' in xml if parallel else 'cn.lingxi.MAINTENANCE' in xml,'maintenance action')
    if parallel:
        require('cn.lingxi.MAINTENANCE' not in xml and '灵犀输入法（新版）' in xml and '灵犀专用终端守护（新版）' in xml,'isolation')
        require('android.intent.category.HOME' not in xml, 'next must not take HOME')
        for name in ('KioskBootReceiver','KioskGuardService'):
            block=next(item for item in re.split(r'\n\s*E: (?:service|receiver|activity)\b',xml) if original+'.'+name in item)
            require(all(re.search(':'+prop+r'\(.*?\)=false',block) for prop in ('enabled','exported')), 'inactive '+name)
    subprocess.run([sdk/'zipalign.exe','-c','-p','4',apk],check=True)
    print('PASS',package,app_name,'1.0.36 (72), API 26+, non-debuggable, aligned')
    ns='{http://schemas.android.com/apk/res/android}'
    manifest=ET.parse(android/'AndroidManifest.xml').getroot()
    entry_points={node.get(ns+'name') for node in manifest.find('application') if node.tag in ('activity','service','receiver')}
    excluded={original+i.get(ns+'name') for i in manifest.findall('instrumentation')}
    with ZipFile(apk) as archive:
        names=set(archive.namelist())
        require(len(names)==len(archive.namelist()),'duplicate entries')
        for name in names:
            require(not name.startswith('/') and '\\' not in name and '..' not in name.split('/'),name)
            # The distribution includes this exact LGPL source alongside its license.
            if name=='assets/www/licenses/online/EdgeToken.java':
                continue
            require(not name.lower().endswith(('.p12','.keystore','.jks','.dpapi','.pem','.env','.ps1','.java','.class')),name)
        dex=[n for n in names if re.fullmatch(r'classes\d*\.dex',n)]
        actual={cls for name in dex for cls in classes(archive.read(name))}
        for entry in entry_points:
            fqcn=original+entry if entry.startswith('.') else entry
            require(('"' + (fqcn if parallel else entry) + '"') in xml and fqcn in actual, 'component '+fqcn)
        require(original+'.InstallVariant' in actual,'variant code missing')
        require(not [c for c in actual if c.split('$')[0] in excluded or c.endswith(('Test','.Wire','.MobileSession'))],'test code in release dex')
        print('PASS',len(entry_points),'manifest components resolve to DEX classes.',len(excluded),'instrumentation classes excluded.')
        files={path.relative_to(android).as_posix():path for base in ('assets','lib') for path in (android/base).rglob('*') if path.is_file() and not path.name.startswith('.')}
        assets={n for n in names if n.startswith(('assets/','lib/')) and not n.endswith('/')}
        require(set(files)==assets,'asset or native file mismatch '+str(sorted(set(files)^assets)[:8]))
        for name,source in files.items():
            with archive.open(name) as packed, source.open('rb') as local:
                require(file_hash(packed)==file_hash(local),'changed file '+name)
        libs=[n for n in names if n.endswith('.so')]
        require(libs and all(n.startswith('lib/arm64-v8a/') for n in libs),'unsupported ABI')
        print('PASS',len(assets),'asset and native files match source byte-for-byte, including',len(libs),'arm64-v8a libraries')
        require(archive.testzip() is None,'archive CRC')
    with apk.open('rb') as stream:
        print('SHA256',file_hash(stream),apk.name)

if __name__=='__main__':
    parser=argparse.ArgumentParser()
    parser.add_argument('apk',type=Path)
    parser.add_argument('--build-tools',type=Path,required=True)
    parser.add_argument('--variant',choices=['original','next'],required=True)
    inspect(parser.parse_args())
