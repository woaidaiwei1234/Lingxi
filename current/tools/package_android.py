"""Packaging fallback for JDK installations with javac but without jar.exe."""
import re
from pathlib import Path
import sys
from zipfile import ZipFile, ZIP_DEFLATED

def collect(directory,pattern,prefix=''):
    base=Path(directory).resolve(strict=True)
    result={}
    for item in sorted(base.rglob(pattern)):
        if not item.is_file():
            continue
        item.resolve().relative_to(base)
        name=prefix+item.relative_to(base).as_posix()
        result[name]=item
    if not result:
        raise ValueError(f'No {pattern} files in {base}')
    return result

def write(destination,entries,mode):
    with ZipFile(destination,mode,compression=ZIP_DEFLATED) as archive:
        if set(archive.namelist()).intersection(entries):
            raise ValueError('Refusing duplicate archive entries')
        for name,path in entries.items():
            archive.write(path,name)

if __name__=='__main__':
    action,target,*folders=sys.argv[1:]
    if action=='classes' and len(folders)==1:
        write(target,collect(folders[0],'*.class'),'w')
    elif action=='apk' and len(folders)==2:
        dex=collect(folders[0],'*.dex')
        if 'classes.dex' not in dex or any(not re.fullmatch(r'classes(?:[2-9]|[1-9]\d+)?\.dex',n) for n in dex):
            raise ValueError('Unexpected D8 output')
        write(target,{**dex,**collect(folders[1],'*.so','lib/')},'a')
    else:
        raise ValueError('Expected classes <output.jar> <classes-dir> or apk <base.apk> <dex-dir> <lib-dir>')
