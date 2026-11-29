package cn.haiyu.powerwallet;

import android.net.LocalServerSocket;
import android.net.LocalSocket;
import android.net.LocalSocketAddress;
import android.content.AttributionSource;
import android.app.ActivityManager;
import android.os.Binder;
import android.os.Bundle;
import android.os.IBinder;
import android.os.Parcel;
import android.os.RemoteException;
import android.os.SystemClock;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.regex.*;

/** Runs as Android's ADB shell identity; never inside the ordinary app process. */
public final class Helper {
    private static final String KEY="double_click_power_key", MARKER="google_pay";
    private static final File STATE=new File("/data/local/tmp/powerwallet-state.properties");
    private EventDrivenGesture gestures;
    private volatile boolean running=true;
    private volatile String last="尚未触发";
    private volatile int launches=0;
    private int appUid;
    private String original, inputPath;
    private Process reader;
    private LocalServerSocket server;
    private Object activityManager;
    private volatile IBinder companionBinder;
    private IBinder.DeathRecipient companionDeath;
    private boolean externalProviderHeld;
    private SystemKeyguard systemKeyguard;
    private final IBinder providerToken=new Binder();
    private final Binder control=new Binder() {
        @Override protected boolean onTransact(int code, Parcel data, Parcel reply, int flags) throws RemoteException {
            if(code!=1 && code!=2) return super.onTransact(code,data,reply,flags);
            int caller=Binder.getCallingUid();
            if(caller!=appUid && caller!=2000) throw new SecurityException("Untrusted caller");
            data.enforceInterface("cn.haiyu.powerwallet.Control");
            try {
                String value=code==2 ? (restore()?"已停用，并恢复原快捷键":"已停用，保留当前新快捷键") : status();
                reply.writeNoException(); reply.writeString(value);
                if(code==2) timer.schedule(() -> shutdown(),100,TimeUnit.MILLISECONDS);
            } catch(Exception e) {reply.writeException(new IllegalStateException(e));}
            return true;
        }
    };
    private final ScheduledThreadPoolExecutor timer=new ScheduledThreadPoolExecutor(1);
    private final ScheduledExecutorService bridgeTimer=Executors.newSingleThreadScheduledExecutor();
    private final java.util.concurrent.atomic.AtomicBoolean bridgeRecoveryPending=new java.util.concurrent.atomic.AtomicBoolean();

    public static void main(String[] args) {
        try { execute(args); }
        catch(Exception failure) {
            System.err.println("ERROR "+failure.getClass().getSimpleName()+": "+failure.getMessage());
            System.exit(1);
        }
    }
    private static void execute(String[] args) throws Exception {
        if(args.length>0 && "--check".equals(args[0])) {
            validatePlatform();
            new SystemKeyguard().read();
            Helper probe=new Helper();
            String input=probe.findPowerDevice();
            Process reader=new ProcessBuilder("/system/bin/getevent","-lt",input).redirectErrorStream(true).start();
            try {Thread.sleep(150);if(!reader.isAlive())throw new IOException("无法读取实体电源键，请检查安全调试权限");}
            finally {reader.destroy();}
            System.out.println("CHECK_OK");return;
        }
        if(args.length>0 && ("--stop".equals(args[0]) || "--status".equals(args[0]) || "--restore".equals(args[0]))) {
            boolean restoring="--restore".equals(args[0]);
            try(LocalSocket s=new LocalSocket()) {
                s.connect(new LocalSocketAddress(MainActivity.SOCKET)); s.setSoTimeout(4000);
                s.getOutputStream().write(("--status".equals(args[0])?"STATUS\n":"STOP\n").getBytes(StandardCharsets.UTF_8));
                String reply=new BufferedReader(new InputStreamReader(s.getInputStream())).readLine();
                if(reply==null) throw new IOException("Helper closed without a response");
                System.out.println(reply);
            } catch(IOException unavailable) {
                if(!restoring) throw unavailable;
                if(!MARKER.equals(setting())) {System.out.println("已停用，保留当前快捷键");return;}
                Properties backup=new Properties();
                try(FileInputStream in=new FileInputStream(STATE)){backup.load(in);}
                String previous=backup.getProperty("original");
                if(previous==null) throw new IOException("No original shortcut backup; no changes made");
                putSetting(previous);
                System.out.println("已停用，并恢复原快捷键");
            }
            return;
        }
        Helper helper=new Helper();
        try { helper.run(); }
        catch(Exception failure) {
            if(helper.original!=null) try{helper.restore();}catch(Exception rollback){System.err.println("RESTORE_ERROR "+rollback);}
            helper.shutdown();
            throw failure;
        }
    }
    private static String command(String... args) throws IOException, InterruptedException {
        Process p=new ProcessBuilder(args).redirectErrorStream(true).start();
        ByteArrayOutputStream out=new ByteArrayOutputStream(); byte[] b=new byte[4096]; int n;
        while((n=p.getInputStream().read(b))!=-1) out.write(b,0,n);
        int code=p.waitFor(); String value=out.toString("UTF-8").trim();
        if(code!=0) throw new IOException("Command failed: "+args[0]+" "+value);
        return value;
    }
    private static String setting() throws Exception {return command("/system/bin/settings","--user","0","get","system",KEY);}
    private static void putSetting(String value) throws Exception {
        if("null".equals(value)) command("/system/bin/settings","--user","0","delete","system",KEY);
        else command("/system/bin/settings","--user","0","put","system",KEY,value);
        if(!value.equals(setting())) throw new IOException("Shortcut setting did not persist");
    }
    private static void validatePlatform() throws Exception {
        if(android.os.Process.myUid()!=2000)throw new SecurityException("ADB activation required");
        if(command("/system/bin/getprop","ro.miui.ui.version.name").isEmpty() &&
           command("/system/bin/getprop","ro.mi.os.version.name").isEmpty())
            throw new IOException("需要小米、Redmi 或 POCO 的 MIUI / HyperOS 系统");
        if(!"1".equals(command("/system/bin/getprop","persist.security.adbinput")))
            throw new IOException("请开启开发者选项中的“USB 调试（安全设置）”，并完成全部确认");
    }
    private void run() throws Exception {
        validatePlatform();
        server=new LocalServerSocket(MainActivity.SOCKET); // Exclusive instance before any changes.
        String packages=command("/system/bin/cmd","package","list","packages","-U", "cn.haiyu.powerwallet");
        Matcher uid=Pattern.compile("package:cn\\.haiyu\\.powerwallet uid:(\\d+)").matcher(packages);
        if(!uid.find()) throw new IOException("Install the companion app first");
        appUid=Integer.parseInt(uid.group(1));
        systemKeyguard=new SystemKeyguard();
        systemKeyguard.read(); // Validate the actual Binder API before changing any shortcut.
        activityManager=Class.forName("android.app.ActivityManager").getMethod("getService").invoke(null);
        inputPath=findPowerDevice();
        Properties props=new Properties();
        if(STATE.exists()) try(FileInputStream in=new FileInputStream(STATE)){props.load(in);}
        original=props.getProperty("original");
        if(original==null || !MARKER.equals(setting())) original=setting();
        props.setProperty("original",original); props.setProperty("device",inputPath);
        try(FileOutputStream out=new FileOutputStream(STATE)){props.store(out,"PowerWallet reversible shortcut backup");}
        STATE.setReadable(false,false); STATE.setReadable(true,true); STATE.setWritable(false,false); STATE.setWritable(true,true);
        reader=new ProcessBuilder("/system/bin/getevent","-lt",inputPath).redirectErrorStream(true).start();
        Thread.sleep(100);
        if(!reader.isAlive()) throw new IOException("Power-key input is unavailable");
        putSetting(MARKER); // This exact ROM implements this action as a no-op, consuming the original wallet shortcut.
        try{bindProvider();}
        catch(Exception unavailable){System.out.println("BRIDGE_DEFERRED "+unavailable);scheduleBridgeRecovery(1000);}
        new Thread(() -> socketLoop(),"wallet-control").start();
        timer.setRemoveOnCancelPolicy(true);
        gestures=new EventDrivenGesture(SystemClock::uptimeMillis,(task,delay) -> {
            ScheduledFuture<?> future=timer.schedule(task,delay,TimeUnit.MILLISECONDS);
            return () -> future.cancel(false);
        },() -> {if(running)launch();});
        System.out.println("READY uid="+appUid+" input="+inputPath+" original="+original);
        Pattern event=Pattern.compile("\\[\\s*([0-9]+\\.[0-9]+)\\]\\s+(?:/dev/input/event\\d+:\\s+)?EV_KEY\\s+KEY_POWER\\s+(DOWN|UP)");
        try(BufferedReader in=new BufferedReader(new InputStreamReader(reader.getInputStream()))) {
            String line;
            while(running && (line=in.readLine())!=null) {
                Matcher m=event.matcher(line);
                if(m.find()) gestures.event("DOWN".equals(m.group(2)),Math.round(Double.parseDouble(m.group(1))*1000));
            }
        } finally {
            if(running) restore();
            shutdown();
        }
    }
    private synchronized void bindProvider() throws Exception {
        if(!running)return;
        releaseProvider();
        Class<?> amClass=Class.forName("android.app.IActivityManager");
        Object holder=amClass.getMethod("getContentProviderExternal",String.class,int.class,IBinder.class,String.class)
            .invoke(activityManager,"cn.haiyu.powerwallet.bridge",0,providerToken,"PowerWallet");
        if(holder==null) throw new IOException("Companion provider is unavailable");
        externalProviderHeld=true;
        Object provider=holder.getClass().getField("provider").get(holder);
        Bundle args=new Bundle(); args.putBinder("helper",control);
        AttributionSource attribution=new AttributionSource.Builder(2000).setPackageName("com.android.shell").build();
        Class<?> cp=Class.forName("android.content.IContentProvider");
        Object result=cp.getMethod("call",AttributionSource.class,String.class,String.class,String.class,Bundle.class)
            .invoke(provider,attribution,"cn.haiyu.powerwallet.bridge","bind",null,args);
        if(!(result instanceof Bundle) || !((Bundle)result).getBoolean("ok")) throw new IOException("Companion rejected the connection");
        IBinder providerBinder=(IBinder)cp.getMethod("asBinder").invoke(provider);
        companionBinder=providerBinder;
        companionDeath=() -> {
            synchronized(Helper.this){if(companionBinder!=providerBinder)return;companionBinder=null;}
            System.out.println("BRIDGE_LOST shortcut remains independent");
            scheduleBridgeRecovery(1000);
        };
        providerBinder.linkToDeath(companionDeath,0);
        if(!providerBinder.isBinderAlive())throw new IOException("Companion process exited during connection");
        System.out.println("BRIDGE_READY");
    }
    private void scheduleBridgeRecovery(long delay) {
        if(!running || !bridgeRecoveryPending.compareAndSet(false,true))return;
        try{bridgeTimer.schedule(() -> {
            bridgeRecoveryPending.set(false);
            if(!running || (companionBinder!=null && companionBinder.isBinderAlive()))return;
            try {
                // Do not keep restarting an app that Android intentionally reclaimed.
                // Reconnect after the user opens it again; the power shortcut works meanwhile.
                if(companionProcessRunning())bindProvider();
            }catch(Exception failed){System.out.println("BRIDGE_RETRY "+failed);}
            if(running && (companionBinder==null || !companionBinder.isBinderAlive()))scheduleBridgeRecovery(5000);
        },delay,TimeUnit.MILLISECONDS);}catch(RejectedExecutionException stopped){bridgeRecoveryPending.set(false);}
    }
    private boolean companionProcessRunning() throws Exception {
        Object value=Class.forName("android.app.IActivityManager").getMethod("getRunningAppProcesses").invoke(activityManager);
        if(!(value instanceof java.util.List))return false;
        for(Object item:(java.util.List<?>)value) {
            ActivityManager.RunningAppProcessInfo process=(ActivityManager.RunningAppProcessInfo)item;
            if(process.uid==appUid && "cn.haiyu.powerwallet".equals(process.processName))return true;
        }
        return false;
    }
    private synchronized void releaseProvider() {
        IBinder binder=companionBinder;companionBinder=null;
        if(binder!=null && companionDeath!=null)try{binder.unlinkToDeath(companionDeath,0);}catch(Exception ignored){}
        companionDeath=null;
        if(externalProviderHeld) {
            try{Class.forName("android.app.IActivityManager").getMethod("removeContentProviderExternal",String.class,IBinder.class).invoke(activityManager,"cn.haiyu.powerwallet.bridge",providerToken);}catch(Exception ignored){}
            externalProviderHeld=false;
        }
    }
    private String status() throws Exception {
        boolean healthy=reader!=null && reader.isAlive();
        try{systemKeyguard.read();}catch(Exception failed){healthy=false;}
        String state=!MARKER.equals(setting())?"快捷键已改变 · 请重新激活":!healthy?"助手异常 · 请重新激活":"已激活 · 数据线可拔出";
        return state+"|已触发 "+launches+" 次 · "+last;
    }
    private String findPowerDevice() throws Exception {
        String desc=command("/system/bin/getevent","-lp");
        Matcher devices=Pattern.compile("add device \\d+: (/dev/input/event\\d+)(.*?)(?=add device|\\z)",Pattern.DOTALL).matcher(desc);
        String fallback=null;
        while(devices.find()) {
            String details=devices.group(2);
            if(details.contains("KEY_POWER")) {
                if(details.contains("\"pmic_pwrkey\"")) return devices.group(1);
                if(!details.contains("bark") && !details.contains("goodix")) fallback=devices.group(1);
            }
        }
        if(fallback!=null) return fallback;
        throw new IOException("No physical power key found");
    }
    private void launch() {
        try {
            if(!MARKER.equals(setting())) {last="快捷键已被系统或用户更改，请重新激活"; return;}
            command("/system/bin/input","keyevent","KEYCODE_WAKEUP");
            Bundle before=keyguardState();
            boolean repaired=dismissAuthenticatedKeyguard(before);
            startWallet();
            // Facial recognition can finish after the second press or while Wallet starts.
            // Retry only while Keyguard is still showing and authentication is done.
            for(int attempt=0;attempt<4;attempt++) {
                Thread.sleep(180);
                Bundle current=keyguardState();
                if(!current.getBoolean("showing")) break;
                if(dismissAuthenticatedKeyguard(current)) {
                    startWallet(); repaired=true; break;
                }
            }
            launches++; last="已发送钱包启动请求";
            Bundle after=keyguardState();
            System.out.println("LAUNCH "+launches+" before="+stateText(before)+" after="+stateText(after)+" dismiss="+repaired);
        } catch(Exception e) {last="启动失败，请检查钱包及调试授权"; System.out.println("LAUNCH_ERROR "+e);}
    }
    private void startWallet() throws Exception {
        String result=command("/system/bin/am","start","--user","0","-W","-a","com.google.android.apps.wallet.main.QUICKDRAW","-p",MainActivity.WALLET);
        if(result.contains("Error:") || result.contains("Exception")) throw new IOException(result);
    }
    private Bundle keyguardState() throws Exception {
        return systemKeyguard.read();
    }
    private boolean dismissAuthenticatedKeyguard(Bundle state) throws Exception {
        if(!state.getBoolean("showing") || state.getBoolean("deviceLocked")) return false;
        command("/system/bin/wm","dismiss-keyguard");
        for(int i=0;i<10;i++) {
            Thread.sleep(35);
            if(!keyguardState().getBoolean("showing")) return true;
        }
        System.out.println("KEYGUARD_DISMISS_PENDING");
        return false;
    }
    private String stateText(Bundle state) {
        return "showing:"+state.getBoolean("showing")+",locked:"+state.getBoolean("deviceLocked");
    }
    private void socketLoop() {
        while(running) {
            try(LocalSocket socket=server.accept()) {
                socket.setSoTimeout(1500);
                int peer=socket.getPeerCredentials().getUid();
                if(peer!=appUid && peer!=2000) continue;
                String cmd=new BufferedReader(new InputStreamReader(socket.getInputStream())).readLine();
                String reply;
                if("STATUS".equals(cmd)) reply=status();
                else if("STOP".equals(cmd)) reply=restore() ? "已停用，并恢复原快捷键" : "已停用，保留当前新快捷键";
                else reply="Unsupported request";
                socket.getOutputStream().write((reply+"\n").getBytes(StandardCharsets.UTF_8));
                socket.getOutputStream().flush();
                if("STOP".equals(cmd)) {shutdown(); return;}
            } catch(Exception e) {if(running) System.out.println("CONTROL_ERROR "+e);}
        }
    }
    private synchronized boolean restore() throws Exception {
        if(!MARKER.equals(setting())) return false;
        putSetting(original); return true;
    }
    private void shutdown() {
        running=false;if(gestures!=null)gestures.close();timer.shutdownNow();bridgeTimer.shutdownNow();
        if(reader!=null) reader.destroy();
        try{server.close();}catch(Exception ignored){}
        releaseProvider();
    }
}
