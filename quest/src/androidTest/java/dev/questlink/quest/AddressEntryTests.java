package dev.questlink.quest;

import android.app.*;
import android.content.Intent;
import android.os.Bundle;
import android.text.InputType;
import android.text.Selection;
import android.view.*;
import android.view.inputmethod.*;
import android.widget.EditText;

/** Regression for headset IMEs that omit punctuation on phone-dialing keypads. */
public final class AddressEntryTests extends Instrumentation {
    @Override public void onCreate(Bundle arguments){super.onCreate(arguments);start();}
    @Override public void onStart(){
        Bundle result=new Bundle();Activity activity=null;int code=Activity.RESULT_CANCELED;
        try{
            activity=startActivitySync(new Intent(getTargetContext(),MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            Activity target=activity;Throwable[] failure={null};
            runOnMainSync(()->{try{checkEntry(target);}catch(Throwable e){failure[0]=e;}});
            if(failure[0]!=null)throw new AssertionError(failure[0]);
            result.putString("stream","PASS: text keyboard requested; IPv4 entered through InputConnection and period button; cursor insertion, selection replacement and missing selection handled.\n");
            code=Activity.RESULT_OK;
        }catch(Throwable e){result.putString("stream","FAILED: "+android.util.Log.getStackTraceString(e));}
        finally{if(activity!=null){Activity target=activity;runOnMainSync(target::finish);}finish(code,result);}
    }
    private void checkEntry(Activity activity){
        View root=activity.getWindow().getDecorView();
        EditText address=(EditText)find(root,"Phone Wi-Fi address (e.g. 192.168.1.25)");
        View dot=find(root,"Insert period in phone address");
        check(address!=null && dot!=null && dot.isShown(),"Address or period button missing");
        address.requestFocus();address.setText("");
        EditorInfo editor=new EditorInfo();InputConnection input=address.onCreateInputConnection(editor);
        check(input!=null && (editor.inputType&InputType.TYPE_MASK_CLASS)==InputType.TYPE_CLASS_TEXT,"Dialing keypad still requested");
        check((editor.inputType&InputType.TYPE_MASK_VARIATION)==InputType.TYPE_TEXT_VARIATION_URI,"Address keyboard variation missing");
        String[] octets={"192","168","1","25"};
        for(int i=0;i<octets.length;i++){check(input.commitText(octets[i],1),"IME text commit failed");if(i<3)check(dot.performClick(),"Period action unavailable");}
        check(address.getText().toString().equals("192.168.1.25"),"Could not enter all three IPv4 periods");
        address.setText("192168.1.25");address.setSelection(3);dot.performClick();check(address.getText().toString().equals("192.168.1.25") && address.getSelectionStart()==4,"Period inserted at wrong cursor position");
        address.setText("192X168.1.25");address.setSelection(3,4);dot.performClick();check(address.getText().toString().equals("192.168.1.25"),"Selected text not replaced");
        address.setText("192.168.1");Selection.removeSelection(address.getText());dot.performClick();check(address.getText().toString().equals("192.168.1."),"No-selection insertion failed");
    }
    private View find(View view,String description){if(description.contentEquals(view.getContentDescription()==null?"":view.getContentDescription()))return view;if(view instanceof ViewGroup){ViewGroup group=(ViewGroup)view;for(int i=0;i<group.getChildCount();i++){View match=find(group.getChildAt(i),description);if(match!=null)return match;}}return null;}
    private void check(boolean value,String message){if(!value)throw new AssertionError(message);}
}
