package keyservice.crypto;

import java.io.IOException;
import java.io.StringReader;
import java.io.StringWriter;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyPair;
import java.security.PrivateKey;
import java.security.cert.X509Certificate;
import org.bouncycastle.asn1.pkcs.PrivateKeyInfo;
import org.bouncycastle.cert.X509CertificateHolder;
import org.bouncycastle.cert.jcajce.JcaX509CertificateConverter;
import org.bouncycastle.openssl.PEMKeyPair;
import org.bouncycastle.openssl.PEMParser;
import org.bouncycastle.openssl.jcajce.JcaPEMKeyConverter;
import org.bouncycastle.openssl.jcajce.JcaPEMWriter;
import org.bouncycastle.openssl.jcajce.JcaPKCS8Generator;
import org.bouncycastle.pkcs.PKCS8EncryptedPrivateKeyInfo;
import org.bouncycastle.util.io.pem.PemObject;

public final class Pem {
    private Pem() {
    }

    public static byte[] writePkcs8(PrivateKey key) {
        try (StringWriter sw = new StringWriter(); JcaPEMWriter writer = new JcaPEMWriter(sw)) {
            writer.writeObject(new JcaPKCS8Generator(key, null));
            writer.flush();
            return sw.toString().getBytes(StandardCharsets.US_ASCII);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    public static byte[] writeCertificate(X509Certificate certificate) {
        try (StringWriter sw = new StringWriter(); JcaPEMWriter writer = new JcaPEMWriter(sw)) {
            writer.writeObject(certificate);
            writer.flush();
            return sw.toString().getBytes(StandardCharsets.US_ASCII);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    public static PrivateKey readPrivateKey(Path path) throws Exception {
        String pem = Files.readString(path);
        try (PEMParser parser = new PEMParser(new StringReader(pem))) {
            Object object = parser.readObject();
            if (object == null) {
                throw new IllegalArgumentException("No PEM object in " + path);
            }
            JcaPEMKeyConverter converter = new JcaPEMKeyConverter();
            if (object instanceof PKCS8EncryptedPrivateKeyInfo) {
                throw new IllegalArgumentException("Encrypted private keys are not supported: " + path);
            }
            if (object instanceof PrivateKeyInfo info) {
                return converter.getPrivateKey(info);
            }
            if (object instanceof PEMKeyPair keyPair) {
                KeyPair pair = converter.getKeyPair(keyPair);
                return pair.getPrivate();
            }
            if (object instanceof PemObject pemObject && "PRIVATE KEY".equals(pemObject.getType())) {
                return converter.getPrivateKey(PrivateKeyInfo.getInstance(pemObject.getContent()));
            }
            throw new IllegalArgumentException("Unsupported PEM key type: " + object.getClass().getName());
        }
    }

    public static X509Certificate readCertificate(Path path) throws Exception {
        String pem = Files.readString(path);
        try (PEMParser parser = new PEMParser(new StringReader(pem))) {
            Object object = parser.readObject();
            if (object instanceof X509CertificateHolder holder) {
                return new JcaX509CertificateConverter().getCertificate(holder);
            }
            throw new IllegalArgumentException("No X.509 certificate in " + path);
        }
    }
}
