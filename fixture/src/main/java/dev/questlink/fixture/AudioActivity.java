package dev.questlink.fixture;
import android.app.Activity;
import android.media.*;
import android.os.Bundle;
import android.widget.TextView;

public final class AudioActivity extends Activity {
    private volatile boolean running;private Thread worker;
    @Override public void onCreate(Bundle state){super.onCreate(state);TextView t=new TextView(this);t.setText("Playing 1000 Hz stereo test tone");t.setTextSize(24);setContentView(t);}
    @Override protected void onResume(){super.onResume();running=true;worker=new Thread(()->{AudioTrack track=new AudioTrack.Builder().setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setAllowedCapturePolicy(AudioAttributes.ALLOW_CAPTURE_BY_ALL).build()).setAudioFormat(new AudioFormat.Builder().setSampleRate(48000).setChannelMask(AudioFormat.CHANNEL_OUT_STEREO).setEncoding(AudioFormat.ENCODING_PCM_16BIT).build()).setBufferSizeInBytes(19200).build();try{track.play();byte[] pcm=new byte[3840];for(int i=0;i<960;i++){short s=(short)(Math.sin(2*Math.PI*1000*i/48000)*10000);for(int c=0;c<2;c++){pcm[i*4+c*2]=(byte)s;pcm[i*4+c*2+1]=(byte)(s>>8);}}while(running)track.write(pcm,0,pcm.length,AudioTrack.WRITE_BLOCKING);}finally{track.stop();track.release();}},"TestTone");worker.start();}
    @Override protected void onPause(){running=false;if(worker!=null)try{worker.join(500);}catch(InterruptedException e){Thread.currentThread().interrupt();}super.onPause();}
}
