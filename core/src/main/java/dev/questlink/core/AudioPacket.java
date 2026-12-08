package dev.questlink.core;

import java.io.IOException;
import java.nio.*;
import java.util.Arrays;

/** Version 1 PCM envelope: 48 kHz, two channels, signed 16-bit little-endian samples. */
public final class AudioPacket {
    public static final int RATE=48000, CHANNELS=2, BLOCK_BYTES=3840, MAX_BYTES=19200, HEADER=16;
    public final long sequence; public final byte[] pcm;
    public AudioPacket(long sequence,byte[] pcm){this.sequence=sequence;this.pcm=pcm.clone();}
    public byte[] encode() throws IOException {
        validate(sequence,pcm.length);
        return ByteBuffer.allocate(HEADER+pcm.length).put((byte)1).put((byte)CHANNELS).putShort((short)0).putInt(RATE).putLong(sequence).put(pcm).array();
    }
    public static AudioPacket decode(byte[] data)throws IOException {
        if(data.length<HEADER+4 || data.length>HEADER+MAX_BYTES)throw new IOException("Invalid PCM size");
        ByteBuffer b=ByteBuffer.wrap(data);
        if(b.get()!=1 || b.get()!=CHANNELS || b.getShort()!=0 || b.getInt()!=RATE)throw new IOException("Unsupported audio format");
        long sequence=b.getLong();validate(sequence,data.length-HEADER);return new AudioPacket(sequence,Arrays.copyOfRange(data,HEADER,data.length));
    }
    private static void validate(long sequence,int size)throws IOException {
        if(sequence<0 || size<4 || size>MAX_BYTES || size%4!=0)throw new IOException("Invalid audio packet");
    }
}
