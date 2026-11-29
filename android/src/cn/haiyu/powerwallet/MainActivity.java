package cn.haiyu.powerwallet;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.IBinder;
import android.os.Parcel;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.io.*;

public class MainActivity extends Activity {
    public static final String SOCKET = "cn.haiyu.powerwallet.v1";
    public static final String WALLET = "com.google.android.apps.walletnfcrel";
    private TextView status;
    private boolean busy;
    private boolean resumed,explicitlyStopped;
    private String pendingCommand;
    private final Handler uiHandler=new Handler(Looper.getMainLooper());
    private final Runnable statusPulse=new Runnable(){public void run(){if(resumed){if(!explicitlyStopped)request("STATUS");uiHandler.postDelayed(this,2000);}}};

    @Override protected void attachBaseContext(android.content.Context base){super.attachBaseContext(Lang.wrap(base));}
    @Override public void onCreate(Bundle saved) {
        super.onCreate(saved);
        getWindow().setStatusBarColor(Color.rgb(244,247,242));
        getWindow().setNavigationBarColor(Color.rgb(244,247,242));
        getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR);
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true); scroll.setBackgroundColor(Color.rgb(244,247,242));
        LinearLayout root = new LinearLayout(this); root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(28), dp(48), dp(28), dp(36)); scroll.addView(root);
        LinearLayout languages=new LinearLayout(this);languages.setOrientation(LinearLayout.HORIZONTAL);
        View spacer=new View(this);languages.addView(spacer,new LinearLayout.LayoutParams(0,1,1));
        for(String code:new String[]{"zh","en"}) {
            Button choice=new Button(this);choice.setText("zh".equals(code)?"中文":"English");choice.setAllCaps(false);choice.setTextSize(13);choice.setTextColor(0xFF173B32);choice.setMinWidth(0);choice.setMinimumWidth(0);choice.setPadding(dp(8),0,dp(8),0);
            choice.setContentDescription("zh".equals(code)?"切换为中文":"Switch to English");
            choice.setBackgroundTintList(android.content.res.ColorStateList.valueOf(code.equals(Lang.language(this))?0xFFD9EBDC:0xFFF4F7F2));
            languages.addView(choice,new LinearLayout.LayoutParams(dp(84),dp(48)));choice.setOnClickListener(v -> Lang.choose(this,code));
        }
        root.addView(languages,new LinearLayout.LayoutParams(-1,dp(54)));
        text(root, "POWER × 2", 13, true, 0xFF466E5A);
        text(root, "电源键钱包", 32, true, 0xFF173B32);
        TextView intro = text(root, "双击电源键，打开 Google 钱包。", 17, false, 0xFF446052);
        intro.setPadding(0, dp(12), 0, dp(28));
        status = text(root, "正在检查…", 16, true, 0xFF173B32);
        status.setPadding(dp(20), dp(20), dp(20), dp(20));
        GradientDrawable bg = new GradientDrawable(); bg.setColor(0xFFE0EDE2); bg.setCornerRadius(dp(18)); status.setBackground(bg);
        button(root, "手机无线配对与激活", v -> startActivity(new Intent(this,WirelessActivity.class)));
        button(root, "打开 Google 钱包", new View.OnClickListener() { public void onClick(View v) { openWallet(); }});
        button(root, "刷新激活状态", new View.OnClickListener() { public void onClick(View v) { request("STATUS"); }});
        button(root, "停用并恢复原快捷键", new View.OnClickListener() { public void onClick(View v) {
            Lang.dialog(MainActivity.this).setTitle("恢复原快捷键？")
                .setMessage("停止按键助手，并恢复激活前的双击电源键设置。")
                .setPositiveButton("恢复", (d,w) -> request("STOP")).setNegativeButton("取消", null).show();
        }});
        button(root, "检查更新", v -> UpdateChecker.check(this,true));
        text(root, "当前应用版本："+UpdateChecker.version(this), 13, false, 0xFF536357);
        button(root, "开源组件与许可", v -> {
            try(InputStream in=getAssets().open("THIRD_PARTY_NOTICES.txt")) {
                ByteArrayOutputStream out=new ByteArrayOutputStream();byte[] bytes=new byte[4096];int n;while((n=in.read(bytes))!=-1)out.write(bytes,0,n);
                Lang.dialog(this).setTitle("开源组件与许可").setMessage(out.toString("UTF-8")).setPositiveButton("关闭",null).show();
            }catch(IOException unavailable){Lang.dialog(this).setMessage("许可文件暂时无法读取，请查看 GitHub 仓库 THIRD_PARTY_NOTICES.md。").setPositiveButton("知道了",null).show();}
        });
        TextView help = text(root, "使用说明\n\n激活后可拔线、关闭应用界面。应用被系统清理时，独立运行的按键助手仍可工作。\n\n手机重启后，可通过手机无线调试重新激活，也可连接电脑激活。锁屏时请按 Google 钱包要求完成验证。插件不读取银行卡，也不处理付款。\n\n卸载前请先点“停用并恢复原快捷键”。", 14, false, 0xFF536357);
        help.setPadding(0, dp(26), 0, 0);
        setContentView(scroll);
    }
    @Override protected void onResume() { super.onResume();resumed=true;explicitlyStopped=false;uiHandler.post(statusPulse); }
    @Override protected void onPause() {resumed=false;uiHandler.removeCallbacks(statusPulse);super.onPause();}
    private int dp(int n) { return Math.round(n * getResources().getDisplayMetrics().density); }
    private TextView text(LinearLayout root, String value, int size, boolean bold, int color) {
        TextView t = new TextView(this); t.setText(Lang.text(this,value)); t.setTextSize(size); t.setTextColor(color);
        t.setLineSpacing(dp(3), 1); if (bold) t.setTypeface(null, Typeface.BOLD); root.addView(t); return t;
    }
    private void button(LinearLayout root, String label, View.OnClickListener listener) {
        Button b = new Button(this); b.setText(Lang.text(this,label)); b.setAllCaps(false); b.setTextColor(0xFF173B32);
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, dp(56)); p.topMargin = dp(12);
        root.addView(b,p); b.setOnClickListener(listener);
    }
    private void openWallet() {
        try { startActivity(new Intent("com.google.android.apps.wallet.main.QUICKDRAW").setPackage(WALLET)); }
        catch (Exception first) {
            try { Intent i = getPackageManager().getLaunchIntentForPackage(WALLET); if(i == null) throw first; startActivity(i); }
            catch(Exception e) { Lang.dialog(this).setMessage("无法打开 Google 钱包，请检查是否已经安装并启用。").setPositiveButton("知道了",null).show(); }
        }
    }
    private void request(final String command) {
        if(busy){if(!"STATUS".equals(command))pendingCommand=command;return;}busy=true;
        new Thread(() -> {
            String reply;
            try {
                IBinder helper=BridgeProvider.helper;
                if(helper==null || !helper.isBinderAlive()) throw new IOException();
                Parcel data=Parcel.obtain(), response=Parcel.obtain();
                try {
                    data.writeInterfaceToken("cn.haiyu.powerwallet.Control");
                    if(!helper.transact("STOP".equals(command)?2:1,data,response,0)) throw new IOException();
                    response.readException(); reply=response.readString();
                    if(reply==null) throw new IOException();
                } finally {data.recycle();response.recycle();}
            } catch(Exception e) { reply = "正在连接后台助手…\n如果持续无法连接，请使用手机无线激活或连接电脑检查。"; }
            final String result = reply.replace("|", "\n");
            runOnUiThread(() -> {
                busy=false;status.setText(Lang.text(this,result));
                if("STOP".equals(command) && result.startsWith("已停用"))explicitlyStopped=true;
                String queued=pendingCommand;pendingCommand=null;
                if(queued!=null)request(queued);
            });
        }, "wallet-status").start();
    }
}
