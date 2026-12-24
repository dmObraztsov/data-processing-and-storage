package keyservice.server;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.SelectionKey;
import java.nio.channels.SocketChannel;
import java.nio.charset.StandardCharsets;
import java.util.logging.Level;
import java.util.logging.Logger;
import keyservice.crypto.KeyMaterial;
import keyservice.protocol.Protocol;

public final class ClientSession {
    private static final Logger LOG = Logger.getLogger(ClientSession.class.getName());

    enum State {
        READING_NAME,
        AWAITING_KEYS,
        WRITING,
        CLOSED
    }

    private final NioServer server;
    private final SocketChannel channel;
    private final ByteBuffer readBuffer = ByteBuffer.allocate(Protocol.MAX_NAME_BYTES + 1);
    private final StringBuilder nameBuilder = new StringBuilder();

    private volatile State state = State.READING_NAME;
    private SelectionKey key;
    private ByteBuffer writeBuffer;

    ClientSession(NioServer server, SocketChannel channel) {
        this.server = server;
        this.channel = channel;
    }

    void attach(SelectionKey key) {
        this.key = key;
    }

    SocketChannel channel() {
        return channel;
    }

    boolean isOpen() {
        return state != State.CLOSED && channel.isOpen();
    }

    void readable() throws IOException {
        if (state != State.READING_NAME) {
            close();
            return;
        }
        int n = channel.read(readBuffer);
        if (n == -1) {
            close();
            return;
        }
        readBuffer.flip();
        while (readBuffer.hasRemaining()) {
            byte b = readBuffer.get();
            if (b == 0) {
                String name = nameBuilder.toString();
                readBuffer.compact();
                acceptName(name);
                return;
            }
            if (b < 0x20 || b > 0x7E) {
                LOG.warning("Non-ASCII name from " + channel.getRemoteAddress());
                close();
                return;
            }
            if (nameBuilder.length() >= Protocol.MAX_NAME_BYTES) {
                LOG.warning("Name too long from " + channel.getRemoteAddress());
                close();
                return;
            }
            nameBuilder.append((char) (b & 0xFF));
        }
        readBuffer.compact();
    }

    private void acceptName(String name) {
        if (name.isEmpty()) {
            close();
            return;
        }
        try {
            Protocol.requireAsciiName(name);
        } catch (IllegalArgumentException e) {
            close();
            return;
        }
        state = State.AWAITING_KEYS;
        if (key != null && key.isValid()) {
            key.interestOps(0);
        }
        LOG.fine(() -> "Request name=" + name + " from " + remote());
        server.repository().request(name, this);
    }

    public void deliver(KeyMaterial material) {
        if (!isOpen()) {
            return;
        }
        server.enqueueWrite(this, material.toWire());
    }

    public void fail(Throwable error) {
        LOG.log(Level.WARNING, "Closing client after generation error: " + remote(), error);
        server.enqueueClose(this);
    }

    void beginWrite(ByteBuffer payload) {
        if (!isOpen()) {
            return;
        }
        this.writeBuffer = payload;
        this.state = State.WRITING;
        if (key != null && key.isValid()) {
            key.interestOps(SelectionKey.OP_WRITE);
        }
    }

    void writable() throws IOException {
        if (state != State.WRITING || writeBuffer == null) {
            return;
        }
        channel.write(writeBuffer);
        if (!writeBuffer.hasRemaining()) {
            close();
        }
    }

    void close() {
        state = State.CLOSED;
        if (key != null) {
            key.cancel();
        }
        try {
            channel.close();
        } catch (IOException ignored) {
            // already closing
        }
    }

    private String remote() {
        try {
            return String.valueOf(channel.getRemoteAddress());
        } catch (IOException e) {
            return "unknown";
        }
    }

    @SuppressWarnings("unused")
    private static String ascii(byte[] bytes) {
        return new String(bytes, StandardCharsets.US_ASCII);
    }
}
