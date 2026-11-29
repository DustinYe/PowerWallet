package cn.haiyu.powerwallet;

import android.Manifest;
import android.app.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.os.*;
import android.provider.Settings;
import android.text.InputType;
import android.view.View;
import android.widget.*;

/** Entire pairing/start flow runs on the phone; no Shizuku installation required. */
public final class WirelessActivity extends Activity {
    private TextView progress;
    private String afterPermission;
    private int pendingPort;
    private final Handler handler=new Handler(Looper.getMainLooper());
    private final Runnable refresh=new Runnable(){public void run(){
        progress.setText(Lang.text(WirelessActivity.this,getSharedPreferences(WirelessService.PREFS,0).getString("status","首次使用请先配对，以后可直接无线激活。")));
        handler.postDelayed(this,1000);
    }};
    @Override protected void attachBaseContext(android.content.Context base){super.attachBaseContext(Lang.wrap(base));}
    @Override public void onCreate(Bundle state){
        super.onCreate(state);
        ScrollView scroll=new ScrollView(this);scroll.setFillViewport(true);scroll.setBackgroundColor(0xFFF4F7F2);
        LinearLayout root=new LinearLayout(this);root.setOrientation(LinearLayout.VERTICAL);root.setPadding(dp(24),dp(48),dp(24),dp(36));scroll.addView(root);
        label(root,"手机无线激活",28,true);
        label(root,"无需电脑、无需 root，也不需要另装 Shizuku。连接 Wi-Fi，并开启开发者选项中的无线调试与 USB 调试（安全设置）。",15,false);
        progress=label(root,"",16,true);progress.setPadding(0,dp(20),0,dp(16));
        label(root,"首次配对",20,true);
        label(root,"点击下方按钮后，在系统页面选择“使用配对码配对设备”。保持配对码窗口打开，下拉通知栏，展开电源键钱包通知，点击“输入配对码”。",15,false);
        button(root,"开始无线配对",v -> start(WirelessService.PAIR));
        label(root,"配对通知被划走后会自动补回。如仍未出现，再点“开始无线配对”可恢复通知；主动取消或配对完成后会移除。",13,false);
        label(root,"第二步：无线激活",20,true).setTextColor(0xFFB91C1C);
        label(root,"配对成功后关闭系统配对码窗口，保持无线调试开启，回到此处点击下方红色“无线激活”按钮。手机重启或助手退出后，也可以在这里重新激活。",15,false);
        Button activate=button(root,"无线激活",v -> start(WirelessService.ACTIVATE));activate.setTextColor(0xFFB91C1C);activate.setTypeface(null,1);activate.setBackgroundTintList(android.content.res.ColorStateList.valueOf(0xFFFEE2E2));
        button(root,"打开无线调试设置",v -> settings());
        button(root,"手动输入连接端口",v -> manual());
        button(root,"通过无线调试停用并恢复",v -> Lang.dialog(this).setTitle("停用并恢复？")
            .setMessage("连接本机无线调试，停止独立助手并恢复保存的原快捷键。")
            .setPositiveButton("恢复",(d,w) -> start(WirelessService.RESTORE)).setNegativeButton("取消",null).show());
        label(root,"已配对身份仅保存在本应用私有目录，不保存配对码。无线 ADB 仅连接本机，不连接其他设备。软件会在进入前台时访问 GitHub 检查更新，下载更新需确认。配对与激活服务在完成或超时后退出；按键助手继续独立运行。",13,false);
        label(root,"当前允许小米、Redmi、POCO 的 MIUI / HyperOS 尝试激活，仍需实测各自固件的双击行为。关闭开发者选项或调试功能可能终止 ADB 启动的助手。",13,false);
        setContentView(scroll);
    }
    private void start(String action){
        if(Build.VERSION.SDK_INT<30){message("手机无线配对需要 Android 11 或以上版本。");return;}
        if(Build.VERSION.SDK_INT>=33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED){
            afterPermission=action;requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS},51);return;
        }
        if(!getSystemService(NotificationManager.class).areNotificationsEnabled()){
            message("请允许本应用通知，才能从系统配对码窗口输入配对码及查看激活结果。");
            startActivity(new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE,getPackageName()));return;
        }
        if(getSharedPreferences(WirelessService.PREFS,0).getBoolean("running",false)){
            // The actual service also guards concurrent work. A stale flag after process death is not authoritative.
            for(ActivityManager.RunningServiceInfo service:getSystemService(ActivityManager.class).getRunningServices(20))
                if(service.service.getClassName().equals(WirelessService.class.getName())){
                    if(WirelessService.PAIR.equals(action) && WirelessService.PAIR.equals(getSharedPreferences(WirelessService.PREFS,0).getString("operation",""))){
                        startService(new Intent(this,WirelessService.class).setAction(WirelessService.REPOST));settings();return;
                    }
                    message("已有配对或激活任务进行中，请查看通知。等待配对可从通知取消。");return;
                }
        }
        startForegroundService(new Intent(this,WirelessService.class).setAction(action).putExtra("connect_port",pendingPort));pendingPort=0;
        if(WirelessService.PAIR.equals(action))settings();
    }
    private void settings(){
        try {startActivity(new Intent("android.settings.WIRELESS_DEBUGGING_SETTINGS"));}
        catch(ActivityNotFoundException e){try{startActivity(new Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS));}
            catch(ActivityNotFoundException missing){message("请手动打开开发者选项 → 无线调试。");}}
    }
    private void manual(){
        EditText field=new EditText(this);field.setInputType(InputType.TYPE_CLASS_NUMBER);field.setHint(Lang.text(this,"无线调试主页的连接端口"));
        AlertDialog dialog=Lang.dialog(this).setTitle("手动连接本机")
            .setMessage("填写无线调试主页“IP 地址和端口”最后的端口数字，不是配对码窗口的配对端口。需已配对；端口可能在重启后改变。")
            .setView(field).setPositiveButton("连接并激活",null).setNegativeButton("取消",null).create();
        dialog.setOnShowListener(d -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            try {int port=Integer.parseInt(field.getText().toString().trim());if(port<1 || port>65535)throw new NumberFormatException();
                pendingPort=port;dialog.dismiss();start(WirelessService.ACTIVATE);
            } catch(NumberFormatException bad){field.setError(Lang.text(this,"请输入 1–65535 的端口数字"));}
        }));dialog.show();
    }
    @Override public void onRequestPermissionsResult(int request,String[] permissions,int[] results){
        super.onRequestPermissionsResult(request,permissions,results);
        if(request==51){String action=afterPermission;afterPermission=null;if(results.length>0 && results[0]==PackageManager.PERMISSION_GRANTED && action!=null)start(action);else message("通知未获允许，尚未开始无线操作。");}
    }
    private void message(String text){Lang.dialog(this).setMessage(text).setPositiveButton("知道了",null).show();}
    @Override protected void onResume(){super.onResume();handler.post(refresh);}
    @Override protected void onPause(){handler.removeCallbacks(refresh);super.onPause();}
    private int dp(int n){return Math.round(n*getResources().getDisplayMetrics().density);}
    private TextView label(LinearLayout root,String value,int size,boolean bold){TextView t=new TextView(this);t.setText(Lang.text(this,value));t.setTextSize(size);t.setTextColor(0xFF173B32);t.setPadding(0,dp(12),0,dp(4));if(bold)t.setTypeface(null,1);root.addView(t);return t;}
    private Button button(LinearLayout root,String title,View.OnClickListener listener){Button b=new Button(this);b.setText(Lang.text(this,title));b.setAllCaps(false);b.setTextColor(0xFF173B32);LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-1,-2);p.topMargin=dp(8);root.addView(b,p);b.setOnClickListener(listener);return b;}
}
