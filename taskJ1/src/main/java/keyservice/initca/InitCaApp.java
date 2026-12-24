package keyservice.initca;

import java.math.BigInteger;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.SecureRandom;
import java.security.Security;
import java.security.cert.X509Certificate;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Date;
import keyservice.cli.Cli;
import keyservice.crypto.Pem;
import org.bouncycastle.asn1.x500.X500Name;
import org.bouncycastle.asn1.x509.BasicConstraints;
import org.bouncycastle.asn1.x509.Extension;
import org.bouncycastle.asn1.x509.KeyUsage;
import org.bouncycastle.asn1.x509.SubjectPublicKeyInfo;
import org.bouncycastle.cert.X509v3CertificateBuilder;
import org.bouncycastle.cert.jcajce.JcaX509CertificateConverter;
import org.bouncycastle.jce.provider.BouncyCastleProvider;
import org.bouncycastle.operator.ContentSigner;
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder;

public final class InitCaApp {
    private InitCaApp() {
    }

    public static void run(String[] args) throws Exception {
        Cli cli = Cli.parse(args);
        if (cli.helpRequested()) {
            printHelp();
            return;
        }
        if (Security.getProvider(BouncyCastleProvider.PROVIDER_NAME) == null) {
            Security.addProvider(new BouncyCastleProvider());
        }

        String issuer = cli.get("issuer").orElse("CN=LabCA");
        int bits = cli.getInt("bits", 4096);
        Path keyOut = cli.getPath("key", Path.of("ca.key"));
        Path crtOut = cli.getPath("crt", Path.of("ca.crt"));

        KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
        generator.initialize(bits, new SecureRandom());
        KeyPair pair = generator.generateKeyPair();

        Instant now = Instant.now();
        X500Name dn = new X500Name(issuer);
        SubjectPublicKeyInfo publicKeyInfo = SubjectPublicKeyInfo.getInstance(pair.getPublic().getEncoded());
        X509v3CertificateBuilder builder = new X509v3CertificateBuilder(
                dn,
                new BigInteger(64, new SecureRandom()),
                Date.from(now.minus(1, ChronoUnit.MINUTES)),
                Date.from(now.plus(3650, ChronoUnit.DAYS)),
                dn,
                publicKeyInfo
        );
        builder.addExtension(Extension.basicConstraints, true, new BasicConstraints(true));
        builder.addExtension(Extension.keyUsage, true,
                new KeyUsage(KeyUsage.keyCertSign | KeyUsage.cRLSign | KeyUsage.digitalSignature));

        ContentSigner signer = new JcaContentSignerBuilder("SHA256WithRSA").build(pair.getPrivate());
        X509Certificate cert = new JcaX509CertificateConverter().getCertificate(builder.build(signer));
        cert.verify(pair.getPublic());

        Files.write(keyOut, Pem.writePkcs8(pair.getPrivate()));
        Files.write(crtOut, Pem.writeCertificate(cert));
        System.out.println("Wrote " + keyOut.toAbsolutePath());
        System.out.println("Wrote " + crtOut.toAbsolutePath());
        System.out.println("Issuer DN: " + issuer);
    }

    private static void printHelp() {
        System.out.println("""
                init-ca - create a CA private key used to sign client certificates

                Optional:
                  --issuer <DN>   (default CN=LabCA)
                  --bits <n>      RSA size for the CA itself (default 4096; not the client 8192 keys)
                  --key <file>    (default ca.key)
                  --crt <file>    self-signed CA cert (default ca.crt)

                Example:
                  java -jar rsa-key-service.jar init-ca --issuer "CN=LabCA" --key ca.key
                """);
    }
}
