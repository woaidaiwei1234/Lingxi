"""Normalize Windows aapt2 asset separators before alignment and signing."""
import sys
import zipfile

source, destination = sys.argv[1:]
with zipfile.ZipFile(source) as src, zipfile.ZipFile(destination, 'w') as dst:
    names = set()
    for item in src.infolist():
        original = item.filename
        name = original.replace('\\', '/')
        if name in names or name.startswith('/') or '..' in name.split('/'):
            raise ValueError('Invalid or duplicate APK path')
        names.add(name)
        data = src.read(original)
        item.filename = name
        dst.writestr(item, data)
    for required in ('assets/private/character-runtime.json', 'assets/www/index.html',
                     'assets/www/vendor/pixi.min.js', 'assets/www/model/CyanSD.model3.json'):
        if required not in names:
            raise ValueError('Required Android asset missing: ' + required)
print('Android asset paths verified.')
