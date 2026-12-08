package dev.questlink.core;
import org.junit.Test;
import static org.junit.Assert.*;
import java.io.*;
import java.net.*;
import java.util.*;
import java.util.concurrent.*;

public class ExtensionsTest {
    @Test public void fivePointersPreserveStaggeredTimingAndPaths()throws Exception{
        List<TouchGesture.Stroke> paths=new ArrayList<>();for(int n=0;n<5;n++)paths.add(new TouchGesture.Stroke(n*20,400,.2f,n*.1f,.3f,.4f,.8f,.7f));
        TouchGesture copy=TouchGesture.decode(new TouchGesture(1080,2400,paths).encode());assertEquals(5,copy.strokes.size());assertEquals(80,copy.strokes.get(4).start);assertEquals(400,copy.strokes.get(4).duration);assertArrayEquals(paths.get(0).points,copy.strokes.get(0).points,0);
    }
    @Test public void rejectsUnboundedAndNonfiniteGestures()throws Exception{
        for(TouchGesture.Stroke s:Arrays.asList(new TouchGesture.Stroke(0,2001,.1f,.2f),new TouchGesture.Stroke(1999,2,.1f,.2f),new TouchGesture.Stroke(-1,2,.1f,.2f),new TouchGesture.Stroke(0,2,Float.NaN,.2f),new TouchGesture.Stroke(0,2,1.1f,.2f),new TouchGesture.Stroke(0,2,new float[130])))assertThrows(IOException.class,()->new TouchGesture(10,10,Arrays.asList(s)).encode());
        assertThrows(IOException.class,()->new TouchGesture(10,10,Collections.nCopies(6,new TouchGesture.Stroke(0,2,.1f,.2f))).encode());
        byte[] good=TouchGesture.zoom(100,100,true).encode();assertThrows(IOException.class,()->TouchGesture.decode(Arrays.copyOf(good,good.length+1)));assertThrows(IOException.class,()->TouchGesture.decode(Arrays.copyOf(good,good.length-1)));
    }
    @Test public void zoomAndScrollHaveCorrectDirection()throws Exception{
        TouchGesture in=TouchGesture.zoom(100,200,true),out=TouchGesture.zoom(100,200,false);assertTrue(in.strokes.get(0).points[2]<in.strokes.get(0).points[0]);assertTrue(out.strokes.get(0).points[2]>out.strokes.get(0).points[0]);
        TouchGesture.Stroke down=TouchGesture.scroll(100,200,.5f,.6f,0,-.4f).strokes.get(0);assertTrue(down.points[3]<down.points[1]);TouchGesture.decode(TouchGesture.scroll(100,100,.99f,.01f,99,-99).encode());
    }
    @Test public void audioFormatRoundTripAndBounds()throws Exception{
        byte[] pcm=new byte[AudioPacket.BLOCK_BYTES];new Random(2).nextBytes(pcm);AudioPacket packet=AudioPacket.decode(new AudioPacket(42,pcm).encode());assertEquals(42,packet.sequence);assertArrayEquals(pcm,packet.pcm);
        for(int size:new int[]{0,3,5,AudioPacket.MAX_BYTES+4})assertThrows(IOException.class,()->new AudioPacket(0,new byte[size]).encode());assertThrows(IOException.class,()->new AudioPacket(-1,pcm).encode());
        byte[] encoded=new AudioPacket(0,pcm).encode();encoded[1]=1;assertThrows(IOException.class,()->AudioPacket.decode(encoded));
    }
    @Test public void savedCredentialAuthenticatesAndMultiplexes()throws Exception{saved(false,false);}
    @Test public void revokedCredentialIsRejected()throws Exception{saved(true,false);}
    @Test public void wrongSavedSecretIsRejected()throws Exception{saved(false,true);}
    private void saved(boolean revoked,boolean wrong)throws Exception{
        String id=UUID.randomUUID().toString(),secret=SecureChannel.newCode()+SecureChannel.newCode();ExecutorService pool=Executors.newSingleThreadExecutor();
        try(ServerSocket listener=new ServerSocket(0)){
            Future<Boolean> server=pool.submit(()->{try(Socket s=listener.accept()){s.setSoTimeout(2000);SecureChannel.Accepted a=SecureChannel.accept(s.getInputStream(),s.getOutputStream(),key->!revoked && key.equals(id)?secret:null);assertEquals(id,a.credentialId);a.channel.send(SecureChannel.AUDIO,new AudioPacket(1,new byte[3840]).encode());assertEquals(2,TouchGesture.decode(a.channel.receive().data).strokes.size());return true;}catch(IOException e){return false;}});
            try(Socket s=new Socket("127.0.0.1",listener.getLocalPort())){s.setSoTimeout(2000);if(revoked || wrong)assertThrows(IOException.class,()->SecureChannel.connect(s.getInputStream(),s.getOutputStream(),id,wrong?secret+"X":secret));else{SecureChannel c=SecureChannel.connect(s.getInputStream(),s.getOutputStream(),id,secret);assertEquals(1,AudioPacket.decode(c.receive().data).sequence);c.send(SecureChannel.TOUCH,TouchGesture.zoom(100,100,true).encode());}}
            assertEquals(!revoked && !wrong,server.get(3,TimeUnit.SECONDS));
        }finally{pool.shutdownNow();}
    }
}
