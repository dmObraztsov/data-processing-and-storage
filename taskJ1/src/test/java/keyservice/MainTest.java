package keyservice;

import org.junit.jupiter.api.Test;

class MainTest {
    @Test
    void helpCommandsReturn() throws Exception {
        Main.main(new String[0]);
        Main.main(new String[]{"--help"});
        Main.main(new String[]{"client", "--help"});
        Main.main(new String[]{"init-ca", "--help"});
    }
}
