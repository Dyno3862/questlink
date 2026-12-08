package dev.questlink.quest;

import android.app.*;
import android.os.*;
import android.graphics.*;
import android.view.*;
import dev.questlink.core.*;
import dev.questlink.common.TrustedStore;
import dev.questlink.common.PhoneDiscovery;
import android.net.nsd.*;
import java.util.*;

/** No test hooks are included in the delivered APK. Runs against Android's actual view/audio APIs. */
public final class DeveloperTests extends Instrumentation {
    private final ArrayList<String> passed=new ArrayList<>();
    private void check(boolean ok,String message){if(!ok)throw new AssertionError(message);}
    private void pass(String name){passed.add(name);Bundle b=new Bundle();b.putString("stream","PASS: "+name+"\n");sendStatus(0,b);}
    @Override public void onCreate(Bundle arguments){super.onCreate(arguments);start();}
    @Override public void onStart(){
        Bundle result=new Bundle();
        try{
            final Throwable[] failure={null};runOnMainSync(()->{try{pointers();}catch(Throwable e){failure[0]=e;}});if(failure[0]!=null)throw new AssertionError(failure[0]);
            AudioSink audio=new AudioSink(false);try{for(int n=0;n<50;n++){byte[] pcm=new byte[3840];for(int i=0;i<960;i++){short sample=(short)(Math.sin(2*Math.PI*1000*i/48000)*4000);for(int channel=0;channel<2;channel++){int offset=i*4+channel*2;pcm[offset]=(byte)sample;pcm[offset+1]=(byte)(sample>>8);}}audio.offer(new AudioPacket(n,pcm));Thread.sleep(20);}check(audio.framesPlayed()>12000,"AudioTrack did not advance");audio.mute(true);audio.mute(false);pass("48 kHz stereo AudioTrack playback and mute");}finally{audio.close();}
            TrustedStore a=new TrustedStore(getTargetContext());String id=UUID.randomUUID().toString(),secret=SecureChannel.newCode()+SecureChannel.newCode();
            try{a.put(new TrustedStore.Device(id,"Instrumentation device",secret,"192.0.2.1",UUID.randomUUID().toString()));TrustedStore b=new TrustedStore(getTargetContext());check(b.find(id).secret.equals(secret),"Saved credential missing");String raw=getTargetContext().getSharedPreferences("trusted_devices_v2",0).getString("vault","");check(!raw.contains(secret),"Secret stored as plaintext");byte[] bytes=android.util.Base64.decode(raw,0);check(!new String(bytes,java.nio.charset.StandardCharsets.UTF_8).contains(secret),"Vault merely base64");a.forget(id);check(b.find(id)==null,"Forget failed");pass("Android Keystore encrypted storage persists across instances and forgets credentials");}finally{a.forget(id);}
            discovery();
            result.putString("stream",String.join("\n",passed)+"\nALL "+passed.size()+" ANDROID TESTS PASSED\n");finish(Activity.RESULT_OK,result);
        }catch(Throwable e){result.putString("stream","FAILED: "+android.util.Log.getStackTraceString(e));finish(Activity.RESULT_CANCELED,result);}
    }
    private void discovery()throws Exception{
        String id=UUID.randomUUID().toString();NsdManager manager=getTargetContext().getSystemService(NsdManager.class);PhoneDiscovery discovery=new PhoneDiscovery(getTargetContext());
        java.util.concurrent.CountDownLatch registered=new java.util.concurrent.CountDownLatch(1);
        NsdManager.RegistrationListener listener=new NsdManager.RegistrationListener(){public void onServiceRegistered(NsdServiceInfo i){registered.countDown();}public void onRegistrationFailed(NsdServiceInfo i,int e){}public void onServiceUnregistered(NsdServiceInfo i){}public void onUnregistrationFailed(NsdServiceInfo i,int e){}};
        NsdServiceInfo info=new NsdServiceInfo();info.setServiceName("QuestLinkTest-"+id.substring(0,8));info.setServiceType(PhoneDiscovery.TYPE);info.setPort(42875);info.setAttribute("id",id);
        try{manager.registerService(info,NsdManager.PROTOCOL_DNS_SD,listener);check(registered.await(8,java.util.concurrent.TimeUnit.SECONDS),"NSD registration failed");discovery.start();long end=System.currentTimeMillis()+10000;while(discovery.address(id,"").isEmpty() && System.currentTimeMillis()<end)Thread.sleep(100);check(!discovery.address(id,"").isEmpty(),"NSD identity not resolved");check(discovery.address("unknown","192.0.2.1").equals("192.0.2.1"),"Last-address fallback failed");pass("Android mDNS discovery resolves phone identity and retains address fallback");}finally{discovery.stop();manager.unregisterService(listener);}
    }
    private void pointers(){
        ArrayList<TouchGesture> sent=new ArrayList<>();RemoteScreen view=new RemoteScreen(getTargetContext(),sent::add);view.layout(0,0,400,800);view.frame(Bitmap.createBitmap(400,800,Bitmap.Config.ARGB_8888),1080,2160);Bitmap target=Bitmap.createBitmap(400,800,Bitmap.Config.ARGB_8888);view.draw(new Canvas(target));
        event(view,0,MotionEvent.ACTION_DOWN,new float[][]{{140,400}});event(view,20,MotionEvent.ACTION_POINTER_DOWN|(1<<8),new float[][]{{140,400},{260,400}});event(view,150,MotionEvent.ACTION_MOVE,new float[][]{{90,420},{310,420}});event(view,300,MotionEvent.ACTION_POINTER_UP|(1<<8),new float[][]{{80,430},{320,430}});event(view,320,MotionEvent.ACTION_UP,new float[][]{{80,430}});
        check(sent.size()==1 && sent.get(0).strokes.size()==2,"Two actual pointers not preserved");check(sent.get(0).strokes.get(1).start==20,"Pointer timing lost");check(sent.get(0).strokes.get(0).points.length>=6,"Curved path lost");pass("Native multi-pointer MotionEvents preserve both paths and staggered timing");
        sent.clear();event(view,0,0,new float[][]{{140,400}});event(view,10,5|(1<<8),new float[][]{{140,400},{260,400}});event(view,100,6|(1<<8),new float[][]{{140,400},{270,400}});event(view,150,5|(1<<8),new float[][]{{140,400},{280,400}});event(view,250,6|(1<<8),new float[][]{{140,400},{300,400}});event(view,300,1,new float[][]{{140,400}});check(sent.get(0).strokes.size()==3 && sent.get(0).strokes.get(1).start==10 && sent.get(0).strokes.get(2).start==150,"Reused pointer ID overwrote a previous contact");pass("Lifted and retouched pointer IDs retain separate contacts");
        sent.clear();view.twoFinger(true);event(view,0,0,new float[][]{{200,400}});event(view,200,1,new float[][]{{200,200}});check(sent.size()==1 && sent.get(0).strokes.size()==2,"Two finger fallback missing");pass("Single-pointer two-finger drag fallback");
        sent.clear();event(view,0,0,new float[][]{{200,400}});event(view,10,3,new float[][]{{200,400}});event(view,20,1,new float[][]{{200,400}});check(sent.isEmpty(),"Cancelled gesture sent");event(view,0,0,new float[][]{{200,400}});view.frame(Bitmap.createBitmap(800,400,Bitmap.Config.ARGB_8888),2160,1080);event(view,20,1,new float[][]{{200,400}});check(sent.isEmpty(),"Stale rotation gesture sent");pass("Cancelled and rotated gestures discarded");
        MotionEvent.PointerProperties prop=new MotionEvent.PointerProperties();prop.id=0;prop.toolType=MotionEvent.TOOL_TYPE_MOUSE;MotionEvent.PointerCoords coord=new MotionEvent.PointerCoords();coord.x=200;coord.y=400;coord.setAxisValue(MotionEvent.AXIS_VSCROLL,-1);coord.setAxisValue(MotionEvent.AXIS_HSCROLL,1);
        MotionEvent wheel=MotionEvent.obtain(0,0,MotionEvent.ACTION_SCROLL,1,new MotionEvent.PointerProperties[]{prop},new MotionEvent.PointerCoords[]{coord},0,0,1,1,0,0,InputDevice.SOURCE_MOUSE,0);view.onGenericMotionEvent(wheel);wheel.recycle();check(sent.size()==1,"Wheel not translated");float[] path=sent.get(0).strokes.get(0).points;check(path[3]<path[1] && path[2]<path[0],"Wheel must reveal content below/right for V=-1 H=+1");pass("Horizontal and vertical native mouse-wheel scrolling");view.clear();target.recycle();
    }
    private void event(RemoteScreen view,long time,int action,float[][] xy){MotionEvent.PointerProperties[] props=new MotionEvent.PointerProperties[xy.length];MotionEvent.PointerCoords[] coords=new MotionEvent.PointerCoords[xy.length];for(int i=0;i<xy.length;i++){props[i]=new MotionEvent.PointerProperties();props[i].id=i;props[i].toolType=MotionEvent.TOOL_TYPE_FINGER;coords[i]=new MotionEvent.PointerCoords();coords[i].x=xy[i][0];coords[i].y=xy[i][1];coords[i].pressure=1;coords[i].size=1;}MotionEvent e=MotionEvent.obtain(1000,1000+time,action,xy.length,props,coords,0,0,1,1,0,0,InputDevice.SOURCE_TOUCHSCREEN,0);view.onTouchEvent(e);e.recycle();}
}
