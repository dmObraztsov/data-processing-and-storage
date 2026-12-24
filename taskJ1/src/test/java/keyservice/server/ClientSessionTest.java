package keyservice.server;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;

import java.io.InputStream;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import keyservice.crypto.KeyMaterial;
import keyservice.support.LabServer;
import org.junit.jupiter.api.Test;

class ClientSessionTest {
    @Test
    void assemblesNameAcrossReads() throws Exception {
        try (LabServer lab = LabServer.start(false); Socket socket = lab.open()) {
            socket.getOutputStream().write("al".getBytes(StandardCharsets.US_ASCII));
            socket.getOutputStream().flush();
            Thread.sleep(100);
            socket.getOutputStream().write("ice\0".getBytes(StandardCharsets.US_ASCII));
            socket.getOutputStream().flush();
            Thread.sleep(200);

            KeyMaterial material = lab.certificates.issueFor("alice");
            lab.repository.complete("alice", material);
            byte[][] response = LabServer.readResponse(socket);
            assertArrayEquals(material.privateKeyPem(), response[0]);
            assertArrayEquals(material.certificatePem(), response[1]);
        }
    }

    @Test
    void closesOnNonPrintableByteAndEmptyName() throws Exception {
        try (LabServer lab = LabServer.start(false)) {
            try (Socket bad = lab.open()) {
                bad.getOutputStream().write(new byte[]{0x01});
                bad.getOutputStream().flush();
                assertEquals(-1, bad.getInputStream().read());
            }
            try (Socket empty = lab.open()) {
                empty.getOutputStream().write(0);
                empty.getOutputStream().flush();
                assertEquals(-1, empty.getInputStream().read());
            }
        }
    }

    @Test
    void closesWhenNameExceedsLimit() throws Exception {
        try (LabServer lab = LabServer.start(false); Socket socket = lab.open()) {
            byte[] tooLong = "a".repeat(keyservice.protocol.Protocol.MAX_NAME_BYTES + 1)
                    .getBytes(StandardCharsets.US_ASCII);
            socket.getOutputStream().write(tooLong);
            socket.getOutputStream().flush();
            InputStream in = socket.getInputStream();
            assertEquals(-1, in.read());
        }
    }
}
