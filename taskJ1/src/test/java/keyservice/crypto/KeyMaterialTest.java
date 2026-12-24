package keyservice.crypto;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;

class KeyMaterialTest {
    @Test
    void wireFormatMatchesProtocol() {
        byte[] key = "-----BEGIN PRIVATE KEY-----\n".getBytes(StandardCharsets.US_ASCII);
        byte[] cert = "-----BEGIN CERTIFICATE-----\n".getBytes(StandardCharsets.US_ASCII);
        KeyMaterial material = new KeyMaterial(key, cert);

        ByteBuffer wire = material.toWire();
        byte[] actual = new byte[wire.remaining()];
        wire.get(actual);

        ByteBuffer expectedBuf = keyservice.protocol.Protocol.encodeResponse(key, cert);
        byte[] expected = new byte[expectedBuf.remaining()];
        expectedBuf.get(expected);
        assertArrayEquals(expected, actual);
    }
}
