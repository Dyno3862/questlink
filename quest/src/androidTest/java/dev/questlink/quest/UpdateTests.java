package dev.questlink.quest;
import android.app.*;
import android.os.Bundle;
import dev.questlink.common.AppUpdater;
import java.io.*;
public final class UpdateTests extends Instrumentation {
    private Bundle arguments;
    @Override public void onCreate(Bundle arguments){super.onCreate(arguments);this.arguments=arguments;start();}
    @Override public void onStart(){Bundle result=new Bundle();try{
        File directory=new File(getTargetContext().getFilesDir(),"update-tests");
        AppUpdater.verifyArchive(getTargetContext(),new File(directory,"newer.apk"));
        reject(new File(directory,"wrong-package.apk"));reject(new File(directory,"wrong-signer.apk"));reject(new File(directory,"same-version.apk"));
        File invalid=new File(directory,"invalid.apk");try(FileOutputStream out=new FileOutputStream(invalid)){out.write(new byte[]{1,2,3});}reject(invalid);
        result.putString("stream","PASS: newer signed update accepted; wrong package, different signer, same version and invalid APK rejected.\n");finish(Activity.RESULT_OK,result);
    }catch(Throwable e){result.putString("stream","FAILED: "+android.util.Log.getStackTraceString(e));finish(Activity.RESULT_CANCELED,result);}}
    private void reject(File file)throws Exception{try{AppUpdater.verifyArchive(getTargetContext(),file);throw new AssertionError("Accepted invalid update: "+file.getName());}catch(IOException expected){}}
}
