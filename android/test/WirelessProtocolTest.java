import cn.haiyu.powerwallet.WirelessProtocol;
import java.io.IOException;
public class WirelessProtocolTest {
    private static void check(boolean value){if(!value)throw new AssertionError();}
    private static void failure(String value,String part) throws Exception {
        try{WirelessProtocol.decodeShell(value);throw new AssertionError("expected failure");}
        catch(IOException error){check(error.getMessage().contains(part));}
    }
    public static void main(String[] args) throws Exception {
        check(WirelessProtocol.decodeShell("\n__POWERWALLET_EXIT_0\r\n").isEmpty());
        check("2000".equals(WirelessProtocol.decodeShell("2000\r\n\n__POWERWALLET_EXIT_0\r\n")));
        failure("permission denied\n__POWERWALLET_EXIT_1\n","permission denied");
        failure("\n__POWERWALLET_EXIT_7\n","7");
        failure("partial result","中断");
        failure("\n__POWERWALLET_EXIT_0\ninjected","0\ninjected");
        check("line\n__POWERWALLET_EXIT_1".equals(WirelessProtocol.decodeShell("line\n__POWERWALLET_EXIT_1\n\n__POWERWALLET_EXIT_0\n")));
        check("'a'\\''b'".equals(WirelessProtocol.quote("a'b")));
        check("'$(id);echo bad'".equals(WirelessProtocol.quote("$(id);echo bad")));
        check(WirelessProtocol.validPin("012345"));
        check(!WirelessProtocol.validPin("12345") && !WirelessProtocol.validPin("１２３４５６") && !WirelessProtocol.validPin("123456;id") && !WirelessProtocol.validPin(null));
        System.out.println("11 wireless framing and input cases passed");
    }
}
