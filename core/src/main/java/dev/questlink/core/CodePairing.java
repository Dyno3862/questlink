package dev.questlink.core;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.security.interfaces.ECPublicKey;
import java.security.spec.*;
import java.util.*;
import java.util.concurrent.*;
import javax.crypto.KeyAgreement;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/** Ephemeral P-256 exchange with commit/reveal and a human-compared short authentication string. */
public final class CodePairing {
    public static final int PORT=42874, NEW=1, SAVED=2;
    public static final byte CONFIRM=20, SAVED_ACK=21, READY=22;
    private static final int MAGIC=0x514c5031;
    public static final class Result {
        public final SecureChannel channel;
        public final String code,peerId,peerName;
        Result(SecureChannel c,String code,String id,String name){channel=c;this.code=code;peerId=id;peerName=name;}
    }
    public static Result exchange(InputStream input,OutputStream output,boolean server,String identity,String name)throws IOException{
        try{
            if(!identity.matches("[a-f0-9-]{36}"))throw new IOException("Invalid device identity");
            name=name.replaceAll("[\\p{Cntrl}]","");if(name.length()>60)name=name.substring(0,60);
            KeyPairGenerator generator=KeyPairGenerator.getInstance("EC");generator.initialize(new ECGenParameterSpec("secp256r1"));KeyPair keys=generator.generateKeyPair();
            byte[] nonce=new byte[32];new SecureRandom().nextBytes(nonce);byte[] publicKey=keys.getPublic().getEncoded();
            ByteArrayOutputStream buffer=new ByteArrayOutputStream();DataOutputStream hello=new DataOutputStream(buffer);
            hello.writeBoolean(server);hello.writeUTF(identity);hello.writeUTF(name);hello.write(nonce);hello.writeShort(publicKey.length);hello.write(publicKey);byte[] local=buffer.toByteArray();
            DataInputStream in=new DataInputStream(input);DataOutputStream out=new DataOutputStream(output);
            // Both commitments are fixed before either side reveals its nonce or public key.
            out.writeInt(MAGIC);out.write(hash(local));out.flush();if(in.readInt()!=MAGIC)throw new IOException("Update both QuestLink apps to use code pairing.");byte[] commitment=new byte[32];in.readFully(commitment);
            out.writeShort(local.length);out.write(local);out.flush();int length=in.readUnsignedShort();if(length<80 || length>1024)throw new IOException("Invalid pairing message");byte[] remote=new byte[length];in.readFully(remote);
            if(!MessageDigest.isEqual(commitment,hash(remote)))throw new IOException("Pairing verification failed");
            DataInputStream peer=new DataInputStream(new ByteArrayInputStream(remote));if(peer.readBoolean()==server)throw new IOException("Invalid pairing role");String peerId=peer.readUTF(),peerName=peer.readUTF();
            if(!peerId.matches("[a-f0-9-]{36}") || peerName.length()>60 || peerName.matches(".*[\\p{Cntrl}].*"))throw new IOException("Invalid peer identity");
            byte[] peerNonce=new byte[32];peer.readFully(peerNonce);int keyLength=peer.readUnsignedShort();if(keyLength<64 || keyLength>256)throw new IOException("Invalid public key size");byte[] encoded=new byte[keyLength];peer.readFully(encoded);if(peer.available()!=0)throw new IOException("Trailing pairing data");
            ECPublicKey remoteKey=(ECPublicKey)KeyFactory.getInstance("EC").generatePublic(new X509EncodedKeySpec(encoded));
            ECParameterSpec expected=((ECPublicKey)keys.getPublic()).getParams(),actual=remoteKey.getParams();
            if(!expected.getCurve().equals(actual.getCurve()) || !expected.getGenerator().equals(actual.getGenerator()) || !expected.getOrder().equals(actual.getOrder()) || expected.getCofactor()!=actual.getCofactor())throw new IOException("Unsupported pairing key");
            KeyAgreement agreement=KeyAgreement.getInstance("ECDH");agreement.init(keys.getPrivate());agreement.doPhase(remoteKey,true);byte[] shared=agreement.generateSecret();
            MessageDigest transcript=MessageDigest.getInstance("SHA-256");transcript.update("QuestLink compare v1".getBytes(StandardCharsets.US_ASCII));transcript.update(server?local:remote);transcript.update(server?remote:local);
            byte[] master=hmac(transcript.digest(),shared);Arrays.fill(shared,(byte)0);
            byte[] comparison=hmac(master,"compare both devices".getBytes(StandardCharsets.US_ASCII));int value=((comparison[0]&255)<<24)|((comparison[1]&255)<<16)|((comparison[2]&255)<<8)|(comparison[3]&255);
            long unsigned=Integer.toUnsignedLong(value);int number=(int)(unsigned%1000000);String code=String.format(Locale.ROOT,"%03d %03d",number/1000,number%1000);
            String secret=hex(hmac(master,"pairing transport".getBytes(StandardCharsets.US_ASCII)));Arrays.fill(master,(byte)0);
            SecureChannel channel=server?SecureChannel.accept(input,output,id->id.isEmpty()?secret:null).channel:SecureChannel.connect(input,output,"",secret);
            return new Result(channel,code,peerId,peerName);
        }catch(GeneralSecurityException | IllegalArgumentException | ClassCastException e){throw new IOException("Secure code pairing failed",e);}
    }
    /** No credentials or screen frames may be sent until this returns successfully. Caller closes socket on failure. */
    public static void confirm(Result session,CompletableFuture<Boolean> local,long timeoutMs)throws IOException{
        CompletableFuture<Boolean> remote=new CompletableFuture<>();
        Thread reader=new Thread(()->{try{SecureChannel.Packet p=session.channel.receive();if(p.type!=CONFIRM || p.data.length!=1 || (p.data[0]!=0 && p.data[0]!=1))throw new IOException("Invalid confirmation");remote.complete(p.data[0]==1);}catch(Exception e){remote.completeExceptionally(e);}},"QuestLinkPairConfirmation");reader.setDaemon(true);reader.start();
        long deadline=System.nanoTime()+TimeUnit.MILLISECONDS.toNanos(timeoutMs);boolean sent=false;
        try{
            while(System.nanoTime()<deadline){
                if(remote.isCompletedExceptionally())throw new IOException("Other device disconnected during pairing");
                if(remote.isDone() && !remote.get())throw new IOException("Pairing declined on the other device");
                if(local.isDone() && !sent){boolean accepted=local.get();session.channel.send(CONFIRM,new byte[]{(byte)(accepted?1:0)});sent=true;if(!accepted)throw new IOException("Pairing cancelled");}
                if(sent && remote.isDone())return;Thread.sleep(40);
            }
            throw new IOException("Pairing timed out. Confirm the matching code on both devices.");
        }catch(InterruptedException e){Thread.currentThread().interrupt();throw new IOException("Pairing cancelled",e);}catch(ExecutionException e){throw new IOException("Pairing cancelled",e);}
    }
    private static byte[] hash(byte[] bytes)throws GeneralSecurityException{return MessageDigest.getInstance("SHA-256").digest(bytes);}
    private static byte[] hmac(byte[] key,byte[] bytes)throws GeneralSecurityException{Mac mac=Mac.getInstance("HmacSHA256");mac.init(new SecretKeySpec(key,"HmacSHA256"));return mac.doFinal(bytes);}
    private static String hex(byte[] bytes){StringBuilder value=new StringBuilder();for(byte b:bytes)value.append(String.format(Locale.ROOT,"%02x",b&255));return value.toString();}
}
