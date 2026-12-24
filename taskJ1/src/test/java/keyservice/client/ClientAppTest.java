package keyservice.client;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import keyservice.support.LabServer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ClientAppTest {
    static {
        System.setProperty("keyservice.clientKeyBits", "512");
    }

    @TempDir
    Path dir;

    @Test
    void savesKeyAndCertificate() throws Exception {
        Path key = dir.resolve("dana.key");
        Path crt = dir.resolve("dana.crt");
        try (LabServer lab = LabServer.start(true)) {
            ClientApp.run(new String[]{
                    "--host", "127.0.0.1",
                    "--port", Integer.toString(lab.port),
                    "--name", "dana",
                    "--key", key.toString(),
                    "--crt", crt.toString()
            });
        }
        assertTrue(Files.readString(key).contains("BEGIN PRIVATE KEY"));
        assertTrue(Files.readString(crt).contains("BEGIN CERTIFICATE"));
    }

    @Test
    void abortSkipsTheFiles() throws Exception {
        Path key = dir.resolve("erin.key");
        Path crt = dir.resolve("erin.crt");
        try (LabServer lab = LabServer.start(true)) {
            ClientApp.run(new String[]{
                    "--host", "127.0.0.1",
                    "--port", Integer.toString(lab.port),
                    "--name", "erin",
                    "--abort",
                    "--key", key.toString(),
                    "--crt", crt.toString()
            });
            Path againKey = dir.resolve("erin2.key");
            Path againCrt = dir.resolve("erin2.crt");
            ClientApp.run(new String[]{
                    "--host", "127.0.0.1",
                    "--port", Integer.toString(lab.port),
                    "--name", "erin",
                    "--delay", "1",
                    "--key", againKey.toString(),
                    "--crt", againCrt.toString()
            });
            assertTrue(Files.readString(againKey).contains("BEGIN PRIVATE KEY"));
            assertTrue(Files.size(againCrt) > 0);
        }
        assertFalse(Files.exists(key));
        assertFalse(Files.exists(crt));
    }

    @Test
    void delayedClientsReceiveKeysAfterWaiting() throws Exception {
        int clients = 6;
        try (LabServer lab = LabServer.start(true)) {
            ExecutorService callers = Executors.newFixedThreadPool(clients);
            try {
                List<Future<?>> pending = new ArrayList<>();
                for (int i = 0; i < clients; i++) {
                    String name = (i % 2 == 0) ? "slow-a" : "slow-b";
                    Path key = dir.resolve("slow-" + i + ".key");
                    Path crt = dir.resolve("slow-" + i + ".crt");
                    pending.add(callers.submit(() -> {
                        ClientApp.run(new String[]{
                                "--host", "127.0.0.1",
                                "--port", Integer.toString(lab.port),
                                "--name", name,
                                "--delay", "1",
                                "--key", key.toString(),
                                "--crt", crt.toString()
                        });
                        return null;
                    }));
                }
                for (Future<?> future : pending) {
                    future.get(20, TimeUnit.SECONDS);
                }
            } finally {
                callers.shutdownNow();
            }
        }

        byte[] keyA = Files.readAllBytes(dir.resolve("slow-0.key"));
        byte[] keyB = Files.readAllBytes(dir.resolve("slow-1.key"));
        assertFalse(java.util.Arrays.equals(keyA, keyB));
        for (int i = 0; i < clients; i++) {
            Path key = dir.resolve("slow-" + i + ".key");
            Path crt = dir.resolve("slow-" + i + ".crt");
            assertTrue(Files.readString(key).contains("BEGIN PRIVATE KEY"));
            assertTrue(Files.readString(crt).contains("BEGIN CERTIFICATE"));
            assertArrayEquals((i % 2 == 0) ? keyA : keyB, Files.readAllBytes(key));
        }
    }

    @Test
    void requiresHostAndName() {
        assertThrows(IllegalArgumentException.class, () -> ClientApp.run(new String[]{"--name", "x"}));
        assertThrows(IllegalArgumentException.class,
                () -> ClientApp.run(new String[]{"--host", "127.0.0.1"}));
    }
}
