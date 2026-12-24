package listsync;

import static org.junit.jupiter.api.Assertions.*;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.Charset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

class ListSyncTest {

    @Test
    void commandLineCheck() throws Exception {
        App.main(new String[]{"check"});
    }

    @Test
    void emptyLineHasNoChunks() {
        assertTrue(App.split80("").isEmpty());
    }

    @Test
    @DisplayName("короче 80 — один кусок")
    void shortLineIsOneChunk() {
        List<String> parts = App.split80("A".repeat(79));
        assertEquals(List.of("A".repeat(79)), parts);
    }

    @Test
    @DisplayName("ровно 160 — два куска по 80")
    void twoFullChunks() {
        List<String> parts = App.split80("B".repeat(160));
        assertEquals(2, parts.size());
        assertTrue(parts.get(0).length() == 80 && parts.get(1).length() == 80);
    }

    @Test
    @DisplayName("161 символ — 80, 80 и 1")
    void twoFullChunksAndRemainder() {
        String line = "C".repeat(161);
        List<String> parts = App.split80(line);
        assertEquals(3, parts.size());
        assertTrue(parts.get(0).length() == 80 && parts.get(1).length() == 80 && parts.get(2).length() == 1);
        assertEquals(line, String.join("", parts));
    }

    @Test
    @DisplayName("пустая строка печатает список и не добавляет запись")
    void emptyLinePrintsNothingNew() {
        FineGrainedStringList list = new FineGrainedStringList();
        App.handleLine(list, "keep");
        String out = capture(() -> App.handleLine(list, ""));
        assertEquals(List.of("keep"), copy(list));
        assertTrue(out.contains("keep"));
        assertTrue(out.contains("элементов: 1"));
    }

    @Test
    @DisplayName("пустой список печатает ноль элементов")
    void emptyListPrintsZero() {
        String out = capture(() -> App.handleLine(new CoarseStringList(), ""));
        assertEquals("элементов: 0" + System.lineSeparator(), out);
    }

    @Test
    @DisplayName("строка из пробелов хранится как запись")
    void whitespaceIsARealEntry() {
        CoarseStringList list = new CoarseStringList();
        String out = capture(() -> App.handleLine(list, "   "));
        assertTrue(out.isEmpty());
        assertEquals(List.of("   "), copy(list));
    }

    @Test
    @DisplayName("оба списка одинаково режут и кладут строки в голову")
    void severalLinesKeepChunkOrder() {
        String hundred = "b".repeat(100);
        FineGrainedStringList fine = new FineGrainedStringList();
        CoarseStringList coarse = new CoarseStringList();
        for (SortableList list : List.of(fine, coarse)) {
            App.handleLine(list, "alpha");
            App.handleLine(list, hundred);
            App.handleLine(list, "tail");
        }
        List<String> expected = List.of("tail", "b".repeat(80), "b".repeat(20), "alpha");
        assertEquals(expected, copy(fine));
        assertEquals(expected, copy(coarse));
    }

    @ParameterizedTest(name = "{0}")
    @EnumSource(ListKind.class)
    @DisplayName("пустой список обходится for-each")
    void emptyIteration(ListKind kind) {
        int count = 0;
        for (String ignored : kind.create()) {
            count++;
        }
        assertEquals(0, count);
    }

    @ParameterizedTest(name = "{0}")
    @EnumSource(ListKind.class)
    @DisplayName("каждая новая строка становится первой")
    void addFirstPutsNewLineAtHead(ListKind kind) {
        SortableList list = kind.create();
        list.addFirst("first");
        list.addFirst("second");
        list.addFirst("third");
        assertEquals(List.of("third", "second", "first"), copy(list));
    }

    @ParameterizedTest(name = "{0}")
    @EnumSource(ListKind.class)
    @DisplayName("null в список не кладётся")
    void nullIsRejected(ListKind kind) {
        SortableList list = kind.create();
        assertThrows(NullPointerException.class, () -> list.addFirst(null));
        assertTrue(copy(list).isEmpty());
    }

    @ParameterizedTest(name = "{0}")
    @EnumSource(ListKind.class)
    @DisplayName("нулевое и отрицательное число нитей отвергается")
    void invalidThreadCount(ListKind kind) {
        assertThrows(IllegalArgumentException.class, () -> kind.create().sorters(0, 1, new AtomicLong[0], false));
        assertThrows(IllegalArgumentException.class, () -> kind.create().sorters(-1, 1, new AtomicLong[0], false));
    }

    @ParameterizedTest(name = "{0}")
    @EnumSource(ListKind.class)
    @DisplayName("отрицательная задержка отвергается")
    void negativeDelay(ListKind kind) {
        assertThrows(IllegalArgumentException.class,
                () -> kind.create().sorters(1, -1, new AtomicLong[]{new AtomicLong()}, false));
    }

    @ParameterizedTest(name = "{0}")
    @EnumSource(ListKind.class)
    @DisplayName("число счётчиков должно совпадать с числом нитей")
    void counterCountMismatch(ListKind kind) {
        assertThrows(IllegalArgumentException.class,
                () -> kind.create().sorters(2, 0, new AtomicLong[]{new AtomicLong()}, false));
    }

    @ParameterizedTest(name = "{0}")
    @EnumSource(ListKind.class)
    @DisplayName("одна запись не теряется и нити останавливаются")
    void singleElementSurvivesSort(ListKind kind) throws Exception {
        SortableList list = kind.create();
        list.addFirst("only");
        List<Thread> workers = start(list, 3, 0, false);
        Thread.sleep(50);
        stop(workers);
        assertEquals(List.of("only"), copy(list));
    }

    @ParameterizedTest(name = "{0}")
    @EnumSource(ListKind.class)
    @DisplayName("сортировка пустого списка завершается по прерыванию")
    void emptyListSortersStop(ListKind kind) throws Exception {
        List<Thread> workers = start(kind.create(), 2, 0, false);
        Thread.sleep(30);
        stop(workers);
    }

    @ParameterizedTest(name = "{0}")
    @EnumSource(ListKind.class)
    @DisplayName("порядок лексикографический, не по длине")
    void lexicographicOrder(ListKind kind) throws Exception {
        SortableList list = kind.create();
        for (String value : List.of("b", "aa", "a10", "a2", "abc", "abcd", "А", "Я", "а")) {
            list.addFirst(value);
        }
        Map<String, Integer> expected = bagOf("b", "aa", "a10", "a2", "abc", "abcd", "А", "Я", "а");
        sortUntil(list, 1, 1, expected, 5_000);
        assertEquals(List.of("a10", "a2", "aa", "abc", "abcd", "b", "А", "Я", "а"), copy(list));
    }

    @ParameterizedTest(name = "{0}")
    @EnumSource(ListKind.class)
    @DisplayName("одинаковые строки не склеиваются")
    void duplicatesStay(ListKind kind) throws Exception {
        SortableList list = kind.create();
        list.addFirst("x");
        list.addFirst("y");
        list.addFirst("x");
        list.addFirst("x");
        Map<String, Integer> expected = bagOf("x", "x", "x", "y");
        sortUntil(list, 2, 1, expected, 3_000);
        assertEquals(List.of("x", "x", "x", "y"), copy(list));
    }

    @ParameterizedTest(name = "{0}")
    @EnumSource(ListKind.class)
    @DisplayName("на отсортированном списке шаги всё равно считаются")
    void alreadySortedKeepsCountingSteps(ListKind kind) throws Exception {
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
        assertTrue(done > 3, "шагов " + done);
        assertEquals(List.of("a", "b", "c"), copy(list));
    }

    @ParameterizedTest(name = "{0}")
    @EnumSource(ListKind.class)
    @DisplayName("перевёрнутый список приходит к тому же порядку, что и второй вариант")
    void reverseSortMatchesOtherImplementation(ListKind kind) throws Exception {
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
        assertEquals(sorted, copy(mine));
        assertEquals(sorted, copy(other));
    }

    @ParameterizedTest(name = "{0}")
    @EnumSource(ListKind.class)
    @DisplayName("разнесённый старт тоже сортирует весь набор")
    void staggerStillSorts(ListKind kind) throws Exception {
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
                    assertEquals(List.of("n00", "n01", "n02", "n03", "n04", "n05", "n06", "n07"), snap);
                    return;
                }
                Thread.sleep(10);
            }
            fail("не отсортировался: " + copy(list));
        } finally {
            stop(workers);
        }
        assertEquals(expected, bag(list));
    }

    @ParameterizedTest(name = "{0}")
    @EnumSource(ListKind.class)
    @DisplayName("читатели во время сортировки видят тот же набор строк")
    void readersSeeTheSameBagWhileSorting(ListKind kind) throws Exception {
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
                assertFalse(reader.isAlive());
            }
        } finally {
            stop(workers);
        }
        assertFalse(failed.get());
        assertEquals(expected, bag(list));
    }

    @ParameterizedTest(name = "{0}")
    @EnumSource(ListKind.class)
    @DisplayName("вставки во время сортировки не теряют и не дублируют строки")
    void insertsWhileSortingDoNotLoseLines(ListKind kind) throws Exception {
        SortableList list = kind.create();
        List<Thread> workers = start(list, 4, 0, true);
        Map<String, Integer> expected = new HashMap<>();
        try {
            for (int i = 0; i < 30; i++) {
                String value = i % 4 == 0 ? "same" : "u" + i;
                list.addFirst(value);
                expected.merge(value, 1, Integer::sum);
                assertEquals(expected, bag(list));
            }
        } finally {
            stop(workers);
        }
        assertEquals(expected, bag(list));
    }

    @ParameterizedTest(name = "{0}")
    @EnumSource(ListKind.class)
    @DisplayName("после остановки нитей набор строк тот же")
    void interruptLeavesEveryLine(ListKind kind) throws Exception {
        SortableList list = kind.create();
        for (int i = 0; i < 15; i++) {
            list.addFirst("v" + i);
        }
        Map<String, Integer> expected = bag(copy(list));
        List<Thread> workers = start(list, 4, 5, false);
        Thread.sleep(40);
        stop(workers);
        assertEquals(expected, bag(list));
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
            fail("за " + timeoutMs + " мс список не отсортирован: " + copy(list));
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
            assertFalse(worker.isAlive(), "нить не завершилась: " + worker.getName());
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

    private enum ListKind {
        FINE, COARSE;

        SortableList create() {
            return this == FINE ? new FineGrainedStringList() : new CoarseStringList();
        }

        ListKind other() {
            return this == FINE ? COARSE : FINE;
        }
    }
}
