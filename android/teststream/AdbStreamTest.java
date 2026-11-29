package io.github.muntashirakon.adb;
import java.io.*;
import java.util.concurrent.*;
public class AdbStreamTest {
    static AdbStream stream() throws Exception{return new AdbStream(new AdbConnection(),1);}
    static void check(boolean b){if(!b)throw new AssertionError();}
    public static void main(String[] args) throws Exception {
        AdbStream s=stream();s.addPayload(new byte[]{1,2});s.addPayload(new byte[]{3,4});s.notifyClose(true);
        InputStream in=s.openInputStream();check(!s.isClosed());check(in.read()==1);check(in.read()==2);check(in.read()==3);check(in.read()==4);check(in.read()==-1);
        s=stream();s.addPayload(new byte[]{5,6,7});byte[] one=new byte[1];check(s.read(one,0,1)==1 && one[0]==5);s.notifyClose(true);in=s.openInputStream();check(in.read()==6 && in.read()==7 && in.read()==-1);
        final AdbStream waiting=stream();ExecutorService executor=Executors.newSingleThreadExecutor();
        try {Future<Integer> read=executor.submit(() -> waiting.openInputStream().read());Thread.sleep(30);waiting.notifyClose(true);check(read.get(1,TimeUnit.SECONDS)==-1);}
        finally {executor.shutdownNow();}
        s=stream();s.notifyClose(true);try{s.write(new byte[]{1},0,1);throw new AssertionError();}catch(IOException expected){}
        s=stream();s.addPayload(new byte[]{(byte)255});s.notifyClose(true);check(s.openInputStream().read()==255);
        for(int i=0;i<100;i++){s=stream();s.addPayload(new byte[]{1});s.notifyClose(true);in=s.openInputStream();check(in.read()==1 && in.read()==-1);}
        System.out.println("6 ADB stream drain, close-race and byte-value cases passed");
    }
}
