package keyservice;

import keyservice.client.ClientApp;
import keyservice.initca.InitCaApp;
import keyservice.server.ServerApp;

public final class Main {
    private Main() {
    }

    public static void main(String[] args) throws Exception {
        if (args.length == 0 || isHelp(args[0])) {
            printUsage();
            return;
        }
        String command = args[0];
        String[] rest = java.util.Arrays.copyOfRange(args, 1, args.length);
        switch (command) {
            case "server" -> ServerApp.run(rest);
            case "client" -> ClientApp.run(rest);
            case "init-ca" -> InitCaApp.run(rest);
            default -> {
                System.err.println("Unknown command: " + command);
                printUsage();
                System.exit(2);
            }
        }
    }

    private static boolean isHelp(String arg) {
        return "-h".equals(arg) || "--help".equals(arg) || "help".equals(arg);
    }

    private static void printUsage() {
        System.out.println("""
                RSA key microservice (lab).

                Commands:
                  init-ca   Generate CA private key (and optional self-signed CA cert)
                  server    Start TCP key-issuing server
                  client    Request a key pair and save .key / .crt

                java -jar rsa-key-service.jar <command> --help
                """);
    }
}
