package dev.questlink.phone;

import android.accessibilityservice.*;
import android.graphics.Path;
import android.os.Bundle;
import android.view.accessibility.*;
import dev.questlink.core.Control;
import java.util.function.Consumer;
import java.util.function.BooleanSupplier;
import java.util.ArrayDeque;
import dev.questlink.core.TouchGesture;

public final class RemoteControlService extends AccessibilityService {
    private static volatile RemoteControlService instance;
    private final ArrayDeque<Runnable> gestures=new ArrayDeque<>();
    private boolean gestureBusy;
    public static boolean available() { return instance!=null; }
    @Override protected void onServiceConnected() { instance=this; }
    @Override public void onDestroy() { gestures.clear();if(instance==this) instance=null; super.onDestroy(); }
    @Override public void onAccessibilityEvent(AccessibilityEvent event) { }
    @Override public void onInterrupt() { }
    public static void gesture(TouchGesture gesture,int width,int height,BooleanSupplier authorized,Consumer<String> report){
        RemoteControlService s=instance;
        if(s==null){report.accept("View-only: enable QuestLink in phone Accessibility settings.");return;}
        if(!authorized.getAsBoolean() || !ShareService.running)return;
        if(gesture.width!=width || gesture.height!=height){report.accept("Screen rotated. Try again on the new frame.");return;}
        if(s.gestures.size()>=6){report.accept("Input is busy. Try again shortly.");return;}
        long received=android.os.SystemClock.uptimeMillis();
        s.gestures.offer(()->{
            if(!authorized.getAsBoolean() || !ShareService.running || android.os.SystemClock.uptimeMillis()-received>2000){s.nextGesture();return;}
            android.util.DisplayMetrics metrics=new android.util.DisplayMetrics();s.getSystemService(android.view.WindowManager.class).getDefaultDisplay().getRealMetrics(metrics);
            if(gesture.width!=metrics.widthPixels || gesture.height!=metrics.heightPixels){s.nextGesture();return;}
            GestureDescription.Builder builder=new GestureDescription.Builder();
            for(TouchGesture.Stroke stroke:gesture.strokes){
                Path p=new Path();p.moveTo(stroke.points[0]*(width-1),stroke.points[1]*(height-1));
                for(int i=2;i<stroke.points.length;i+=2)p.lineTo(stroke.points[i]*(width-1),stroke.points[i+1]*(height-1));
                builder.addStroke(new GestureDescription.StrokeDescription(p,stroke.start,stroke.duration));
            }
            boolean accepted=s.dispatchGesture(builder.build(),new GestureResultCallback(){
                @Override public void onCompleted(GestureDescription g){s.nextGesture();}
                @Override public void onCancelled(GestureDescription g){s.nextGesture();}
            },null);
            if(!accepted){report.accept("Android could not perform the gesture.");s.nextGesture();}
        });
        if(!s.gestureBusy)s.nextGesture();
    }
    private void nextGesture(){Runnable next=gestures.poll();gestureBusy=next!=null;if(next!=null)next.run();}
    public static void execute(Control c, int width, int height, Consumer<String> result) {
        RemoteControlService s=instance;
        if(s==null) { result.accept("View-only: enable QuestLink in phone Accessibility settings."); return; }
        if(!ShareService.running) { result.accept("Sharing has stopped."); return; }
        if(c.action==Control.GESTURE) {
            if(c.width!=width || c.height!=height) { result.accept("Screen rotated. Try again on the new frame."); return; }
            Path path=new Path(); path.moveTo(c.x1*(width-1),c.y1*(height-1));
            if(c.x1!=c.x2 || c.y1!=c.y2) path.lineTo(c.x2*(width-1),c.y2*(height-1));
            boolean ok=s.dispatchGesture(new GestureDescription.Builder().addStroke(new GestureDescription.StrokeDescription(path,0,c.duration)).build(),new GestureResultCallback(){
                @Override public void onCancelled(GestureDescription g) { result.accept("Gesture cancelled by Android. Try again."); }
            },null);
            if(!ok) result.accept("Android could not perform the gesture.");
        } else if(c.action==Control.TEXT) {
            AccessibilityNodeInfo root=s.getRootInActiveWindow();
            if(root==null) { result.accept("Tap a text field on the phone first."); return; }
            AccessibilityNodeInfo node=root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT);
            try {
                if(node==null || !node.isEditable() || node.isPassword()) { result.accept("Select an editable, non-password field first."); return; }
                Bundle args=new Bundle(); args.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE,c.text);
                result.accept(node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT,args)?"Text sent.":"This app does not allow remote text entry.");
            } finally { if(node!=null) node.recycle(); root.recycle(); }
        } else {
            s.gestures.clear();
            int action=c.action==Control.BACK?GLOBAL_ACTION_BACK:c.action==Control.HOME?GLOBAL_ACTION_HOME:GLOBAL_ACTION_RECENTS;
            if(!s.performGlobalAction(action)) result.accept("Android could not perform navigation.");
        }
    }
}
