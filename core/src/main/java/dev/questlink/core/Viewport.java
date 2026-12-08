package dev.questlink.core;

/** Aspect-fit mapping shared by drawing, hit testing and JVM tests. */
public final class Viewport {
    public final float left, top, width, height;
    public Viewport(int panelW, int panelH, int imageW, int imageH) {
        if (panelW<=0 || panelH<=0 || imageW<=0 || imageH<=0) { left=top=width=height=0; return; }
        float s = Math.min((float)panelW/imageW,(float)panelH/imageH);
        width=imageW*s; height=imageH*s; left=(panelW-width)/2; top=(panelH-height)/2;
    }
    public boolean contains(float x,float y) { return width>0 && height>0 && x>=left && y>=top && x<=left+width && y<=top+height; }
    public float x(float x) { return Math.max(0,Math.min(1,(x-left)/width)); }
    public float y(float y) { return Math.max(0,Math.min(1,(y-top)/height)); }
}
