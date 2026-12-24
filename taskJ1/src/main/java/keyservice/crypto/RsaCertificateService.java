package keyservice.crypto;

import java.math.BigInteger;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.security.SecureRandom;
import java.security.cert.X509Certificate;
import java.security.interfaces.RSAPrivateCrtKey;
import java.security.spec.RSAPublicKeySpec;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Date;
import org.bouncycastle.asn1.x500.X500Name;
import org.bouncycastle.asn1.x509.BasicConstraints;
import org.bouncycastle.asn1.x509.Extension;
import org.bouncycastle.asn1.x509.KeyUsage;
import org.bouncycastle.asn1.x509.SubjectPublicKeyInfo;
import org.bouncycastle.cert.X509v3CertificateBuilder;
import org.bouncycastle.cert.jcajce.JcaX509CertificateConverter;
import org.bouncycastle.cert.jcajce.JcaX509ExtensionUtils;
import org.bouncycastle.operator.ContentSigner;
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder;

public final class RsaCertificateService {
    public static final int CLIENT_KEY_BITS = 8192;

    private final X500Name issuer;
    private final PrivateKey issuerKey;
    private final PublicKey issuerPublicKey;
    private final SecureRandom random = new SecureRandom();
    private final ThreadLocal<KeyPairGenerator> generators = ThreadLocal.withInitial(() -> {
        try {
            KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
            generator.initialize(clientKeyBits(), new SecureRandom());
            return generator;
        } catch (Exception e) {
            throw new IllegalStateException("Cannot initialize RSA KeyPairGenerator", e);
        }
    });

    public RsaCertificateService(String issuerDn, PrivateKey issuerKey) {
        this.issuer = new X500Name(issuerDn);
        this.issuerKey = issuerKey;
        this.issuerPublicKey = publicKeyFrom(issuerKey);
    }

    public static int clientKeyBits() {
        int bits = Integer.getInteger("keyservice.clientKeyBits", CLIENT_KEY_BITS);
        if (bits < 512) {
            throw new IllegalArgumentException("keyservice.clientKeyBits must be >= 512");
        }
        return bits;
    }

    public KeyMaterial issueFor(String clientName) throws Exception {
        KeyPair pair = generators.get().generateKeyPair();
        X500Name subject = subjectName(clientName);
        Instant now = Instant.now();
        Date notBefore = Date.from(now.minus(1, ChronoUnit.MINUTES));
        Date notAfter = Date.from(now.plus(3650, ChronoUnit.DAYS));
        BigInteger serial = new BigInteger(128, random);

        SubjectPublicKeyInfo publicKeyInfo = SubjectPublicKeyInfo.getInstance(pair.getPublic().getEncoded());
        X509v3CertificateBuilder builder = new X509v3CertificateBuilder(
                issuer,
                serial,
                notBefore,
                notAfter,
                subject,
                publicKeyInfo
        );

        JcaX509ExtensionUtils ext = new JcaX509ExtensionUtils();
        builder.addExtension(Extension.basicConstraints, true, new BasicConstraints(false));
        builder.addExtension(Extension.keyUsage, true,
                new KeyUsage(KeyUsage.digitalSignature | KeyUsage.keyEncipherment));
        builder.addExtension(Extension.subjectKeyIdentifier, false, ext.createSubjectKeyIdentifier(pair.getPublic()));

        ContentSigner signer = new JcaContentSignerBuilder("SHA256WithRSA").build(issuerKey);
        X509Certificate certificate = new JcaX509CertificateConverter()
                .getCertificate(builder.build(signer));
        certificate.checkValidity();
        certificate.verify(issuerPublicKey);

        return new KeyMaterial(Pem.writePkcs8(pair.getPrivate()), Pem.writeCertificate(certificate));
    }

    static X500Name subjectName(String clientName) {
        String trimmed = clientName.trim();
        if (trimmed.contains("=")) {
            return new X500Name(trimmed);
        }
        return new X500Name("CN=" + escapeCn(trimmed));
    }

    private static String escapeCn(String value) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (c == ',' || c == '+' || c == '"' || c == '\\' || c == '<' || c == '>' || c == ';' || c == '=') {
                sb.append('\\');
            }
            sb.append(c);
        }
        return sb.toString();
    }

    private static PublicKey publicKeyFrom(PrivateKey privateKey) {
        try {
            if (privateKey instanceof RSAPrivateCrtKey crt) {
                RSAPublicKeySpec spec = new RSAPublicKeySpec(crt.getModulus(), crt.getPublicExponent());
                return KeyFactory.getInstance("RSA").generatePublic(spec);
            }
            throw new IllegalArgumentException("CA key must be an RSA private key with CRT parameters");
        } catch (IllegalArgumentException e) {
            throw e;
        } catch (Exception e) {
            throw new IllegalArgumentException("Cannot derive CA public key", e);
        }
    }
}
