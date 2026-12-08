package dev.questlink.quest;

import android.content.Context;
import android.graphics.*;
import android.os.SystemClock;
import android.view.*;
import dev.questlink.core.*;
import java.util.*;
import java.util.function.Consumer;

/** Collects pointer paths then replays the completed gesture through Android accessibility. */
public final class RemoteScreen extends View {
    private Bitmap bitmap;
    private int sourceW,sourceH,gestureW,gestureH;
    private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG|Paint.FILTER_BITMAP_FLAG);
    private Viewport viewport=new Viewport(0,0,0,0);
    private final Consumer<TouchGesture> gestures;
    private final LinkedHashMap<Integer,Stroke> strokes=new LinkedHashMap<>();
    private long downTime,lastScroll;
    private boolean collecting,twoFinger;
    private static final class Stroke {int pointerId,start,end;boolean ended;final ArrayList<float[]> points=new ArrayList<>();}
    public RemoteScreen(Context context,Consumer<TouchGesture> gestures){super(context);this.gestures=gestures;setContentDescription("Phone screen. Tap, drag, pinch, or scroll.");setFocusable(true);setFocusableInTouchMode(true);}
    public void frame(Bitmap image,int width,int height){if(sourceW!=width || sourceH!=height)cancel();Bitmap old=bitmap;bitmap=image;sourceW=width;sourceH=height;if(old!=null)old.recycle();invalidate();}
    public void clear(){if(bitmap!=null)bitmap.recycle();bitmap=null;cancel();invalidate();}
    public void twoFinger(boolean value){twoFinger=value;cancel();}
    private void cancel(){collecting=false;strokes.clear();}
    @Override protected void onDraw(Canvas canvas){
        canvas.drawColor(0xff080d15);
        if(bitmap==null){
            paint.setColor(0xff223347);paint.setStyle(Paint.Style.STROKE);paint.setStrokeWidth(3);float cx=getWidth()/2f,cy=getHeight()/2f;
            canvas.drawRoundRect(cx-42,cy-84,cx+42,cy+54,14,14,paint);paint.setStyle(Paint.Style.FILL);paint.setColor(0xff5be5cb);canvas.drawCircle(cx,cy+40,4,paint);
            paint.setColor(0xffb3bfd0);paint.setTextSize(18*getResources().getDisplayMetrics().scaledDensity);paint.setTextAlign(Paint.Align.CENTER);canvas.drawText("Your phone will appear here",cx,cy+100,paint);return;
        }
        viewport=new Viewport(getWidth(),getHeight(),bitmap.getWidth(),bitmap.getHeight());canvas.drawBitmap(bitmap,null,new RectF(viewport.left,viewport.top,viewport.left+viewport.width,viewport.top+viewport.height),paint);
    }
    private int elapsed(MotionEvent e){return (int)Math.min(TouchGesture.MAX_MS-1,Math.max(0,e.getEventTime()-downTime));}
    private Stroke active(int pointerId){for(Stroke s:strokes.values())if(s.pointerId==pointerId && !s.ended)return s;return null;}
    private void sample(MotionEvent e){
        for(int i=0;i<e.getPointerCount();i++){Stroke s=active(e.getPointerId(i));if(s==null)continue;
            float[] p={viewport.x(e.getX(i)),viewport.y(e.getY(i))};
            if(s.points.size()>1){float[] last=s.points.get(s.points.size()-1);if(Math.abs(last[0]-p[0])+Math.abs(last[1]-p[1])<.002f)continue;}
            if(s.points.size()>=TouchGesture.MAX_POINTS){for(int n=s.points.size()-2;n>0;n-=2)s.points.remove(n);}s.points.add(p);
        }
    }
    @Override public boolean onTouchEvent(MotionEvent e){
        if(bitmap==null)return false;int action=e.getActionMasked(),index=e.getActionIndex();
        if(action==MotionEvent.ACTION_DOWN){cancel();if(!viewport.contains(e.getX(),e.getY()))return false;requestFocus();collecting=true;gestureW=sourceW;gestureH=sourceH;downTime=e.getEventTime();}
        if(!collecting)return true;
        if(action==MotionEvent.ACTION_CANCEL || e.getEventTime()-downTime>TouchGesture.MAX_MS){cancel();return true;}
        if(action==MotionEvent.ACTION_DOWN || action==MotionEvent.ACTION_POINTER_DOWN){
            if(strokes.size()>=TouchGesture.MAX_FINGERS || !viewport.contains(e.getX(index),e.getY(index))){cancel();return true;}
            Stroke s=new Stroke();s.pointerId=e.getPointerId(index);s.start=elapsed(e);strokes.put(strokes.size(),s);
        }
        sample(e);
        if(action==MotionEvent.ACTION_POINTER_UP || action==MotionEvent.ACTION_UP){Stroke s=active(e.getPointerId(index));if(s!=null){s.end=Math.max(s.start+1,elapsed(e));s.ended=true;}}
        if(action==MotionEvent.ACTION_UP){
            if(gestureW==sourceW && gestureH==sourceH){
                ArrayList<TouchGesture.Stroke> paths=new ArrayList<>();
                for(Stroke s:strokes.values()){float[] xy=new float[s.points.size()*2];for(int n=0;n<s.points.size();n++){xy[n*2]=s.points.get(n)[0];xy[n*2+1]=s.points.get(n)[1];}int duration=Math.min(TouchGesture.MAX_MS-s.start,Math.max(60,s.end-s.start));paths.add(new TouchGesture.Stroke(s.start,duration,xy));}
                if(twoFinger && paths.size()==1){TouchGesture.Stroke s=paths.remove(0);float[] left=s.points.clone(),right=s.points.clone();for(int n=0;n<left.length;n+=2){float x=Math.max(.1f,Math.min(.9f,left[n]));left[n]=x-.08f;right[n]=x+.08f;}paths.add(new TouchGesture.Stroke(s.start,s.duration,left));paths.add(new TouchGesture.Stroke(s.start,s.duration,right));}
                gestures.accept(new TouchGesture(sourceW,sourceH,paths));performClick();
            }cancel();
        }return true;
    }
    public void zoom(boolean in){if(bitmap!=null)gestures.accept(TouchGesture.zoom(sourceW,sourceH,in));}
    public void scroll(float dx,float dy){scrollAt(.5f,.5f,dx,dy);}
    private void scrollAt(float x,float y,float dx,float dy){if(bitmap!=null)gestures.accept(TouchGesture.scroll(sourceW,sourceH,x,y,dx,dy));}
    @Override public boolean onGenericMotionEvent(MotionEvent e){
        if(bitmap==null)return super.onGenericMotionEvent(e);
        if(e.getActionMasked()==MotionEvent.ACTION_SCROLL){float x=viewport.contains(e.getX(),e.getY())?viewport.x(e.getX()):.5f,y=viewport.contains(e.getX(),e.getY())?viewport.y(e.getY()):.6f;
            // Android horizontal wheel + means reveal content on the right: drag left.
            float dx=-e.getAxisValue(MotionEvent.AXIS_HSCROLL)*.25f,dy=e.getAxisValue(MotionEvent.AXIS_VSCROLL)*.25f;
            if(dx!=0 || dy!=0)scrollAt(x,y,Math.max(-.45f,Math.min(.45f,dx)),Math.max(-.45f,Math.min(.45f,dy)));return true;}
        if(e.isFromSource(InputDevice.SOURCE_JOYSTICK)){float axis=e.getAxisValue(MotionEvent.AXIS_Y);long now=SystemClock.uptimeMillis();if(Math.abs(axis)>.25f && now-lastScroll>300){lastScroll=now;scroll(0,-Math.signum(axis)*.3f);}return true;}return super.onGenericMotionEvent(e);
    }
    @Override public boolean onKeyDown(int keyCode,KeyEvent e){if(bitmap!=null && (keyCode==KeyEvent.KEYCODE_DPAD_DOWN || keyCode==KeyEvent.KEYCODE_DPAD_UP)){if(e.getRepeatCount()%4==0)scroll(0,keyCode==KeyEvent.KEYCODE_DPAD_DOWN?-.35f:.35f);return true;}return super.onKeyDown(keyCode,e);}
    @Override public boolean performClick(){super.performClick();return true;}
}
