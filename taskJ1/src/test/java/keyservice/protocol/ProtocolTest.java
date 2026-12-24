package keyservice.protocol;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;

class ProtocolTest {
    @Test
    void encodesLengthPrefixedPemBlocks() {
        byte[] key = "KEY".getBytes(StandardCharsets.US_ASCII);
        byte[] cert = "CRT".getBytes(StandardCharsets.US_ASCII);
        ByteBuffer buf = Protocol.encodeResponse(key, cert);

        assertEquals(3, buf.getInt());
        byte[] keyOut = new byte[3];
        buf.get(keyOut);
        assertArrayEquals(key, keyOut);
        assertEquals(3, buf.getInt());
        byte[] certOut = new byte[3];
        buf.get(certOut);
        assertArrayEquals(cert, certOut);
        assertEquals(0, buf.remaining());
    }

    @Test
    void rejectsOversizedPayload() {
        byte[] huge = new byte[Protocol.MAX_PAYLOAD + 1];
        byte[] small = new byte[]{1};
        assertThrows(IllegalArgumentException.class, () -> Protocol.encodeResponse(huge, small));
    }

    @Test
    void acceptsPrintableAsciiAndRejectsTheRest() {
        Protocol.requireAsciiName("alice");
        Protocol.requireAsciiName("a".repeat(Protocol.MAX_NAME_BYTES));

        assertThrows(IllegalArgumentException.class, () -> Protocol.requireAsciiName(""));
        assertThrows(IllegalArgumentException.class, () -> Protocol.requireAsciiName("a\nb"));
        assertThrows(IllegalArgumentException.class, () -> Protocol.requireAsciiName("аня"));
        assertThrows(IllegalArgumentException.class,
                () -> Protocol.requireAsciiName("a".repeat(Protocol.MAX_NAME_BYTES + 1)));
    }
}
