package dev.questlink.common;

import android.content.Context;
import android.net.nsd.*;
import android.net.wifi.WifiManager;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Consumer;

/** mDNS discovery restricted to the current Wi-Fi subnet. Advertisements never authenticate a peer. */
public final class PhoneDiscovery {
    public static final String TYPE="_questlink._tcp.";
    public static final class Peer {
        public final String id,name,address,service;public final int port;public final boolean comparison;
        Peer(String id,String name,String address,String service,int port,boolean comparison){this.id=id;this.name=name;this.address=address;this.service=service;this.port=port;this.comparison=comparison;}
    }
    private final Context context;private final NsdManager manager;private final WifiManager.MulticastLock multicast;
    private final ConcurrentHashMap<String,Peer> peers=new ConcurrentHashMap<>();
    private final ConcurrentLinkedQueue<NsdServiceInfo> pending=new ConcurrentLinkedQueue<>();
    private Consumer<List<Peer>> changes=items->{};private Consumer<String> errors=message->{};
    private boolean resolving,started;private long generation;private WifiNetwork wifi;
    private NsdManager.DiscoveryListener listener;
    public PhoneDiscovery(Context c){context=c.getApplicationContext();manager=context.getSystemService(NsdManager.class);multicast=context.getSystemService(WifiManager.class).createMulticastLock("QuestLink discovery");multicast.setReferenceCounted(false);}
    public void listen(Consumer<List<Peer>> changes,Consumer<String> errors){this.changes=changes;this.errors=errors;}
    public List<Peer> peers(){ArrayList<Peer> list=new ArrayList<>(peers.values());list.sort(Comparator.comparing(p->p.name));return list;}
    public String address(String phoneId,String fallback){Peer p=peers.get(phoneId);return p==null?fallback:p.address;}
    public synchronized void start(){
        if(started)return;try{wifi=WifiNetwork.current(context);}catch(Exception e){errors.accept(e.getMessage());return;}
        started=true;long token=++generation;multicast.acquire();
        listener=new NsdManager.DiscoveryListener(){
            public void onDiscoveryStarted(String type){}public void onDiscoveryStopped(String type){}
            public void onStartDiscoveryFailed(String type,int error){if(token==generation){errors.accept("Wi-Fi search could not start. Close search and try again.");stop();}}
            public void onStopDiscoveryFailed(String type,int error){}
            public void onServiceLost(NsdServiceInfo info){if(token==generation){peers.values().removeIf(p->p.service.equals(info.getServiceName()));changes.accept(peers());}}
            public void onServiceFound(NsdServiceInfo info){if(token==generation && info.getServiceType().contains("_questlink._tcp") && pending.size()<32){pending.offer(info);resolveNext(token);}}
        };
        try{manager.discoverServices(TYPE,NsdManager.PROTOCOL_DNS_SD,listener);}catch(RuntimeException e){stop();errors.accept("Wi-Fi discovery is unavailable. You can enter the phone's Wi-Fi address manually.");}
    }
    private synchronized void resolveNext(long token){
        if(!started || token!=generation || resolving)return;NsdServiceInfo info=pending.poll();if(info==null)return;resolving=true;
        try{manager.resolveService(info,new NsdManager.ResolveListener(){
            public void onResolveFailed(NsdServiceInfo service,int error){finished(token);}
            public void onServiceResolved(NsdServiceInfo service){
                if(started && token==generation){
                    String id=attribute(service,"id"),name=attribute(service,"name"),advertised=attribute(service,"ipv4");InetAddress host=service.getHost();
                    String ip=wifi.contains(advertised)?advertised:host instanceof Inet4Address?host.getHostAddress():"";
                    if(id.matches("[a-f0-9-]{36}") && wifi.contains(ip) && peers.size()<32){if(name.isEmpty())name=service.getServiceName();name=name.replaceAll("[\\p{Cntrl}]","");if(name.length()>60)name=name.substring(0,60);peers.put(id,new Peer(id,name,ip,service.getServiceName(),service.getPort(),attribute(service,"pairing").equals("compare-v1")));changes.accept(peers());}
                }finished(token);
            }
        });}catch(RuntimeException e){finished(token);}
    }
    private static String attribute(NsdServiceInfo info,String name){byte[] bytes=info.getAttributes().get(name);return bytes==null || bytes.length>256?"":new String(bytes,StandardCharsets.UTF_8);}
    private synchronized void finished(long token){if(token!=generation)return;resolving=false;resolveNext(token);}
    public synchronized void stop(){started=false;generation++;resolving=false;pending.clear();peers.clear();try{if(listener!=null)manager.stopServiceDiscovery(listener);}catch(RuntimeException ignored){}listener=null;if(multicast.isHeld())multicast.release();}
}
