import cn.haiyu.powerwallet.UpdatePolicy;
public class UpdatePolicyTest {
    static void check(boolean value){if(!value)throw new AssertionError();}
    public static void main(String[] args){
        check("1.1.0".equals(UpdatePolicy.apkVersion("PowerWallet-1.1.0.apk")));
        check(UpdatePolicy.apkVersion("PowerWallet-Setup-1.1.0.exe")==null && UpdatePolicy.apkVersion("PowerWallet-1.1.0.apk.zip")==null);
        check(UpdatePolicy.compare("1.10.0","1.9.99")>0);
        check(UpdatePolicy.compare("1.1.0","1.1.0")==0 && UpdatePolicy.compare("1.1.0","2.0.0")<0);
        try{UpdatePolicy.compare("2.bad.0","1.0.0");throw new AssertionError();}catch(IllegalArgumentException expected){}
        String url="https://github.com/DustinYe/PowerWallet/releases/download/desktop-v1.1.0/PowerWallet-1.1.0.apk";
        check(UpdatePolicy.validAsset(url,"PowerWallet-1.1.0.apk"));
        check(!UpdatePolicy.validAsset(url.replace("DustinYe","attacker"),"PowerWallet-1.1.0.apk"));
        check(!UpdatePolicy.validAsset(url.replace("https:","http:"),"PowerWallet-1.1.0.apk"));
        check(!UpdatePolicy.validAsset(url,"PowerWallet-1.2.0.apk"));
        check(UpdatePolicy.trustedDownload("https://release-assets.githubusercontent.com/example?token=value"));
        check(!UpdatePolicy.trustedDownload("https://github.com.attacker.test/file") && !UpdatePolicy.trustedDownload("https://user@github.com/file") && !UpdatePolicy.trustedDownload("https://github.com:444/file"));
        String hash="sha256:"+new String(new char[64]).replace('\0','a');
        check(UpdatePolicy.validDigest(hash) && !UpdatePolicy.validDigest(hash.substring(1)) && !UpdatePolicy.validDigest(null));
        System.out.println("12 update version, source and integrity policy cases passed");
    }
}
