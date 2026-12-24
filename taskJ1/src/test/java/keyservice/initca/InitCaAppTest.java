package keyservice.initca;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.security.cert.X509Certificate;
import java.security.interfaces.RSAPrivateCrtKey;
import keyservice.crypto.Pem;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class InitCaAppTest {
    @TempDir
    Path dir;

    @Test
    void writesCaKeyAndSelfSignedCertificate() throws Exception {
        Path key = dir.resolve("ca.key");
        Path crt = dir.resolve("ca.crt");
        InitCaApp.run(new String[]{
                "--issuer", "CN=LabCA",
                "--bits", "512",
                "--key", key.toString(),
                "--crt", crt.toString()
        });

        RSAPrivateCrtKey privateKey = (RSAPrivateCrtKey) Pem.readPrivateKey(key);
        X509Certificate certificate = Pem.readCertificate(crt);
        assertTrue(privateKey.getModulus().bitLength() >= 500);
        assertEquals("CN=LabCA", certificate.getSubjectX500Principal().getName());
        assertEquals(certificate.getSubjectX500Principal(), certificate.getIssuerX500Principal());
        certificate.verify(certificate.getPublicKey());
        assertTrue(Files.size(crt) > 0);
    }
}
