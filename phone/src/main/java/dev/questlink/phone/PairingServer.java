package dev.questlink.phone;

import android.content.Context;
import android.os.Build;
import dev.questlink.common.*;
import dev.questlink.core.*;
import org.json.JSONObject;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import java.util.concurrent.*;

/** Pairing is available before capture; no screen permission is requested until both users agree. */
final class PairingServer implements AutoCloseable {
    interface Ui {
        void compare(String name,String code,CompletableFuture<Boolean> answer);
        void startCapture(CompletableFuture<Boolean> answer);
        void status(String message);
        void dismissComparison();
    }
    private final Context context;private final Ui ui;private final TrustedStore store;private final WifiNetwork wifi;
    private volatile boolean alive=true;private volatile ServerSocket listener;private volatile Socket peer;private PhoneAdvertiser advertisement;
    PairingServer(Context context,Ui ui)throws IOException{this.context=context.getApplicationContext();this.ui=ui;store=new TrustedStore(context);wifi=WifiNetwork.current(context);new Thread(this::serve,"QuestLinkPairingServer").start();}
    String address(){return wifi.ip();}
    boolean alive(){return alive;}
    private void serve(){
        try(ServerSocket server=new ServerSocket()){
            listener=server;server.setReuseAddress(true);server.bind(new InetSocketAddress(wifi.address,CodePairing.PORT));
            advertisement=new PhoneAdvertiser(context,store.identity(),Build.MODEL,wifi.ip(),CodePairing.PORT);ui.status("Ready on Wi-Fi · choose this phone on Quest");
            while(alive){
                Socket socket=server.accept();peer=socket;String enrolled=null;boolean acknowledged=false;
                try{
                    socket.setSoTimeout(8000);socket.setTcpNoDelay(true);int mode=socket.getInputStream().read();SecureChannel channel;
                    if(mode==CodePairing.NEW){
                        CodePairing.Result pairing=CodePairing.exchange(socket.getInputStream(),socket.getOutputStream(),true,store.identity(),Build.MODEL);
                        socket.setSoTimeout(95000);
                        CompletableFuture<Boolean> decision=new CompletableFuture<>();ui.compare(pairing.peerName,pairing.code,decision);
                        try{CodePairing.confirm(pairing,decision,90000);}finally{ui.dismissComparison();}
                        if(!alive)throw new IOException("Pairing cancelled");
                        enrolled=UUID.randomUUID().toString();String secret=SecureChannel.newCode()+SecureChannel.newCode();
                        store.put(new TrustedStore.Device(enrolled,pairing.peerName,secret,"",pairing.peerId));channel=pairing.channel;
                        send(channel,SecureChannel.WELCOME,new JSONObject().put("credentialId",enrolled).put("secret",secret).put("phoneId",store.identity()).put("name",Build.MODEL));
                        SecureChannel.Packet ack=channel.receive();if(ack.type!=CodePairing.SAVED_ACK || ack.data.length!=0)throw new IOException("Headset did not save pairing");acknowledged=true;
                    }else if(mode==CodePairing.SAVED){
                        SecureChannel.Accepted accepted=SecureChannel.accept(socket.getInputStream(),socket.getOutputStream(),id->{try{TrustedStore.Device device=store.find(id);return device==null?null:device.secret;}catch(IOException e){return null;}});
                        if(accepted.credentialId.isEmpty() || store.find(accepted.credentialId)==null)throw new IOException("Pair again using matching codes");channel=accepted.channel;
                        send(channel,SecureChannel.WELCOME,new JSONObject().put("phoneId",store.identity()).put("name",Build.MODEL));
                    }else throw new IOException("Unsupported pairing request");
                    CompletableFuture<Boolean> capture=new CompletableFuture<>();ui.startCapture(capture);
                    boolean approved=capture.get(150,TimeUnit.SECONDS);if(!approved)throw new IOException("Screen sharing was cancelled on the phone");
                    long until=System.nanoTime()+TimeUnit.SECONDS.toNanos(12);while(alive && !ShareService.listening && System.nanoTime()<until)Thread.sleep(50);
                    if(!ShareService.listening)throw new IOException("Phone could not start screen sharing. Try Start sharing on the phone.");
                    ShareService.disconnectViewer();channel.send(CodePairing.READY,new byte[0]);ui.status("Paired · headset is connecting");
                }catch(Exception e){if(alive)ui.status(e instanceof TimeoutException?"Pairing timed out. Try again on both devices.":WifiNetwork.connectionError(e));}
                finally{
                    if(enrolled!=null && !acknowledged)try{store.forget(enrolled);}catch(IOException ignored){}
                    ui.dismissComparison();close(socket);peer=null;
                }
                if(alive)Thread.sleep(300);
            }
        }catch(Exception e){if(alive)ui.status(WifiNetwork.connectionError(e));}
        finally{alive=false;if(advertisement!=null)advertisement.close();}
    }
    private static void send(SecureChannel channel,byte type,JSONObject data)throws IOException{channel.send(type,data.toString().getBytes(StandardCharsets.UTF_8));}
    private static void close(Socket socket){try{socket.close();}catch(IOException ignored){}}
    @Override public void close(){alive=false;if(peer!=null)close(peer);try{if(listener!=null)listener.close();}catch(IOException ignored){}if(advertisement!=null)advertisement.close();}
}
