"""Android 16 capture-consent, rotation and network probe on a disposable emulator."""
import os, re, subprocess, time, xml.etree.ElementTree as ET
from pathlib import Path

adb=os.environ['ANDROID_HOME']+'/platform-tools/adb.exe'
serial='emulator-5558'
jdk=next(Path('.tools/jdk').iterdir())/'bin'
def run(*a):return subprocess.check_output([adb,'-s',serial,*map(str,a)],timeout=20).decode(errors='replace')
def nodes():
    for _ in range(4):
        if 'dumped' in run('shell','uiautomator','dump','/sdcard/probe.xml'):break
        time.sleep(.5)
    return list(ET.fromstring(run('shell','cat','/sdcard/probe.xml')).iter('node'))
def tap(text):
    n=None
    for _ in range(5):
        all_nodes=nodes();n=next((n for n in all_nodes if n.get('text','').casefold()==text.casefold()),None)
        if n is not None:break
        time.sleep(.5)
    assert n is not None,'Missing '+text+': '+str([n.get('text') for n in all_nodes if n.get('text')])
    a,b,c,d=map(int,re.findall(r'\d+',n.get('bounds')))
    run('shell','input','tap',(a+c)//2,(b+d)//2)
def texts():return '\n'.join(n.get('text','') for n in nodes())
def deny_notifications():
    denial=next((n.get('text') for n in nodes() if 'permission_deny' in n.get('resource-id','')),None)
    if denial:tap(denial)

def screen_only():
    if 'Share app playback audio?' in texts():tap('Screen only')

try:
    run('shell','input','keyevent','KEYCODE_WAKEUP');run('shell','wm','dismiss-keyguard')
    run('shell','input','keyevent','KEYCODE_BACK')
    run('shell','settings','put','system','accelerometer_rotation','0')
    run('shell','wm','user-rotation','lock','0')
    run('shell','am','force-stop','dev.questlink.phone')
    run('shell','am','start','-n','dev.questlink.phone/.MainActivity')
    tap('Start sharing')
    deny_notifications()
    screen_only()
    time.sleep(.5)
    tap('Cancel')
    assert 'TYPE_SCREEN_CAPTURE' not in run('shell','dumpsys','media_projection')
    print('PASS: notification denial followed by capture cancellation starts no projection',flush=True)
    tap('Start sharing')
    deny_notifications()
    screen_only()
    time.sleep(.5)
    # Android 16 calls the consent action 'Share screen'.
    t=texts()
    tap('Share screen' if 'Share screen' in t else 'Start')
    code_match=None
    for _ in range(4):
        code_match=re.search(r'[A-HJ-NP-Z2-9]{5}(?:-[A-HJ-NP-Z2-9]{5}){3}',texts())
        if code_match:break
        run('shell','input','swipe',540,1800,540,800,300)
    assert code_match,'Pairing key missing'
    code=code_match.group()
    assert 'TYPE_SCREEN_CAPTURE' in run('shell','dumpsys','media_projection')
    print('PASS: Android 16 entire-screen consent starts capture after notification denial',flush=True)
    run('forward','tcp:42876','tcp:42875')
    run('shell','am','start','-n','dev.questlink.fixture/.TestActivity')
    Path('.tools/probe').mkdir(exist_ok=True)
    subprocess.run([str(jdk/'javac.exe'),'-cp','core/build/classes/java/main','-d','.tools/probe','scripts/StreamProbe.java'],check=True)
    proc=subprocess.Popen([str(jdk/'java.exe'),'-cp','core/build/classes/java/main;.tools/probe','StreamProbe','42876'],stdin=subprocess.PIPE,stdout=subprocess.PIPE,stderr=subprocess.STDOUT,text=True)
    proc.stdin.write(code+'\n');proc.stdin.flush();proc.stdin.close();proc.stdin=None
    time.sleep(6)
    run('shell','wm','user-rotation','lock','1')
    log,_=proc.communicate(timeout=40)
    print(log,flush=True)
    assert proc.returncode==0
    assert 'FATAL EXCEPTION' not in run('logcat','-d','-s','AndroidRuntime:E')
    print('PASS: no Android 16 runtime crash',flush=True)
finally:
    run('shell','am','force-stop','dev.questlink.phone')
    run('shell','wm','user-rotation','lock','0')
    subprocess.run([adb,'-s',serial,'forward','--remove','tcp:42876'],capture_output=True)
