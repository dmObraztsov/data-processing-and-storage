package keyservice.crypto;

import java.nio.ByteBuffer;
import keyservice.protocol.Protocol;

public record KeyMaterial(byte[] privateKeyPem, byte[] certificatePem) {
    public ByteBuffer toWire() {
        return Protocol.encodeResponse(privateKeyPem, certificatePem);
    }
}
