package dev.questlink.phone;

import android.app.*;
import android.content.*;
import android.content.pm.ServiceInfo;
import android.content.res.Configuration;
import android.graphics.*;
import android.hardware.display.*;
import android.media.*;
import android.media.projection.*;
import android.os.*;
import android.util.DisplayMetrics;
import android.view.*;
import android.net.nsd.*;
import org.json.JSONObject;
import dev.questlink.common.*;
import java.util.UUID;
import java.io.*;
import java.net.*;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicReference;
import dev.questlink.core.*;

public final class ShareService extends Service {
    public static volatile boolean running;
    public static volatile String status="Ready to share", pairingCode;
    private static volatile ShareService current;
    private TrustedStore trusted;
    private volatile String activeCredential="";
    private PlaybackCapture audio;
    private NsdManager.RegistrationListener advertisement;
    private final Handler main=new Handler(Looper.getMainLooper());
    private HandlerThread captureThread;
    private Handler captureHandler;
    private MediaProjection projection;
    private VirtualDisplay display;
    private ImageReader reader;
    private volatile ServerSocket server;
    private volatile Socket peer;
    private volatile SecureChannel channel;
    private volatile boolean alive;
    private volatile int sourceW,sourceH;
    private int captureW,captureH;
    private long lastCapture;
    private boolean captureScheduled;
    private final AtomicReference<byte[]> latest=new AtomicReference<>();
    private final AtomicReference<String> feedback=new AtomicReference<>();
    private final BroadcastReceiver lockReceiver=new BroadcastReceiver() { public void onReceive(Context c,Intent i) { stopSelf(); } };
    @Override public void onCreate() {
        super.onCreate();
        current=this;trusted=new TrustedStore(this);
        NotificationManager nm=getSystemService(NotificationManager.class);
        nm.createNotificationChannel(new NotificationChannel("sharing","Screen sharing",NotificationManager.IMPORTANCE_LOW));
        registerReceiver(lockReceiver,new IntentFilter(Intent.ACTION_SCREEN_OFF));
    }
    @Override public int onStartCommand(Intent intent,int flags,int startId) {
        if(intent==null || "stop".equals(intent.getAction())) { stopSelf(); return START_NOT_STICKY; }
        if(alive) return START_NOT_STICKY;
        PendingIntent open=PendingIntent.getActivity(this,0,new Intent(this,MainActivity.class),PendingIntent.FLAG_IMMUTABLE);
        PendingIntent stop=PendingIntent.getService(this,1,new Intent(this,ShareService.class).setAction("stop"),PendingIntent.FLAG_IMMUTABLE);
        Notification note=new Notification.Builder(this,"sharing").setSmallIcon(R.drawable.ic_link).setContentTitle("QuestLink is sharing your screen")
            .setContentText("Only your paired Quest can connect. Tap Stop to end sharing.").setContentIntent(open).setOngoing(true)
            .addAction(new Notification.Action.Builder(null,"Stop sharing",stop).build()).build();
        startForeground(1,note,ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION);
        try {
            Intent data=intent.getParcelableExtra("capture");
            if(data==null) throw new IllegalArgumentException("Capture consent missing");
            projection=getSystemService(MediaProjectionManager.class).getMediaProjection(intent.getIntExtra("result",0),data);
            projection.registerCallback(new MediaProjection.Callback(){
                @Override public void onStop() { stopSelf(); }
                @Override public void onCapturedContentResize(int width,int height) { resizeCapture(); }
            },main);
            captureThread=new HandlerThread("QuestLinkCapture"); captureThread.start(); captureHandler=new Handler(captureThread.getLooper());
            configureSize(); reader=newReader();
            display=projection.createVirtualDisplay("QuestLink",captureW,captureH,getResources().getDisplayMetrics().densityDpi,DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,reader.getSurface(),null,captureHandler);
            pairingCode=SecureChannel.newCode(); running=alive=true; status="Sharing · waiting for Quest";
            if(intent.getBooleanExtra("audio",false) && checkSelfPermission(android.Manifest.permission.RECORD_AUDIO)==android.content.pm.PackageManager.PERMISSION_GRANTED){audio=new PlaybackCapture(feedback::set);audio.start(projection);}
            advertise();
            new Thread(this::serve,"QuestLinkServer").start();
        } catch(Exception e) { status="Could not share: "+e.getClass().getSimpleName(); stopSelf(); }
        return START_NOT_STICKY;
    }
    private void configureSize() {
        DisplayMetrics metrics=new DisplayMetrics(); getSystemService(WindowManager.class).getDefaultDisplay().getRealMetrics(metrics);
        sourceW=metrics.widthPixels; sourceH=metrics.heightPixels;
        float scale=Math.min(1f,1280f/Math.max(sourceW,sourceH));
        captureW=Math.max(2,Math.round(sourceW*scale)); captureH=Math.max(2,Math.round(sourceH*scale));
    }
    private ImageReader newReader() {
        ImageReader r=ImageReader.newInstance(captureW,captureH,PixelFormat.RGBA_8888,2);
        r.setOnImageAvailableListener(this::onImage,captureHandler); return r;
    }
    @Override public void onConfigurationChanged(Configuration c) { super.onConfigurationChanged(c); resizeCapture(); }
    private void resizeCapture() {
        if(captureHandler==null) return;
        captureHandler.post(()->{
            if(!alive || display==null) return;
            int oldW=sourceW,oldH=sourceH; configureSize();
            if(oldW==sourceW && oldH==sourceH) return;
            latest.set(null); captureScheduled=false; lastCapture=0; ImageReader old=reader; reader=newReader();
            display.resize(captureW,captureH,getResources().getDisplayMetrics().densityDpi); display.setSurface(reader.getSurface()); old.close();
        });
    }
    private void onImage(ImageReader r) {
        if(r!=reader || !alive) return;
        long wait=100-(SystemClock.elapsedRealtime()-lastCapture);
        if(wait>0) {
            if(!captureScheduled) {
                captureScheduled=true;
                captureHandler.postDelayed(()->{captureScheduled=false; if(alive && r==reader) onImage(r);},wait);
            }
            return;
        }
        try(Image frame=r.acquireLatestImage()) {
            if(frame==null) return;
            lastCapture=SystemClock.elapsedRealtime();
            Image.Plane plane=frame.getPlanes()[0]; ByteBuffer pixels=plane.getBuffer();
            int padded=plane.getRowStride()/plane.getPixelStride();
            Bitmap wide=Bitmap.createBitmap(padded,frame.getHeight(),Bitmap.Config.ARGB_8888); wide.copyPixelsFromBuffer(pixels);
            Bitmap bitmap=Bitmap.createBitmap(wide,0,0,frame.getWidth(),frame.getHeight());
            ByteArrayOutputStream bytes=new ByteArrayOutputStream(); DataOutputStream out=new DataOutputStream(bytes);
            out.writeInt(sourceW); out.writeInt(sourceH); out.writeLong(SystemClock.elapsedRealtime()); bitmap.compress(Bitmap.CompressFormat.JPEG,68,bytes);
            bitmap.recycle(); if(wide!=bitmap) wide.recycle(); latest.set(bytes.toByteArray());
        } catch(Exception e) { feedback.set("Capture paused. Try restarting sharing."); }
    }
    private void serve() {
        try(ServerSocket listener=new ServerSocket()) {
            server=listener; listener.setReuseAddress(true); listener.bind(new InetSocketAddress(SecureChannel.PORT));
            while(alive) {
                Socket socket=listener.accept(); peer=socket;
                try {
                    socket.setSoTimeout(8000); socket.setTcpNoDelay(true);
                    SecureChannel.Accepted accepted=SecureChannel.accept(socket.getInputStream(),socket.getOutputStream(),id->{
                        if(id.isEmpty())return pairingCode;
                        try{TrustedStore.Device device=trusted.find(id);return device==null?null:device.secret;}catch(IOException e){return null;}
                    });
                    SecureChannel secure=accepted.channel;
                    SecureChannel.Packet hello=secure.receive();
                    if(hello.type!=SecureChannel.HELLO || hello.data.length>4096)throw new IOException("Expected client hello");
                    JSONObject request=new JSONObject(new String(hello.data,StandardCharsets.UTF_8));
                    String credentialId=accepted.credentialId;
                    JSONObject welcome=new JSONObject().put("phoneId",trusted.identity()).put("name",android.os.Build.MODEL).put("audio",audio!=null && audio.available());
                    if(credentialId.isEmpty() && request.optBoolean("remember",false)){
                        String name=request.optString("name","Quest").replaceAll("[\\p{Cntrl}]","");if(name.length()>60)name=name.substring(0,60);
                        String clientId=request.optString("deviceId","");if(!clientId.matches("[a-f0-9-]{36}"))throw new IOException("Invalid client identity");
                        credentialId=UUID.randomUUID().toString();String secret=SecureChannel.newCode()+SecureChannel.newCode();
                        try{trusted.put(new TrustedStore.Device(credentialId,name,secret,"",clientId));welcome.put("secret",secret);}
                        catch(IOException e){credentialId="";welcome.put("notice",e.getMessage());}
                    }
                    activeCredential=credentialId;
                    if(!credentialId.isEmpty() && trusted.find(credentialId)==null)throw new IOException("Device was forgotten");
                    welcome.put("credentialId",credentialId);secure.send(SecureChannel.WELCOME,welcome.toString().getBytes(StandardCharsets.UTF_8));
                    if(!alive) break;
                    if(audio!=null)audio.clear();
                    channel=secure; socket.setSoTimeout(12000); status="Connected · Quest is viewing";
                    Thread sender=new Thread(()->sendFrames(socket,secure),"QuestLinkFrames"); sender.start();
                    while(alive && !socket.isClosed()) {
                        SecureChannel.Packet packet=secure.receive();
                        if(packet.type==SecureChannel.COMMAND) {
                            Control control=Control.decode(packet.data);
                            main.post(()->{ if(alive && channel==secure && !socket.isClosed()) RemoteControlService.execute(control,sourceW,sourceH,feedback::set); });
                        } else if(packet.type==SecureChannel.TOUCH){
                            TouchGesture gesture=TouchGesture.decode(packet.data);
                            main.post(()->{if(alive && channel==secure && !socket.isClosed())RemoteControlService.gesture(gesture,sourceW,sourceH,()->alive && channel==secure && !socket.isClosed(),feedback::set);});
                        } else if(packet.type!=SecureChannel.PING) throw new IOException("Unexpected message");
                    }
                } catch(Exception e) { if(alive) status="Sharing · waiting for Quest"; }
                finally { channel=null; activeCredential=""; close(socket); peer=null; }
                // A short fixed delay also limits failed pairing attempts without persisting a lockout.
                if(alive) Thread.sleep(400);
            }
        } catch(Exception e) { if(alive) { status="Connection stopped: "+e.getClass().getSimpleName(); main.post(this::stopSelf); } }
    }
    private void sendFrames(Socket socket,SecureChannel secure) {
        long lastStatus=0;
        byte[] lastSent=null;
        try {
            while(alive && !socket.isClosed() && channel==secure) {
                String message=feedback.getAndSet(null);
                if(message!=null || SystemClock.elapsedRealtime()-lastStatus>2000) {
                    if(message==null) message=RemoteControlService.available()?"Connected · control ready":"Connected · view-only (enable phone Accessibility for control)";
                    secure.send(SecureChannel.STATUS,message.getBytes(StandardCharsets.UTF_8)); lastStatus=SystemClock.elapsedRealtime();
                }
                if(audio!=null){for(int n=0;n<5;n++){byte[] pcm=audio.poll();if(pcm==null)break;secure.send(SecureChannel.AUDIO,pcm);}}
                byte[] frame=latest.get();
                if(frame!=null && frame!=lastSent) { secure.send(SecureChannel.FRAME,frame); lastSent=frame; }
                Thread.sleep(8);
            }
        } catch(Exception ignored) { close(socket); }
    }
    private static void close(Socket socket) { try { socket.close(); } catch(IOException ignored) { } }
    public static void forgetConnected(String id){
        ShareService s=current;if(s==null)return;
        // A forgotten peer may remember the key used for its original pairing, too.
        if(s.alive)pairingCode=SecureChannel.newCode();
        if((id==null || s.activeCredential.isEmpty() || id.equals(s.activeCredential)) && s.peer!=null)close(s.peer);
    }
    private void advertise(){
        NsdServiceInfo info=new NsdServiceInfo();info.setServiceType(PhoneDiscovery.TYPE);info.setServiceName("QuestLink-"+trusted.identity().substring(0,8));info.setPort(SecureChannel.PORT);info.setAttribute("id",trusted.identity());
        advertisement=new NsdManager.RegistrationListener(){public void onServiceRegistered(NsdServiceInfo i){}public void onRegistrationFailed(NsdServiceInfo i,int e){}public void onServiceUnregistered(NsdServiceInfo i){}public void onUnregistrationFailed(NsdServiceInfo i,int e){}};
        try{getSystemService(NsdManager.class).registerService(info,NsdManager.PROTOCOL_DNS_SD,advertisement);}catch(RuntimeException ignored){}
    }
    @Override public void onDestroy() {
        alive=running=false; pairingCode=null; channel=null;
        if(current==this)current=null;
        if(audio!=null)audio.close();
        if(advertisement!=null)try{getSystemService(NsdManager.class).unregisterService(advertisement);}catch(RuntimeException ignored){}
        if(status.startsWith("Sharing") || status.startsWith("Connected")) status="Sharing stopped";
        if(peer!=null) close(peer);
        try { if(server!=null) server.close(); } catch(IOException ignored) { }
        if(captureHandler!=null) {
            captureHandler.post(()->{ if(display!=null) display.release(); if(reader!=null) reader.close(); });
            captureThread.quitSafely();
        }
        if(projection!=null) projection.stop();
        latest.set(null); unregisterReceiver(lockReceiver); stopForeground(STOP_FOREGROUND_REMOVE); super.onDestroy();
    }
    @Override public IBinder onBind(Intent intent) { return null; }
}
