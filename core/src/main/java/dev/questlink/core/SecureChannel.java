package dev.questlink.core;

import java.io.*;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.util.Locale;
import java.util.function.Function;
import javax.crypto.*;
import javax.crypto.spec.*;

/** Versioned, mutually authenticated PSK transport. One reader and any number of writers. */
public final class SecureChannel {
    public static final int PORT = 42875, MAX_PACKET = 2 * 1024 * 1024;
    public static final byte FRAME = 1, COMMAND = 2, STATUS = 3, PING = 4, AUDIO = 5, TOUCH = 6, HELLO = 7, WELCOME = 8;
    private static final int MAGIC = 0x514c4b32;
    private static final SecureRandom RANDOM = new SecureRandom();
    private static final String ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";
    private final DataInputStream in;
    private final DataOutputStream out;
    private final byte[] sendKey, receiveKey;
    private long sent, received;

    public static String newCode() {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < 20; i++) b.append(ALPHABET.charAt(RANDOM.nextInt(ALPHABET.length())));
        return b.toString();
    }
    public static String normalizeCode(String code) {
        String s = code.replace("-", "").replace(" ", "").toUpperCase(Locale.ROOT);
        if (s.length() != 20) throw new IllegalArgumentException("Enter all 20 characters of the pairing key.");
        for (char c : s.toCharArray()) if (ALPHABET.indexOf(c) < 0) throw new IllegalArgumentException("Pairing key contains an invalid character.");
        return s;
    }
    public static String displayCode(String code) {
        return code.substring(0,5)+"-"+code.substring(5,10)+"-"+code.substring(10,15)+"-"+code.substring(15);
    }
    private SecureChannel(DataInputStream in, DataOutputStream out, byte[] send, byte[] receive) {
        this.in = in; this.out = out; sendKey = send; receiveKey = receive;
    }
    public static SecureChannel handshake(InputStream input, OutputStream output, String code, boolean server) throws IOException {
        return authenticate(input,output,normalizeCode(code),"",server);
    }
    public static SecureChannel connect(InputStream input, OutputStream output, String id, String secret) throws IOException {
        if(!validId(id)) throw new IOException("Invalid credential ID");
        DataOutputStream out=new DataOutputStream(output); out.writeInt(MAGIC); out.writeUTF(id); out.flush();
        return authenticate(input,output,secret,id,false);
    }
    public static Accepted accept(InputStream input, OutputStream output, Function<String,String> resolver) throws IOException {
        DataInputStream in=new DataInputStream(input);
        if(in.readInt()!=MAGIC) throw new IOException("Update both QuestLink apps to version 0.2 or newer.");
        int length=in.readUnsignedShort(); if(length>64) throw new IOException("Invalid credential ID size");
        byte[] bytes=new byte[length]; in.readFully(bytes); String id=new String(bytes,StandardCharsets.US_ASCII);
        if(!validId(id)) throw new IOException("Invalid credential ID");
        String secret=resolver.apply(id);
        if(secret==null) throw new IOException("Saved device was forgotten. Pair again.");
        return new Accepted(id,authenticate(input,output,secret,id,true));
    }
    private static boolean validId(String id) { return id!=null && (id.isEmpty() || id.matches("[a-f0-9-]{36}")); }
    public static final class Accepted {
        public final String credentialId; public final SecureChannel channel;
        Accepted(String id,SecureChannel channel) { credentialId=id; this.channel=channel; }
    }
    private static SecureChannel authenticate(InputStream input, OutputStream output, String secret, String id, boolean server) throws IOException {
        try {
            if(secret==null || secret.length()<20 || secret.length()>128) throw new IOException("Invalid secret");
            DataInputStream in = new DataInputStream(input);
            DataOutputStream out = new DataOutputStream(output);
            byte[] master = MessageDigest.getInstance("SHA-256").digest(("QuestLink-v2/"+id+"/"+secret).getBytes(StandardCharsets.US_ASCII));
            byte[] sn = new byte[32], cn = new byte[32];
            if (server) {
                RANDOM.nextBytes(sn); out.writeInt(MAGIC); out.write(sn); out.flush();
                in.readFully(cn);
                verify(in, mac(master, "client-proof", sn, cn));
                out.write(mac(master, "server-proof", sn, cn)); out.flush();
            } else {
                if (in.readInt() != MAGIC) throw new IOException("Not a QuestLink v2 phone.");
                in.readFully(sn); RANDOM.nextBytes(cn); out.write(cn);
                out.write(mac(master, "client-proof", sn, cn)); out.flush();
                verify(in, mac(master, "server-proof", sn, cn));
            }
            byte[] c2s = mac(master, "client-to-phone", sn, cn), s2c = mac(master, "phone-to-client", sn, cn);
            return new SecureChannel(in, out, server ? s2c : c2s, server ? c2s : s2c);
        } catch (GeneralSecurityException | IllegalArgumentException e) { throw new IOException("Could not authenticate connection.", e); }
    }
    private static void verify(DataInputStream in, byte[] expected) throws IOException {
        byte[] proof = new byte[32]; in.readFully(proof);
        if (!MessageDigest.isEqual(proof, expected)) throw new IOException("Pairing key did not match.");
    }
    private static byte[] mac(byte[] key, String label, byte[] sn, byte[] cn) throws GeneralSecurityException {
        Mac mac = Mac.getInstance("HmacSHA256"); mac.init(new SecretKeySpec(key,"HmacSHA256"));
        mac.update(label.getBytes(StandardCharsets.US_ASCII)); mac.update(sn); return mac.doFinal(cn);
    }
    private static byte[] crypt(int mode, byte[] key, long sequence, byte[] data) throws GeneralSecurityException {
        if (sequence < 0) throw new GeneralSecurityException("Sequence exhausted");
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(mode, new SecretKeySpec(key,"AES"), new GCMParameterSpec(128, ByteBuffer.allocate(12).putInt(MAGIC).putLong(sequence).array()));
        return cipher.doFinal(data);
    }
    public synchronized void send(byte type, byte[] payload) throws IOException {
        if (payload.length > MAX_PACKET - 17) throw new IOException("Packet too large");
        byte[] plain = new byte[payload.length + 1]; plain[0] = type; System.arraycopy(payload,0,plain,1,payload.length);
        try {
            byte[] sealed = crypt(Cipher.ENCRYPT_MODE, sendKey, sent++, plain);
            out.writeInt(sealed.length); out.write(sealed); out.flush();
        } catch (GeneralSecurityException e) { throw new IOException("Encryption failed",e); }
    }
    public Packet receive() throws IOException {
        int size = in.readInt();
        if (size < 17 || size > MAX_PACKET) throw new IOException("Invalid packet length");
        byte[] sealed = new byte[size]; in.readFully(sealed);
        try {
            byte[] plain = crypt(Cipher.DECRYPT_MODE, receiveKey, received, sealed); received++;
            byte[] data = new byte[plain.length-1]; System.arraycopy(plain,1,data,0,data.length);
            return new Packet(plain[0],data);
        } catch (GeneralSecurityException e) { throw new IOException("Packet authentication failed",e); }
    }
    public static final class Packet {
        public final byte type; public final byte[] data;
        public Packet(byte type, byte[] data) { this.type=type; this.data=data; }
    }
}
