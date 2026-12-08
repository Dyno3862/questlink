"""Two devices on the emulator's shared Wi-Fi, with NO ADB TCP forwarding."""
import device_smoke as h
import re,json,time
a=h.args
h.results_path=h.out/'wifi-results.json'
def phone(*args):return h.adb(a.phone,*args)
def quest(*args):return h.adb(a.quest,*args)
def no_capture():assert 'TYPE_SCREEN_CAPTURE' not in phone('shell','dumpsys','media_projection')
def codes():
    left=re.search(r'\b[0-9]{3} [0-9]{3}\b',h.phone_text())
    right=next((n.get('text') for n in h.quest_nodes() if re.fullmatch(r'[0-9]{3} [0-9]{3}',n.get('text',''))),None)
    assert left and right and left[0]==right,'Pairing codes differ or are absent'
def search():
    h.tap_quest('Search Wi-Fi')
    for _ in range(6):
        node=next((n for n in h.quest_nodes() if ip in n.get('text','') and model in n.get('text','')),None)
        if node:break
        time.sleep(1)
    assert node,'Phone was not discovered on shared Wi-Fi'
    h.tap_quest(node['text']);time.sleep(1);codes()
def reconnect():
    h.tap_quest('Saved phones');h.tap_quest(model)
    node=next(n for n in h.quest_nodes() if n.get('text')=='RECONNECT');x1,y1,x2,y2=node['bounds'];quest('shell','input','tap',(x1+x2)//2,(y1+y2)//2)
def approve_capture():
    text=h.phone_text();h.tap_phone('Share screen' if 'Share screen' in text else 'Start');h.wait_quest('control ready')
try:
    assert not h.adb(a.phone,'forward','--list').strip(),'Remove test port forwards before running Wi-Fi test'
    for serial,module in [(a.phone,'phone'),(a.quest,'quest'),(a.phone,'fixture')]:h.adb(serial,'install','-r',f'{module}/build/outputs/apk/debug/{module}-debug.apk')
    for serial,package in [(a.phone,'dev.questlink.phone'),(a.quest,'dev.questlink.quest')]:h.adb(serial,'shell','pm','clear',package);h.adb(serial,'logcat','-c');h.adb(serial,'shell','input','keyevent','KEYCODE_WAKEUP');h.adb(serial,'shell','wm','dismiss-keyguard')
    phone('shell','pm','grant','dev.questlink.phone','android.permission.POST_NOTIFICATIONS');phone('shell','pm','grant','dev.questlink.phone','android.permission.RECORD_AUDIO')
    phone('shell','settings','put','secure','enabled_accessibility_services','dev.questlink.phone/dev.questlink.phone.RemoteControlService');phone('shell','settings','put','secure','accessibility_enabled','1')
    phone('shell','am','start','-W','-n','dev.questlink.phone/.MainActivity');h.meta('app','launch','dev.questlink.quest')
    ip=re.search(r'inet (\d+\.\d+\.\d+\.\d+)/',phone('shell','ip','-4','addr','show','wlan0'))[1];model=phone('shell','getprop','ro.product.model').strip()
    quest_ip=re.search(r'inet (\d+\.\d+\.\d+\.\d+)/',quest('shell','ip','-4','addr','show','wlan0'))[1];assert ip!=quest_ip
    no_capture();search();h.mark('Wi-Fi discovery finds a separate device before capture; codes match without PC port forwarding')
    h.tap_quest("Don't match");h.wait_quest('Connection ended');no_capture();h.mark('Rejecting a code on Quest cancels pairing without screen capture')
    search();h.tap_quest('Codes match');no_capture();assert 'Do these codes match?' in h.phone_text();h.mark('Quest confirmation alone cannot start screen sharing')
    h.tap_phone("Don't match");h.wait_quest('Connection ended');no_capture();h.mark('Rejecting a code on phone cancels pairing without capture')
    search();h.tap_quest('Codes match');h.tap_phone('Codes match');no_capture();h.mark('Both code confirmations lead to Android consent; no projection before consent')
    approve_capture();h.mark('Confirmed Wi-Fi pairing starts encrypted screen sharing after Android approval')
    phone('shell','am','start','-W','-n','dev.questlink.fixture/.TestActivity');h.remote_tap('Taps: 0');h.wait_phone('Taps: 1');h.mark('Remote tap crosses the shared Wi-Fi between separate devices')
    h.capture('meta-wifi-connected')
    h.tap_quest('Disconnect');reconnect();h.wait_quest('control ready');h.mark('Saved device reconnects over Wi-Fi without re-entering a key')
    phone('shell','am','start','-W','-n','dev.questlink.phone/.MainActivity');h.tap_phone('Stop sharing');h.wait_quest('Connection ended');no_capture()
    reconnect();h.tap_phone('Cancel');h.wait_quest('Connection ended');no_capture();h.mark('Declining renewed Android capture consent keeps sharing stopped')
    reconnect();approve_capture();phone('shell','input','keyevent','KEYCODE_SLEEP');h.wait_quest('Connection ended');no_capture();h.mark('Phone lock revokes the Wi-Fi sharing session')
    for serial in [a.phone,a.quest]:assert 'FATAL EXCEPTION' not in h.adb(serial,'logcat','-d','-s','AndroidRuntime:E')
    h.mark('No Android runtime crashes in Wi-Fi pairing/control tests')
    (h.out/'wifi-network.json').write_text(json.dumps({'phone_wifi':ip,'quest_wifi':quest_ip,'adb_tcp_forwarding':False},indent=2))
except Exception as e:
    h.results.append({'test':'Wi-Fi suite','result':'failed','error':str(e)});h.results_path.write_text(json.dumps(h.results,indent=2));h.capture('wifi-failure');raise
finally:
    phone('shell','am','force-stop','dev.questlink.phone');phone('shell','input','keyevent','KEYCODE_WAKEUP')
