package keyservice.crypto;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.cert.X509Certificate;
import java.security.interfaces.RSAPrivateCrtKey;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class PemTest {
    static {
        System.setProperty("keyservice.clientKeyBits", "512");
    }

    @TempDir
    Path dir;

    @Test
    void roundTripsPrivateKeyAndCertificate() throws Exception {
        KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
        generator.initialize(512);
        KeyPair pair = generator.generateKeyPair();

        Path keyPath = dir.resolve("ca.key");
        Files.write(keyPath, Pem.writePkcs8(pair.getPrivate()));
        RSAPrivateCrtKey readBack = (RSAPrivateCrtKey) Pem.readPrivateKey(keyPath);
        assertEquals(((RSAPrivateCrtKey) pair.getPrivate()).getModulus(), readBack.getModulus());

        RsaCertificateService service = new RsaCertificateService("CN=LabCA", pair.getPrivate());
        KeyMaterial material = service.issueFor("alice");
        Path certPath = dir.resolve("alice.crt");
        Files.write(certPath, material.certificatePem());
        X509Certificate certificate = Pem.readCertificate(certPath);
        assertEquals("CN=alice", certificate.getSubjectX500Principal().getName());
        assertTrue(certificate.getSubjectX500Principal().getName().contains("alice"));
    }
}
