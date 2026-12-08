package dev.questlink.core;

import org.junit.Test;
import static org.junit.Assert.*;
import java.io.*;
import java.net.*;
import java.util.*;
import java.util.concurrent.*;

public class ProtocolTest {
    private static final String KEY="ABCDE-FGHJK-LMNPQ-RSTUV";
    private interface Session { void run(SecureChannel c) throws Exception; }
    private void pair(Session server,Session client) throws Exception {
        ExecutorService executor=Executors.newSingleThreadExecutor();
        try(ServerSocket listener=new ServerSocket(0,1,InetAddress.getLoopbackAddress())) {
            Future<?> task=executor.submit(()->{try(Socket s=listener.accept()){s.setSoTimeout(3000);server.run(SecureChannel.handshake(s.getInputStream(),s.getOutputStream(),KEY,true));}catch(Exception e){throw new RuntimeException(e);}});
            try(Socket s=new Socket(InetAddress.getLoopbackAddress(),listener.getLocalPort())){s.setSoTimeout(3000);client.run(SecureChannel.handshake(s.getInputStream(),s.getOutputStream(),KEY,false));}
            task.get(5,TimeUnit.SECONDS);
        } finally {executor.shutdownNow();}
    }
    @Test public void authenticatesAndStreamsBothDirections() throws Exception {
        byte[] jpeg=new byte[350000]; new Random(17).nextBytes(jpeg);
        pair(c->{for(int i=0;i<20;i++){c.send(SecureChannel.FRAME,jpeg);assertEquals(Control.HOME,Control.decode(c.receive().data).action);}},
            c->{for(int i=0;i<20;i++){SecureChannel.Packet p=c.receive();assertEquals(SecureChannel.FRAME,p.type);assertArrayEquals(jpeg,p.data);c.send(SecureChannel.COMMAND,Control.button(Control.HOME).encode());}});
    }
    @Test public void rejectsWrongPairingKey() throws Exception {
        ExecutorService e=Executors.newSingleThreadExecutor();
        try(ServerSocket listener=new ServerSocket(0)) {
            Future<Boolean> f=e.submit(()->{try(Socket s=listener.accept()){s.setSoTimeout(2000);SecureChannel.handshake(s.getInputStream(),s.getOutputStream(),KEY,true);return false;}catch(IOException expected){return true;}});
            try(Socket s=new Socket("127.0.0.1",listener.getLocalPort())) {
                s.setSoTimeout(2000);
                assertThrows(IOException.class,()->SecureChannel.handshake(s.getInputStream(),s.getOutputStream(),"22222222222222222222",false));
            }
            assertTrue(f.get(3,TimeUnit.SECONDS));
        } finally {e.shutdownNow();}
    }
    @Test public void tamperingFailsAuthentication() throws Exception { corrupt(false); }
    @Test public void replayFailsAuthentication() throws Exception { corrupt(true); }
    private void corrupt(boolean replay) throws Exception {
        ExecutorService e=Executors.newSingleThreadExecutor();
        try(ServerSocket listener=new ServerSocket(0)) {
            Future<?> f=e.submit(()->{
                try(Socket s=listener.accept()) {
                    ByteArrayOutputStream recording=new ByteArrayOutputStream();
                    OutputStream tee=new OutputStream(){ public void write(int b)throws IOException{s.getOutputStream().write(b);recording.write(b);} public void write(byte[] b,int o,int l)throws IOException{s.getOutputStream().write(b,o,l);recording.write(b,o,l);} };
                    SecureChannel c=SecureChannel.handshake(s.getInputStream(),tee,KEY,true);
                    recording.reset(); c.send(SecureChannel.STATUS,new byte[]{1,2,3});
                    byte[] wire=recording.toByteArray(); if(!replay) wire[wire.length-1]^=1;
                    s.getOutputStream().write(wire); s.getOutputStream().flush();
                } catch(Exception x){throw new RuntimeException(x);}
            });
            try(Socket s=new Socket("127.0.0.1",listener.getLocalPort())) {s.setSoTimeout(3000);SecureChannel c=SecureChannel.handshake(s.getInputStream(),s.getOutputStream(),KEY,false);c.receive();assertThrows(IOException.class,c::receive);}
            f.get(3,TimeUnit.SECONDS);
        } finally {e.shutdownNow();}
    }
    @Test public void rejectsOversizePayload() throws Exception {pair(c->assertThrows(IOException.class,()->c.send(SecureChannel.FRAME,new byte[SecureChannel.MAX_PACKET])),c->{});}
    @Test public void pairingKeysNormalizeAndAreFresh() {
        assertEquals("ABCDEFGHJKLMNPQRSTUV",SecureChannel.normalizeCode(KEY.toLowerCase(Locale.ROOT)));
        Set<String> keys=new HashSet<>(); for(int i=0;i<100;i++){String k=SecureChannel.newCode();assertEquals(k,SecureChannel.normalizeCode(k));assertTrue(keys.add(k));}
        assertThrows(IllegalArgumentException.class,()->SecureChannel.normalizeCode("123456"));
        assertThrows(IllegalArgumentException.class,()->SecureChannel.normalizeCode("IIIIIIIIIIIIIIIIIIII"));
    }
    @Test public void gestureRoundTripAndUnicode() throws Exception {
        Control c=Control.decode(new Control(Control.GESTURE,1080,2400,.1f,.2f,.8f,.9f,500,"").encode()); assertEquals(.9f,c.y2,.001); assertEquals(2400,c.height);
        assertEquals("Hello 🌍 café",Control.decode(new Control(Control.TEXT,0,0,0,0,0,0,0,"Hello 🌍 café").encode()).text);
    }
    @Test public void malformedGesturesAndUnknownActionsAreRejected() {
        for(float bad:new float[]{Float.NaN,Float.POSITIVE_INFINITY,-.1f,1.1f}) assertThrows(IOException.class,()->new Control(Control.GESTURE,100,200,bad,0,0,0,50,"").encode());
        assertThrows(IOException.class,()->Control.button(255).encode());
        assertThrows(IOException.class,()->Control.decode(new byte[]{1,2}));
        assertThrows(IOException.class,()->new Control(Control.GESTURE,100,200,0,0,0,0,0,"").encode());
    }
    @Test public void trailingCommandDataRejected() throws Exception {byte[] c=Control.button(Control.BACK).encode();assertThrows(IOException.class,()->Control.decode(Arrays.copyOf(c,c.length+1)));}
    @Test public void mapsPortraitInsideLandscapePanel() {
        Viewport v=new Viewport(1200,800,1080,2400); assertEquals(420,v.left,.01);assertEquals(360,v.width,.01);assertFalse(v.contains(100,400));assertEquals(.5f,v.x(600),.001);assertEquals(.5f,v.y(400),.001);assertEquals(1f,v.x(9999),.001);
    }
    @Test public void mapsLandscapeAndRejectsEmptyView() {
        Viewport v=new Viewport(800,1200,2400,1080);assertEquals(420,v.top,.01);assertEquals(360,v.height,.01);assertFalse(new Viewport(0,0,100,100).contains(0,0));
    }
}
