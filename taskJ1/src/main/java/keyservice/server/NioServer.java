package keyservice.server;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.StandardSocketOptions;
import java.nio.ByteBuffer;
import java.nio.channels.SelectionKey;
import java.nio.channels.Selector;
import java.nio.channels.ServerSocketChannel;
import java.nio.channels.SocketChannel;
import java.util.Iterator;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.logging.Level;
import java.util.logging.Logger;

public final class NioServer implements Runnable {
    private static final Logger LOG = Logger.getLogger(NioServer.class.getName());

    private final String bindAddress;
    private final int port;
    private final KeyRepository repository;
    private final ConcurrentLinkedQueue<Runnable> ioTasks = new ConcurrentLinkedQueue<>();

    private Selector selector;
    private ServerSocketChannel serverChannel;
    private volatile boolean running = true;

    public NioServer(String bindAddress, int port, KeyRepository repository) {
        this.bindAddress = bindAddress;
        this.port = port;
        this.repository = repository;
    }

    KeyRepository repository() {
        return repository;
    }

    public void enqueueWrite(ClientSession session, ByteBuffer payload) {
        ioTasks.offer(() -> session.beginWrite(payload));
        wakeup();
    }

    public void enqueueClose(ClientSession session) {
        ioTasks.offer(session::close);
        wakeup();
    }

    private void wakeup() {
        Selector s = selector;
        if (s != null) {
            s.wakeup();
        }
    }

    public void stop() {
        running = false;
        wakeup();
    }

    @Override
    public void run() {
        try {
            selector = Selector.open();
            serverChannel = ServerSocketChannel.open();
            serverChannel.setOption(StandardSocketOptions.SO_REUSEADDR, true);
            serverChannel.bind(new InetSocketAddress(bindAddress, port), 512);
            serverChannel.configureBlocking(false);
            serverChannel.register(selector, SelectionKey.OP_ACCEPT);
            LOG.info(() -> "Listening on " + bindAddress + ":" + port);
            loop();
        } catch (IOException e) {
            throw new IllegalStateException("NIO server failed", e);
        } finally {
            closeQuietly();
        }
    }

    private void loop() throws IOException {
        while (running) {
            drainIoTasks();
            selector.select();
            drainIoTasks();
            Iterator<SelectionKey> keys = selector.selectedKeys().iterator();
            while (keys.hasNext()) {
                SelectionKey key = keys.next();
                keys.remove();
                if (!key.isValid()) {
                    continue;
                }
                try {
                    if (key.isAcceptable()) {
                        accept();
                    }
                    if (key.isValid() && key.isReadable()) {
                        ((ClientSession) key.attachment()).readable();
                    }
                    if (key.isValid() && key.isWritable()) {
                        ((ClientSession) key.attachment()).writable();
                    }
                } catch (IOException e) {
                    LOG.log(Level.FINE, "I/O error, closing client", e);
                    closeKey(key);
                } catch (RuntimeException e) {
                    LOG.log(Level.WARNING, "Unexpected error on selection key", e);
                    closeKey(key);
                }
            }
        }
    }

    private void drainIoTasks() {
        Runnable task;
        while ((task = ioTasks.poll()) != null) {
            try {
                task.run();
            } catch (RuntimeException e) {
                LOG.log(Level.WARNING, "I/O task failed", e);
            }
        }
    }

    private void accept() throws IOException {
        SocketChannel client;
        while ((client = serverChannel.accept()) != null) {
            client.configureBlocking(false);
            client.setOption(StandardSocketOptions.TCP_NODELAY, true);
            client.setOption(StandardSocketOptions.SO_KEEPALIVE, true);
            ClientSession session = new ClientSession(this, client);
            SelectionKey key = client.register(selector, SelectionKey.OP_READ, session);
            session.attach(key);
        }
    }

    private static void closeKey(SelectionKey key) {
        Object attachment = key.attachment();
        if (attachment instanceof ClientSession session) {
            session.close();
        } else {
            key.cancel();
            try {
                if (key.channel() != null) {
                    key.channel().close();
                }
            } catch (IOException ignored) {
                // closing
            }
        }
    }

    private void closeQuietly() {
        try {
            if (serverChannel != null) {
                serverChannel.close();
            }
        } catch (IOException ignored) {
            // shutdown
        }
        try {
            if (selector != null) {
                selector.close();
            }
        } catch (IOException ignored) {
            // shutdown
        }
    }
}
