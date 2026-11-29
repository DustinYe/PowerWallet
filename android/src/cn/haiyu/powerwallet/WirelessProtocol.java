package cn.haiyu.powerwallet;

import java.io.IOException;

/** Small shell-v1 framing boundary, independent of Android for regression tests. */
public final class WirelessProtocol {
    private static final String MARKER="\n__POWERWALLET_EXIT_";
    public static String quote(String value){return "'"+value.replace("'","'\\''")+"'";}
    public static String decodeShell(String wire) throws IOException {
        String text=wire.replace("\r","");int marker=text.lastIndexOf(MARKER);
        if(marker<0)throw new IOException("无线连接中断，未收到命令完成状态");
        String code=text.substring(marker+MARKER.length()).trim();
        String output=text.substring(0,marker).trim();
        if(!"0".equals(code))throw new IOException(output.isEmpty()?"调试命令失败（"+code+"）":output);
        return output;
    }
    public static boolean validPin(String code){return code!=null && code.matches("[0-9]{6}");}
}
