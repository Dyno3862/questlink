package dev.questlink.quest;

import android.app.*;
import android.graphics.*;
import android.os.*;
import android.text.InputType;
import android.view.*;
import android.view.inputmethod.InputMethodManager;
import android.widget.*;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import dev.questlink.core.*;
import dev.questlink.common.*;
import org.json.JSONObject;
import java.util.List;

public final class MainActivity extends Activity {
    private EditText address,key;
    private TextView status;
    private LinearLayout pairing;
    private RemoteScreen screen;
    private Button connect;
    private CheckBox remember;
    private TrustedStore trusted;
    private PhoneDiscovery discovery;
    private TrustedStore.Device selected;
    private boolean muted;
    private AlertDialog comparisonDialog,searchDialog;
    private ArrayAdapter<String> searchAdapter;
    private List<PhoneDiscovery.Peer> visiblePhones=new java.util.ArrayList<>();
    private AppUpdater updater;
    private volatile Connection connection;
    private final Handler main=new Handler(Looper.getMainLooper());
    private final AtomicReference<Frame> pending=new AtomicReference<>();
    private final AtomicBoolean drawPosted=new AtomicBoolean();
    @Override public void onCreate(Bundle saved) {
        super.onCreate(saved); getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        trusted=new TrustedStore(this);discovery=new PhoneDiscovery(this);muted=getPreferences(0).getBoolean("muted",false);
        updater=new AppUpdater(this,"QuestLink-Quest.apk");
        discovery.listen(peers->main.post(()->updateSearch(peers)),message->main.post(()->{if(status!=null)status.setText(message);}));
        LinearLayout root=new LinearLayout(this); root.setOrientation(LinearLayout.VERTICAL); root.setPadding(20,12,20,12); root.setBackgroundColor(0xff0b111b); setContentView(root);
        root.setOnApplyWindowInsetsListener((v,i)->{v.setPadding(20,i.getSystemWindowInsetTop()+12,20,i.getSystemWindowInsetBottom()+12);return i;});
        LinearLayout header=new LinearLayout(this); header.setGravity(Gravity.CENTER_VERTICAL); root.addView(header);
        TextView title=label("QUESTLINK",23,0xff5be5cb); header.addView(title,new LinearLayout.LayoutParams(0,-2,1));
        header.addView(button("Updates",updater::check));
        Button disconnect=button("Disconnect",()->disconnect("Disconnected. Start sharing on your phone to reconnect.")); header.addView(disconnect);
        status=label("Your phone, within reach. Pair over the same Wi-Fi.",15,0xffb3bfd0); root.addView(status);
        pairing=new LinearLayout(this); pairing.setOrientation(LinearLayout.VERTICAL); root.addView(pairing);
        pairing.addView(button("Search Wi-Fi",this::searchWifi));
        LinearLayout addressRow=new LinearLayout(this);pairing.addView(addressRow);
        address=input("Phone Wi-Fi address (e.g. 192.168.1.25)",InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_URI|InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        address.setText(getPreferences(0).getString("address",""));addressRow.addView(address,new LinearLayout.LayoutParams(0,-2,1));
        Button dot=button(".",()->{
            int start=address.getSelectionStart(),end=address.getSelectionEnd();
            if(start<0 || end<0)start=end=address.length();
            int cursor=Math.min(start,end);address.getText().replace(cursor,Math.max(start,end),".");
            address.requestFocus();address.setSelection(cursor+1);
        });
        dot.setContentDescription("Insert period in phone address");addressRow.addView(dot);
        key=input("20-character key (optional; older phone app)",InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS|InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD); pairing.addView(key);
        remember=new CheckBox(this);remember.setText("Remember manual-key pairing");remember.setTextColor(Color.WHITE);remember.setChecked(true);pairing.addView(remember);
        LinearLayout pairButtons=new LinearLayout(this);pairing.addView(pairButtons);connect=button("Connect to phone",this::connect);pairButtons.addView(connect);
        pairButtons.addView(button("Saved phones",this::savedPhones));
        screen=new RemoteScreen(this,this::sendGesture); root.addView(screen,new LinearLayout.LayoutParams(-1,0,1));
        HorizontalScrollView tools=new HorizontalScrollView(this); LinearLayout bar=new LinearLayout(this); bar.setGravity(Gravity.CENTER); tools.addView(bar); root.addView(tools);
        bar.addView(button("Back",()->send(Control.button(Control.BACK))));
        bar.addView(button("Home",()->send(Control.button(Control.HOME))));
        bar.addView(button("Recents",()->send(Control.button(Control.RECENTS))));
        bar.addView(button("Type text",this::typeText));
        Button mute=button(muted?"Unmute":"Mute audio",()->{});mute.setOnClickListener(v->{muted=!muted;mute.setText(muted?"Unmute":"Mute audio");getPreferences(0).edit().putBoolean("muted",muted).apply();Connection c=connection;if(c!=null && c.audio!=null)c.audio.mute(muted);});
        HorizontalScrollView gestures=new HorizontalScrollView(this);LinearLayout gestureBar=new LinearLayout(this);gestures.addView(gestureBar);root.addView(gestures);
        gestureBar.addView(button("Scroll down",()->screen.scroll(0,-.4f)));gestureBar.addView(button("Scroll up",()->screen.scroll(0,.4f)));
        gestureBar.addView(button("Zoom +",()->screen.zoom(true)));gestureBar.addView(button("Zoom −",()->screen.zoom(false)));
        LinearLayout toggles=new LinearLayout(this);root.addView(toggles);toggles.addView(mute);
        CheckBox two=new CheckBox(this);two.setText("Two-finger drag");two.setTextColor(Color.WHITE);two.setOnCheckedChangeListener((b,checked)->screen.twoFinger(checked));toggles.addView(two);
        root.addView(label("Tap or drag · Pinch / two-finger mode · Gestures replay when released (up to 2 s)",12,0xff8e9db4));
    }
    private void connect() {
        String host=address.getText().toString().trim(),code,id;boolean save=remember.isChecked();
        try {
            if(!host.matches("(?:[0-9]{1,3}\\.){3}[0-9]{1,3}")) throw new IllegalArgumentException("Enter the phone's IPv4 Wi-Fi address.");
            for(String part:host.split("\\.")) if(Integer.parseInt(part)>255) throw new IllegalArgumentException("Invalid Wi-Fi address.");
            if(selected!=null || key.getText().toString().trim().isEmpty()){startPairConnection(host,CodePairing.PORT,selected,null);return;}
            code=SecureChannel.normalizeCode(key.getText().toString());id="";
        } catch(IllegalArgumentException e) { status.setText(e.getMessage()); return; }
        disconnect(null); connect.setEnabled(false); status.setText("Connecting securely…");
        getPreferences(0).edit().putString("address",host).apply();
        Connection c;try{c=new Connection(WifiNetwork.current(this));}catch(IOException e){connect.setEnabled(true);status.setText(e.getMessage());return;}connection=c;
        new Thread(()->receive(c,host,id,code,save),"QuestLinkReceive").start();
    }
    private void receive(Connection c,String host,String id,String code,boolean save) {
        try {
            c.socket.connect(new InetSocketAddress(host,SecureChannel.PORT),6000); c.socket.setSoTimeout(8000); c.socket.setTcpNoDelay(true);
            c.channel=SecureChannel.connect(c.socket.getInputStream(),c.socket.getOutputStream(),id,code);
            JSONObject hello=new JSONObject().put("remember",save).put("name",Build.MODEL).put("deviceId",trusted.identity());
            c.channel.send(SecureChannel.HELLO,hello.toString().getBytes(StandardCharsets.UTF_8));
            SecureChannel.Packet first=c.channel.receive();if(first.type!=SecureChannel.WELCOME || first.data.length>4096)throw new IOException("Invalid welcome");
            JSONObject welcome=new JSONObject(new String(first.data,StandardCharsets.UTF_8));
            String credentialId=welcome.optString("credentialId"),phoneId=welcome.getString("phoneId"),name=welcome.optString("name","Phone");
            String notice=welcome.optString("notice","");
            if(!credentialId.isEmpty()){
                if(!credentialId.matches("[a-f0-9-]{36}") || !phoneId.matches("[a-f0-9-]{36}") || name.length()>100)throw new IOException("Invalid saved phone");
                String secret=id.isEmpty()?welcome.getString("secret"):code;
                if(secret.length()!=40)throw new IOException("Invalid credential");
                TrustedStore.Device device=new TrustedStore.Device(credentialId,name,secret,host,phoneId);
                main.post(()->{if(connection==c && !c.socket.isClosed())try{trusted.put(device);selected=device;}catch(IOException e){new AlertDialog.Builder(this).setMessage("Connected, but this phone could not be saved.").setPositiveButton("OK",null).show();}});
            }
            if(welcome.optBoolean("audio",false))c.audio=new AudioSink(muted);
            c.socket.setSoTimeout(12000);final String connectionNotice=notice;
            main.post(()->{ if(connection==c) { pairing.setVisibility(View.GONE); key.setText(""); status.setText("Connected · waiting for the first frame"); ((InputMethodManager)getSystemService(INPUT_METHOD_SERVICE)).hideSoftInputFromWindow(key.getWindowToken(),0); } });
            if(!connectionNotice.isEmpty())main.post(()->{if(connection==c)new AlertDialog.Builder(this).setMessage(connectionNotice).setPositiveButton("OK",null).show();});
            c.writer.scheduleWithFixedDelay(()->{try {c.channel.send(SecureChannel.PING,new byte[0]);}catch(IOException e){c.close();}},0,2,TimeUnit.SECONDS);
            while(connection==c && !c.socket.isClosed()) {
                SecureChannel.Packet packet=c.channel.receive();
                if(packet.type==SecureChannel.FRAME) {
                    if(packet.data.length<17) throw new IOException("Invalid frame");
                    DataInputStream in=new DataInputStream(new ByteArrayInputStream(packet.data)); int w=in.readInt(),h=in.readInt(); in.readLong();
                    if(w<1 || h<1 || w>16384 || h>16384) throw new IOException("Invalid frame dimensions");
                    BitmapFactory.Options bounds=new BitmapFactory.Options(); bounds.inJustDecodeBounds=true;
                    BitmapFactory.decodeByteArray(packet.data,16,packet.data.length-16,bounds);
                    if(bounds.outWidth<1 || bounds.outHeight<1 || bounds.outWidth>2048 || bounds.outHeight>2048) throw new IOException("Invalid image size");
                    Bitmap bitmap=BitmapFactory.decodeByteArray(packet.data,16,packet.data.length-16);
                    if(bitmap==null) throw new IOException("Could not decode frame");
                    Frame previous=pending.getAndSet(new Frame(bitmap,w,h,c)); if(previous!=null) previous.bitmap.recycle();
                    if(drawPosted.compareAndSet(false,true)) main.post(this::drawPending);
                } else if(packet.type==SecureChannel.AUDIO){AudioPacket pcm=AudioPacket.decode(packet.data);if(c.audio!=null)c.audio.offer(pcm);
                } else if(packet.type==SecureChannel.STATUS) {
                    String message=new String(packet.data,StandardCharsets.UTF_8); main.post(()->{if(connection==c) status.setText(message);});
                } else throw new IOException("Unexpected phone message");
            }
        } catch(Exception e) { main.post(()->{if(connection==c) disconnect("Connection ended. "+WifiNetwork.connectionError(e));}); }
        finally { c.close(); }
    }
    private void drawPending() {
        Frame f=pending.getAndSet(null);
        if(f!=null) { if(connection==f.connection) screen.frame(f.bitmap,f.w,f.h); else f.bitmap.recycle(); }
        drawPosted.set(false);
        if(pending.get()!=null && drawPosted.compareAndSet(false,true)) main.post(this::drawPending);
    }
    private void send(Control command) {
        try{sendPacket(SecureChannel.COMMAND,command.encode());}catch(IOException e){status.setText("Command could not be sent.");}
    }
    private void sendGesture(TouchGesture gesture){try{sendPacket(SecureChannel.TOUCH,gesture.encode());}catch(IOException e){status.setText("Gesture could not be sent.");}}
    private void sendPacket(byte type,byte[] payload) {
        Connection c=connection;
        if(c==null || c.channel==null) { status.setText("Connect to your phone first."); return; }
        try { c.writer.execute(()->{try{c.channel.send(type,payload);}catch(IOException e){c.close();}}); }
        catch(RejectedExecutionException ignored) { }
    }
    private void typeText() {
        if(connection==null) { status.setText("Connect to your phone first."); return; }
        EditText text=input("Text for the focused phone field",InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        text.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(2000)});
        new AlertDialog.Builder(this).setTitle("Replace text on phone").setMessage("Tap a text field on the mirrored phone first. This replaces that field's contents. Password fields are excluded.").setView(text)
            .setPositiveButton("Send",(d,w)->send(new Control(Control.TEXT,0,0,0,0,0,0,0,text.getText().toString()))).setNegativeButton("Cancel",null).show();
    }
    private void disconnect(String message) {
        Connection c=connection; connection=null; if(c!=null)c.close();
        Frame f=pending.getAndSet(null); if(f!=null) f.bitmap.recycle();
        if(comparisonDialog!=null){comparisonDialog.dismiss();comparisonDialog=null;}
        screen.clear(); pairing.setVisibility(View.VISIBLE); connect.setEnabled(true); if(message!=null)status.setText(message);
        showSelected();
    }
    private void searchWifi(){
        if(searchDialog!=null)searchDialog.dismiss();
        searchAdapter=new ArrayAdapter<>(this,android.R.layout.simple_list_item_1);visiblePhones=new java.util.ArrayList<>();
        searchDialog=new AlertDialog.Builder(this).setTitle("Searching Wi-Fi · open QuestLink Phone")
            .setAdapter(searchAdapter,(d,index)->{
                if(index>=visiblePhones.size())return;PhoneDiscovery.Peer peer=visiblePhones.get(index);
                if(!peer.comparison){status.setText("Update QuestLink Phone to use matching-code pairing.");return;}
                try{TrustedStore.Device saved=null;for(TrustedStore.Device device:trusted.list())if(device.phoneId.equals(peer.id)){saved=device;break;}
                    selected=saved;address.setText(peer.address);key.setText("");showSelected();startPairConnection(peer.address,peer.port,saved,peer.id);
                }catch(IOException e){status.setText(e.getMessage());}
            }).setNegativeButton("Close",null).setNeutralButton("Refresh",(d,w)->searchWifi()).show();
        discovery.stop();discovery.start();status.setText("Searching your Wi-Fi. Keep QuestLink Phone open and unlocked.");
    }
    private void updateSearch(List<PhoneDiscovery.Peer> peers){
        if(searchDialog==null || !searchDialog.isShowing())return;visiblePhones=peers;searchAdapter.clear();for(PhoneDiscovery.Peer peer:peers)searchAdapter.add(peer.name+" · "+peer.address);searchAdapter.notifyDataSetChanged();searchDialog.setTitle(peers.isEmpty()?"Searching Wi-Fi · open QuestLink Phone":"Phones on Wi-Fi");
    }
    private void startPairConnection(String host,int port,TrustedStore.Device saved,String expectedPhone){
        disconnect(null);connect.setEnabled(false);status.setText(saved==null?"Connecting for code comparison…":"Reconnecting over Wi-Fi…");
        Connection c;try{c=new Connection(WifiNetwork.current(this));}catch(IOException e){connect.setEnabled(true);status.setText(e.getMessage());return;}connection=c;
        new Thread(()->{
            try{
                c.pairSocket=c.wifi.socket();
                try{c.pairSocket.connect(new InetSocketAddress(host,port),6000);}catch(ConnectException e){if(saved!=null){c.pairSocket.close();receive(c,host,saved.id,saved.secret,false);return;}throw e;}
                c.pairSocket.setSoTimeout(8000);c.pairSocket.setTcpNoDelay(true);SecureChannel paired;TrustedStore.Device device=saved;
                if(saved==null){
                    c.pairSocket.getOutputStream().write(CodePairing.NEW);
                    CodePairing.Result exchange=CodePairing.exchange(c.pairSocket.getInputStream(),c.pairSocket.getOutputStream(),false,trusted.identity(),Build.MODEL);
                    if(expectedPhone!=null && !expectedPhone.equals(exchange.peerId))throw new IOException("Phone identity changed. Search Wi-Fi again.");
                    c.pairSocket.setSoTimeout(95000);c.decision=new CompletableFuture<>();
                    main.post(()->{
                        if(connection!=c){c.decision.complete(false);return;}
                        TextView digits=label(exchange.code,38,Color.WHITE);digits.setTypeface(Typeface.MONOSPACE);digits.setGravity(Gravity.CENTER);
                        comparisonDialog=new AlertDialog.Builder(this).setTitle("Do these codes match?").setMessage("Compare this code with "+exchange.peerName+". Confirm on both devices only if they match.").setView(digits)
                            .setPositiveButton("Codes match",(d,w)->{c.decision.complete(true);status.setText("Waiting for confirmation on the phone…");})
                            .setNegativeButton("Don't match",(d,w)->c.decision.complete(false)).setOnCancelListener(d->c.decision.complete(false)).show();
                    });
                    CodePairing.confirm(exchange,c.decision,90000);paired=exchange.channel;
                    JSONObject welcome=pairingMessage(paired);String id=welcome.getString("credentialId"),secret=welcome.getString("secret"),phoneId=welcome.getString("phoneId");
                    if(!id.matches("[a-f0-9-]{36}") || secret.length()!=40 || !phoneId.equals(exchange.peerId))throw new IOException("Invalid saved phone response");
                    device=new TrustedStore.Device(id,exchange.peerName,secret,host,phoneId);TrustedStore.Device keep=device;CompletableFuture<Boolean> stored=new CompletableFuture<>();
                    main.post(()->{if(connection!=c){stored.complete(false);return;}try{trusted.put(keep);selected=keep;stored.complete(true);}catch(IOException e){stored.completeExceptionally(e);}});
                    if(!stored.get(10,TimeUnit.SECONDS))throw new IOException("Pairing cancelled");paired.send(CodePairing.SAVED_ACK,new byte[0]);
                }else{
                    c.pairSocket.getOutputStream().write(CodePairing.SAVED);paired=SecureChannel.connect(c.pairSocket.getInputStream(),c.pairSocket.getOutputStream(),saved.id,saved.secret);
                    JSONObject welcome=pairingMessage(paired);if(!saved.phoneId.equals(welcome.getString("phoneId")))throw new IOException("Saved phone identity did not match. Pair again.");
                }
                main.post(()->{if(connection==c){if(comparisonDialog!=null){comparisonDialog.dismiss();comparisonDialog=null;}status.setText("Paired · approve screen sharing on the phone");}});
                c.pairSocket.setSoTimeout(175000);SecureChannel.Packet ready=paired.receive();if(ready.type!=CodePairing.READY || ready.data.length!=0)throw new IOException("Phone did not start screen sharing");c.pairSocket.close();
                if(connection==c)receive(c,host,device.id,device.secret,false);
            }catch(Exception e){main.post(()->{if(connection==c)disconnect("Connection ended. "+WifiNetwork.connectionError(e));});}
            finally{c.close();}
        },"QuestLinkCodePairing").start();
    }
    private static JSONObject pairingMessage(SecureChannel paired)throws Exception{SecureChannel.Packet packet=paired.receive();if(packet.type!=SecureChannel.WELCOME || packet.data.length>4096)throw new IOException("Invalid pairing response");return new JSONObject(new String(packet.data,StandardCharsets.UTF_8));}
    private void showSelected(){key.setVisibility(selected==null?View.VISIBLE:View.GONE);remember.setVisibility(selected==null?View.VISIBLE:View.GONE);connect.setText(selected==null?"Connect to phone":"Reconnect");if(selected!=null)address.setHint("Address for "+selected.name);}
    private void savedPhones(){
        try{
            List<TrustedStore.Device> devices=trusted.list();String[] names=new String[devices.size()+1];for(int i=0;i<devices.size();i++)names[i]=devices.get(i).name;names[devices.size()]="Pair a new phone";
            new AlertDialog.Builder(this).setTitle("Saved phones").setItems(names,(dialog,index)->{
                if(index==devices.size()){selected=null;showSelected();key.setText("");return;}
                TrustedStore.Device device=devices.get(index);
                new AlertDialog.Builder(this).setTitle(device.name).setMessage("Start sharing on this phone, then reconnect. You can edit its Wi-Fi address if your network changed.")
                    .setPositiveButton("Reconnect",(d,w)->{selected=device;address.setText(discovery.address(device.phoneId,device.address));showSelected();connect();})
                    .setNeutralButton("Edit address",(d,w)->{selected=device;address.setText(device.address);showSelected();})
                    .setNegativeButton("Forget phone",(d,w)->{try{trusted.forget(device.id);if(selected!=null && selected.id.equals(device.id)){selected=null;disconnect("Phone forgotten on this headset. Forget this headset on the phone to revoke its access there too.");}}catch(IOException e){status.setText(e.getMessage());}}).show();
            }).show();
        }catch(IOException e){new AlertDialog.Builder(this).setTitle("Saved phones unavailable").setMessage(e.getMessage()).setPositiveButton("Reset saved phones",(d,w)->{try{trusted.reset();selected=null;disconnect("Saved phones reset.");}catch(IOException ex){status.setText(ex.getMessage());}}).setNegativeButton("Cancel",null).show();}
    }
    @Override protected void onStart(){super.onStart();discovery.start();}
    @Override protected void onResume(){super.onResume();updater.onResume();}
    @Override protected void onDestroy(){updater.close();super.onDestroy();}
    @Override protected void onStop() { discovery.stop();disconnect("Disconnected while QuestLink was in the background."); super.onStop(); }
    private TextView label(String value,int size,int color) {TextView t=new TextView(this);t.setText(value);t.setTextSize(size);t.setTextColor(color);t.setPadding(4,6,4,6);return t;}
    private EditText input(String hint,int type) {EditText e=new EditText(this);e.setHint(hint);e.setContentDescription(hint);e.setTextColor(Color.WHITE);e.setHintTextColor(0xff8e9db4);e.setTextSize(17);e.setInputType(type);e.setSingleLine(true);e.setMinimumHeight(52);return e;}
    private Button button(String value,Runnable action) {Button b=new Button(this);b.setText(value);b.setAllCaps(false);b.setOnClickListener(v->action.run());return b;}
    private static final class Connection {
        final WifiNetwork wifi;final Socket socket;final ScheduledExecutorService writer=Executors.newSingleThreadScheduledExecutor(); volatile SecureChannel channel;volatile AudioSink audio;volatile Socket pairSocket;volatile CompletableFuture<Boolean> decision;
        Connection(WifiNetwork wifi)throws IOException{this.wifi=wifi;socket=wifi.socket();}
        void close() {if(decision!=null)decision.complete(false);try{socket.close();}catch(IOException ignored){}try{if(pairSocket!=null)pairSocket.close();}catch(IOException ignored){}writer.shutdownNow();if(audio!=null)audio.close();}
    }
    private static final class Frame {
        final Bitmap bitmap; final int w,h; final Connection connection;
        Frame(Bitmap bitmap,int w,int h,Connection c) {this.bitmap=bitmap;this.w=w;this.h=h;connection=c;}
    }
}
