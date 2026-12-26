"""Read-only frozen-source integrity and build metadata checks; no network/device access."""
import argparse
import hashlib
import json
from pathlib import Path
import xml.etree.ElementTree as ET

from restore_android_assets import verify_tree

parser = argparse.ArgumentParser()
parser.add_argument('--external', action='store_true', help='also verify the 36 restored local Android dependencies')
args = parser.parse_args()
root = Path(__file__).resolve().parents[1]
manifest = json.loads((root / 'source-manifest.json').read_text('utf-8'))
assert manifest['release']['application_id'] == 'cn.lingxi.companion.next'
assert manifest['release']['version'] == '1.0.36' and manifest['release']['version_code'] == 72
assert len(set(entry['path'] for entry in manifest['files'])) == len(manifest['files'])
for entry in manifest['files']:
    relative = Path(entry['path']).relative_to('current')
    assert '..' not in relative.parts
    data = (root / relative).read_bytes()
    assert len(data) == entry['bytes'], str(relative)
    assert hashlib.sha256(data).hexdigest().upper() == entry['sha256'], str(relative)

android = root / 'android'
doc = ET.parse(android / 'AndroidManifest.xml').getroot()
ns = '{http://schemas.android.com/apk/res/android}'
assert doc.get(ns + 'versionName') == '1.0.36'
assert doc.get(ns + 'versionCode') == '72'
assert doc.get('package') == 'cn.lingxi.companion'

mapping = {'landscape.css':'landscape.css', 'landscape.js':'landscape.js',
    'button-themes.css':'button-themes.css', 'button-themes.js':'button-themes.js',
    'lingxi-ime.js':'lingxi-ime.js', 'ui-shell.js':'ui-shell.js', 'call-ui.js':'call-ui.js', 'call-ui.css':'call-ui.css',
    'iot-panel.js':'iot-panel.js', 'iot-panel.css':'iot-panel.css', 'hand-tracker.js':'hand-tracker.js',
    'phone-bootstrap.js':'phone-bootstrap.js', 'phone-mic.js':'mic.js', 'phone-voice.js':'voice.js',
    'phone.css':'phone.css', 'ui-v062.css':'ui-v062.css', 'experience.css':'experience.css',
    'experience.js':'experience.js', 'appearance.css':'appearance.css', 'appearance.js':'appearance.js',
    'native-ime.js':'native-ime.js', 'oobe-auth.css':'oobe-auth.css', 'oobe-auth.js':'oobe-auth.js',
    'interaction-engine.css':'interaction-engine.css', 'interaction-engine.js':'interaction-engine.js'}
for source, target in mapping.items():
    assert (android/'web'/source).read_bytes() == (android/'assets/www'/target).read_bytes(), source

# A mobile call may never depend on desktop pairing or expose service credentials.
mobile = android/'src/cn/lingxi/companion'
bridge = (mobile/'MainActivity.java').read_text('utf8')
ui = (android/'assets/www/call-ui.js').read_text('utf8')
assert 'new MobileCall(' in bridge and 'mobile-call-hint' in ui and 'call-context' in ui
for old in ('pairCall', 'prepareCallLan', 'setCallTransport', 'forgetCall', 'call-pair-', 'call-lan-', 'call-use-usb'):
    assert old not in ui and old not in bridge, old
assert not (mobile/'CallController.java').exists()
assert 'CALL_CONNECTION_UPDATE' not in (android/'AndroidManifest.xml').read_text('utf8')
api = (mobile/'ApiEngine.java').read_text('utf8')
config = api.split('synchronized JSONObject callConfiguration(',1)[1].split('static JSONObject object(',1)[0]
assert '.put("key"' not in config and 'Authorization' not in config

external_count = verify_tree(root) if args.external else 0
for file in root.rglob('*.json'):
    if not any(x in file.parts for x in ('.runtime', '.venv', 'models', 'deps', 'node_modules')):
        json.loads(file.read_text('utf-8-sig'))
print(json.dumps({'source_files_verified':len(manifest['files']), 'web_mirrors_verified':len(mapping),
                  'version':'1.0.36/code72', 'external_android_verified': external_count, 'runtime_verified_by_this_check':False}))
