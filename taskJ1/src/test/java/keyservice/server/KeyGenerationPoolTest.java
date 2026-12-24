package keyservice.server;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.security.KeyPairGenerator;
import keyservice.crypto.RsaCertificateService;
import keyservice.support.LabServer;
import org.junit.jupiter.api.Test;

class KeyGenerationPoolTest {
    static {
        System.setProperty("keyservice.clientKeyBits", "512");
    }

    @Test
    void rejectsEmptyPool() throws Exception {
        var generator = KeyPairGenerator.getInstance("RSA");
        generator.initialize(512);
        RsaCertificateService certificates = new RsaCertificateService("CN=LabCA", generator.generateKeyPair().getPrivate());
        assertThrows(IllegalArgumentException.class, () -> new KeyGenerationPool(0, certificates));
    }

    @Test
    void workersIssueOnePairPerName() throws Exception {
        try (LabServer lab = LabServer.start(true)) {
            byte[][] alice;
            byte[][] aliceAgain;
            byte[][] bob;
            try (Socket first = lab.open(); Socket second = lab.open(); Socket third = lab.open()) {
                writeName(first, "alice");
                writeName(second, "alice");
                writeName(third, "bob");
                alice = LabServer.readResponse(first);
                aliceAgain = LabServer.readResponse(second);
                bob = LabServer.readResponse(third);
            }
            assertArrayEquals(alice[0], aliceAgain[0]);
            assertArrayEquals(alice[1], aliceAgain[1]);
            assertFalse(java.util.Arrays.equals(alice[0], bob[0]));
            String cert = new String(alice[1], StandardCharsets.US_ASCII);
            assertTrue(cert.contains("BEGIN CERTIFICATE"));
        }
    }

    private static void writeName(Socket socket, String name) throws Exception {
        socket.getOutputStream().write((name + "\0").getBytes(StandardCharsets.US_ASCII));
        socket.getOutputStream().flush();
    }
}
