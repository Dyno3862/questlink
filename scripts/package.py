"""Bundle source and reviewed test evidence; exclude tools, build trees and local secrets."""
from pathlib import Path
import hashlib,json,shutil,zipfile

root=Path(__file__).resolve().parents[1]
out=root/'artifacts'
for module,name in [('phone','Phone'),('quest','Quest')]:
    shutil.copy2(root/module/'build/outputs/apk/debug'/f'{module}-debug.apk',out/f'QuestLink-{name}.apk')
hashes={p.name:hashlib.sha256(p.read_bytes()).hexdigest() for p in out.glob('QuestLink-*.apk')}
(out/'apk-sha256.json').write_text(json.dumps(hashes,indent=2)+'\n')
files=[]
for name in ['README.md','TEST_REPORT.md','build.gradle','settings.gradle','gradle.properties','gradlew','gradlew.bat','.gitignore','.gitattributes']:
    files.append(root/name)
for name in ['common','core','phone','quest','fixture','gradle','scripts']:
    for p in (root/name).rglob('*'):
        if p.is_file() and not {'build','bin','__pycache__'} & set(p.relative_to(root/name).parts):files.append(p)
for p in out.iterdir():
    if p.suffix in ('.log','.json','.xml','.txt') or p.name in ['meta-v2-controls.png','meta-control-passed.png','meta-landscape-passed.png','probe-landscape.png','meta-wifi-connected.png']:
        files.append(p)
with zipfile.ZipFile(out/'QuestLink-source.zip','w',zipfile.ZIP_DEFLATED) as archive:
    for p in sorted(set(files)):archive.write(p,p.relative_to(root).as_posix())
print(json.dumps({'files':len(files),'apk_sha256':hashes,'source_zip_bytes':(out/'QuestLink-source.zip').stat().st_size},indent=2))
