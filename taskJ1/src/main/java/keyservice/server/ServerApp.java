package keyservice.server;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.PrivateKey;
import java.security.Security;
import java.util.Properties;
import java.util.logging.Logger;
import keyservice.cli.Cli;
import keyservice.crypto.Pem;
import keyservice.crypto.RsaCertificateService;
import org.bouncycastle.jce.provider.BouncyCastleProvider;

public final class ServerApp {
    private static final Logger LOG = Logger.getLogger(ServerApp.class.getName());

    private ServerApp() {
    }

    public static void run(String[] args) throws Exception {
        Cli cli = Cli.parse(args);
        if (cli.helpRequested()) {
            printHelp();
            return;
        }
        Properties properties = new Properties();
        cli.get("config").ifPresent(path -> loadProperties(properties, Path.of(path)));
        cli.applyTo(properties);

        String bind = properties.getProperty("bind", "0.0.0.0");
        int port = Integer.parseInt(properties.getProperty("port", "9090"));
        int workers = Integer.parseInt(properties.getProperty(
                "workers",
                String.valueOf(Math.max(1, Runtime.getRuntime().availableProcessors()))
        ));
        String issuer = required(properties, "issuer");
        Path caKeyPath = Path.of(required(properties, "ca-key"));

        if (Security.getProvider(BouncyCastleProvider.PROVIDER_NAME) == null) {
            Security.addProvider(new BouncyCastleProvider());
        }

        PrivateKey caKey = Pem.readPrivateKey(caKeyPath);
        RsaCertificateService certificates = new RsaCertificateService(issuer, caKey);
        KeyGenerationPool pool = new KeyGenerationPool(workers, certificates);
        KeyRepository repository = new KeyRepository(pool);
        pool.setRepository(repository);
        pool.start();

        NioServer server = new NioServer(bind, port, repository);
        Thread ioThread = new Thread(server, "nio-selector");
        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            LOG.info("Shutting down");
            server.stop();
            pool.shutdown();
        }));
        LOG.info(() -> "Issuer=" + issuer + " workers=" + workers + " caKey=" + caKeyPath.toAbsolutePath());
        ioThread.start();
        ioThread.join();
    }

    private static String required(Properties properties, String key) {
        String value = properties.getProperty(key);
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException("Missing required setting --" + key + " (or config file key " + key + ")");
        }
        return value.trim();
    }

    private static void loadProperties(Properties properties, Path path) {
        try (InputStream in = Files.newInputStream(path)) {
            properties.load(in);
        } catch (IOException e) {
            throw new IllegalArgumentException("Cannot read config " + path, e);
        }
    }

    private static void printHelp() {
        System.out.println("""
                server — TCP RSA key issuer

                Required:
                  --issuer <DN>       X.500 Issuer Name, e.g. CN=LabCA,O=University
                  --ca-key <file>     CA private key PEM (PKCS#8 or PKCS#1)

                Optional:
                  --port <n>          listen port (default 9090)
                  --bind <addr>       bind address (default 0.0.0.0, reachable from other hosts)
                  --workers <n>       generating threads (default: CPU count)
                  --config <file>     Java properties file; CLI overrides file values

                Example:
                  java -jar rsa-key-service.jar server --port 9090 --workers 4 \\
                    --issuer "CN=LabCA" --ca-key ca.key
                """);
    }
}
