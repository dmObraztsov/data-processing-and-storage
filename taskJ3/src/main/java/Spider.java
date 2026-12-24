import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;


public class Spider {

    private static final int ATTEMPTS = 5;
    private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(30);

    private final HttpClient client;
    private final String base;
    private final ExecutorService executor;
    private final Set<String> visited = ConcurrentHashMap.newKeySet();
    private final ConcurrentLinkedQueue<String> messages = new ConcurrentLinkedQueue<>();
    private final AtomicInteger inflight = new AtomicInteger();
    private final AtomicInteger completed = new AtomicInteger();
    private final CountDownLatch done = new CountDownLatch(1);
    private final AtomicReference<Throwable> error = new AtomicReference<>();

    public static void main(String[] args) throws Exception {
        String base = args.length > 0 ? args[0] : "http://127.0.0.1:8080";
        if (base.endsWith("/")) {
            base = base.substring(0, base.length() - 1);
        }

        HttpClient client = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(10))
                .build();

        long started = System.nanoTime();
        List<String> messages;
        try (ExecutorService executor = Executors.newThreadPerTaskExecutor(
                Thread.ofVirtual().name("spider-", 0).factory())) {
            Spider spider = new Spider(client, base, executor);
            spider.schedule("/");
            if (!spider.done.await(4, TimeUnit.MINUTES)) {
                throw new IllegalStateException("Обход не завершился за 4 минуты");
            }
            Throwable failure = spider.error.get();
            if (failure != null) {
                throw new IllegalStateException("Не удалось прочитать один из URL", failure);
            }
            messages = new ArrayList<>(spider.messages);
        }

        Collections.sort(messages);
        StringBuilder out = new StringBuilder();
        for (String message : messages) {
            out.append(message).append(System.lineSeparator());
        }
        System.out.print(out);

        double seconds = (System.nanoTime() - started) / 1_000_000_000.0;
        System.err.printf("Собрано сообщений: %d за %.1f с%n", messages.size(), seconds);
    }

    private Spider(HttpClient client, String base, ExecutorService executor) {
        this.client = client;
        this.base = base;
        this.executor = executor;
    }

    private void schedule(String path) {
        if (!visited.add(path)) {
            return;
        }
        inflight.incrementAndGet();
        executor.submit(() -> {
            try {
                Node node = fetch(path);
                messages.add(node.message());
                int n = completed.incrementAndGet();
                if (n % 100 == 0) {
                    System.err.println("Получено ответов: " + n);
                }
                for (String successor : node.successors()) {
                    schedule(normalize(successor));
                }
            } catch (Exception e) {
                error.compareAndSet(null, e);
            } finally {
                if (inflight.decrementAndGet() == 0) {
                    done.countDown();
                }
            }
        });
    }

    private Node fetch(String path) throws IOException, InterruptedException {
        HttpRequest request = HttpRequest.newBuilder(URI.create(base + path))
                .timeout(REQUEST_TIMEOUT)
                .header("Accept", "application/json")
                .GET()
                .build();

        Exception last = null;
        for (int attempt = 1; attempt <= ATTEMPTS; attempt++) {
            try {
                HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());
                if (response.statusCode() == 200) {
                    return Node.parse(response.body());
                }
                last = new IOException("HTTP " + response.statusCode() + " для " + path + ": " + response.body());
            } catch (IOException e) {
                last = e;
            }
            if (attempt < ATTEMPTS) {
                Thread.sleep(200L * attempt);
            }
        }
        if (last instanceof IOException io) {
            throw io;
        }
        throw new IOException("Не удалось запросить " + path, last);
    }

    static String normalize(String successor) {
        if (successor.startsWith("/")) {
            return successor;
        }
        return "/" + successor;
    }

    record Node(String message, List<String> successors) {
        static Node parse(String json) {
            int messageValue = afterKey(json, "message");
            int successorsValue = afterKey(json, "successors");
            return new Node(readString(json, messageValue), readStringArray(json, successorsValue));
        }

        private static int afterKey(String json, String key) {
            String needle = "\"" + key + "\"";
            int at = json.indexOf(needle);
            if (at < 0) {
                throw new IllegalArgumentException("В ответе нет поля " + key + ": " + json);
            }
            int colon = json.indexOf(':', at + needle.length());
            if (colon < 0) {
                throw new IllegalArgumentException("Повреждённый JSON: " + json);
            }
            return skipWs(json, colon + 1);
        }

        private static String readString(String json, int i) {
            if (i >= json.length() || json.charAt(i) != '"') {
                throw new IllegalArgumentException("Ожидалась строка в JSON: " + json);
            }
            StringBuilder value = new StringBuilder();
            for (int p = i + 1; p < json.length(); p++) {
                char c = json.charAt(p);
                if (c == '"') {
                    return value.toString();
                }
                if (c == '\\') {
                    if (p + 1 >= json.length()) {
                        throw new IllegalArgumentException("Обрезанный escape в JSON: " + json);
                    }
                    char escaped = json.charAt(++p);
                    value.append(switch (escaped) {
                        case '"', '\\', '/' -> escaped;
                        case 'b' -> '\b';
                        case 'f' -> '\f';
                        case 'n' -> '\n';
                        case 'r' -> '\r';
                        case 't' -> '\t';
                        case 'u' -> {
                            if (p + 4 >= json.length()) {
                                throw new IllegalArgumentException("Обрезанный \\u в JSON: " + json);
                            }
                            int code = Integer.parseInt(json.substring(p + 1, p + 5), 16);
                            p += 4;
                            yield (char) code;
                        }
                        default -> throw new IllegalArgumentException("Неизвестный escape \\" + escaped);
                    });
                } else {
                    value.append(c);
                }
            }
            throw new IllegalArgumentException("Незакрытая строка в JSON: " + json);
        }

        private static List<String> readStringArray(String json, int i) {
            if (i >= json.length() || json.charAt(i) != '[') {
                throw new IllegalArgumentException("Ожидался массив successors: " + json);
            }
            List<String> values = new ArrayList<>();
            int p = skipWs(json, i + 1);
            if (p < json.length() && json.charAt(p) == ']') {
                return values;
            }
            while (p < json.length()) {
                p = skipWs(json, p);
                values.add(readString(json, p));
                p = json.indexOf('"', p + 1);
                if (p < 0) {
                    throw new IllegalArgumentException("Повреждённый массив successors: " + json);
                }
                p = skipWs(json, p + 1);
                if (p < json.length() && json.charAt(p) == ']') {
                    return values;
                }
                if (p >= json.length() || json.charAt(p) != ',') {
                    throw new IllegalArgumentException("Повреждённый массив successors: " + json);
                }
                p = skipWs(json, p + 1);
            }
            throw new IllegalArgumentException("Незакрытый массив successors: " + json);
        }

        private static int skipWs(String json, int i) {
            while (i < json.length() && Character.isWhitespace(json.charAt(i))) {
                i++;
            }
            return i;
        }
    }
}
