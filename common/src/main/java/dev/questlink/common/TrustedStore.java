package dev.questlink.common;

import android.content.*;
import android.security.keystore.*;
import android.util.Base64;
import org.json.*;
import javax.crypto.*;
import javax.crypto.spec.GCMParameterSpec;
import java.security.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.io.IOException;

/** Atomic, bounded pairing vault. Secrets are encrypted with a non-exportable Android Keystore key. */
public final class TrustedStore {
    private static final Object LOCK=new Object();
    private static final String ALIAS="QuestLinkPairingsV2";
    private final SharedPreferences prefs;
    public TrustedStore(Context context){prefs=context.getSharedPreferences("trusted_devices_v2",Context.MODE_PRIVATE);}
    public String identity(){synchronized(LOCK){String id=prefs.getString("identity",null);if(id==null){id=UUID.randomUUID().toString();if(!prefs.edit().putString("identity",id).commit())throw new IllegalStateException("Cannot save phone identity");}return id;}}
    public static final class Device {
        public final String id,name,secret,address,phoneId;
        public Device(String id,String name,String secret,String address,String phoneId){this.id=id;this.name=name;this.secret=secret;this.address=address;this.phoneId=phoneId;}
        JSONObject json()throws JSONException{return new JSONObject().put("id",id).put("name",name).put("secret",secret).put("address",address).put("phoneId",phoneId);}
    }
    public List<Device> list() throws IOException {synchronized(LOCK){return read();}}
    public Device find(String id)throws IOException {synchronized(LOCK){for(Device d:read())if(d.id.equals(id))return d;return null;}}
    public void put(Device device)throws IOException {
        synchronized(LOCK){List<Device> devices=read();devices.removeIf(d->d.id.equals(device.id) || (!device.phoneId.isEmpty() && d.phoneId.equals(device.phoneId)));
            if(devices.size()>=16)throw new IOException("Saved device limit reached. Forget a device first.");devices.add(device);write(devices);}
    }
    public void forget(String id)throws IOException {synchronized(LOCK){List<Device> devices=read();devices.removeIf(d->d.id.equals(id));write(devices);}}
    public void reset()throws IOException {synchronized(LOCK){try{KeyStore ks=KeyStore.getInstance("AndroidKeyStore");ks.load(null);ks.deleteEntry(ALIAS);if(!prefs.edit().remove("vault").commit())throw new IOException("Could not reset saved devices");}catch(Exception e){throw new IOException("Could not reset saved devices",e);}}}
    private SecretKey key()throws Exception {
        KeyStore ks=KeyStore.getInstance("AndroidKeyStore");ks.load(null);
        if(!ks.containsAlias(ALIAS)){
            KeyGenerator generator=KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES,"AndroidKeyStore");
            generator.init(new KeyGenParameterSpec.Builder(ALIAS,KeyProperties.PURPOSE_ENCRYPT|KeyProperties.PURPOSE_DECRYPT).setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).setKeySize(256).build());generator.generateKey();
        }
        return (SecretKey)ks.getKey(ALIAS,null);
    }
    private List<Device> read()throws IOException {
        List<Device> result=new ArrayList<>();String encoded=prefs.getString("vault",null);if(encoded==null)return result;
        try{
            byte[] data=Base64.decode(encoded,Base64.NO_WRAP);if(data.length<28 || data.length>40000)throw new IOException("Invalid vault");
            Cipher cipher=Cipher.getInstance("AES/GCM/NoPadding");cipher.init(Cipher.DECRYPT_MODE,key(),new GCMParameterSpec(128,Arrays.copyOfRange(data,0,12)));
            JSONArray array=new JSONArray(new String(cipher.doFinal(data,12,data.length-12),StandardCharsets.UTF_8));
            if(array.length()>16)throw new IOException("Invalid vault size");
            for(int i=0;i<array.length();i++){JSONObject j=array.getJSONObject(i);result.add(new Device(j.getString("id"),j.getString("name"),j.getString("secret"),j.optString("address"),j.optString("phoneId")));}
            return result;
        }catch(Exception e){throw new IOException("Saved pairings could not be read. Reset saved devices and pair again.",e);}
    }
    private void write(List<Device> devices)throws IOException {
        try{
            JSONArray data=new JSONArray();for(Device d:devices)data.put(d.json());
            Cipher cipher=Cipher.getInstance("AES/GCM/NoPadding");cipher.init(Cipher.ENCRYPT_MODE,key());
            byte[] encrypted=cipher.doFinal(data.toString().getBytes(StandardCharsets.UTF_8)),iv=cipher.getIV(),combined=new byte[iv.length+encrypted.length];
            System.arraycopy(iv,0,combined,0,iv.length);System.arraycopy(encrypted,0,combined,iv.length,encrypted.length);
            if(!prefs.edit().putString("vault",Base64.encodeToString(combined,Base64.NO_WRAP)).commit())throw new IOException("Storage write failed");
        }catch(Exception e){throw new IOException("Could not save paired device",e);}
    }
}
