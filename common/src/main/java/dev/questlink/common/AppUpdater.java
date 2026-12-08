package dev.questlink.common;

import android.app.*;
import android.content.*;
import android.content.pm.*;
import android.net.Uri;
import android.os.*;
import android.provider.Settings;
import dev.questlink.core.ReleaseVersion;
import org.json.*;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;

/** Public GitHub downloads, pinned to this app's installed signing certificate and package name. */
public final class AppUpdater implements AutoCloseable {
    private static final String API="https://api.github.com/repos/Dyno3862/questlink/releases?per_page=20";
    private static final int MAX_APK=100*1024*1024;
    private final Activity activity;private final String assetName;private final Handler main=new Handler(Looper.getMainLooper());
    private final ExecutorService worker=Executors.newSingleThreadExecutor();private final AtomicBoolean cancelled=new AtomicBoolean();
    private volatile boolean busy,closed;private boolean awaitingPermission;private AlertDialog progress;
    public AppUpdater(Activity activity,String assetName){this.activity=activity;this.assetName=assetName;}
    public void check(){
        if(busy){message("An update check or download is already running.");return;}busy=true;cancelled.set(false);
        progress=new AlertDialog.Builder(activity).setTitle("Check for updates").setMessage("Checking GitHub releases…").setNegativeButton("Cancel",(d,w)->cancelled.set(true)).setOnCancelListener(d->cancelled.set(true)).show();
        worker.execute(()->{
            try{
                String installed=activity.getPackageManager().getPackageInfo(activity.getPackageName(),0).versionName;ReleaseVersion current=ReleaseVersion.parse(installed),best=current;JSONObject candidate=null;
                JSONArray releases=new JSONArray(new String(read(new URL(API),1024*1024),StandardCharsets.UTF_8));
                for(int i=0;i<releases.length();i++){
                    JSONObject release=releases.getJSONObject(i);if(release.optBoolean("draft"))continue;ReleaseVersion version;try{version=ReleaseVersion.parse(release.getString("tag_name"));}catch(IllegalArgumentException e){continue;}
                    if(version.compareTo(best)<=0)continue;JSONArray assets=release.getJSONArray("assets");
                    for(int n=0;n<assets.length();n++){JSONObject asset=assets.getJSONObject(n);if(assetName.equals(asset.optString("name")) && "uploaded".equals(asset.optString("state"))){candidate=new JSONObject(asset.toString()).put("version",release.getString("tag_name")).put("development",release.optBoolean("prerelease"));best=version;break;}}
                }
                JSONObject update=candidate;main.post(()->{busy=false;dismissProgress();if(!usable() || cancelled.get())return;if(update==null)message("You have the latest available version ("+installed+").");else new AlertDialog.Builder(activity).setTitle("Update to "+update.optString("version"))
                    .setMessage((update.optBoolean("development")?"This is a development release.\n\n":"")+"Download from GitHub and install with Android's confirmation. Installing will close QuestLink. Your saved devices are kept.")
                    .setPositiveButton("Download and install",(d,w)->download(update)).setNegativeButton("Not now",null).show();});
            }catch(Exception e){fail(e);}
        });
    }
    private void download(JSONObject asset){
        busy=true;cancelled.set(false);progress=new AlertDialog.Builder(activity).setTitle("Downloading update").setMessage("Downloading from GitHub…").setNegativeButton("Cancel",(d,w)->cancelled.set(true)).setOnCancelListener(d->cancelled.set(true)).show();
        worker.execute(()->{
            File temporary=new File(activity.getCacheDir(),"updates/download.part");
            try{
                long expected=asset.getLong("size");String digest=asset.optString("digest");String url=asset.getString("browser_download_url");
                if(expected<1 || expected>MAX_APK || !digest.matches("sha256:[0-9a-fA-F]{64}"))throw new IOException("This release does not include a valid download checksum.");
                URL source=new URL(url);if(!source.getHost().equals("github.com") || !source.getPath().startsWith("/Dyno3862/questlink/releases/download/"))throw new IOException("Unexpected update source");
                if(!temporary.getParentFile().isDirectory() && !temporary.getParentFile().mkdirs())throw new IOException("Cannot create update download folder");
                MessageDigest hash=MessageDigest.getInstance("SHA-256");HttpURLConnection connection=open(source);long count=0;
                try(InputStream input=connection.getInputStream();OutputStream output=new FileOutputStream(temporary)){
                    byte[] buffer=new byte[32768];int read;while((read=input.read(buffer))!=-1){if(cancelled.get() || closed)throw new IOException("Update cancelled");count+=read;if(count>expected || count>MAX_APK)throw new IOException("Update download size did not match");output.write(buffer,0,read);hash.update(buffer,0,read);}
                }finally{connection.disconnect();}
                if(count!=expected || !hex(hash.digest()).equalsIgnoreCase(digest.substring(7)))throw new IOException("Update checksum did not match. Nothing was installed.");
                verifyArchive(activity,temporary);
                if(cancelled.get() || closed)throw new IOException("Update cancelled");
                Files.move(temporary.toPath(),apk().toPath(),StandardCopyOption.REPLACE_EXISTING);
                main.post(()->{busy=false;dismissProgress();if(usable() && !cancelled.get())install();});
            }catch(Exception e){temporary.delete();fail(e);}
        });
    }
    public static void verifyArchive(Context context,File file)throws IOException{
        try{
            PackageManager pm=context.getPackageManager();PackageInfo current=pm.getPackageInfo(context.getPackageName(),PackageManager.GET_SIGNING_CERTIFICATES),update=pm.getPackageArchiveInfo(file.getAbsolutePath(),PackageManager.GET_SIGNING_CERTIFICATES);
            if(update==null || !current.packageName.equals(update.packageName) || update.getLongVersionCode()<=current.getLongVersionCode())throw new IOException("This APK is not a newer version of this app.");
            if(current.signingInfo==null || update.signingInfo==null)throw new IOException("Could not verify the update signing certificate.");
            android.content.pm.Signature[] before=current.signingInfo.getApkContentsSigners(),after=update.signingInfo.getApkContentsSigners();Set<String> trusted=new HashSet<>(),received=new HashSet<>();for(android.content.pm.Signature s:before)trusted.add(s.toCharsString());for(android.content.pm.Signature s:after)received.add(s.toCharsString());
            if(!trusted.equals(received))throw new IOException("The update was signed by a different publisher. Nothing was installed.");
        }catch(PackageManager.NameNotFoundException e){throw new IOException("Installed app information is unavailable",e);}
    }
    private void install(){
        try{
            verifyArchive(activity,apk());
            if(!activity.getPackageManager().canRequestPackageInstalls()){
                new AlertDialog.Builder(activity).setTitle("Allow QuestLink updates").setMessage("Allow installs from QuestLink in Android settings, then return here. Android will still ask before installing the update.")
                    .setPositiveButton("Open settings",(d,w)->{try{awaitingPermission=true;activity.startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,Uri.parse("package:"+activity.getPackageName())));}catch(ActivityNotFoundException e){awaitingPermission=false;message("This device does not expose app-install permission settings. Install the APK with your Quest developer tool.");}}).setNegativeButton("Cancel",null).show();return;
            }
            Uri uri=Uri.parse("content://"+activity.getPackageName()+".updates/update.apk");activity.startActivity(new Intent(Intent.ACTION_VIEW).setDataAndType(uri,"application/vnd.android.package-archive").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION));
        }catch(Exception e){message(e.getMessage()==null?"Android could not open the update installer.":e.getMessage());}
    }
    public void onResume(){if(awaitingPermission){awaitingPermission=false;if(activity.getPackageManager().canRequestPackageInstalls())install();else message("Install permission was not granted. You can retry Updates when ready.");}}
    private File apk(){return new File(activity.getCacheDir(),"updates/update.apk");}
    private boolean usable(){return !closed && !activity.isFinishing() && !activity.isDestroyed();}
    private void message(String text){if(usable())new AlertDialog.Builder(activity).setTitle("QuestLink updates").setMessage(text).setPositiveButton("OK",null).show();}
    private void dismissProgress(){if(progress!=null){progress.dismiss();progress=null;}}
    private void fail(Exception error){main.post(()->{busy=false;dismissProgress();if(!cancelled.get())message(error.getMessage()==null?"Could not check GitHub. Check your internet connection and try again.":error.getMessage());});}
    private byte[] read(URL url,int max)throws IOException{HttpURLConnection connection=open(url);try(InputStream input=connection.getInputStream();ByteArrayOutputStream bytes=new ByteArrayOutputStream()){byte[] buffer=new byte[8192];int count;while((count=input.read(buffer))!=-1){if(cancelled.get() || closed)throw new IOException("Update cancelled");if(bytes.size()+count>max)throw new IOException("Release information is too large");bytes.write(buffer,0,count);}return bytes.toByteArray();}finally{connection.disconnect();}}
    private static HttpURLConnection open(URL source)throws IOException{
        URL url=source;
        for(int redirects=0;redirects<5;redirects++){
            String host=url.getHost();if(!url.getProtocol().equals("https") || url.getUserInfo()!=null || !(host.equals("api.github.com") || host.equals("github.com") || host.equals("release-assets.githubusercontent.com") || host.equals("objects.githubusercontent.com")))throw new IOException("Unexpected update download destination");
            HttpURLConnection connection=(HttpURLConnection)url.openConnection();connection.setInstanceFollowRedirects(false);connection.setConnectTimeout(15000);connection.setReadTimeout(25000);connection.setRequestProperty("User-Agent","QuestLink-Updater");
            if(host.equals("api.github.com")){connection.setRequestProperty("Accept","application/vnd.github+json");connection.setRequestProperty("X-GitHub-Api-Version","2022-11-28");}
            int status=connection.getResponseCode();if(status>=300 && status<400){String target=connection.getHeaderField("Location");connection.disconnect();if(target==null)throw new IOException("Invalid GitHub redirect");url=new URL(url,target);continue;}
            if(status!=200){connection.disconnect();throw new IOException(status==403 || status==429?"GitHub request limit reached. Try again later.":"GitHub releases are unavailable right now ("+status+").");}return connection;
        }throw new IOException("Too many update redirects");
    }
    private static String hex(byte[] bytes){StringBuilder result=new StringBuilder();for(byte b:bytes)result.append(String.format(Locale.ROOT,"%02x",b&255));return result.toString();}
    @Override public void close(){closed=true;cancelled.set(true);worker.shutdownNow();dismissProgress();}
}
