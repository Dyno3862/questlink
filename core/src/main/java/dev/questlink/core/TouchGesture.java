package dev.questlink.core;

import java.io.*;
import java.util.*;

/** Bounded multi-pointer paths. Stroke start times preserve staggered finger contacts. */
public final class TouchGesture {
    public static final int MAX_FINGERS=5, MAX_POINTS=64, MAX_MS=2000;
    public final int width,height;
    public final List<Stroke> strokes;
    public TouchGesture(int width,int height,List<Stroke> strokes) { this.width=width;this.height=height;this.strokes=Collections.unmodifiableList(new ArrayList<>(strokes)); }
    public static final class Stroke {
        public final int start,duration;
        public final float[] points;
        public Stroke(int start,int duration,float... points) { this.start=start;this.duration=duration;this.points=points.clone(); }
    }
    public byte[] encode() throws IOException {
        validate(); ByteArrayOutputStream bytes=new ByteArrayOutputStream();DataOutputStream o=new DataOutputStream(bytes);
        o.writeInt(width);o.writeInt(height);o.writeByte(strokes.size());
        for(Stroke s:strokes){o.writeShort(s.start);o.writeShort(s.duration);o.writeByte(s.points.length/2);for(float f:s.points)o.writeFloat(f);}
        return bytes.toByteArray();
    }
    public static TouchGesture decode(byte[] bytes) throws IOException {
        if(bytes.length>2700)throw new IOException("Gesture too large");
        DataInputStream i=new DataInputStream(new ByteArrayInputStream(bytes));int w=i.readInt(),h=i.readInt(),count=i.readUnsignedByte();
        if(count<1 || count>MAX_FINGERS)throw new IOException("Invalid pointer count");
        List<Stroke> list=new ArrayList<>();
        for(int n=0;n<count;n++){
            int start=i.readUnsignedShort(),duration=i.readUnsignedShort(),points=i.readUnsignedByte();
            if(points<1 || points>MAX_POINTS)throw new IOException("Invalid path size");
            float[] xy=new float[points*2];for(int j=0;j<xy.length;j++)xy[j]=i.readFloat();list.add(new Stroke(start,duration,xy));
        }
        if(i.available()!=0)throw new IOException("Trailing gesture data");
        TouchGesture g=new TouchGesture(w,h,list);g.validate();return g;
    }
    private void validate() throws IOException {
        if(width<1 || height<1 || width>16384 || height>16384 || strokes.isEmpty() || strokes.size()>MAX_FINGERS)throw new IOException("Invalid gesture geometry");
        for(Stroke s:strokes){
            if(s.start<0 || s.duration<1 || s.start+s.duration>MAX_MS || s.points.length<2 || s.points.length>MAX_POINTS*2 || s.points.length%2!=0)throw new IOException("Invalid gesture timing/path");
            for(float f:s.points)if(!Float.isFinite(f) || f<0 || f>1)throw new IOException("Invalid gesture coordinate");
        }
    }
    public static TouchGesture zoom(int w,int h,boolean in) {
        float a=in?.12f:.28f,b=in?.28f:.12f;
        return new TouchGesture(w,h,Arrays.asList(new Stroke(0,350,.5f-a,.5f,.5f-b,.5f),new Stroke(0,350,.5f+a,.5f,.5f+b,.5f)));
    }
    public static TouchGesture scroll(int w,int h,float x,float y,float dx,float dy) {
        if(!Float.isFinite(dx)||!Float.isFinite(dy))throw new IllegalArgumentException("Invalid scroll");
        x=Math.max(.25f,Math.min(.75f,x));y=Math.max(.25f,Math.min(.75f,y));
        float ex=Math.max(.05f,Math.min(.95f,x+dx)),ey=Math.max(.05f,Math.min(.95f,y+dy));
        return new TouchGesture(w,h,Collections.singletonList(new Stroke(0,230,x,y,ex,ey)));
    }
}
