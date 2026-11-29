package cn.haiyu.powerwallet;

import android.content.Context;
import io.github.muntashirakon.adb.AdbStream;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Locale;

/** Narrow controller: no arbitrary command input and no remote-device connection. */
final class WirelessAdb {
    private static final String JAR="/data/local/tmp/powerwallet-helper.jar";
    private static final String CLI="CLASSPATH="+JAR+" app_process /system/bin cn.haiyu.powerwallet.Helper";
    interface Progress {void show(String text);}
    static String shell(WirelessIdentity adb,String command) throws Exception {
        // A v1 shell stream has no exit status, so add an unambiguous final status line.
        String wrapped="sh -c "+quote(command)+"; result=$?; printf '\\n__POWERWALLET_EXIT_%s\\n' \"$result\"";
        ByteArrayOutputStream result=new ByteArrayOutputStream();
        try(AdbStream stream=adb.openStream("shell:"+wrapped);InputStream in=stream.openInputStream()) {
            byte[] buffer=new byte[4096];int n;
            while((n=in.read(buffer))!=-1){if(result.size()+n>65536)throw new IOException("调试输出超出限制");result.write(buffer,0,n);}
        }
        return WirelessProtocol.decodeShell(result.toString("UTF-8"));
    }
    static String quote(String text){return WirelessProtocol.quote(text);}
    static String activate(Context context,WirelessIdentity adb,Progress progress) throws Exception {
        progress.show("正在验证本机、系统版本和权限…");
        if(!"2000".equals(shell(adb,"id -u")))throw new IOException("需要 ADB shell 权限，请通过无线调试配对");
        if(shell(adb,"getprop ro.miui.ui.version.name").isEmpty() && shell(adb,"getprop ro.mi.os.version.name").isEmpty())
            throw new IOException("需要小米、Redmi 或 POCO 的 MIUI / HyperOS 系统");
        if(!shell(adb,"pm path com.google.android.apps.walletnfcrel").startsWith("package:"))
            throw new IOException("请先安装并设置 Google 钱包");
        if(!"1".equals(shell(adb,"getprop persist.security.adbinput")))
            throw new IOException("请开启开发者选项中的“USB 调试（安全设置）”，并完成全部确认");
        progress.show("正在从手机部署按键助手…");
        File apk=new File(context.getApplicationInfo().sourceDir);
        String temporary=JAR+".next";
        String digest=push(adb,apk,temporary);
        if(!shell(adb,"sha256sum "+temporary).startsWith(digest+" "))throw new IOException("助手文件校验失败，未启动");
        progress.show("正在检查锁屏接口和实体电源键…");
        if(!"CHECK_OK".equals(shell(adb,"CLASSPATH="+temporary+" app_process /system/bin cn.haiyu.powerwallet.Helper --check")))
            throw new IOException("兼容性检查未通过，原助手未停止");
        // Stop/restore with the previous helper before replacing its file. A missing process is fine.
        shell(adb,"if [ -f "+JAR+" ]; then "+CLI+" --stop >/dev/null 2>&1 || true; fi");
        shell(adb,"chmod 600 "+temporary+" && mv "+temporary+" "+JAR);
        progress.show("正在启动并验证独立助手…");
        shell(adb,CLI.replace(" app_process "," nohup app_process ")+" </dev/null >/data/local/tmp/powerwallet.log 2>&1 &");
        for(int i=0;i<8;i++) {
            Thread.sleep(500);
            try {String state=shell(adb,CLI+" --status");if(state.startsWith("已激活"))return "已通过手机无线调试激活，可关闭此页面。";}
            catch(IOException notReady) {if(i==7)throw notReady;}
        }
        String log=shell(adb,"head -c 3000 /data/local/tmp/powerwallet.log");
        throw new IOException("助手未成功激活：\n"+log);
    }
    static String restore(WirelessIdentity adb) throws Exception {
        String result=shell(adb,CLI+" --restore");
        if(!result.startsWith("已停用"))throw new IOException(result);
        return result;
    }
    private static void packet(OutputStream out,String name,int value) throws IOException {
        out.write(name.getBytes(StandardCharsets.US_ASCII));
        out.write(new byte[]{(byte)value,(byte)(value>>>8),(byte)(value>>>16),(byte)(value>>>24)});
    }
    private static String push(WirelessIdentity adb,File source,String target) throws Exception {
        MessageDigest hash=MessageDigest.getInstance("SHA-256");
        try(AdbStream stream=adb.openStream("sync:");InputStream in=stream.openInputStream();
            OutputStream out=stream.openOutputStream();InputStream file=new FileInputStream(source)) {
            byte[] path=(target+",384").getBytes(StandardCharsets.UTF_8);packet(out,"SEND",path.length);out.write(path);
            byte[] buffer=new byte[32768];int n;
            while((n=file.read(buffer))!=-1){if(Thread.currentThread().isInterrupted())throw new InterruptedIOException("操作已取消");hash.update(buffer,0,n);packet(out,"DATA",n);out.write(buffer,0,n);}
            packet(out,"DONE",(int)(System.currentTimeMillis()/1000));out.flush();
            DataInputStream reply=new DataInputStream(in);byte[] header=new byte[8];reply.readFully(header);
            String state=new String(header,0,4,StandardCharsets.US_ASCII);
            if(!"OKAY".equals(state))throw new IOException("手机端助手文件传输失败");
            packet(out,"QUIT",0);out.flush();
        }
        StringBuilder hex=new StringBuilder();for(byte b:hash.digest())hex.append(String.format(Locale.ROOT,"%02x",b&255));return hex.toString();
    }
}
