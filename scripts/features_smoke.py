"""v0.2 actual-app tests. Disposable Android + Meta Spatial Simulator only."""
import device_smoke as h
import subprocess,time,re,json
from pathlib import Path

h.results_path=h.out/'feature-results.json'
a=h.args
def phone(*argv):return h.adb(a.phone,*argv)
def quest(*argv):return h.adb(a.quest,*argv)
def mark(name):h.mark(name)
def restart_fixture(activity):
    phone('shell','am','force-stop','dev.questlink.fixture')
    phone('shell','am','start','-W','-n','dev.questlink.fixture/.'+activity)
    time.sleep(1)
def saved_reconnect(require_control=True):
    h.tap_quest('Saved phones')
    h.tap_quest(phone('shell','getprop','ro.product.model').strip())
    node=next(n for n in h.quest_nodes() if n.get('text','')=='RECONNECT')
    x1,y1,x2,y2=node['bounds'];quest('shell','input','tap',(x1+x2)//2,(y1+y2)//2)
    h.wait_quest('control ready' if require_control else 'Connected')
def gesture_tool(text):
    # The second toolbar scrolls horizontally in narrow Quest panels.
    for n in range(3):
        nodes=h.quest_nodes()
        node=next((n for n in nodes if n.get('text','')==text),None)
        if node:
            x1,y1,x2,y2=node['bounds']
            if x2>x1 and y2>y1:
                h.tap_quest(text);return
        bar=next(n for n in nodes if n.get('text','') in ('Scroll down','Scroll up','Zoom +','Zoom −'))
        x1,y1,x2,y2=bar['bounds'];view=next(n for n in nodes if n.get('content_desc','').startswith('Phone screen.'))
        l,t,r,b=view['bounds'];quest('shell','input','swipe',r-10,(y1+y2)//2,l+10,(y1+y2)//2,400)
    raise AssertionError('Missing gesture control '+text)

try:
    for d in (a.phone,a.quest):h.adb(d,'logcat','-c')
    phone('shell','input','keyevent','KEYCODE_WAKEUP');phone('shell','wm','dismiss-keyguard');phone('shell','wm','user-rotation','lock','0')
    phone('shell','am','force-stop','dev.questlink.phone');quest('shell','am','force-stop','dev.questlink.quest')
    phone('shell','pm','grant','dev.questlink.phone','android.permission.RECORD_AUDIO')
    phone('shell','pm','grant','dev.questlink.phone','android.permission.POST_NOTIFICATIONS')
    phone('shell','settings','put','secure','enabled_accessibility_services','dev.questlink.phone/dev.questlink.phone.RemoteControlService')
    phone('shell','settings','put','secure','accessibility_enabled','1')
    phone('forward','tcp:42875','tcp:42875')
    code=h.start_share();h.meta('app','launch','dev.questlink.quest');h.pair(code);h.wait_quest('control ready')
    mark('v2 remembered pairing establishes control')
    restart_fixture('GestureActivity')
    gesture_tool('Zoom +');h.wait_phone('Pointers: 2; gestures: 1; zoom: in')
    gesture_tool('Zoom −');h.wait_phone('Pointers: 2; gestures: 2; zoom: out')
    mark('Zoom buttons produce two real phone pointers and opposite pinch directions')
    gesture_tool('Two-finger drag')
    nodes=h.quest_nodes();x1,y1=h.mapped_point(540,1500,nodes);x2,y2=h.mapped_point(540,1000,nodes)
    quest('shell','input','swipe',x1,y1,x2,y2,400)
    h.wait_phone('Pointers: 2; gestures: 3; zoom: steady')
    text=h.phone_text();assert int(re.search(r'vertical: (-?\d+)',text)[1])<-200,text
    mark('Two-finger drag crosses Meta panel, network and AccessibilityService')
    gesture_tool('Two-finger drag')
    restart_fixture('TestActivity');gesture_tool('Scroll down');time.sleep(.7)
    first=h.phone_text();assert 'Scroll item 1\n' not in first,first
    gesture_tool('Scroll up');time.sleep(.7);assert min(map(int,re.findall(r'Scroll item (\d+)',h.phone_text())))<min(map(int,re.findall(r'Scroll item (\d+)',first)))
    mark('Dedicated scroll down/up move phone list in both directions')
    h.capture('meta-v2-controls')
    h.tap_quest('Disconnect');restart_fixture('AudioActivity')
    jdk=next(Path('.tools/jdk').iterdir())/'bin';Path('.tools/probe').mkdir(exist_ok=True)
    subprocess.run([str(jdk/'javac.exe'),'-cp','core/build/classes/java/main','-d','.tools/probe','scripts/AudioProbe.java'],check=True)
    probe=subprocess.run([str(jdk/'java.exe'),'-cp','core/build/classes/java/main;.tools/probe','AudioProbe'],input=code+'\n',text=True,capture_output=True,timeout=20)
    (h.out/'audio-capture-test.log').write_text(probe.stdout+probe.stderr);assert probe.returncode==0,probe.stdout+probe.stderr
    mark('Permitted 1000 Hz app audio captured as encrypted 48 kHz stereo PCM')
    saved_reconnect();h.tap_quest('Mute audio');h.tap_quest('Unmute')
    mark('Remembered reconnect and viewer mute controls work during audio playback')
    # Restart both processes and replace the ephemeral session key.
    phone('shell','am','force-stop','dev.questlink.fixture');phone('shell','am','force-stop','dev.questlink.phone')
    h.wait_quest('Connection ended');new_code=h.start_share();assert new_code!=code
    quest('shell','am','force-stop','dev.questlink.quest');h.meta('app','launch','dev.questlink.quest');saved_reconnect(False)
    mark('Encrypted pairings survive both app process restarts and a new capture session')
    # Android intentionally disables Accessibility after force-stop. Pairing remains valid
    # independently; re-enable control on this disposable test phone for later checks.
    phone('shell','settings','put','secure','enabled_accessibility_services','dev.questlink.phone/dev.questlink.phone.RemoteControlService')
    phone('shell','settings','put','secure','accessibility_enabled','1')
    h.wait_quest('control ready')
    # Phone revocation must disconnect an active saved peer and deny its next handshake.
    phone('shell','am','start','-W','-n','dev.questlink.phone/.MainActivity');h.tap_phone('Saved headsets')
    h.tap_phone(quest('shell','getprop','ro.product.model').strip());h.tap_phone('Forget headset');h.wait_quest('Connection ended')
    h.tap_quest('Reconnect');h.wait_quest('Connection ended')
    mark('Forgetting headset on phone immediately disconnects and rejects its saved credential')
    h.tap_quest('Saved phones');h.tap_quest(phone('shell','getprop','ro.product.model').strip());h.tap_quest('Forget phone')
    h.tap_quest('Saved phones');nodes=h.quest_nodes();assert not any(n.get('text')==phone('shell','getprop','ro.product.model').strip() for n in nodes)
    h.tap_quest('Pair a new phone')
    mark('Forget phone removes remembered entry on Quest')
    h.pair(new_code);h.wait_quest('Connection ended');mark('Forgetting headset also rotates the enrollment key')
    fresh_code=re.search(r'[A-HJ-NP-Z2-9]{5}(?:-[A-HJ-NP-Z2-9]{5}){3}',h.phone_text()).group()
    h.pair(fresh_code);h.wait_quest('control ready');mark('Fresh pairing succeeds after revocation')
    for d in (a.phone,a.quest):assert 'FATAL EXCEPTION' not in h.adb(d,'logcat','-d','-s','AndroidRuntime:E')
    mark('No Android runtime crashes during v2 feature tests')
except Exception as e:
    h.results.append({'test':'v2 feature suite','result':'failed','error':str(e)});h.results_path.write_text(json.dumps(h.results,indent=2));h.capture('features-failure');raise
finally:
    phone('shell','am','force-stop','dev.questlink.fixture');phone('shell','am','force-stop','dev.questlink.phone');phone('forward','--remove','tcp:42875')
