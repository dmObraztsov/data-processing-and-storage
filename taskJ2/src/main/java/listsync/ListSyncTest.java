package listsync;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.Charset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Дополнительные проверки обоих списков. Запуск: java listsync.ListSyncTest
 * или java listsync.App check.
 */
public final class ListSyncTest {

    private static int passed;

    public static void main(String[] args) throws Exception {
        run();
    }

    static void run() throws Exception {
        passed = 0;
        splitBoundaries();
        emptyLinePrintsNothingNew();
        whitespaceIsARealEntry();
        severalLinesKeepChunkOrder();
        for (ListKind kind : ListKind.values()) {
            emptyIteration(kind);
            addFirstPutsNewLineAtHead(kind);
            nullIsRejected(kind);
            badSorterArguments(kind);
            singleElementSurvivesSort(kind);
            emptyListSortersStop(kind);
            lexicographicOrder(kind);
            duplicatesStay(kind);
            alreadySortedKeepsCountingSteps(kind);
            reverseSortMatchesOtherImplementation(kind);
            staggerStillSorts(kind);
            readersSeeTheSameBagWhileSorting(kind);
            insertsWhileSortingDoNotLoseLines(kind);
            interruptLeavesEveryLine(kind);
        }
        System.out.println("tests: " + passed + " ok");
    }

    private static void splitBoundaries() {
        test("пустая строка не даёт кусков", () -> expect(App.split80("").isEmpty()));
        test("короче 80 — один кусок", () -> {
            List<String> parts = App.split80("A".repeat(79));
            expect(parts.equals(List.of("A".repeat(79))));
        });
        test("ровно 160 — два куска по 80", () -> {
            List<String> parts = App.split80("B".repeat(160));
            expect(parts.size() == 2);
            expect(parts.get(0).length() == 80 && parts.get(1).length() == 80);
        });
        test("161 символ — 80, 80 и 1", () -> {
            String line = "C".repeat(161);
            List<String> parts = App.split80(line);
            expect(parts.size() == 3);
            expect(parts.get(0).length() == 80 && parts.get(1).length() == 80 && parts.get(2).length() == 1);
            expect(String.join("", parts).equals(line));
        });
    }

    private static void emptyLinePrintsNothingNew() {
        test("пустая строка печатает список и не добавляет запись", () -> {
            FineGrainedStringList list = new FineGrainedStringList();
            App.handleLine(list, "keep");
            String out = capture(() -> App.handleLine(list, ""));
            expect(copy(list).equals(List.of("keep")));
            expect(out.contains("keep"));
            expect(out.contains("элементов: 1"));
        });
        test("пустой список печатает ноль элементов", () -> {
            String out = capture(() -> App.handleLine(new CoarseStringList(), ""));
            expect(out.equals("элементов: 0" + System.lineSeparator()));
        });
    }

    private static void whitespaceIsARealEntry() {
        test("строка из пробелов хранится как запись", () -> {
            CoarseStringList list = new CoarseStringList();
            String out = capture(() -> App.handleLine(list, "   "));
            expect(out.isEmpty());
            expect(copy(list).equals(List.of("   ")));
        });
    }

    private static void severalLinesKeepChunkOrder() {
        test("оба списка одинаково режут и кладут строки в голову", () -> {
            String hundred = "b".repeat(100);
            FineGrainedStringList fine = new FineGrainedStringList();
            CoarseStringList coarse = new CoarseStringList();
            for (SortableList list : List.of(fine, coarse)) {
                App.handleLine(list, "alpha");
                App.handleLine(list, hundred);
                App.handleLine(list, "tail");
            }
            List<String> expected = List.of("tail", "b".repeat(80), "b".repeat(20), "alpha");
            expect(copy(fine).equals(expected));
            expect(copy(coarse).equals(expected));
            expect(String.join("", "b".repeat(80), "b".repeat(20)).equals(hundred));
        });
    }

    private static void emptyIteration(ListKind kind) {
        test(kind, "пустой список обходится for-each", () -> {
            int count = 0;
            for (String ignored : kind.create()) {
                count++;
            }
            expect(count == 0);
        });
    }

    private static void addFirstPutsNewLineAtHead(ListKind kind) {
        test(kind, "каждая новая строка становится первой", () -> {
            SortableList list = kind.create();
            list.addFirst("first");
            list.addFirst("second");
            list.addFirst("third");
            expect(copy(list).equals(List.of("third", "second", "first")));
        });
    }

    private static void nullIsRejected(ListKind kind) {
        test(kind, "null в список не кладётся", () -> {
            SortableList list = kind.create();
            boolean thrown = false;
            try {
                list.addFirst(null);
            } catch (NullPointerException e) {
                thrown = true;
            }
            expect(thrown);
            expect(copy(list).isEmpty());
        });
    }

    private static void badSorterArguments(ListKind kind) {
        test(kind, "нулевое и отрицательное число нитей отвергается", () -> {
            expectThrows(IllegalArgumentException.class, () -> kind.create().sorters(0, 1, new AtomicLong[0], false));
            expectThrows(IllegalArgumentException.class, () -> kind.create().sorters(-1, 1, new AtomicLong[0], false));
        });
        test(kind, "отрицательная задержка отвергается", () -> {
            expectThrows(IllegalArgumentException.class,
                    () -> kind.create().sorters(1, -1, new AtomicLong[]{new AtomicLong()}, false));
        });
        test(kind, "число счётчиков должно совпадать с числом нитей", () -> {
            expectThrows(IllegalArgumentException.class,
                    () -> kind.create().sorters(2, 0, new AtomicLong[]{new AtomicLong()}, false));
        });
    }

    private static void singleElementSurvivesSort(ListKind kind) {
        test(kind, "одна запись не теряется и нити останавливаются", () -> {
            SortableList list = kind.create();
            list.addFirst("only");
            List<Thread> workers = start(list, 3, 0, false);
            Thread.sleep(50);
            stop(workers);
            expect(copy(list).equals(List.of("only")));
        });
    }

    private static void emptyListSortersStop(ListKind kind) {
        test(kind, "сортировка пустого списка завершается по прерыванию", () -> {
            List<Thread> workers = start(kind.create(), 2, 0, false);
            Thread.sleep(30);
            stop(workers);
        });
    }

    private static void lexicographicOrder(ListKind kind) {
        test(kind, "порядок лексикографический, не по длине", () -> {
            SortableList list = kind.create();
            for (String value : List.of("b", "aa", "a10", "a2", "abc", "abcd", "А", "Я", "а")) {
                list.addFirst(value);
            }
            Map<String, Integer> expected = bagOf("b", "aa", "a10", "a2", "abc", "abcd", "А", "Я", "а");
            sortUntil(list, 1, 1, expected, 5_000);
            expect(copy(list).equals(List.of("a10", "a2", "aa", "abc", "abcd", "b", "А", "Я", "а")));
        });
    }

    private static void duplicatesStay(ListKind kind) {
        test(kind, "одинаковые строки не склеиваются", () -> {
            SortableList list = kind.create();
            list.addFirst("x");
            list.addFirst("y");
            list.addFirst("x");
            list.addFirst("x");
            Map<String, Integer> expected = bagOf("x", "x", "x", "y");
            sortUntil(list, 2, 1, expected, 3_000);
            expect(copy(list).equals(List.of("x", "x", "x", "y")));
        });
    }

    private static void alreadySortedKeepsCountingSteps(ListKind kind) {
        test(kind, "на отсортированном списке шаги всё равно считаются", () -> {
            SortableList list = kind.create();
            list.addFirst("c");
            list.addFirst("b");
            list.addFirst("a");
            AtomicLong[] steps = counters(1);
            List<Thread> workers = start(list, 1, 2, false, steps);
            long done = 0;
            long deadline = System.nanoTime() + 2_000_000_000L;
            while (System.nanoTime() < deadline && done <= 3) {
                Thread.sleep(20);
                done = total(steps);
            }
            stop(workers);
            expect(done > 3, "шагов " + done);
            expect(copy(list).equals(List.of("a", "b", "c")));
        });
    }

    private static void reverseSortMatchesOtherImplementation(ListKind kind) {
        test(kind, "перевёрнутый список приходит к тому же порядку, что и второй вариант", () -> {
            List<String> sorted = List.of("a", "a", "b", "m", "z");
            SortableList mine = kind.create();
            SortableList other = kind.other().create();
            for (String value : sorted) {
                mine.addFirst(value);
                other.addFirst(value);
            }
            Map<String, Integer> expected = bag(sorted);
            sortUntil(mine, 1, 1, expected, 5_000);
            sortUntil(other, 1, 1, expected, 5_000);
            expect(copy(mine).equals(sorted));
            expect(copy(other).equals(sorted));
        });
    }

    private static void staggerStillSorts(ListKind kind) {
        test(kind, "разнесённый старт тоже сортирует весь набор", () -> {
            SortableList list = kind.create();
            for (int i = 0; i < 8; i++) {
                list.addFirst(String.format("n%02d", i));
            }
            Map<String, Integer> expected = bag(copy(list));
            List<Thread> workers = start(list, 2, 1, true);
            try {
                long deadline = System.nanoTime() + 5_000_000_000L;
                while (System.nanoTime() < deadline) {
                    List<String> snap = copy(list);
                    if (isSorted(snap) && bag(snap).equals(expected)) {
                        expect(snap.equals(List.of("n00", "n01", "n02", "n03", "n04", "n05", "n06", "n07")));
                        return;
                    }
                    Thread.sleep(10);
                }
                expect(false, "не отсортировался: " + copy(list));
            } finally {
                stop(workers);
            }
            expect(bag(list).equals(expected));
        });
    }

    private static void readersSeeTheSameBagWhileSorting(ListKind kind) {
        test(kind, "читатели во время сортировки видят тот же набор строк", () -> {
            SortableList list = kind.create();
            for (int i = 0; i < 24; i++) {
                list.addFirst("s" + (i % 5));
            }
            Map<String, Integer> expected = bag(copy(list));
            List<Thread> workers = start(list, 6, 0, false);
            AtomicBoolean failed = new AtomicBoolean(false);
            List<Thread> readers = new ArrayList<>();
            try {
                for (int r = 0; r < 3; r++) {
                    Thread reader = new Thread(() -> {
                        long end = System.nanoTime() + 300_000_000L;
                        while (System.nanoTime() < end && !failed.get()) {
                            if (!bag(copy(list)).equals(expected)) {
                                failed.set(true);
                            }
                        }
                    });
                    readers.add(reader);
                    reader.start();
                }
                for (Thread reader : readers) {
                    reader.join(2_000);
                    expect(!reader.isAlive());
                }
            } finally {
                stop(workers);
            }
            expect(!failed.get());
            expect(bag(list).equals(expected));
        });
    }

    private static void insertsWhileSortingDoNotLoseLines(ListKind kind) {
        test(kind, "вставки во время сортировки не теряют и не дублируют строки", () -> {
            SortableList list = kind.create();
            List<Thread> workers = start(list, 4, 0, true);
            Map<String, Integer> expected = new HashMap<>();
            try {
                for (int i = 0; i < 30; i++) {
                    String value = i % 4 == 0 ? "same" : "u" + i;
                    list.addFirst(value);
                    expected.merge(value, 1, Integer::sum);
                    expect(bag(list).equals(expected));
                }
            } finally {
                stop(workers);
            }
            expect(bag(list).equals(expected));
        });
    }

    private static void interruptLeavesEveryLine(ListKind kind) {
        test(kind, "после остановки нитей набор строк тот же", () -> {
            SortableList list = kind.create();
            for (int i = 0; i < 15; i++) {
                list.addFirst("v" + i);
            }
            Map<String, Integer> expected = bag(copy(list));
            List<Thread> workers = start(list, 4, 5, false);
            Thread.sleep(40);
            stop(workers);
            expect(bag(list).equals(expected));
        });
    }

    private static void sortUntil(SortableList list, int threads, long delay, Map<String, Integer> expected, long timeoutMs)
            throws Exception {
        List<Thread> workers = start(list, threads, delay, false);
        try {
            long deadline = System.nanoTime() + timeoutMs * 1_000_000L;
            while (System.nanoTime() < deadline) {
                List<String> snap = copy(list);
                if (isSorted(snap) && bag(snap).equals(expected)) {
                    return;
                }
                Thread.sleep(10);
            }
            expect(false, "за " + timeoutMs + " мс список не отсортирован: " + copy(list));
        } finally {
            stop(workers);
        }
    }

    private static List<Thread> start(SortableList list, int threads, long delay, boolean stagger) {
        return start(list, threads, delay, stagger, counters(threads));
    }

    private static List<Thread> start(SortableList list, int threads, long delay, boolean stagger, AtomicLong[] steps) {
        List<Runnable> tasks = list.sorters(threads, delay, steps, stagger);
        List<Thread> workers = new ArrayList<>();
        for (int i = 0; i < tasks.size(); i++) {
            Thread worker = new Thread(tasks.get(i), "test-sorter-" + i);
            workers.add(worker);
            worker.start();
        }
        return workers;
    }

    private static void stop(List<Thread> workers) throws InterruptedException {
        for (Thread worker : workers) {
            worker.interrupt();
        }
        for (Thread worker : workers) {
            worker.join(2_000);
            if (worker.isAlive()) {
                throw new AssertionError("нить не завершилась: " + worker.getName());
            }
        }
    }

    private static AtomicLong[] counters(int threads) {
        AtomicLong[] steps = new AtomicLong[threads];
        for (int i = 0; i < threads; i++) {
            steps[i] = new AtomicLong();
        }
        return steps;
    }

    private static long total(AtomicLong[] steps) {
        long sum = 0;
        for (AtomicLong step : steps) {
            sum += step.get();
        }
        return sum;
    }

    private static List<String> copy(Iterable<String> list) {
        List<String> out = new ArrayList<>();
        for (String value : list) {
            out.add(value);
        }
        return out;
    }

    private static boolean isSorted(List<String> values) {
        for (int i = 1; i < values.size(); i++) {
            if (values.get(i - 1).compareTo(values.get(i)) > 0) {
                return false;
            }
        }
        return true;
    }

    private static Map<String, Integer> bag(Iterable<String> values) {
        Map<String, Integer> counts = new HashMap<>();
        for (String value : values) {
            counts.merge(value, 1, Integer::sum);
        }
        return counts;
    }

    private static Map<String, Integer> bagOf(String... values) {
        return bag(List.of(values));
    }

    private static String capture(Runnable action) {
        PrintStream previous = System.out;
        ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        System.setOut(new PrintStream(buffer, true, Charset.defaultCharset()));
        try {
            action.run();
            return buffer.toString(Charset.defaultCharset());
        } finally {
            System.setOut(previous);
        }
    }

    private static void expectThrows(Class<? extends Exception> type, Runnable action) {
        try {
            action.run();
        } catch (Exception e) {
            expect(type.isInstance(e), "ждали " + type.getSimpleName() + ", получили " + e);
            return;
        }
        expect(false, "ждали " + type.getSimpleName());
    }

    private static void test(String name, Case body) {
        try {
            body.run();
        } catch (Exception e) {
            throw new AssertionError(name + ": " + e.getMessage(), e);
        }
        passed++;
    }

    private static void test(ListKind kind, String name, Case body) {
        test(kind.title + ": " + name, body);
    }

    private static void expect(boolean condition) {
        expect(condition, "условие не выполнилось");
    }

    private static void expect(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }

    @FunctionalInterface
    private interface Case {
        void run() throws Exception;
    }

    private enum ListKind {
        FINE("свой список"),
        COARSE("synchronizedList");

        final String title;

        ListKind(String title) {
            this.title = title;
        }

        SortableList create() {
            return this == FINE ? new FineGrainedStringList() : new CoarseStringList();
        }

        ListKind other() {
            return this == FINE ? COARSE : FINE;
        }
    }
}
