package cn.haiyu.powerwallet;

import android.content.Context;
import android.os.Build;
import io.github.muntashirakon.adb.AbsAdbConnectionManager;
import java.io.*;
import java.math.BigInteger;
import java.security.*;
import java.security.cert.Certificate;
import java.security.cert.CertificateFactory;
import java.security.spec.PKCS8EncodedKeySpec;
import java.util.concurrent.TimeUnit;
import org.bouncycastle.asn1.*;
import org.bouncycastle.asn1.x500.X500Name;
import org.bouncycastle.asn1.x509.*;

/** One app-private ADB identity, shared by pairing and subsequent connections. */
final class WirelessIdentity extends AbsAdbConnectionManager {
    private final PrivateKey key;
    private final Certificate certificate;
    WirelessIdentity(Context context) throws Exception {
        File file=new File(context.getNoBackupFilesDir(),"wireless-adb-identity");
        if(!file.exists()) {
            KeyPairGenerator generator=KeyPairGenerator.getInstance("RSA");generator.initialize(2048);
            java.security.KeyPair pair=generator.generateKeyPair();
            AlgorithmIdentifier algorithm=new AlgorithmIdentifier(new ASN1ObjectIdentifier("1.2.840.113549.1.1.11"),DERNull.INSTANCE);
            V3TBSCertificateGenerator tbs=new V3TBSCertificateGenerator();
            tbs.setSerialNumber(new ASN1Integer(new BigInteger(128,new SecureRandom()).abs().add(BigInteger.ONE)));
            tbs.setSignature(algorithm);
            X500Name name=new X500Name("CN=PowerWallet");tbs.setIssuer(name);tbs.setSubject(name);
            long now=System.currentTimeMillis();
            tbs.setStartDate(new Time(new java.util.Date(now-86400000L)));
            tbs.setEndDate(new Time(new java.util.Date(now+10L*365*86400000L)));
            tbs.setSubjectPublicKeyInfo(SubjectPublicKeyInfo.getInstance(pair.getPublic().getEncoded()));
            TBSCertificate body=tbs.generateTBSCertificate();
            Signature signature=Signature.getInstance("SHA256withRSA");signature.initSign(pair.getPrivate());signature.update(body.getEncoded("DER"));
            byte[] cert=new DERSequence(new ASN1Encodable[]{body,algorithm,new DERBitString(signature.sign())}).getEncoded("DER");
            File temporary=new File(file.getPath()+".tmp");
            try(DataOutputStream out=new DataOutputStream(new FileOutputStream(temporary))) {
                byte[] encoded=pair.getPrivate().getEncoded();out.writeInt(encoded.length);out.write(encoded);out.writeInt(cert.length);out.write(cert);
            }
            if(!temporary.renameTo(file))throw new IOException("无法保存无线调试身份");
        }
        try(DataInputStream in=new DataInputStream(new FileInputStream(file))) {
            byte[] encoded=readBlob(in),cert=readBlob(in);
            key=KeyFactory.getInstance("RSA").generatePrivate(new PKCS8EncodedKeySpec(encoded));
            certificate=CertificateFactory.getInstance("X.509").generateCertificate(new ByteArrayInputStream(cert));
            java.util.Arrays.fill(encoded,(byte)0);
        }
        setApi(Build.VERSION.SDK_INT);setTimeout(15,TimeUnit.SECONDS);setThrowOnUnauthorised(true);
    }
    private static byte[] readBlob(DataInputStream in) throws IOException {
        int size=in.readInt();if(size<1 || size>16384)throw new IOException("无线调试身份损坏，请清除配对后重试");
        byte[] bytes=new byte[size];in.readFully(bytes);return bytes;
    }
    @Override protected PrivateKey getPrivateKey(){return key;}
    @Override protected Certificate getCertificate(){return certificate;}
    @Override protected String getDeviceName(){return "PowerWallet";}
}
