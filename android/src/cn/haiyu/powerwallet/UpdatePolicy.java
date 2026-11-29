package cn.haiyu.powerwallet;

import java.net.URI;
import java.util.regex.*;

public final class UpdatePolicy {
    private static final Pattern APK=Pattern.compile("PowerWallet-([0-9]+\\.[0-9]+\\.[0-9]+)\\.apk");
    public static String apkVersion(String name){Matcher m=APK.matcher(name);return m.matches()?m.group(1):null;}
    public static int compare(String left,String right){
        String[] a=left.split("\\."),b=right.split("\\.");
        if(a.length!=3 || b.length!=3)throw new IllegalArgumentException("版本格式不正确");
        for(int i=0;i<3;i++){
            if(!a[i].matches("[0-9]{1,8}") || !b[i].matches("[0-9]{1,8}"))throw new IllegalArgumentException("版本格式不正确");
        }
        for(int i=0;i<3;i++){int value=Integer.compare(Integer.parseInt(a[i]),Integer.parseInt(b[i]));if(value!=0)return value;}
        return 0;
    }
    public static boolean validAsset(String url,String name){
        return apkVersion(name)!=null && url.matches("https://github\\.com/DustinYe/PowerWallet/releases/download/[A-Za-z0-9._-]+/"+Pattern.quote(name));
    }
    public static boolean trustedDownload(String url){
        try {URI u=new URI(url);String host=u.getHost();return "https".equals(u.getScheme()) && u.getUserInfo()==null && (u.getPort()==-1 || u.getPort()==443) &&
            ("github.com".equals(host) || "release-assets.githubusercontent.com".equals(host) || "objects.githubusercontent.com".equals(host));}
        catch(Exception invalid){return false;}
    }
    public static boolean validDigest(String digest){return digest!=null && digest.matches("sha256:[a-f0-9]{64}");}
}
