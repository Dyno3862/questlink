import dev.questlink.core.*;
import java.net.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
/** Captures no user's audio: run only against the disposable emulator's 1000 Hz fixture. */
public final class AudioProbe {
    public static void main(String[] args)throws Exception{
        String key=new BufferedReader(new InputStreamReader(System.in)).readLine();
        try(Socket s=new Socket("127.0.0.1",42875)){s.setSoTimeout(8000);SecureChannel c=SecureChannel.connect(s.getInputStream(),s.getOutputStream(),"",SecureChannel.normalizeCode(key));c.send(SecureChannel.HELLO,"{\"remember\":false}".getBytes(StandardCharsets.UTF_8));if(c.receive().type!=SecureChannel.WELCOME)throw new IOException("No welcome");
            long start=System.currentTimeMillis(),lastPing=0,samples=0,crossings=0;double squares=0;int previous=0,packets=0;long lastSequence=-1;
            while(System.currentTimeMillis()-start<5000){if(System.currentTimeMillis()-lastPing>1000){c.send(SecureChannel.PING,new byte[0]);lastPing=System.currentTimeMillis();}SecureChannel.Packet p=c.receive();if(p.type!=SecureChannel.AUDIO)continue;AudioPacket a=AudioPacket.decode(p.data);if(a.sequence<=lastSequence)throw new IOException("Out of order audio");lastSequence=a.sequence;packets++;for(int i=0;i<a.pcm.length;i+=4){short sample=(short)((a.pcm[i]&255)|(a.pcm[i+1]<<8));short right=(short)((a.pcm[i+2]&255)|(a.pcm[i+3]<<8));if(sample!=right)throw new IOException("Stereo fixture channels differ");if(previous<0 && sample>=0)crossings++;previous=sample;squares+=(double)sample*sample;samples++;}}
            double rms=Math.sqrt(squares/Math.max(1,samples)),hz=(double)crossings*48000/Math.max(1,samples);if(samples<48000 || rms<200 || Math.abs(hz-1000)>30)throw new IOException("Tone capture failed: samples="+samples+" rms="+rms+" frequency="+hz);System.out.printf("PASS: captured encrypted stereo PCM; packets=%d samples=%d RMS=%.1f frequency=%.1f Hz%n",packets,samples,rms,hz);
        }
    }
}
