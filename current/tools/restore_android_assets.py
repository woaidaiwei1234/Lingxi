"""Restore the 36 local Android dependencies from the user's own inventory ZIP.
Use this in a fresh checkout. Refuse unknown paths and changed local files.
"""
import argparse
import hashlib
import json
import os
from pathlib import Path, PurePosixPath
from tempfile import TemporaryDirectory
from zipfile import ZipFile

def digest(stream):
    sha=hashlib.sha256()
    for block in iter(lambda:stream.read(1024*1024),b''):
        sha.update(block)
    return sha.hexdigest().upper()

def require(value,detail):
    if not value:
        raise SystemExit('FAIL '+detail)

def entries(root):
    doc=json.loads((root/'source-manifest.json').read_text('utf-8'))
    expected={}
    for item in doc['excluded']:
        if item['source_id']!='B':
            continue
        path=PurePosixPath(item['source_relative'])
        require(path.parts and path.parts[0]=='android' and '..' not in path.parts
                and ':' not in str(path) and '\\' not in str(path),'invalid Android path')
        name='current/'+path.as_posix()
        require(name not in expected and item.get('sha256') and item['bytes']>0,'invalid entry '+name)
        expected[name]=item
    require(len(expected)==36,'unexpected number of Android resources')
    return expected

def verify_file(target,item):
    require(target.is_file() and target.stat().st_size==item['bytes'],'missing or changed '+target.name)
    with target.open('rb') as f:
        require(digest(f)==item['sha256'],'SHA256 mismatch '+target.name)

def destination(root,item):
    path=root/item['source_relative']
    require(path.resolve().is_relative_to(root) and not path.is_symlink(),'path escapes checkout')
    return path

def verify_tree(root):
    expected=entries(root)
    for item in expected.values():
        verify_file(destination(root,item),item)
    return len(expected)

def restore(root,archive,only):
    expected=entries(root)
    with ZipFile(archive) as handle:
        names=handle.namelist()
        require(len(names)==len(expected) and set(names)==set(expected),'ZIP inventory differs')
        # Validate all members and any existing targets before the first write.
        pending=[]
        for name,item in expected.items():
            info=handle.getinfo(name)
            require(info.file_size==item['bytes'],'size mismatch '+name)
            with handle.open(info) as src:
                require(digest(src)==item['sha256'],'SHA256 mismatch '+name)
            if only:
                continue
            target=destination(root,item)
            if target.exists():
                verify_file(target,item)
            else:
                pending.append((name,item))
        if only:
            print('PASS ZIP matches all',len(expected),'Android dependencies')
            return
        with TemporaryDirectory(prefix='restore-',dir=root) as tmp:
            for n,(name,item) in enumerate(pending):
                staged=Path(tmp)/str(n)
                with handle.open(name) as src,staged.open('xb') as out:
                    for block in iter(lambda:src.read(1024*1024),b''):
                        out.write(block)
                verify_file(staged,item)
                target=destination(root,item)
                target.parent.mkdir(parents=True,exist_ok=True)
                # Link only the fully verified file. Never replace a local path.
                os.link(staged,target)
    print('PASS',verify_tree(root),'Android dependencies verified,',len(pending),'restored')

if __name__=='__main__':
    parser=argparse.ArgumentParser()
    parser.add_argument('archive',type=Path)
    parser.add_argument('--verify-only',action='store_true',help='verify archive without restoring')
    options=parser.parse_args()
    restore(Path(__file__).resolve().parents[1],options.archive,options.verify_only)
