package keyservice.protocol;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;

public final class Protocol {
    public static final int MAX_NAME_BYTES = 1024;
    public static final int MAX_PAYLOAD = 1024 * 1024;

    private Protocol() {
    }

    public static ByteBuffer encodeResponse(byte[] keyPem, byte[] certPem) {
        if (keyPem.length > MAX_PAYLOAD || certPem.length > MAX_PAYLOAD) {
            throw new IllegalArgumentException("PEM payload too large");
        }
        ByteBuffer buf = ByteBuffer.allocate(8 + keyPem.length + certPem.length);
        buf.putInt(keyPem.length);
        buf.put(keyPem);
        buf.putInt(certPem.length);
        buf.put(certPem);
        buf.flip();
        return buf;
    }

    public static void requireAsciiName(String name) {
        byte[] raw = name.getBytes(StandardCharsets.US_ASCII);
        String roundTrip = new String(raw, StandardCharsets.US_ASCII);
        if (!roundTrip.equals(name)) {
            throw new IllegalArgumentException("Name must be ASCII");
        }
        for (int i = 0; i < name.length(); i++) {
            char c = name.charAt(i);
            if (c < 0x20 || c > 0x7E) {
                throw new IllegalArgumentException("Name must be printable ASCII");
            }
        }
        if (name.isEmpty()) {
            throw new IllegalArgumentException("Name must not be empty");
        }
        if (raw.length > MAX_NAME_BYTES) {
            throw new IllegalArgumentException("Name is too long");
        }
    }
}
