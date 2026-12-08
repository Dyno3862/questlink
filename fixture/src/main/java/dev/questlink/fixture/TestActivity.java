package dev.questlink.fixture;
import android.app.Activity;
import android.os.Bundle;
import android.text.InputType;
import android.widget.*;
import android.view.WindowManager;

/** Separate emulator-only fixture. Never packaged inside either delivered app. */
public final class TestActivity extends Activity {
    private int taps,holds;
    @Override public void onCreate(Bundle saved) {
        super.onCreate(saved);
        LinearLayout root=new LinearLayout(this); root.setOrientation(1); root.setPadding(20,20,20,20); root.setBackgroundColor(0xffeaf4ff); setContentView(root);
        TextView title=new TextView(this); title.setText("QuestLink developer test surface"); title.setTextSize(24); root.addView(title);
        Button tap=new Button(this); tap.setText("Taps: 0"); tap.setOnClickListener(v->tap.setText("Taps: "+(++taps))); root.addView(tap);
        Button hold=new Button(this); hold.setText("Holds: 0"); hold.setOnLongClickListener(v->{hold.setText("Holds: "+(++holds));return true;}); root.addView(hold);
        EditText edit=new EditText(this); edit.setHint("Test text field"); edit.setSingleLine(true); root.addView(edit);
        Button secure=new Button(this);secure.setText("Enable protected screen");secure.setOnClickListener(v->getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE));root.addView(secure);
        ScrollView scroll=new ScrollView(this); LinearLayout rows=new LinearLayout(this);rows.setOrientation(1);scroll.addView(rows);root.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
        for(int i=1;i<=40;i++){TextView t=new TextView(this);t.setText("Scroll item "+i);t.setTextSize(22);t.setPadding(8,25,8,25);rows.addView(t);}
    }
}
