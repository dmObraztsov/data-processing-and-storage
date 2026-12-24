package keyservice.server;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import keyservice.support.LabServer;
import org.junit.jupiter.api.Test;

class NioServerTest {
    static {
        System.setProperty("keyservice.clientKeyBits", "512");
    }

    @Test
    void acceptsRequestAndClosesAfterTheResponse() throws Exception {
        try (LabServer lab = LabServer.start(true); Socket socket = lab.open()) {
            socket.getOutputStream().write("nio\0".getBytes(StandardCharsets.US_ASCII));
            socket.getOutputStream().flush();
            byte[][] response = LabServer.readResponse(socket);
            String key = new String(response[0], StandardCharsets.US_ASCII);
            String cert = new String(response[1], StandardCharsets.US_ASCII);
            assertTrue(key.contains("BEGIN PRIVATE KEY"));
            assertTrue(cert.contains("BEGIN CERTIFICATE"));
            assertEquals(-1, socket.getInputStream().read());
        }
    }

    @Test
    void servesTenClientsAtOnce() throws Exception {
        int clients = 10;
        try (LabServer lab = LabServer.start(true)) {
            ExecutorService callers = Executors.newFixedThreadPool(clients);
            try {
                List<Future<Reply>> pending = new ArrayList<>();
                for (int i = 0; i < clients; i++) {
                    String name = "user-" + (i % 4);
                    pending.add(callers.submit(() -> request(lab, name)));
                }
                Map<String, Reply> firstByName = new HashMap<>();
                for (Future<Reply> future : pending) {
                    Reply reply = future.get(20, TimeUnit.SECONDS);
                    assertTrue(new String(reply.key(), StandardCharsets.US_ASCII).contains("BEGIN PRIVATE KEY"));
                    assertTrue(new String(reply.certificate(), StandardCharsets.US_ASCII).contains("BEGIN CERTIFICATE"));
                    Reply previous = firstByName.putIfAbsent(reply.name(), reply);
                    if (previous != null) {
                        assertArrayEquals(previous.key(), reply.key());
                        assertArrayEquals(previous.certificate(), reply.certificate());
                    }
                }
                assertEquals(4, firstByName.size());
                assertFalse(java.util.Arrays.equals(
                        firstByName.get("user-0").key(),
                        firstByName.get("user-1").key()
                ));
            } finally {
                callers.shutdownNow();
            }
        }
    }

    private static Reply request(LabServer lab, String name) throws Exception {
        try (Socket socket = lab.open()) {
            socket.setSoTimeout(20_000);
            socket.getOutputStream().write((name + "\0").getBytes(StandardCharsets.US_ASCII));
            socket.getOutputStream().flush();
            byte[][] response = LabServer.readResponse(socket);
            return new Reply(name, response[0], response[1]);
        }
    }

    private record Reply(String name, byte[] key, byte[] certificate) {
    }
}
