package dev.questlink.phone;

import android.annotation.SuppressLint;
import android.media.*;
import android.media.projection.MediaProjection;
import dev.questlink.core.AudioPacket;
import java.util.*;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.function.Consumer;

/** Captures permitted app playback only; never selects a microphone audio source. */
final class PlaybackCapture implements AutoCloseable {
    private final ArrayBlockingQueue<byte[]> queue=new ArrayBlockingQueue<>(5);
    private final Consumer<String> report;
    private volatile boolean running;
    private AudioRecord record;
    private Thread worker;
    PlaybackCapture(Consumer<String> report){this.report=report;}
    @SuppressLint("MissingPermission") // ShareService checks RECORD_AUDIO before constructing capture.
    void start(MediaProjection projection){
        try{
            AudioPlaybackCaptureConfiguration config=new AudioPlaybackCaptureConfiguration.Builder(projection)
                .addMatchingUsage(AudioAttributes.USAGE_MEDIA).addMatchingUsage(AudioAttributes.USAGE_GAME).addMatchingUsage(AudioAttributes.USAGE_UNKNOWN).build();
            int minimum=AudioRecord.getMinBufferSize(AudioPacket.RATE,AudioFormat.CHANNEL_IN_STEREO,AudioFormat.ENCODING_PCM_16BIT);
            record=new AudioRecord.Builder().setAudioPlaybackCaptureConfig(config)
                .setAudioFormat(new AudioFormat.Builder().setSampleRate(AudioPacket.RATE).setChannelMask(AudioFormat.CHANNEL_IN_STEREO).setEncoding(AudioFormat.ENCODING_PCM_16BIT).build())
                .setBufferSizeInBytes(Math.max(minimum,AudioPacket.BLOCK_BYTES*5)).build();
            if(record.getState()!=AudioRecord.STATE_INITIALIZED)throw new IllegalStateException("AudioRecord unavailable");
            record.startRecording();running=true;worker=new Thread(this::capture,"QuestLinkAudioCapture");worker.start();
        }catch(Exception e){close();report.accept("Phone audio unavailable; screen sharing still works.");}
    }
    private void capture(){
        byte[] buffer=new byte[AudioPacket.BLOCK_BYTES];long sequence=0;
        try{
            while(running){
                int read=record.read(buffer,0,buffer.length,AudioRecord.READ_BLOCKING);
                if(read<0)throw new IllegalStateException("Audio read failed");if(read==0)continue;
                read-=read%4;if(read==0)continue;
                byte[] packet=new AudioPacket(sequence++,Arrays.copyOf(buffer,read)).encode();
                if(!queue.offer(packet)){queue.poll();queue.offer(packet);}
            }
        }catch(Exception e){if(running)report.accept("Phone audio stopped; restart sharing to retry.");}finally{running=false;}
    }
    boolean available(){return running;}
    byte[] poll(){return queue.poll();}
    void clear(){queue.clear();}
    @Override public void close(){
        running=false;if(record!=null){try{record.stop();}catch(IllegalStateException ignored){}}
        if(worker!=null && worker!=Thread.currentThread())try{worker.join(500);}catch(InterruptedException e){Thread.currentThread().interrupt();}
        if(record!=null){record.release();record=null;}queue.clear();
    }
}
