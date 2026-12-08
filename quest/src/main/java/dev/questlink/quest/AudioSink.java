package dev.questlink.quest;

import android.media.*;
import dev.questlink.core.AudioPacket;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.TimeUnit;

/** Bounded playback queue: old audio is discarded when the network stalls. */
final class AudioSink implements AutoCloseable {
    private final ArrayBlockingQueue<byte[]> queue=new ArrayBlockingQueue<>(4);
    private volatile boolean running=true,muted;
    private volatile AudioTrack track;
    private volatile long framesPlayed;
    private final Thread worker;
    AudioSink(boolean muted){this.muted=muted;worker=new Thread(this::play,"QuestLinkAudioPlayback");worker.start();}
    void offer(AudioPacket packet){if(!running)return;if(!queue.offer(packet.pcm)){queue.poll();queue.offer(packet.pcm);}}
    synchronized void mute(boolean value){muted=value;if(track!=null)track.setVolume(value?0:1);}
    synchronized long framesPlayed(){return track==null?framesPlayed:Integer.toUnsignedLong(track.getPlaybackHeadPosition());}
    private void play(){
        AudioTrack t=null;
        try{
            int min=AudioTrack.getMinBufferSize(AudioPacket.RATE,AudioFormat.CHANNEL_OUT_STEREO,AudioFormat.ENCODING_PCM_16BIT);
            t=new AudioTrack.Builder().setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
                .setAudioFormat(new AudioFormat.Builder().setSampleRate(AudioPacket.RATE).setChannelMask(AudioFormat.CHANNEL_OUT_STEREO).setEncoding(AudioFormat.ENCODING_PCM_16BIT).build())
                .setTransferMode(AudioTrack.MODE_STREAM).setBufferSizeInBytes(Math.max(min,AudioPacket.BLOCK_BYTES*3)).build();
            synchronized(this){track=t;t.setVolume(muted?0:1);t.play();}
            while(running){byte[] pcm=queue.poll(100,TimeUnit.MILLISECONDS);if(pcm==null)continue;int offset=0;while(running && offset<pcm.length){int n=t.write(pcm,offset,pcm.length-offset,AudioTrack.WRITE_BLOCKING);if(n<=0)throw new IllegalStateException("Audio output failed");offset+=n;}}
        }catch(InterruptedException e){Thread.currentThread().interrupt();}catch(RuntimeException e){android.util.Log.w("QuestLink","Audio output unavailable");}
        finally{synchronized(this){running=false;track=null;if(t!=null){framesPlayed=Integer.toUnsignedLong(t.getPlaybackHeadPosition());try{t.stop();}catch(IllegalStateException ignored){}t.release();}queue.clear();}}
    }
    @Override public synchronized void close(){running=false;worker.interrupt();if(track!=null)try{track.pause();track.flush();}catch(IllegalStateException ignored){}queue.clear();}
}
