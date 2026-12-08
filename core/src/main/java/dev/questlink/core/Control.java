package dev.questlink.core;

import java.io.*;

/** Strict input envelope; coordinates refer to the full captured display, never the panel. */
public final class Control {
    public static final int GESTURE=1, BACK=2, HOME=3, RECENTS=4, TEXT=5;
    public final int action, width, height, duration;
    public final float x1,y1,x2,y2;
    public final String text;
    public Control(int action, int width, int height, float x1, float y1, float x2, float y2, int duration, String text) {
        this.action=action; this.width=width; this.height=height; this.x1=x1; this.y1=y1; this.x2=x2; this.y2=y2; this.duration=duration; this.text=text;
    }
    public static Control button(int action) { return new Control(action,0,0,0,0,0,0,0,""); }
    public byte[] encode() throws IOException {
        validate(); ByteArrayOutputStream bytes = new ByteArrayOutputStream(); DataOutputStream o = new DataOutputStream(bytes);
        o.writeByte(action); o.writeInt(width); o.writeInt(height); o.writeFloat(x1); o.writeFloat(y1); o.writeFloat(x2); o.writeFloat(y2); o.writeInt(duration); o.writeUTF(text);
        return bytes.toByteArray();
    }
    public static Control decode(byte[] bytes) throws IOException {
        if (bytes.length > 8192) throw new IOException("Command too large");
        DataInputStream i = new DataInputStream(new ByteArrayInputStream(bytes));
        Control c = new Control(i.readUnsignedByte(),i.readInt(),i.readInt(),i.readFloat(),i.readFloat(),i.readFloat(),i.readFloat(),i.readInt(),i.readUTF());
        if (i.available()!=0) throw new IOException("Trailing command bytes");
        c.validate(); return c;
    }
    private void validate() throws IOException {
        if (action<GESTURE || action>TEXT || text==null || text.length()>2000) throw new IOException("Invalid command");
        if (action==GESTURE && (width<1 || height<1 || width>16384 || height>16384 || duration<1 || duration>2000 || !unit(x1) || !unit(y1) || !unit(x2) || !unit(y2))) throw new IOException("Invalid gesture");
    }
    private static boolean unit(float f) { return !Float.isNaN(f) && f>=0 && f<=1; }
}
