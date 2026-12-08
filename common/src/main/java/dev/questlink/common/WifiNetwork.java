package dev.questlink.common;

import android.content.Context;
import android.net.*;
import java.io.IOException;
import java.net.*;

/** Chooses the actual Wi-Fi interface instead of a VPN, cellular route or emulator host alias. */
public final class WifiNetwork {
    public final Network network;public final Inet4Address address;public final int prefix;
    private WifiNetwork(Network network,Inet4Address address,int prefix){this.network=network;this.address=address;this.prefix=prefix;}
    public static WifiNetwork current(Context context)throws IOException{
        ConnectivityManager manager=context.getSystemService(ConnectivityManager.class);
        for(Network network:manager.getAllNetworks()){
            NetworkCapabilities caps=manager.getNetworkCapabilities(network);LinkProperties links=manager.getLinkProperties(network);
            if(caps==null || links==null || !caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) || caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN))continue;
            for(LinkAddress link:links.getLinkAddresses())if(link.getAddress() instanceof Inet4Address && !link.getAddress().isLoopbackAddress())return new WifiNetwork(network,(Inet4Address)link.getAddress(),link.getPrefixLength());
        }
        throw new IOException("Connect this device to Wi-Fi first.");
    }
    public Socket socket()throws IOException{return network.getSocketFactory().createSocket();}
    public String ip(){return address.getHostAddress();}
    public boolean contains(String ip){try{if(!ip.matches("(?:[0-9]{1,3}\\.){3}[0-9]{1,3}"))return false;byte[] a=address.getAddress(),b=InetAddress.getByName(ip).getAddress();if(b.length!=4)return false;for(int bit=0;bit<prefix;bit++){int mask=1<<(7-bit%8);if((a[bit/8]&mask)!=(b[bit/8]&mask))return false;}return true;}catch(Exception e){return false;}}
    public static String connectionError(Exception error){
        if(error instanceof ConnectException)return "The phone is not accepting connections. Open QuestLink Phone, keep it unlocked, then search Wi-Fi again. If it still fails, check your router's device/AP isolation setting.";
        if(error instanceof SocketTimeoutException || error instanceof NoRouteToHostException)return "The phone did not respond over Wi-Fi. Keep both devices on the same home network and check router device/AP isolation.";
        if(error instanceof SecurityException)return "Android blocked local-network access. Allow nearby/local network access for QuestLink in system settings.";
        String message=error.getMessage();return message==null?"Connection ended. Open QuestLink Phone and try again.":message;
    }
}
