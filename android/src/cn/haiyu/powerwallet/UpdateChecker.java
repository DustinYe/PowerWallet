package cn.haiyu.powerwallet;

import android.app.*;
import android.content.*;
import android.content.pm.*;
import android.net.Uri;
import android.os.*;
import android.provider.Settings;
import android.widget.Toast;
import org.json.*;
import javax.net.ssl.HttpsURLConnection;
import java.io.*;
import java.lang.ref.WeakReference;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;

/** Foreground-only checks. Downloads require consent and verified hash/package/signature/version. */
public final class UpdateChecker {
    private static final String API="https://api.github.com/repos/DustinYe/PowerWallet/releases/latest";
    private static final Handler UI=new Handler(Looper.getMainLooper());
    private static final AtomicBoolean checking=new AtomicBoolean(),manualResult=new AtomicBoolean(),downloading=new AtomicBoolean();
    private static WeakReference<Activity> foreground=new WeakReference<>(null);
    private static WeakReference<ProgressDialog> checkProgress=new WeakReference<>(null);
    private static WeakReference<AlertDialog> prompt=new WeakReference<>(null);
    private static boolean pendingInstall;
    static void foreground(Activity activity){foreground=new WeakReference<>(activity);}
    static void paused(Activity activity){if(foreground.get()==activity)foreground.clear();}
    private static Activity visible(){Activity a=foreground.get();return a==null || a.isDestroyed() || a.isFinishing()?null:a;}
    static String version(Context context){try{return context.getPackageManager().getPackageInfo(context.getPackageName(),0).versionName;}catch(Exception e){return "未知";}}
    private static final class Release {
        String version,url,digest,notes;long bytes;
    }
    public static void check(Activity activity,boolean manual){
        if(manual)manualResult.set(true);
        if(downloading.get()){if(manual)toast(activity,"正在下载更新，请稍候");return;}
        if(manual){ProgressDialog old=checkProgress.get();if(old==null || !old.isShowing()){
            ProgressDialog dialog=new ProgressDialog(activity);dialog.setMessage(Lang.text(activity,"正在检查 GitHub 正式版…"));dialog.setIndeterminate(true);dialog.setCancelable(true);dialog.show();checkProgress=new WeakReference<>(dialog);
        }}
        if(!checking.compareAndSet(false,true)){if(manual)toast(activity,"正在检查更新，请稍候");return;}
        if(manual)toast(activity,"正在检查 GitHub 正式版…");
        android.util.Log.i("PowerWalletUpdate",manual?"CHECK manual":"CHECK foreground");
        Context context=activity.getApplicationContext();
        new Thread(() -> {
            Release release=null;String error=null;
            try {
                JSONObject json=new JSONObject(fetchJson());
                if(json.optBoolean("draft") || json.optBoolean("prerelease"))throw new IOException("未找到正式版");
                JSONArray assets=json.getJSONArray("assets");
                for(int i=0;i<assets.length();i++){
                    JSONObject asset=assets.getJSONObject(i);String name=asset.optString("name"),v=UpdatePolicy.apkVersion(name);
                    if(v==null || !"uploaded".equals(asset.optString("state")))continue;
                    if(release!=null && UpdatePolicy.compare(v,release.version)<=0)continue;
                    if(!UpdatePolicy.validAsset(asset.optString("browser_download_url"),name))continue;
                    String digest=asset.optString("digest").toLowerCase(Locale.ROOT);long size=asset.optLong("size");
                    if(!UpdatePolicy.validDigest(digest) || size<1 || size>100L*1024*1024)continue;
                    Release next=new Release();next.version=v;next.url=asset.getString("browser_download_url");next.digest=digest.substring(7);next.bytes=size;
                    next.notes=json.optString("body");if(next.notes.length()>6000)next.notes=next.notes.substring(0,6000)+"…";release=next;
                }
                if(release==null)throw new IOException("最新正式版没有可验证的手机 APK，请稍后重试");
                if(UpdatePolicy.compare(release.version,version(context))<=0)release=null;
            }catch(Exception failed){error=friendly(failed);}
            final Release found=release;final String failure=error;
            UI.post(() -> {
                android.util.Log.i("PowerWalletUpdate",failure!=null?"CHECK failed: "+failure:found==null?"CHECK current":"CHECK newer "+found.version);
                ProgressDialog wait=checkProgress.get();if(wait!=null && wait.isShowing())try{wait.dismiss();}catch(Exception ignored){}checkProgress.clear();
                checking.set(false);boolean showResult=manualResult.getAndSet(false);Activity a=visible();android.util.Log.i("PowerWalletUpdate","UI visible="+(a!=null)+" manual="+showResult);if(a==null)return;
                if(failure!=null){if(showResult)message(a,"检查更新失败",failure);return;}
                if(found==null){if(showResult)message(a,"检查更新","当前版本 "+version(a)+"，暂无更高的正式版。");return;}
                AlertDialog old=prompt.get();if(old!=null && old.isShowing())return;
                String notes=found.notes;String english="\n## English\n";int section=notes.indexOf(english);
                if(section>=0)notes="en".equals(Lang.language(a))?notes.substring(section+english.length()).trim():notes.substring(0,section).trim();
                AlertDialog dialog=Lang.dialog(a).setTitle("发现新版本 "+found.version)
                    .setMessage("当前版本 "+version(a)+"\n\n"+notes+"\n\n是否下载并更新？安装仍需你在系统页面确认，原有配对信息会保留。")
                    .setNegativeButton("暂不更新",null).setPositiveButton("下载并更新",(d,w) -> download(a,found)).create();
                prompt=new WeakReference<>(dialog);dialog.show();
            });
        },"wallet-update-check").start();
    }
    private static String fetchJson() throws Exception {
        HttpsURLConnection connection=(HttpsURLConnection)new URL(API).openConnection();
        connection.setConnectTimeout(15000);connection.setReadTimeout(15000);connection.setInstanceFollowRedirects(false);
        connection.setRequestProperty("Accept","application/vnd.github+json");connection.setRequestProperty("User-Agent","PowerWallet-Android");
        try {
            int status=connection.getResponseCode();if(status==403 || status==429)throw new IOException("GitHub 请求过于频繁或访问受限，请稍后重试");
            if(status!=200)throw new IOException("GitHub 返回 HTTP "+status);
            try(InputStream in=connection.getInputStream();ByteArrayOutputStream out=new ByteArrayOutputStream()){
                byte[] b=new byte[8192];int n;while((n=in.read(b))!=-1){if(out.size()+n>1024*1024)throw new IOException("更新信息超出限制");out.write(b,0,n);}return out.toString("UTF-8");
            }
        }finally{connection.disconnect();}
    }
    private static HttpsURLConnection openDownload(String url) throws Exception {
        for(int i=0;i<6;i++){
            if(!UpdatePolicy.trustedDownload(url))throw new IOException("更新下载地址不受信任");
            HttpsURLConnection c=(HttpsURLConnection)new URL(url).openConnection();c.setConnectTimeout(15000);c.setReadTimeout(20000);c.setInstanceFollowRedirects(false);
            c.setRequestProperty("User-Agent","PowerWallet-Android");
            int status;
            try{status=c.getResponseCode();}catch(Exception e){c.disconnect();throw e;}
            if(status==200)return c;
            if(status==301 || status==302 || status==303 || status==307 || status==308){String next=c.getHeaderField("Location");c.disconnect();if(next==null)throw new IOException("下载跳转缺少地址");url=next;continue;}
            c.disconnect();throw new IOException("下载返回 HTTP "+status);
        }throw new IOException("下载跳转次数过多");
    }
    private static void download(Activity activity,Release release){
        if(!downloading.compareAndSet(false,true))return;
        pendingInstall=false;
        AtomicBoolean cancelled=new AtomicBoolean();Context app=activity.getApplicationContext();
        ProgressDialog progress=new ProgressDialog(activity);progress.setTitle(Lang.text(activity,"下载更新 "+release.version));progress.setMessage(Lang.text(activity,"完成后校验文件与签名，再交给系统安装。"));
        progress.setProgressStyle(ProgressDialog.STYLE_HORIZONTAL);progress.setMax(100);progress.setCancelable(false);
        progress.setButton(ProgressDialog.BUTTON_NEGATIVE,Lang.text(activity,"取消"),(d,w) -> cancelled.set(true));progress.show();
        new Thread(() -> {
            File temporary=new File(app.getCacheDir(),"update-download.tmp");String error=null;
            try {
                MessageDigest digest=MessageDigest.getInstance("SHA-256");HttpsURLConnection c=openDownload(release.url);
                try(InputStream in=c.getInputStream();OutputStream out=new FileOutputStream(temporary)){
                    byte[] buffer=new byte[32768];int n,reported=-1;long bytes=0;
                    while((n=in.read(buffer))!=-1){if(cancelled.get())throw new InterruptedIOException("已取消下载");bytes+=n;if(bytes>release.bytes)throw new IOException("更新文件大小不符");
                        digest.update(buffer,0,n);out.write(buffer,0,n);int percent=(int)(bytes*100/release.bytes);
                        if(percent!=reported){reported=percent;UI.post(() -> {if(!activity.isDestroyed())progress.setProgress(percent);});}
                    }if(bytes!=release.bytes)throw new IOException("更新下载未完成");
                }finally{c.disconnect();}
                if(cancelled.get())throw new InterruptedIOException("已取消下载");
                StringBuilder hex=new StringBuilder();for(byte b:digest.digest())hex.append(String.format(Locale.ROOT,"%02x",b&255));
                if(!release.digest.equals(hex.toString()))throw new IOException("更新文件 SHA-256 校验失败，未安装");
                verifyArchive(app,temporary,release.version);
                File target=UpdateApkProvider.file(app);if(target.exists() && !target.delete())throw new IOException("无法替换更新缓存");
                if(!temporary.renameTo(target))throw new IOException("无法保存更新文件");
            }catch(Exception failed){error=friendly(failed);temporary.delete();}
            final String failure=error;UI.post(() -> {
                downloading.set(false);if(!activity.isDestroyed())progress.dismiss();Activity a=visible();
                if(failure!=null){if(a!=null)message(a,"更新未完成",failure);return;}
                pendingInstall=true;if(a!=null)install(a);
            });
        },"wallet-update-download").start();
    }
    private static void verifyArchive(Context context,File apk,String expected) throws Exception {
        PackageManager pm=context.getPackageManager();
        PackageInfo installed=pm.getPackageInfo(context.getPackageName(),PackageManager.GET_SIGNING_CERTIFICATES);
        PackageInfo archive=pm.getPackageArchiveInfo(apk.getPath(),PackageManager.GET_SIGNING_CERTIFICATES);
        if(archive==null || !context.getPackageName().equals(archive.packageName) || !expected.equals(archive.versionName) || archive.getLongVersionCode()<=installed.getLongVersionCode())
            throw new IOException("更新包的应用或版本不符，未安装");
        if(archive.signingInfo==null || installed.signingInfo==null)throw new IOException("无法读取更新签名，未安装");
        Signature[] old=installed.signingInfo.getApkContentsSigners(),next=archive.signingInfo.getApkContentsSigners();
        if(old.length!=next.length)throw new IOException("更新签名不一致，不能覆盖安装");
        for(Signature signer:old){boolean found=false;for(Signature candidate:next)if(signer.equals(candidate))found=true;if(!found)throw new IOException("更新签名不一致，不能覆盖安装");}
    }
    static boolean resumeInstall(Activity activity){if(pendingInstall && activity.getPackageManager().canRequestPackageInstalls()){install(activity);return true;}return false;}
    private static void install(Activity a){
        if(!pendingInstall)return;
        if(!a.getPackageManager().canRequestPackageInstalls()){
            Lang.dialog(a).setTitle("允许安装应用更新")
                .setMessage("更新包已通过校验。请在系统设置中允许“电源键钱包”安装应用，返回后继续由系统确认更新。")
                .setNegativeButton("稍后",(d,w) -> pendingInstall=false)
                .setPositiveButton("打开设置",(d,w) -> {try{a.startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,Uri.parse("package:"+a.getPackageName())));}catch(Exception e){message(a,"安装未完成","请在系统设置中手动允许本应用安装更新。");}}).show();return;
        }
        pendingInstall=false;
        try {Intent install=new Intent(Intent.ACTION_VIEW).setDataAndType(UpdateApkProvider.URI,"application/vnd.android.package-archive").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            install.setClipData(ClipData.newRawUri("PowerWallet update",UpdateApkProvider.URI));a.startActivity(install);}
        catch(Exception e){message(a,"无法打开安装界面",friendly(e));}
    }
    private static String friendly(Exception e){String value=e.getMessage();if(e instanceof java.net.UnknownHostException || e instanceof java.net.SocketTimeoutException)return "无法连接 GitHub，请检查网络后重试。";return value==null?e.getClass().getSimpleName():value;}
    private static void toast(Activity a,String text){Toast.makeText(a,Lang.text(a,text),Toast.LENGTH_SHORT).show();}
    private static void message(Activity a,String title,String text){Lang.dialog(a).setTitle(title).setMessage(text).setPositiveButton("知道了",null).show();}
}
