package dev.questlink.fixture;
import android.app.Activity;
import android.os.Bundle;
import android.view.*;
import android.widget.*;

public final class GestureActivity extends Activity {
    private int maximum,gestures;private float startSpan,endSpan,startY,endY;
    @Override public void onCreate(Bundle state){super.onCreate(state);LinearLayout root=new LinearLayout(this);root.setOrientation(1);TextView result=new TextView(this);result.setTextSize(22);result.setText("Pointers: 0; gestures: 0");root.addView(result);View surface=new View(this);surface.setBackgroundColor(0xff45b6a4);surface.setContentDescription("Multi-touch test surface");root.addView(surface,new LinearLayout.LayoutParams(-1,0,1));setContentView(root);
        surface.setOnTouchListener((v,e)->{if(e.getActionMasked()==MotionEvent.ACTION_DOWN){maximum=1;startSpan=endSpan=0;startY=endY=e.getY();}maximum=Math.max(maximum,e.getPointerCount());endY=e.getY();if(e.getPointerCount()>=2){float span=(float)Math.hypot(e.getX(1)-e.getX(0),e.getY(1)-e.getY(0));if(startSpan==0)startSpan=span;endSpan=span;}if(e.getActionMasked()==MotionEvent.ACTION_UP){gestures++;result.setText("Pointers: "+maximum+"; gestures: "+gestures+"; zoom: "+(startSpan==0?"none":endSpan>startSpan+5?"in":endSpan<startSpan-5?"out":"steady")+"; vertical: "+Math.round(endY-startY));v.performClick();}return true;});
    }
}
