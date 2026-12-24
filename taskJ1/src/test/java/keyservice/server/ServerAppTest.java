package keyservice.server;

import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.Test;

class ServerAppTest {
    @Test
    void helpReturnsWithoutBinding() throws Exception {
        ServerApp.run(new String[]{"--help"});
    }

    @Test
    void missingIssuerIsRejected() {
        assertThrows(IllegalArgumentException.class, () -> ServerApp.run(new String[]{"--port", "9"}));
    }
}
