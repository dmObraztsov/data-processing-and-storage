import com.sun.net.httpserver.HttpServer;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Проверки разбора ответов и обхода. Запуск: java SpiderTest
 */
public class SpiderTest {

    private static int failed;

    public static void main(String[] args) {
        check("ответ сервера разбирается в message и successors", SpiderTest::parsesServerResponse);
        check("пустые message и successors допустимы", SpiderTest::parsesEmptyFields);
        check("пробелы и другой порядок полей не мешают разбору", SpiderTest::parsesPrettyJson);
        check("в message читаются JSON-экранирования", SpiderTest::parsesEscapes);
        check("ответ без message отвергается", SpiderTest::rejectsMissingMessage);
        check("путь без слэша дополняется, готовый путь не меняется", SpiderTest::normalizesPaths);
        check("обход собирает достижимые страницы по одному разу и сортирует их", SpiderTest::crawlsAndSorts);
        check("повтор запроса дочитывает страницу после временной ошибки", SpiderTest::retriesFailedRequest);

        if (failed > 0) {
            System.err.println("Провалено тестов: " + failed);
            System.exit(1);
        }
        System.out.println("Все тесты прошли");
    }

    private static void parsesServerResponse() {
        Spider.Node node = Spider.Node.parse(
                "{\"message\":\"LIX5E\",\"successors\":[\"359\",\"36\",\"4\"]}");
        eq(node.message(), "LIX5E");
        eq(node.successors(), List.of("359", "36", "4"));
    }

    private static void parsesEmptyFields() {
        Spider.Node node = Spider.Node.parse("{\"message\":\"\",\"successors\":[]}");
        eq(node.message(), "");
        eq(node.successors(), List.of());
    }

    private static void parsesPrettyJson() {
        String json = """
                {
                  "successors": [ "path_1" , "path_2" ],
                  "message": "some text"
                }
                """;
        Spider.Node node = Spider.Node.parse(json);
        eq(node.message(), "some text");
        eq(node.successors(), List.of("path_1", "path_2"));
    }

    private static void parsesEscapes() {
        Spider.Node node = Spider.Node.parse(
                "{\"message\":\"A\\u0042\\\"\",\"successors\":[]}");
        eq(node.message(), "AB\"");
    }

    private static void rejectsMissingMessage() {
        try {
            Spider.Node.parse("{\"successors\":[]}");
        } catch (IllegalArgumentException e) {
            return;
        }
        throw new AssertionError("ответ без message должен быть отвергнут");
    }

    private static void normalizesPaths() {
        eq(Spider.normalize("359"), "/359");
        eq(Spider.normalize("/359"), "/359");
    }

    private static void crawlsAndSorts() throws Exception {
        Map<String, String> pages = Map.of(
                "/", "{\"message\":\"\",\"successors\":[\"b\",\"a\"]}",
                "/a", "{\"message\":\"a\",\"successors\":[\"/b\"]}",
                "/b", "{\"message\":\"B\",\"successors\":[]}",
                "/hidden", "{\"message\":\"nope\",\"successors\":[]}");
        List<String> lines = crawl(pages);
        eq(lines, List.of("", "B", "a"));
    }

    private static void retriesFailedRequest() throws Exception {
        AtomicInteger hits = new AtomicInteger();
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            String path = exchange.getRequestURI().getPath();
            int status = 200;
            String body = switch (path) {
                case "/" -> "{\"message\":\"root\",\"successors\":[\"flaky\"]}";
                case "/flaky" -> {
                    if (hits.incrementAndGet() == 1) {
                        status = 500;
                        yield "temporary";
                    }
                    yield "{\"message\":\"ok\",\"successors\":[]}";
                }
                default -> {
                    status = 404;
                    yield "missing";
                }
            };
            byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(status, bytes.length);
            exchange.getResponseBody().write(bytes);
            exchange.close();
        });
        server.setExecutor(Executors.newVirtualThreadPerTaskExecutor());
        server.start();
        try {
            List<String> lines = runSpider("http://127.0.0.1:" + server.getAddress().getPort());
            eq(lines, List.of("ok", "root"));
            if (hits.get() < 2) {
                throw new AssertionError("ожидался повтор запроса, обращений к /flaky: " + hits.get());
            }
        } finally {
            server.stop(0);
        }
    }

    private static List<String> crawl(Map<String, String> pages) throws Exception {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            String body = pages.get(exchange.getRequestURI().getPath());
            int status = body == null ? 404 : 200;
            byte[] bytes = (body == null ? "missing" : body).getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(status, bytes.length);
            exchange.getResponseBody().write(bytes);
            exchange.close();
        });
        server.setExecutor(Executors.newVirtualThreadPerTaskExecutor());
        server.start();
        try {
            return runSpider("http://127.0.0.1:" + server.getAddress().getPort() + "/");
        } finally {
            server.stop(0);
        }
    }

    private static List<String> runSpider(String base) throws Exception {
        PrintStream original = System.out;
        ByteArrayOutputStream captured = new ByteArrayOutputStream();
        System.setOut(new PrintStream(captured, true, StandardCharsets.UTF_8));
        try {
            Spider.main(new String[]{base});
        } finally {
            System.setOut(original);
        }
        String text = captured.toString(StandardCharsets.UTF_8);
        if (text.isEmpty()) {
            return List.of();
        }
        if (text.endsWith("\r\n")) {
            text = text.substring(0, text.length() - 2);
        } else if (text.endsWith("\n") || text.endsWith("\r")) {
            text = text.substring(0, text.length() - 1);
        }
        if (text.isEmpty()) {
            return List.of("");
        }
        return List.of(text.split("\\R", -1));
    }

    private static void check(String name, TestCase test) {
        try {
            test.run();
            System.out.println("OK  " + name);
        } catch (Throwable e) {
            failed++;
            System.out.println("FAIL  " + name);
            e.printStackTrace(System.out);
        }
    }

    private static void eq(Object actual, Object expected) {
        if (!Objects.equals(actual, expected)) {
            throw new AssertionError("ожидалось " + expected + ", получено " + actual);
        }
    }

    @FunctionalInterface
    private interface TestCase {
        void run() throws Exception;
    }
}
