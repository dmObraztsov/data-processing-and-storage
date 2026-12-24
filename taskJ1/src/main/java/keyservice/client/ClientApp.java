package keyservice.client;

import java.io.DataInputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import keyservice.cli.Cli;
import keyservice.protocol.Protocol;

public final class ClientApp {
    private ClientApp() {
    }

    public static void run(String[] args) throws Exception {
        Cli cli = Cli.parse(args);
        if (cli.helpRequested()) {
            printHelp();
            return;
        }
        String host = cli.get("host").or(() -> cli.get("server")).orElseThrow(
                () -> new IllegalArgumentException("Missing --host")
        );
        int port = cli.getInt("port", 9090);
        String name = cli.require("name");
        Protocol.requireAsciiName(name);

        int delaySeconds = cli.getInt("delay", 0);
        boolean abort = cli.flag("abort");
        Path keyOut = cli.getPath("key", Path.of(sanitizeFile(name) + ".key"));
        Path crtOut = cli.getPath("crt", Path.of(sanitizeFile(name) + ".crt"));

        byte[] request = (name + '\0').getBytes(StandardCharsets.US_ASCII);
        try (Socket socket = new Socket()) {
            socket.connect(new InetSocketAddress(host, port), 10_000);
            OutputStream out = socket.getOutputStream();
            out.write(request);
            out.flush();

            if (abort) {
                System.err.println("Aborting without reading the response (--abort)");
                return;
            }
            if (delaySeconds > 0) {
                System.err.println("Delaying " + delaySeconds + "s before reading the response");
                Thread.sleep(Duration.ofSeconds(delaySeconds).toMillis());
            }

            DataInputStream in = new DataInputStream(socket.getInputStream());
            byte[] keyPem = readChunk(in);
            byte[] crtPem = readChunk(in);
            Files.write(keyOut, keyPem);
            Files.write(crtOut, crtPem);
            System.out.println("Wrote " + keyOut.toAbsolutePath());
            System.out.println("Wrote " + crtOut.toAbsolutePath());
        }
    }

    private static byte[] readChunk(DataInputStream in) throws IOException {
        int length;
        try {
            length = in.readInt();
        } catch (EOFException e) {
            throw new IOException("Server closed the connection before sending a complete response", e);
        }
        if (length <= 0 || length > Protocol.MAX_PAYLOAD) {
            throw new IOException("Invalid PEM length: " + length);
        }
        byte[] data = in.readNBytes(length);
        if (data.length != length) {
            throw new IOException("Truncated PEM payload");
        }
        return data;
    }

    private static String sanitizeFile(String name) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < name.length(); i++) {
            char c = name.charAt(i);
            if (Character.isLetterOrDigit(c) || c == '-' || c == '_') {
                sb.append(c);
            } else {
                sb.append('_');
            }
        }
        return sb.isEmpty() ? "client" : sb.toString();
    }

    private static void printHelp() {
        System.out.println("""
                client — request an RSA key pair and X.509 certificate

                Required:
                  --host <addr>     server IP or DNS name
                  --name <ascii>    subject name sent to the server (NUL-terminated on the wire)

                Optional:
                  --port <n>        server port (default 9090)
                  --key <file>      output private key PEM (default: <name>.key)
                  --crt <file>      output certificate PEM (default: <name>.crt)
                  --delay <sec>     sleep after sending the request, before reading the response
                  --abort           exit immediately after sending, without reading the response

                Examples:
                  java -jar rsa-key-service.jar client --host 127.0.0.1 --port 9090 --name alice
                  java -jar rsa-key-service.jar client --host lab-pc --name bob --delay 15
                  java -jar rsa-key-service.jar client --host lab-pc --name carol --abort
                """);
    }
}
