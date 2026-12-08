package dev.questlink.common;

import android.content.Context;
import android.net.nsd.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.*;

/** Discovery advertises an identity only; credentials still authenticate every connection. */
public final class PhoneDiscovery {
    public static final String TYPE="_questlink._tcp.";
    private final NsdManager manager;
    private final ConcurrentHashMap<String,String> addresses=new ConcurrentHashMap<>();
    private final ConcurrentLinkedQueue<NsdServiceInfo> pending=new ConcurrentLinkedQueue<>();
    private boolean resolving;
    private volatile boolean started;
    private NsdManager.DiscoveryListener listener;
    public PhoneDiscovery(Context c){manager=c.getSystemService(NsdManager.class);}
    public String address(String phoneId,String fallback){return addresses.getOrDefault(phoneId,fallback);}
    public void start(){
        if(started)return;started=true;
        listener=new NsdManager.DiscoveryListener(){
            public void onDiscoveryStarted(String type){} public void onDiscoveryStopped(String type){}
            public void onStartDiscoveryFailed(String type,int error){stop();} public void onStopDiscoveryFailed(String type,int error){}
            public void onServiceLost(NsdServiceInfo info){}
            public void onServiceFound(NsdServiceInfo info){if(started && info.getServiceType().contains("_questlink._tcp")){pending.offer(info);resolveNext();}}
        };
        try{manager.discoverServices(TYPE,NsdManager.PROTOCOL_DNS_SD,listener);}catch(RuntimeException e){started=false;}
    }
    private synchronized void resolveNext(){
        if(!started || resolving)return;NsdServiceInfo info=pending.poll();if(info==null)return;resolving=true;
        try{manager.resolveService(info,new NsdManager.ResolveListener(){
            public void onResolveFailed(NsdServiceInfo service,int error){finished();}
            public void onServiceResolved(NsdServiceInfo service){
                byte[] id=service.getAttributes().get("id");InetAddress host=service.getHost();
                if(started && id!=null && host instanceof Inet4Address)addresses.put(new String(id,StandardCharsets.UTF_8),host.getHostAddress());finished();
            }
        });}catch(RuntimeException e){finished();}
    }
    private synchronized void finished(){resolving=false;resolveNext();}
    public void stop(){started=false;pending.clear();addresses.clear();try{if(listener!=null)manager.stopServiceDiscovery(listener);}catch(RuntimeException ignored){}listener=null;}
}
