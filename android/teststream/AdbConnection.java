package io.github.muntashirakon.adb;
import java.io.IOException;
/** Test-only transport; production AdbStream code is compiled unchanged beside this stub. */
final class AdbConnection {
    int getMaxData() throws IOException,InterruptedException,AdbPairingRequiredException {return 4096;}
    void sendPacket(byte[] packet) throws IOException {}
    void flushPacket() throws IOException {}
}
