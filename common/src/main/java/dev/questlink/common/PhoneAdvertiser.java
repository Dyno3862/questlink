package dev.questlink.common;
import android.content.Context;
import android.net.nsd.*;

public final class PhoneAdvertiser implements AutoCloseable {
    private final NsdManager manager;private final NsdManager.RegistrationListener listener;
    public PhoneAdvertiser(Context context,String id,String name,String address,int port){
        manager=context.getSystemService(NsdManager.class);
        NsdServiceInfo info=new NsdServiceInfo();info.setServiceType(PhoneDiscovery.TYPE);info.setServiceName("QuestLink-"+id.substring(0,8));info.setPort(port);info.setAttribute("id",id);info.setAttribute("name",name);info.setAttribute("ipv4",address);info.setAttribute("pairing","compare-v1");
        listener=new NsdManager.RegistrationListener(){public void onServiceRegistered(NsdServiceInfo i){}public void onRegistrationFailed(NsdServiceInfo i,int e){}public void onServiceUnregistered(NsdServiceInfo i){}public void onUnregistrationFailed(NsdServiceInfo i,int e){}};
        manager.registerService(info,NsdManager.PROTOCOL_DNS_SD,listener);
    }
    @Override public void close(){try{manager.unregisterService(listener);}catch(RuntimeException ignored){}}
}
