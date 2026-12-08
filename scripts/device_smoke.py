"""End-to-end test against a disposable Android emulator and Meta Spatial Simulator.

Usage: python scripts/device_smoke.py --adb PATH --metavr PATH
Never targets physical devices. Starts sharing through the real Android consent dialog.
"""
import argparse
import json
import os
import re
import subprocess
import time
import xml.etree.ElementTree as ET
from pathlib import Path

p = argparse.ArgumentParser()
p.add_argument('--adb', default=os.environ.get('ANDROID_HOME', '') + '/platform-tools/adb.exe')
p.add_argument('--metavr', default=str(Path.home() / '.metavr/bin/metavr.exe'))
p.add_argument('--phone', default='emulator-5554')
p.add_argument('--quest', default='emulator-5556')
args = p.parse_args()
assert args.phone.startswith('emulator-') and args.quest.startswith('emulator-'), 'Disposable emulators only'
out = Path('artifacts'); out.mkdir(exist_ok=True)
results = []
results_path=out/'device-results.json'

def adb(device, *argv):
    return subprocess.check_output([args.adb, '-s', device, *map(str, argv)], timeout=30).decode(errors='replace')

def meta(*argv):
    return subprocess.check_output([args.metavr, '-d', args.quest, *map(str, argv)], timeout=40).decode(errors='replace')

def phone_nodes():
    for _ in range(4):
        if 'dumped' in adb(args.phone, 'shell', 'uiautomator', 'dump', '/sdcard/questlink-test.xml'):break
        time.sleep(.5)
    return list(ET.fromstring(adb(args.phone, 'shell', 'cat', '/sdcard/questlink-test.xml')).iter('node'))

def flat(nodes):
    for n in nodes:
        yield n
        yield from flat(n.get('children', []))

def quest_nodes():
    return list(flat(json.loads(meta('--json', 'ui', 'dump'))['elements']))

def phone_text():
    return '\n'.join(n.get('text', '') for n in phone_nodes())

def mark(name):
    print('PASS:', name, flush=True)
    results.append({'test': name, 'result': 'passed'})
    results_path.write_text(json.dumps(results, indent=2))

def tap_phone(text):
    node = None
    for attempt in range(4):
        current=phone_nodes()
        node=next((n for n in current if n.get('text','').casefold()==text.casefold() and n.get('enabled')=='true'),None)
        if node is not None: break
        # The host setup screen can be scrolled after returning from landscape.
        if attempt:
            bounds=list(map(int,re.findall(r'\d+',current[0].get('bounds'))))
            width,height=bounds[2],bounds[3]
            adb(args.phone,'shell','input','swipe',width//2,height*4//5,width//2,height//3,300)
        time.sleep(.6)
    if node is None: raise AssertionError('Phone control not found: '+text)
    x1, y1, x2, y2 = map(int, re.findall(r'\d+', node.get('bounds')))
    adb(args.phone, 'shell', 'input', 'tap', (x1+x2)//2, (y1+y2)//2)

def tap_quest(text):
    meta('ui', 'tap', '--text', text, '--exact')

def capture(name):
    (out / (name+'.png')).write_bytes(subprocess.check_output([args.adb, '-s', args.quest, 'exec-out', 'screencap', '-p']))

def wait_phone(text):
    for _ in range(5):
        if text.casefold() in phone_text().casefold(): return
        time.sleep(.3)
    raise AssertionError('Phone did not show '+text)

def wait_quest(text):
    for _ in range(5):
        if any(text in n.get('text', '') for n in quest_nodes()): return
        time.sleep(.3)
    raise AssertionError('Quest did not show '+text)

def pair(code):
    tap_quest('Saved phones')
    tap_quest('Pair a new phone')
    # Suppress outputs because the CLI echoes entered text, including the ephemeral key.
    for desc,value in [('Phone Wi-Fi address','10.0.2.2'),('20-character',code)]:
        meta('ui','tap','--content-desc',desc)
        adb(args.quest,'shell','input','keyevent','KEYCODE_MOVE_END')
        adb(args.quest,'shell','input','keyevent',*(['KEYCODE_DEL']*60))
        meta('ui','type',value)
    tap_quest('Connect to phone')

def start_share():
    adb(args.phone, 'shell', 'am', 'start', '-W', '-n', 'dev.questlink.phone/.MainActivity')
    adb(args.phone, 'shell', 'wm', 'user-rotation', 'lock', '0')
    time.sleep(1)
    adb(args.phone,'shell','input','swipe',540,800,540,1800,300)
    tap_phone('Start sharing')
    time.sleep(.5)
    labels=phone_text()
    tap_phone('Share screen' if 'Share screen' in labels else 'Start')
    time.sleep(.5)
    for _ in range(4):
        text = phone_text()
        match=re.search(r'[A-HJ-NP-Z2-9]{5}(?:-[A-HJ-NP-Z2-9]{5}){3}', text)
        if match:return match.group()
        adb(args.phone,'shell','input','swipe',540,1800,540,800,300)
    raise AssertionError('Pairing key not visible')

def mapped_point(phone_x, phone_y, nodes=None):
    nodes = nodes or quest_nodes()
    view = next(n for n in nodes if n.get('content_desc', '').startswith('Phone screen.'))
    x1,y1,x2,y2 = view['bounds']
    # 'wm size' is the natural orientation; use current rotation from the UI hierarchy.
    size = re.search(r'Physical size: (\d+)x(\d+)', adb(args.phone, 'shell', 'wm', 'size'))
    w,h = map(int, size.groups())
    info = adb(args.phone, 'shell', 'dumpsys', 'input')
    rotation = re.search(r'Viewport INTERNAL: displayId=0,.*?orientation=(\d)', info)
    if rotation and int(rotation[1]) % 2: w,h = h,w
    scale = min((x2-x1)/w, (y2-y1)/h)
    return round(x1+((x2-x1)-w*scale)/2+phone_x*scale), round(y1+((y2-y1)-h*scale)/2+phone_y*scale)

def remote_tap(text, hold=False):
    n = next(n for n in phone_nodes() if n.get('text', '').casefold() == text.casefold())
    a,b,c,d = map(int, re.findall(r'\d+', n.get('bounds')))
    x,y = mapped_point((a+c)/2,(b+d)/2)
    if hold: adb(args.quest, 'shell', 'input', 'swipe', x,y,x,y,900)
    else: adb(args.quest, 'shell', 'input', 'tap', x,y)
    time.sleep(.5)

if __name__ == "__main__":
    try:
        # Use the latest local build when available. This suite accepts emulators only.
        for device,module in [(args.phone,'phone'),(args.phone,'fixture'),(args.quest,'quest')]:
            apk=Path(module)/'build/outputs/apk/debug'/f'{module}-debug.apk'
            if apk.exists():adb(device,'install','-r',str(apk))
        native_tests=Path('quest/build/outputs/apk/androidTest/debug/quest-debug-androidTest.apk')
        if native_tests.exists():
            adb(args.quest,'install','-r',str(native_tests))
            native_log=adb(args.quest,'shell','am','instrument','-w','dev.questlink.quest.test/dev.questlink.quest.DeveloperTests')
            (out/'android-instrumentation.log').write_text(native_log)
            assert 'ALL 8 ANDROID TESTS PASSED' in native_log,native_log
        adb(args.phone, 'shell', 'input', 'keyevent', 'KEYCODE_WAKEUP')
        adb(args.phone, 'shell', 'wm', 'dismiss-keyguard')
        adb(args.phone, 'shell', 'settings', 'put', 'system', 'accelerometer_rotation', '0')
        adb(args.phone, 'shell', 'wm', 'user-rotation', 'lock', '0')
        adb(args.phone, 'shell', 'settings', 'put', 'secure', 'enabled_accessibility_services', 'null')
        adb(args.phone, 'shell', 'am', 'force-stop', 'dev.questlink.phone')
        adb(args.quest, 'shell', 'am', 'force-stop', 'dev.questlink.quest')
        adb(args.phone, 'shell', 'pm', 'grant', 'dev.questlink.phone', 'android.permission.POST_NOTIFICATIONS')
        adb(args.phone, 'shell', 'pm', 'grant', 'dev.questlink.phone', 'android.permission.RECORD_AUDIO')
        adb(args.phone, 'forward', 'tcp:42875', 'tcp:42875')
        code = start_share()
        assert 'TYPE_SCREEN_CAPTURE' in adb(args.phone, 'shell', 'dumpsys', 'media_projection')
        mark('Android system consent starts a foreground capture session')
        meta('app', 'launch', 'dev.questlink.quest')
        pair('22222-22222-22222-22222')
        wait_quest('Connection ended')
        mark('Wrong pairing key rejected on real app connection')
        pair(code)
        wait_quest('view-only')
        mark('Authenticated emulator-to-Meta panel connection')
        adb(args.phone, 'shell', 'am', 'force-stop', 'dev.questlink.fixture')
        adb(args.phone, 'shell', 'am', 'start', '-n', 'dev.questlink.fixture/.TestActivity')
        remote_tap('Taps: 0')
        assert 'taps: 0' in phone_text().casefold()
        mark('View-only mode blocks remote taps')
        adb(args.phone, 'shell', 'settings', 'put', 'secure', 'enabled_accessibility_services', 'dev.questlink.phone/dev.questlink.phone.RemoteControlService')
        adb(args.phone, 'shell', 'settings', 'put', 'secure', 'accessibility_enabled', '1')
        wait_quest('control ready')
        remote_tap('Taps: 0')
        wait_phone('Taps: 1')
        mark('Tap travels through Quest panel and accessibility to phone')
        remote_tap('Holds: 0', hold=True)
        wait_phone('Holds: 1')
        mark('Long press travels through Quest panel')
        remote_tap('Test text field')
        tap_quest('Type text')
        meta('ui', 'type', 'QuestLink%stest%spassed', '--content-desc', 'Text for the focused phone field')
        tap_quest('Send')
        wait_phone('QuestLink test passed')
        mark('Quest keyboard replaces text in focused phone field')
        tap_quest('Back')
        nodes=quest_nodes(); x1,y1=mapped_point(540,1900,nodes);x2,y2=mapped_point(540,1100,nodes)
        adb(args.quest,'shell','input','swipe',x1,y1,x2,y2,450)
        texts=phone_text()
        assert 'Scroll item 1\n' not in texts and 'Scroll item 12' in texts, texts
        mark('Swipe scrolls phone content')
        capture('meta-control-passed')
        adb(args.phone,'shell','wm','user-rotation','lock','1')
        time.sleep(2)
        remote_tap('Taps: 1')
        wait_phone('Taps: 2')
        mark('Landscape capture resize and rotated tap mapping')
        capture('meta-landscape-passed')
        tap_quest('Home')
        assert 'dev.questlink.fixture' not in adb(args.phone,'shell','dumpsys','window','windows').split('mCurrentFocus=')[-1].split('\n')[0]
        mark('Quest Home button navigates phone')
        tap_quest('Recents')
        time.sleep(.5)
        tap_quest('Back')
        mark('Quest Recents and Back commands stay connected')
        tap_quest('Disconnect')
        wait_quest('Disconnected.')
        pair(code)
        wait_quest('control ready')
        mark('Explicit disconnect and authenticated reconnect')
        adb(args.phone,'shell','wm','user-rotation','lock','0')
        time.sleep(2)
        adb(args.phone,'shell','am','start','-W','-n','dev.questlink.phone/.MainActivity')
        tap_phone('Stop sharing')
        wait_quest('Connection ended')
        assert 'TYPE_SCREEN_CAPTURE' not in adb(args.phone,'shell','dumpsys','media_projection')
        mark('Phone Stop releases projection and disconnects viewer')
        new_code=start_share()
        assert new_code!=code
        pair(code)
        wait_quest('Connection ended')
        mark('New session rotates key and rejects previous key')
        pair(new_code)
        wait_quest('control ready')
        adb(args.phone,'shell','input','keyevent','KEYCODE_SLEEP')
        wait_quest('Connection ended')
        assert 'TYPE_SCREEN_CAPTURE' not in adb(args.phone,'shell','dumpsys','media_projection')
        mark('Locking phone revokes sharing')
        for device in (args.phone,args.quest):
            log=adb(device,'logcat','-d','-s','AndroidRuntime:E')
            assert 'FATAL EXCEPTION' not in log,log
        mark('No AndroidRuntime crashes on either test device')
    except Exception as e:
        results.append({'test':'device suite','result':'failed','error':str(e)})
        results_path.write_text(json.dumps(results,indent=2))
        capture('failure')
        raise
    finally:
        adb(args.phone,'shell','am','force-stop','dev.questlink.phone')
        adb(args.phone,'shell','input','keyevent','KEYCODE_WAKEUP')
        adb(args.phone,'shell','wm','user-rotation','lock','0')
        adb(args.phone,'forward','--remove','tcp:42875')
