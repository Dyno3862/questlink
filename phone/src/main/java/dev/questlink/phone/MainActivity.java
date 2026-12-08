package dev.questlink.phone;

import android.app.*;
import android.content.*;
import android.graphics.Color;
import android.media.projection.*;
import android.os.*;
import android.provider.Settings;
import android.view.*;
import android.widget.*;
import java.net.*;
import java.util.*;
import dev.questlink.core.SecureChannel;
import dev.questlink.common.*;
import java.util.concurrent.CompletableFuture;

public final class MainActivity extends Activity {
    private TextView status, address, key, control;
    private Button start, stop;
    private CheckBox shareAudio;
    private TextView wifiStatus;
    private PairingServer pairingServer;
    private AlertDialog comparison;
    private CompletableFuture<Boolean> captureRequest,comparisonDecision;
    private boolean resumed;
    private AppUpdater updater;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable refresh = new Runnable() { public void run() { update(); handler.postDelayed(this,1000); } };
    @Override public void onCreate(Bundle saved) {
        super.onCreate(saved);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        updater=new AppUpdater(this,"QuestLink-Phone.apk");
        ScrollView scroll = new ScrollView(this);
        LinearLayout root = new LinearLayout(this); root.setOrientation(LinearLayout.VERTICAL); root.setPadding(28,32,28,28); root.setBackgroundColor(Color.rgb(11,17,27));
        scroll.addView(root); setContentView(scroll);
        scroll.setOnApplyWindowInsetsListener((v,i) -> { v.setPadding(0,i.getSystemWindowInsetTop(),0,i.getSystemWindowInsetBottom()); return i; });
        label(root,"QUESTLINK  /  PHONE",15,0xff5be5cb);
        label(root,"Your phone.\nA little more space.",34,Color.WHITE);
        label(root,"Use your Galaxy from a floating panel on Quest. Connect both devices to the same Wi-Fi.",17,0xffb3bfd0);
        status=label(root,"Ready to share",19,0xff5be5cb);
        label(root,"01   Allow control",18,Color.WHITE);
        control=label(root,"",15,0xffb3bfd0);
        button(root,"Enable remote control",() -> new AlertDialog.Builder(this).setTitle("Allow your Quest to control this phone?")
            .setMessage("QuestLink uses Android Accessibility to perform taps, swipes, Back, Home and Recents, and to replace text in the focused editable field. Only a paired Quest can send commands during an active sharing session. You can also share in view-only mode.")
            .setPositiveButton("Open accessibility settings",(d,w)->startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)))
            .setNegativeButton("Keep view-only",null).show());
        label(root,"02   Pair over Wi-Fi",18,Color.WHITE);
        label(root,"On Quest, tap Search Wi-Fi and select this phone. Compare the code on both screens and confirm on both devices.",15,0xffb3bfd0);
        wifiStatus=label(root,"Preparing Wi-Fi discovery…",16,0xff5be5cb);
        button(root,"Pair over Wi-Fi",this::ensurePairing);
        label(root,"03   Share your screen",18,Color.WHITE);
        label(root,"Android will ask to share the entire screen. Sharing stops when you lock the phone or tap Stop.",15,0xffb3bfd0);
        shareAudio=new CheckBox(this);shareAudio.setText("Share phone audio");shareAudio.setTextColor(Color.WHITE);shareAudio.setChecked(getPreferences(0).getBoolean("audio",true));root.addView(shareAudio);
        start=button(root,"Start sharing",this::requestCapture);
        label(root,"Manual connection (optional)",18,Color.WHITE);
        address=label(root,"",20,Color.WHITE); address.setTextIsSelectable(true);
        key=label(root,"Your pairing key appears after sharing starts.",22,0xff5be5cb); key.setTextIsSelectable(true);
        label(root,"This address and key are a fallback for manual pairing. Wi-Fi search uses matching codes instead.",15,0xffb3bfd0);
        button(root,"Saved headsets",this::savedHeadsets);
        button(root,"Check for updates",updater::check);
        stop=button(root,"Stop sharing",() -> stopService(new Intent(this,ShareService.class)));
        label(root,"Local Wi-Fi · encrypted connection · no account\nAudio is app playback only. Apps may block capture; calls and microphone audio are not shared.",14,0xff8e9db4);
    }
    private void requestCapture() {
        if (Build.VERSION.SDK_INT>=33 && checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)!=android.content.pm.PackageManager.PERMISSION_GRANTED) { requestPermissions(new String[]{android.Manifest.permission.POST_NOTIFICATIONS},8); return; }
        requestAudio();
    }
    @Override public void onRequestPermissionsResult(int request, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(request,permissions,results);
        if(request==8)requestAudio();
        if(request==9){if(checkSelfPermission(android.Manifest.permission.RECORD_AUDIO)!=android.content.pm.PackageManager.PERMISSION_GRANTED)shareAudio.setChecked(false);launchCaptureConsent();}
    }
    private void requestAudio(){
        if(shareAudio.isChecked() && checkSelfPermission(android.Manifest.permission.RECORD_AUDIO)!=android.content.pm.PackageManager.PERMISSION_GRANTED){
            new AlertDialog.Builder(this).setTitle("Share app playback audio?").setMessage("Android calls this permission Record audio. QuestLink uses it to capture permitted app playback, not your microphone. You can continue with screen only.")
                .setPositiveButton("Continue",(d,w)->requestPermissions(new String[]{android.Manifest.permission.RECORD_AUDIO},9)).setNegativeButton("Screen only",(d,w)->{shareAudio.setChecked(false);launchCaptureConsent();}).setOnCancelListener(d->completeCapture(false)).show();
        }else launchCaptureConsent();
    }
    private void launchCaptureConsent() {
        getPreferences(0).edit().putBoolean("audio",shareAudio.isChecked()).apply();
        MediaProjectionManager m=getSystemService(MediaProjectionManager.class);
        Intent intent=Build.VERSION.SDK_INT>=34 ? m.createScreenCaptureIntent(MediaProjectionConfig.createConfigForDefaultDisplay()) : m.createScreenCaptureIntent();
        startActivityForResult(intent,7);
    }
    @Override protected void onActivityResult(int request,int result,Intent data) {
        super.onActivityResult(request,result,data);
        if(request==7){
            if(result==RESULT_OK && data!=null){try{startForegroundService(new Intent(this,ShareService.class).putExtra("result",result).putExtra("capture",data).putExtra("audio",shareAudio.isChecked()));completeCapture(true);}catch(RuntimeException e){completeCapture(false);status.setText("Could not start sharing. Please try again.");}}
            else completeCapture(false);
        }
    }
    private void completeCapture(boolean approved){if(captureRequest!=null){captureRequest.complete(approved);captureRequest=null;}}
    @Override protected void onResume() { super.onResume();resumed=true;ensurePairing();handler.post(refresh);updater.onResume(); }
    @Override protected void onPause() { resumed=false;handler.removeCallbacks(refresh); super.onPause(); }
    @Override protected void onStop(){super.onStop();if(!ShareService.running && captureRequest==null){if(pairingServer!=null)pairingServer.close();pairingServer=null;}}
    @Override protected void onDestroy(){if(comparisonDecision!=null)comparisonDecision.complete(false);completeCapture(false);if(pairingServer!=null)pairingServer.close();updater.close();super.onDestroy();}
    private void ensurePairing(){
        try{
            String ip=WifiNetwork.current(this).ip();if(pairingServer!=null && pairingServer.alive() && pairingServer.address().equals(ip))return;
            if(pairingServer!=null)pairingServer.close();
            pairingServer=new PairingServer(this,new PairingServer.Ui(){
                public void compare(String name,String code,CompletableFuture<Boolean> answer){handler.post(()->{
                    if(!resumed || isFinishing()){answer.complete(false);return;}comparisonDecision=answer;
                    TextView digits=new TextView(MainActivity.this);digits.setText(code);digits.setTextSize(38);digits.setTypeface(android.graphics.Typeface.MONOSPACE);digits.setGravity(Gravity.CENTER);digits.setPadding(24,24,24,24);
                    comparison=new AlertDialog.Builder(MainActivity.this).setTitle("Do these codes match?").setMessage("Compare this code with "+name+". Confirm on both devices only if they match.").setView(digits)
                        .setPositiveButton("Codes match",(d,w)->{answer.complete(true);wifiStatus.setText("Waiting for confirmation on the headset…");})
                        .setNegativeButton("Don't match",(d,w)->answer.complete(false)).setOnCancelListener(d->answer.complete(false)).show();
                });}
                public void startCapture(CompletableFuture<Boolean> answer){handler.post(()->{
                    if(ShareService.running){answer.complete(true);return;}if(!resumed || isFinishing()){answer.complete(false);return;}
                    captureRequest=answer;wifiStatus.setText("Paired. Approve Android's screen-sharing prompt.");requestCapture();
                });}
                public void status(String message){handler.post(()->{if(!isFinishing()){wifiStatus.setText(message);if(captureRequest!=null && !ShareService.running)completeCapture(false);}});}
                public void dismissComparison(){handler.post(()->{if(comparison!=null){comparison.dismiss();comparison=null;}comparisonDecision=null;});}
            });
        }catch(Exception e){wifiStatus.setText(WifiNetwork.connectionError(e));}
    }
    private void update() {
        status.setText(ShareService.status);
        boolean running=ShareService.running; start.setEnabled(!running && captureRequest==null); stop.setEnabled(running);
        shareAudio.setEnabled(!running);
        control.setText(RemoteControlService.available() ? "Control enabled. Commands work only while sharing." : "View-only. Enable accessibility for taps, swipes and typing.");
        try{String ip=WifiNetwork.current(this).ip();address.setText("Phone Wi-Fi address\n"+ip);if(pairingServer==null || !pairingServer.alive() || !pairingServer.address().equals(ip))ensurePairing();}catch(Exception e){address.setText("Connect this phone to Wi-Fi first.");}
        key.setText(running && ShareService.pairingCode!=null ? SecureChannel.displayCode(ShareService.pairingCode) : "Your pairing key appears after sharing starts.");
    }
    private void savedHeadsets(){
        TrustedStore store=new TrustedStore(this);
        try{
            java.util.List<TrustedStore.Device> devices=store.list();
            if(devices.isEmpty()){new AlertDialog.Builder(this).setMessage("No saved headsets. Search Wi-Fi on Quest and confirm the matching code on both devices.").setPositiveButton("OK",null).show();return;}
            String[] names=new String[devices.size()];for(int i=0;i<names.length;i++)names[i]=devices.get(i).name;
            new AlertDialog.Builder(this).setTitle("Saved headsets").setItems(names,(d,index)->{
                TrustedStore.Device device=devices.get(index);
                new AlertDialog.Builder(this).setTitle(device.name).setMessage("Forgetting this headset disconnects it and requires confirming a new matching code next time.").setPositiveButton("Forget headset",(a,b)->{
                    try{store.forget(device.id);ShareService.forgetConnected(device.id);}catch(Exception e){status.setText(e.getMessage());}
                }).setNegativeButton("Cancel",null).show();
            }).show();
        }catch(Exception e){new AlertDialog.Builder(this).setMessage(e.getMessage()).setPositiveButton("Reset saved headsets",(d,w)->{try{store.reset();ShareService.forgetConnected(null);}catch(Exception failure){status.setText(failure.getMessage());}}).setNegativeButton("Cancel",null).show();}
    }
    private TextView label(LinearLayout root,String value,int size,int color) { TextView t=new TextView(this); t.setText(value); t.setTextSize(size); t.setTextColor(color); t.setPadding(0,16,0,10); root.addView(t); return t; }
    private Button button(LinearLayout root,String value,Runnable action) { Button b=new Button(this); b.setText(value); b.setAllCaps(false); b.setMinHeight(56); b.setOnClickListener(v->action.run()); root.addView(b,new LinearLayout.LayoutParams(-1,-2)); return b; }
}
