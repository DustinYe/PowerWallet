package cn.haiyu.powerwallet;

import android.app.*;
import android.content.*;
import android.os.*;
import io.github.muntashirakon.adb.android.AdbMdns;
import java.io.IOException;
import java.net.InetAddress;
import java.util.concurrent.atomic.AtomicBoolean;

/** Short-lived foreground work; stopped after pairing/activation, never an idle daemon. */
public final class WirelessService extends Service {
    static final String PAIR="pair", ACTIVATE="activate", RESTORE="restore", CANCEL="cancel", CODE="pairing_code", REPOST="restore_pair_notification";
    static final String PREFS="wireless";
    private static final String CHANNEL="wireless_activation";
    private final Handler main=new Handler(Looper.getMainLooper());
    private final AtomicBoolean working=new AtomicBoolean();
    private AdbMdns discovery;
    private volatile int pairingPort;
    private volatile boolean stopped;
    private volatile WirelessIdentity adb;
    private Thread worker;
    private boolean pairing;
    private final Runnable expired=() -> finish("操作超时。请检查 Wi-Fi 和无线调试是否开启，然后重试。",false);

    @Override protected void attachBaseContext(android.content.Context base){super.attachBaseContext(Lang.wrap(base));}
    @Override public void onCreate(){
        super.onCreate();
        NotificationChannel channel=new NotificationChannel(CHANNEL,Lang.text(this,"无线配对与激活"),NotificationManager.IMPORTANCE_HIGH);
        channel.setDescription(Lang.text(this,"仅在配对或激活期间运行，用于输入本机配对码及显示结果"));
        getSystemService(NotificationManager.class).createNotificationChannel(channel);
    }
    @Override public IBinder onBind(Intent intent){return null;}
    @Override public int onStartCommand(Intent intent,int flags,int id){
        if(intent==null){stopSelf();return START_NOT_STICKY;}
        if(REPOST.equals(intent.getAction())){
            if(!stopped && pairing)main.postDelayed(() -> {
                if(!stopped && pairing){show(getSharedPreferences(PREFS,0).getString("status","正在准备本机无线调试…"),pairingPort>0 && !working.get());android.util.Log.i("PowerWalletPair","PAIR_NOTIFICATION_REPOSTED");}
            },200);
            else if(!working.get())stopSelf();
            return START_NOT_STICKY;
        }
        if(CANCEL.equals(intent.getAction())){finish("操作已取消，原快捷键未因取消操作被更改。",false);return START_NOT_STICKY;}
        Bundle reply=RemoteInput.getResultsFromIntent(intent);
        CharSequence code=reply==null?null:reply.getCharSequence(CODE);
        if(code!=null){
            if(pairing && pairingPort>0 && working.compareAndSet(false,true)) {
                final String pin=code.toString().trim();
                if(!WirelessProtocol.validPin(pin)){working.set(false);show("配对码应为 6 位数字，请重新输入",true);return START_NOT_STICKY;}
                stopDiscovery();
                startWorker(() -> {
                    show("正在与本机无线调试配对…",false);
                    adb=new WirelessIdentity(this);
                    if(!adb.pair("127.0.0.1",pairingPort,pin))throw new IOException("配对失败，请重新打开配对码窗口");
                    getSharedPreferences(PREFS,0).edit().putBoolean("paired",true).apply();
                    finish("配对成功。请关闭系统配对码窗口，返回电源键钱包，点击红色“无线激活”按钮。",true);
                });
            }
            if(!pairing)stopSelf();
            return START_NOT_STICKY;
        }
        // Repeated taps cannot replace an operation or race two helper deployments.
        if(pairing || working.get())return START_NOT_STICKY;
        String action=intent.getAction();
        if(!PAIR.equals(action) && !ACTIVATE.equals(action) && !RESTORE.equals(action)){stopSelf();return START_NOT_STICKY;}
        getSharedPreferences(PREFS,0).edit().putString("operation",action).apply();
        startForeground(41,notification("正在准备本机无线调试…",false,true));
        main.postDelayed(expired,PAIR.equals(action)?180000:90000);
        if(PAIR.equals(action)){
            pairing=true;
            show("请在无线调试中选择“使用配对码配对设备”，然后在此通知输入配对码",false);
            discovery=new AdbMdns(this,AdbMdns.SERVICE_TYPE_TLS_PAIRING,(host,port) -> {
                if(!stopped && port>0){pairingPort=port;show("已找到本机配对服务，请在通知中输入 6 位配对码",true);}
            });
            discovery.start();
        } else if(working.compareAndSet(false,true)){
            startWorker(() -> {
                show("正在查找本机无线调试，请保持 Wi-Fi 和无线调试开启…",false);
                adb=new WirelessIdentity(this);
                int manualPort=intent.getIntExtra("connect_port",0);
                boolean connected=manualPort>0?adb.connect("127.0.0.1",manualPort):adb.connectTls(this,20000);
                if(!connected)throw new IOException("未连接到本机无线调试，请先配对并开启无线调试");
                if(stopped)throw new InterruptedException();
                String result=RESTORE.equals(action)?WirelessAdb.restore(adb):WirelessAdb.activate(this,adb,text -> {
                    if(stopped)throw new IllegalStateException("操作已取消");show(text,false);
                });
                finish(result,true);
            });
        }
        return START_NOT_STICKY;
    }
    private interface Job {void run() throws Exception;}
    private void startWorker(Job job){
        worker=new Thread(() -> {
            try {job.run();}
            catch(Exception e){
                if(!stopped){String message=e.getMessage();
                    if(e instanceof io.github.muntashirakon.adb.AdbPairingRequiredException || e instanceof io.github.muntashirakon.adb.AdbAuthenticationFailedException)
                        message="配对已失效，请重新进行无线配对。";
                    else if(e instanceof InterruptedException)message="未发现本机无线调试。请开启无线调试；也可使用手动端口激活。";
                    finish("未完成："+(message==null?e.getClass().getSimpleName():message),false);
                }
            } finally {WirelessIdentity identity=adb;if(identity!=null)try{identity.disconnect();}catch(Exception ignored){} }
        },"wallet-wireless");worker.start();
    }
    private Notification notification(String text,boolean input,boolean ongoing){
        Intent home=new Intent(this,WirelessActivity.class);
        Notification.Builder b=new Notification.Builder(this,CHANNEL).setSmallIcon(android.R.drawable.stat_sys_upload)
            .setContentTitle(Lang.text(this,"电源键钱包 · 本机无线调试")).setContentText(Lang.text(this,text)).setStyle(new Notification.BigTextStyle().bigText(Lang.text(this,text)))
            .setContentIntent(PendingIntent.getActivity(this,0,home,PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE))
            .setOngoing(ongoing).setOnlyAlertOnce(true).setAutoCancel(!ongoing).setVisibility(Notification.VISIBILITY_PRIVATE);
        if(input){
            Intent reply=new Intent(this,WirelessService.class).setAction("reply");
            PendingIntent pi=PendingIntent.getService(this,1,reply,PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_MUTABLE);
            RemoteInput remote=new RemoteInput.Builder(CODE).setLabel(Lang.text(this,"输入系统显示的 6 位配对码")).build();
            b.addAction(new Notification.Action.Builder(null,Lang.text(this,"输入配对码"),pi).addRemoteInput(remote).build());
        }
        if(ongoing && pairing && !working.get()){
            PendingIntent cancel=PendingIntent.getService(this,2,new Intent(this,WirelessService.class).setAction(CANCEL),PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE);
            b.addAction(new Notification.Action.Builder(null,Lang.text(this,"取消"),cancel).build());
        }
        if(ongoing && pairing){
            PendingIntent dismissed=PendingIntent.getService(this,3,new Intent(this,WirelessService.class).setAction(REPOST),PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE);
            b.setDeleteIntent(dismissed).setCategory(Notification.CATEGORY_SERVICE);
        }
        Notification result=b.build();if(ongoing && pairing)result.flags|=Notification.FLAG_NO_CLEAR;
        return result;
    }
    private void show(String text,boolean input){
        if(stopped)return;
        getSharedPreferences(PREFS,0).edit().putString("status",text).putBoolean("running",true).apply();
        getSystemService(NotificationManager.class).notify(41,notification(text,input,true));
    }
    private synchronized void finish(String text,boolean success){
        if(stopped)return;stopped=true;
        getSharedPreferences(PREFS,0).edit().putString("status",text).putBoolean("running",false).putBoolean("success",success).apply();
        main.post(() -> {
            stopDiscovery();main.removeCallbacks(expired);
            stopForeground(STOP_FOREGROUND_REMOVE);
            getSystemService(NotificationManager.class).notify(42,notification(text,false,false));stopSelf();
        });
    }
    private void stopDiscovery(){AdbMdns mdns=discovery;discovery=null;if(mdns!=null)try{mdns.stop();}catch(Exception ignored){} }
    @Override public void onDestroy(){
        stopped=true;main.removeCallbacks(expired);stopDiscovery();
        getSharedPreferences(PREFS,0).edit().putBoolean("running",false).apply();
        if(worker!=null && worker!=Thread.currentThread())worker.interrupt();
        // Close outside the main thread; it may wait for the ADB reader to exit.
        WirelessIdentity identity=adb;
        if(identity!=null)new Thread(() -> {try{if(identity.getAdbConnection()!=null)identity.getAdbConnection().close();}catch(Exception ignored){}},"wallet-adb-close").start();
        super.onDestroy();
    }
}
