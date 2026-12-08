"""Verify audio permission denial leaves capture opt-in and screen-only usable."""
import device_smoke as h
import time
a=h.args
try:
    h.adb(a.phone,'shell','input','keyevent','KEYCODE_WAKEUP')
    h.adb(a.phone,'shell','wm','dismiss-keyguard')
    h.adb(a.phone,'shell','am','force-stop','dev.questlink.phone')
    h.adb(a.phone,'shell','pm','clear','dev.questlink.phone')
    h.adb(a.phone,'shell','pm','grant','dev.questlink.phone','android.permission.POST_NOTIFICATIONS')
    h.adb(a.phone,'shell','am','start','-W','-n','dev.questlink.phone/.MainActivity')
    h.tap_phone('Start sharing');h.tap_phone('Continue')
    node=next(n for n in h.phone_nodes() if 'permission_deny' in n.get('resource-id',''))
    h.tap_phone(node.get('text'));h.tap_phone('Cancel')
    assert 'TYPE_SCREEN_CAPTURE' not in h.adb(a.phone,'shell','dumpsys','media_projection')
    node=next(n for n in h.phone_nodes() if n.get('text')=='Share phone audio')
    assert node.get('checked')=='false'
    print('PASS: denying RECORD_AUDIO disables audio; cancelling capture starts no projection',flush=True)
    h.start_share()
    assert 'TYPE_SCREEN_CAPTURE' in h.adb(a.phone,'shell','dumpsys','media_projection')
    assert 'android.permission.RECORD_AUDIO: granted=false' in h.adb(a.phone,'shell','dumpsys','package','dev.questlink.phone')
    print('PASS: screen-only sharing starts without audio permission',flush=True)
finally:h.adb(a.phone,'shell','am','force-stop','dev.questlink.phone')
