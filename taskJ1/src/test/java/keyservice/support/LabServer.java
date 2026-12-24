package keyservice.support;

import java.io.DataInputStream;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.PrivateKey;
import java.util.concurrent.TimeUnit;
import keyservice.crypto.RsaCertificateService;
import keyservice.server.KeyGenerationPool;
import keyservice.server.KeyRepository;
import keyservice.server.NioServer;

/** Loopback server for tests. Client RSA size follows keyservice.clientKeyBits. */
public final class LabServer implements AutoCloseable {
    public final int port;
    public final KeyRepository repository;
    public final RsaCertificateService certificates;
    private final KeyGenerationPool pool;
    private final NioServer nio;
    private final Thread thread;

    private LabServer(
            int port,
            KeyRepository repository,
            RsaCertificateService certificates,
            KeyGenerationPool pool,
            NioServer nio,
            Thread thread
    ) {
        this.port = port;
        this.repository = repository;
        this.certificates = certificates;
        this.pool = pool;
        this.nio = nio;
        this.thread = thread;
    }

    public static LabServer start(boolean startWorkers) throws Exception {
        System.setProperty("keyservice.clientKeyBits", "512");
        PrivateKey caKey = caKey();
        RsaCertificateService certificates = new RsaCertificateService("CN=LabCA", caKey);
        KeyGenerationPool pool = new KeyGenerationPool(2, certificates);
        KeyRepository repository = new KeyRepository(pool);
        pool.setRepository(repository);
        if (startWorkers) {
            pool.start();
        }
        int port = freePort();
        NioServer nio = new NioServer("127.0.0.1", port, repository);
        Thread thread = new Thread(nio, "test-nio-" + port);
        thread.start();
        waitUntilAccepting(port);
        return new LabServer(port, repository, certificates, pool, nio, thread);
    }

    public Socket open() throws IOException {
        Socket socket = new Socket();
        socket.connect(new InetSocketAddress("127.0.0.1", port), 2_000);
        socket.setSoTimeout(5_000);
        return socket;
    }

    public static byte[][] readResponse(Socket socket) throws IOException {
        DataInputStream in = new DataInputStream(socket.getInputStream());
        byte[] key = readChunk(in);
        byte[] cert = readChunk(in);
        return new byte[][]{key, cert};
    }

    private static byte[] readChunk(DataInputStream in) throws IOException {
        int length = in.readInt();
        return in.readNBytes(length);
    }

    @Override
    public void close() throws InterruptedException {
        nio.stop();
        pool.shutdown();
        thread.join(5_000);
    }

    private static PrivateKey caKey() throws Exception {
        KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
        generator.initialize(512);
        KeyPair pair = generator.generateKeyPair();
        return pair.getPrivate();
    }

    private static int freePort() throws IOException {
        try (ServerSocket socket = new ServerSocket(0)) {
            return socket.getLocalPort();
        }
    }

    private static void waitUntilAccepting(int port) throws Exception {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        IOException last = null;
        while (System.nanoTime() < deadline) {
            try (Socket socket = new Socket()) {
                socket.connect(new InetSocketAddress("127.0.0.1", port), 200);
                return;
            } catch (IOException e) {
                last = e;
                Thread.sleep(20);
            }
        }
        throw new IllegalStateException("test server did not accept connections", last);
    }
}
