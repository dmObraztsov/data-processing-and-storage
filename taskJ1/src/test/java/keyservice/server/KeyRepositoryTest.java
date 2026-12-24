package keyservice.server;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;

import java.io.IOException;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import keyservice.crypto.KeyMaterial;
import keyservice.support.LabServer;
import org.junit.jupiter.api.Test;

class KeyRepositoryTest {
    @Test
    void waitersAndLaterClientsShareOneResult() throws Exception {
        try (LabServer lab = LabServer.start(false)) {
            try (Socket first = lab.open(); Socket second = lab.open()) {
                send(first, "alice");
                send(second, "alice");
                Thread.sleep(200);

                KeyMaterial material = lab.certificates.issueFor("alice");
                lab.repository.complete("alice", material);

                byte[][] fromFirst = LabServer.readResponse(first);
                byte[][] fromSecond = LabServer.readResponse(second);
                assertArrayEquals(material.privateKeyPem(), fromFirst[0]);
                assertArrayEquals(material.certificatePem(), fromFirst[1]);
                assertArrayEquals(fromFirst[0], fromSecond[0]);
                assertArrayEquals(fromFirst[1], fromSecond[1]);

                try (Socket third = lab.open()) {
                    send(third, "alice");
                    byte[][] cached = LabServer.readResponse(third);
                    assertArrayEquals(material.privateKeyPem(), cached[0]);
                    assertArrayEquals(material.certificatePem(), cached[1]);
                }
            }
        }
    }

    @Test
    void cachedNameIsStableAcrossConnections() throws Exception {
        try (LabServer lab = LabServer.start(false)) {
            KeyMaterial material = lab.certificates.issueFor("bob");
            lab.repository.complete("bob", material);

            try (Socket first = lab.open(); Socket second = lab.open()) {
                send(first, "bob");
                send(second, "bob");
                assertArrayEquals(material.privateKeyPem(), LabServer.readResponse(first)[0]);
                assertArrayEquals(material.certificatePem(), LabServer.readResponse(second)[1]);
            }

            lab.repository.fail("bob", new IllegalStateException("should ignore completed name"));
            try (Socket third = lab.open()) {
                send(third, "bob");
                assertArrayEquals(material.privateKeyPem(), LabServer.readResponse(third)[0]);
            }
        }
    }

    @Test
    void failureClosesClientsWaitingForThatName() throws Exception {
        try (LabServer lab = LabServer.start(false)) {
            try (Socket socket = lab.open()) {
                send(socket, "carol");
                long deadline = System.currentTimeMillis() + 2_000;
                while (System.currentTimeMillis() < deadline) {
                    lab.repository.fail("carol", new IllegalStateException("boom"));
                    Thread.sleep(20);
                }
                int next = socket.getInputStream().read();
                org.junit.jupiter.api.Assertions.assertEquals(-1, next);
            }
        }
    }

    private static void send(Socket socket, String name) throws IOException {
        socket.getOutputStream().write((name + "\0").getBytes(StandardCharsets.US_ASCII));
        socket.getOutputStream().flush();
    }
}
