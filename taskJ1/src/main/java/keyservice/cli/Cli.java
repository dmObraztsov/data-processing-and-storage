package keyservice.cli;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Properties;

public final class Cli {
    private final Map<String, List<String>> options = new LinkedHashMap<>();
    private final List<String> positionals = new ArrayList<>();

    private Cli() {
    }

    public static Cli parse(String[] args) {
        Cli cli = new Cli();
        for (int i = 0; i < args.length; i++) {
            String a = args[i];
            if ("--".equals(a)) {
                for (int j = i + 1; j < args.length; j++) {
                    cli.positionals.add(args[j]);
                }
                break;
            }
            if (a.startsWith("--")) {
                String key = a.substring(2);
                String value = "true";
                if (key.contains("=")) {
                    int eq = key.indexOf('=');
                    value = key.substring(eq + 1);
                    key = key.substring(0, eq);
                } else if (i + 1 < args.length && !args[i + 1].startsWith("-")) {
                    value = args[++i];
                }
                cli.options.computeIfAbsent(key, k -> new ArrayList<>()).add(value);
            } else if (a.startsWith("-") && a.length() == 2) {
                String key = a.substring(1);
                String value = "true";
                if (i + 1 < args.length && !args[i + 1].startsWith("-")) {
                    value = args[++i];
                }
                cli.options.computeIfAbsent(key, k -> new ArrayList<>()).add(value);
            } else {
                cli.positionals.add(a);
            }
        }
        return cli;
    }

    public boolean flag(String name) {
        List<String> values = options.get(name);
        if (values == null || values.isEmpty()) {
            return false;
        }
        String v = values.get(values.size() - 1);
        return "true".equalsIgnoreCase(v) || "1".equals(v) || "yes".equalsIgnoreCase(v);
    }

    public Optional<String> get(String name) {
        List<String> values = options.get(name);
        if (values == null || values.isEmpty()) {
            return Optional.empty();
        }
        return Optional.of(values.get(values.size() - 1));
    }

    public String require(String name) {
        return get(name).orElseThrow(() -> new IllegalArgumentException("Missing required option --" + name));
    }

    public int getInt(String name, int defaultValue) {
        return get(name).map(Integer::parseInt).orElse(defaultValue);
    }

    public Path getPath(String name, Path defaultValue) {
        return get(name).map(Path::of).orElse(defaultValue);
    }

    public void applyTo(Properties properties) {
        options.forEach((k, vs) -> {
            if (!vs.isEmpty()) {
                properties.setProperty(k, vs.get(vs.size() - 1));
            }
        });
    }

    public boolean helpRequested() {
        return flag("help") || flag("h");
    }
}
