package dev.questlink.core;
import org.junit.Test;
import static org.junit.Assert.*;
import java.net.*;
import java.io.*;
import java.util.*;
import java.util.concurrent.*;

public class CodePairingTest {
    private static final String PHONE="11111111-1111-4111-8111-111111111111",QUEST="22222222-2222-4222-8222-222222222222";
    @Test public void matchingCodesAndMutualApprovalAllowEncryptedTraffic()throws Exception{assertTrue(pair(true,true));}
    @Test public void rejectionOnPhonePreventsPairing()throws Exception{assertFalse(pair(false,true));}
    @Test public void rejectionOnQuestPreventsPairing()throws Exception{assertFalse(pair(true,false));}
    @Test public void oneApprovalCannotAuthorizePairing()throws Exception{assertFalse(pair(null,true));}
    private boolean pair(Boolean phoneApproval,Boolean questApproval)throws Exception{
        ExecutorService pool=Executors.newSingleThreadExecutor();CompletableFuture<String> serverCode=new CompletableFuture<>();
        try(ServerSocket listener=new ServerSocket(0)){
            Future<Boolean> server=pool.submit(()->{try(Socket socket=listener.accept()){
                socket.setSoTimeout(3000);CodePairing.Result p=CodePairing.exchange(socket.getInputStream(),socket.getOutputStream(),true,PHONE,"Phone");assertEquals(QUEST,p.peerId);serverCode.complete(p.code);
                CompletableFuture<Boolean> local=new CompletableFuture<>();if(phoneApproval!=null)local.complete(phoneApproval);CodePairing.confirm(p,local,700);
                p.channel.send(CodePairing.READY,new byte[]{42});return true;
            }catch(IOException e){return false;}});
            boolean clientOk=false;
            try(Socket socket=new Socket("127.0.0.1",listener.getLocalPort())){
                socket.setSoTimeout(3000);CodePairing.Result p=CodePairing.exchange(socket.getInputStream(),socket.getOutputStream(),false,QUEST,"Quest");assertEquals(PHONE,p.peerId);assertEquals("Phone",p.peerName);assertTrue(p.code.matches("[0-9]{3} [0-9]{3}"));assertEquals(serverCode.get(2,TimeUnit.SECONDS),p.code);
                CompletableFuture<Boolean> local=new CompletableFuture<>();if(questApproval!=null)local.complete(questApproval);
                try{CodePairing.confirm(p,local,1000);assertEquals(42,p.channel.receive().data[0]);clientOk=true;}catch(IOException expected){}
            }
            assertEquals(clientOk,server.get(3,TimeUnit.SECONDS));return clientOk;
        }finally{pool.shutdownNow();}
    }
    @Test public void changedCommitmentIsRejected()throws Exception{
        ExecutorService pool=Executors.newSingleThreadExecutor();
        try(ServerSocket listener=new ServerSocket(0)){
            Future<Boolean> server=pool.submit(()->{try(Socket s=listener.accept()){s.setSoTimeout(2000);CodePairing.exchange(s.getInputStream(),s.getOutputStream(),true,PHONE,"Phone");return false;}catch(IOException e){return true;}});
            try(Socket s=new Socket("127.0.0.1",listener.getLocalPort())){s.setSoTimeout(2000);OutputStream altered=new FilterOutputStream(s.getOutputStream()){int count;@Override public void write(int b)throws IOException{out.write(count++==4?b^1:b);}@Override public void write(byte[] b,int off,int len)throws IOException{for(int i=off;i<off+len;i++)write(b[i]);}};assertThrows(IOException.class,()->CodePairing.exchange(s.getInputStream(),altered,false,QUEST,"Quest"));}
            assertTrue(server.get(3,TimeUnit.SECONDS));
        }finally{pool.shutdownNow();}
    }
}
