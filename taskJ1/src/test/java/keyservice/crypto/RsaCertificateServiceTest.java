package keyservice.crypto;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.PublicKey;
import java.security.cert.X509Certificate;
import java.security.interfaces.RSAPrivateCrtKey;
import java.security.interfaces.RSAPublicKey;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class RsaCertificateServiceTest {
    static {
        System.setProperty("keyservice.clientKeyBits", "512");
    }

    @TempDir
    Path dir;

    @Test
    void signsClientKeyWithFixedIssuer() throws Exception {
        KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
        generator.initialize(512);
        KeyPair ca = generator.generateKeyPair();
        RsaCertificateService service = new RsaCertificateService("CN=LabCA", ca.getPrivate());

        KeyMaterial first = service.issueFor("alice");
        KeyMaterial second = service.issueFor("alice");
        assertNotEquals(
                new String(first.privateKeyPem(), StandardCharsets.US_ASCII),
                new String(second.privateKeyPem(), StandardCharsets.US_ASCII)
        );

        Path keyPath = dir.resolve("alice.key");
        Path certPath = dir.resolve("alice.crt");
        Files.write(keyPath, first.privateKeyPem());
        Files.write(certPath, first.certificatePem());

        RSAPrivateCrtKey privateKey = (RSAPrivateCrtKey) Pem.readPrivateKey(keyPath);
        X509Certificate certificate = Pem.readCertificate(certPath);
        assertTrue(privateKey.getModulus().bitLength() >= 500);
        assertEquals("CN=alice", certificate.getSubjectX500Principal().getName());
        assertEquals("CN=LabCA", certificate.getIssuerX500Principal().getName());
        certificate.verify(ca.getPublic());
        certificate.checkValidity();

        PublicKey certKey = certificate.getPublicKey();
        assertEquals(privateKey.getModulus(), ((RSAPublicKey) certKey).getModulus());
    }

    @Test
    void subjectUsesCnOrFullDn() {
        assertEquals("CN=alice", RsaCertificateService.subjectName("alice").toString());
        assertTrue(RsaCertificateService.subjectName("a,b").toString().contains("a\\,b"));
        assertEquals("CN=Bob,O=Lab", RsaCertificateService.subjectName("CN=Bob,O=Lab").toString());
    }

    @Test
    void rejectsTinyClientKeySize() {
        String previous = System.getProperty("keyservice.clientKeyBits");
        try {
            System.setProperty("keyservice.clientKeyBits", "256");
            assertThrows(IllegalArgumentException.class, RsaCertificateService::clientKeyBits);
        } finally {
            System.setProperty("keyservice.clientKeyBits", previous);
        }
    }
}
