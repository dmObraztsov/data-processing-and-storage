package keyservice.cli;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.util.Properties;
import org.junit.jupiter.api.Test;

class CliTest {
    @Test
    void readsOptionsFlagsAndDefaults() {
        Cli cli = Cli.parse(new String[]{
                "--host", "localhost",
                "--port", "9090",
                "--name=alice",
                "--abort",
                "--delay", "3"
        });

        assertEquals("localhost", cli.require("host"));
        assertEquals("alice", cli.get("name").orElseThrow());
        assertEquals(9090, cli.getInt("port", 1));
        assertEquals(3, cli.getInt("delay", 0));
        assertEquals(5, cli.getInt("missing", 5));
        assertTrue(cli.flag("abort"));
        assertFalse(cli.flag("missing"));
        assertEquals(Path.of("a.key"), cli.getPath("key", Path.of("a.key")));
    }

    @Test
    void lastValueWinsAndFillsProperties() {
        Cli cli = Cli.parse(new String[]{"--port", "1", "--port", "2", "-h"});
        assertEquals("2", cli.require("port"));
        assertTrue(cli.helpRequested());

        Properties properties = new Properties();
        properties.setProperty("port", "0");
        cli.applyTo(properties);
        assertEquals("2", properties.getProperty("port"));
    }

    @Test
    void requireRejectsMissingOption() {
        Cli cli = Cli.parse(new String[0]);
        assertThrows(IllegalArgumentException.class, () -> cli.require("name"));
    }
}
