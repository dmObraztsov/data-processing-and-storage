package listsync;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.Charset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

public final class App {

    static final int MAX_CHUNK = 80;

    public static void main(String[] args) throws Exception {
        if (args.length == 0) {
            help();
            return;
        }
        switch (args[0]) {
            case "custom" -> interactive(false, args);
            case "sync" -> interactive(true, args);
            case "check" -> check();
            case "bench" -> bench(args);
            default -> help();
        }
    }

    private static void help() {
        System.out.println("""
                Синхронизированный список. Режимы:
                  custom [нити] [задержкаМс]   свой список, по умолчанию 2 нити и 1000 мс
                  sync   [нити] [задержкаМс]   Collections.synchronizedList
                  check                        проверки списков и тесты ListSyncTest
                  bench  [нити] [задержкаМс] [длительностьМс] [длина]
                                               замер шагов, по умолчанию 4 50 5000 120

                В интерактивном режиме введите строку и нажмите Enter.
                Пустая строка печатает список. Конец ввода (Ctrl+Z, затем Enter) завершает программу.
                """);
    }

    private static void interactive(boolean coarse, String[] args) throws Exception {
        int threads = args.length > 1 ? Integer.parseInt(args[1]) : 2;
        long delay = args.length > 2 ? Long.parseLong(args[2]) : 1000L;
        SortableList list = coarse ? new CoarseStringList() : new FineGrainedStringList();
        AtomicLong[] steps = counters(threads);
        List<Thread> workers = start(list, threads, delay, steps, false, new CountDownLatch(0), new CountDownLatch(0));
        System.out.printf("Режим: %s, нитей: %d, задержка внутри шага и между шагами: %d мс%n",
                coarse ? "synchronizedList" : "свой список", threads, delay);
        System.out.println("Пустая строка — текущий список.");
        try (BufferedReader in = new BufferedReader(new InputStreamReader(System.in, Charset.defaultCharset()))) {
            String line;
            while ((line = in.readLine()) != null) {
                handleLine(list, line);
            }
        } finally {
            for (Thread worker : workers) {
                worker.interrupt();
            }
            for (Thread worker : workers) {
                worker.join();
            }
        }
    }

    static void handleLine(SortableList list, String line) {
        if (line.isEmpty()) {
            printList(list);
            return;
        }
        List<String> parts = split80(line);
        for (int i = parts.size() - 1; i >= 0; i--) {
            list.addFirst(parts.get(i));
        }
    }

    static List<String> split80(String line) {
        List<String> parts = new ArrayList<>();
        for (int i = 0; i < line.length(); i += MAX_CHUNK) {
            parts.add(line.substring(i, Math.min(line.length(), i + MAX_CHUNK)));
        }
        return parts;
    }

    static void printList(Iterable<String> list) {
        int count = 0;
        for (String line : list) {
            System.out.println(line);
            count++;
        }
        System.out.println("элементов: " + count);
        System.out.flush();
    }

    private static void check() throws Exception {
        checkSplitAndOrder();
        checkSorts(new FineGrainedStringList(), "свой список");
        checkSorts(new CoarseStringList(), "synchronizedList");
        checkIntegrity(new FineGrainedStringList(), "свой список");
        checkIntegrity(new CoarseStringList(), "synchronizedList");
        ListSyncTest.run();
        System.out.println("check: ok");
    }

    private static void checkSplitAndOrder() {
        String longLine = "A".repeat(80) + "B".repeat(5);
        List<String> parts = split80(longLine);
        expect(parts.size() == 2, "строка из 85 символов режется на 2");
        expect(parts.get(0).length() == 80 && parts.get(1).length() == 5, "куски 80 и 5");
        expect(split80("A".repeat(80)).size() == 1, "ровно 80 символов — одна запись");

        FineGrainedStringList fine = new FineGrainedStringList();
        handleLine(fine, "tail");
        handleLine(fine, longLine);
        List<String> seen = new ArrayList<>();
        for (String s : fine) {
            seen.add(s);
        }
        expect(seen.equals(List.of("A".repeat(80), "B".repeat(5), "tail")),
                "куски вставлены в голову с сохранением порядка, фактически " + seen);

        CoarseStringList coarse = new CoarseStringList();
        handleLine(coarse, "tail");
        handleLine(coarse, longLine);
        List<String> seenCoarse = new ArrayList<>();
        for (String s : coarse) {
            seenCoarse.add(s);
        }
        expect(seenCoarse.equals(seen), "библиотечный список вставляет так же");
    }

    private static void checkSorts(SortableList list, String name) throws Exception {
        String[] values = {"m", "a", "z", "b", "a"};
        for (String value : values) {
            list.addFirst(value);
        }
        AtomicLong[] steps = counters(1);
        List<Thread> workers = start(list, 1, 5, steps, false, new CountDownLatch(0), new CountDownLatch(0));
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        boolean sorted = false;
        while (System.nanoTime() < deadline) {
            List<String> snap = contents(list);
            if (isSorted(snap) && bag(snap).equals(bagOf("a", "a", "b", "m", "z"))) {
                sorted = true;
                break;
            }
            Thread.sleep(20);
        }
        stop(workers, 5);
        expect(sorted, name + " не отсортировал список: " + contents(list));
        expect(bag(list).equals(bagOf("a", "a", "b", "m", "z")),
                name + " потерял или добавил строки: " + contents(list));
    }

    private static void checkIntegrity(SortableList list, String name) throws Exception {
        int threads = 4;
        AtomicLong[] steps = counters(threads);
        List<Thread> workers = start(list, threads, 1, steps, true, new CountDownLatch(0), new CountDownLatch(0));
        Map<String, Integer> expected = new HashMap<>();
        try {
            for (int i = 0; i < 40; i++) {
                String value = (i % 7 == 0) ? "dup" : "v" + i;
                list.addFirst(value);
                expected.merge(value, 1, Integer::sum);
                Map<String, Integer> actual = bag(list);
                expect(actual.equals(expected),
                        name + " снимок не совпал с вводом на шаге " + i
                                + ": ожидали " + expected + ", получили " + actual);
                Thread.sleep(5);
            }
        } finally {
            stop(workers, 1);
        }
        expect(bag(list).equals(expected), name + " после остановки нитей набор строк другой: " + contents(list));
        long total = total(steps);
        expect(total > 0, name + " не сделал ни одного шага сортировки");
    }

    private static void bench(String[] args) throws Exception {
        int threads = args.length > 1 ? Integer.parseInt(args[1]) : 4;
        long delay = args.length > 2 ? Long.parseLong(args[2]) : 50L;
        long duration = args.length > 3 ? Long.parseLong(args[3]) : 5000L;
        int size = args.length > 4 ? Integer.parseInt(args[4]) : 120;
        if (threads < 2) {
            throw new IllegalArgumentException("Для сравнения нужен bench хотя бы с 2 нитями");
        }

        System.out.printf("Замер: нитей сравнения K=%d, задержка d=%d мс (и внутри шага, и между шагами), T=%d мс, длина списка=%d%n",
                threads, delay, duration, size);
        System.out.println("Шаг — одна попытка переставить соседнюю пару, включая попытку без обмена.");
        System.out.println();

        Run oneCustom = measure(false, 1, delay, duration, size, false);
        Run oneSync = measure(true, 1, delay, duration, size, false);
        Run head = measure(false, threads, delay, duration, size, false);
        Run stagger = measure(false, threads, delay, duration, size, true);
        Run sync = measure(true, threads, delay, duration, size, false);
        int shortSize = 4;
        Run shortHead = measure(false, threads, delay, duration, shortSize, false);
        Run shortSync = measure(true, threads, delay, duration, shortSize, false);

        long idealOne = duration / (2 * delay);
        long idealParallel = threads * idealOne;
        long idealSaturated = duration / delay;
        // Одна нить калибрует реальную цену шага: Thread.sleep на Windows
        // часто длиннее запрошенного кванта.
        long calibratedOne = oneCustom.steps;
        long calibratedParallel = threads * calibratedOne;
        long calibratedSaturated = calibratedOne * (delay + delay) / delay;

        printRun("свой список, 1 нить", oneCustom, calibratedOne);
        printRun("synchronizedList, 1 нить", oneSync, calibratedOne);
        printRun("свой список, все нити с головы", head, calibratedParallel);
        printRun("свой список, нити разнесены по списку", stagger, calibratedParallel);
        printRun("synchronizedList, " + threads + " нитей", sync, calibratedSaturated);
        printRun("свой список, короткий список (" + shortSize + ")", shortHead, calibratedSaturated);
        printRun("synchronizedList, короткий список (" + shortSize + ")", shortSync, calibratedSaturated);

        System.out.println();
        System.out.printf("Если бы sleep(%d) длился ровно %d мс:%n", delay, delay);
        System.out.printf("  одна нить:                         T/(2d) = %d%n", idealOne);
        System.out.printf("  свой список без пересечения окон:  K*T/(2d) = %d%n", idealParallel);
        System.out.printf("  один монитор на весь список:       T/d = %d%n", idealSaturated);
        System.out.printf("По одной нити шаг занял около %d мс вместо %d мс, дальше ожидания умножены на это.%n",
                calibratedOne == 0 ? 0 : oneCustom.elapsedMillis / calibratedOne, 2 * delay);
        System.out.println("Отношение «разнесённые нити / synchronizedList» по теории = K/2 = " + (threads / 2.0));
        System.out.printf("Фактически на длинном списке: %d / %d = %.2f%n", stagger.steps, sync.steps,
                sync.steps == 0 ? Double.NaN : (double) stagger.steps / sync.steps);
        System.out.printf("Фактически старт с головы / synchronizedList: %d / %d = %.2f%n", head.steps, sync.steps,
                sync.steps == 0 ? Double.NaN : (double) head.steps / sync.steps);
        System.out.printf("Фактически короткий список / synchronizedList: %d / %d = %.2f%n",
                shortHead.steps, shortSync.steps,
                shortSync.steps == 0 ? Double.NaN : (double) shortHead.steps / shortSync.steps);
    }

    private static void printRun(String title, Run run, long expected) {
        System.out.printf("%-44s шагов=%4d  ожидание=%4d  по нитям=%s  окно=%d мс%n",
                title, run.steps, expected, run.perThread, run.elapsedMillis);
    }

    private static Run measure(boolean coarse, int threads, long delay, long duration, int size, boolean stagger)
            throws Exception {
        System.out.printf("  идёт замер: %s, нитей=%d, старт=%s%n",
                coarse ? "synchronizedList" : "свой список",
                threads,
                stagger ? "с разных узлов" : "с головы");
        System.out.flush();
        SortableList list = coarse ? new CoarseStringList() : new FineGrainedStringList();
        for (int i = 0; i < size; i++) {
            list.addFirst(String.format("s%04d", i));
        }
        AtomicLong[] steps = counters(threads);
        CountDownLatch ready = new CountDownLatch(threads);
        CountDownLatch start = new CountDownLatch(1);
        List<Thread> workers = start(list, threads, delay, steps, stagger, ready, start);
        ready.await();
        long t0 = System.nanoTime();
        start.countDown();
        Thread.sleep(duration);
        long elapsed = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - t0);
        long[] perThread = new long[threads];
        long total = 0;
        for (int i = 0; i < threads; i++) {
            perThread[i] = steps[i].get();
            total += perThread[i];
        }
        stop(workers, delay);
        return new Run(total, elapsed, box(perThread));
    }

    private static List<Long> box(long[] values) {
        List<Long> out = new ArrayList<>(values.length);
        for (long value : values) {
            out.add(value);
        }
        return out;
    }

    private static List<Thread> start(SortableList list, int threads, long delay, AtomicLong[] steps,
                                       boolean stagger, CountDownLatch ready, CountDownLatch start) {
        List<Runnable> tasks = list.sorters(threads, delay, steps, stagger);
        List<Thread> workers = new ArrayList<>(threads);
        for (int i = 0; i < tasks.size(); i++) {
            Runnable task = tasks.get(i);
            Thread worker = new Thread(() -> {
                try {
                    ready.countDown();
                    start.await();
                    task.run();
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }, "sorter-" + i);
            workers.add(worker);
            worker.start();
        }
        return workers;
    }

    private static void stop(List<Thread> workers, long delayMillis) throws InterruptedException {
        for (Thread worker : workers) {
            worker.interrupt();
        }
        long joinMillis = Math.max(2000L, delayMillis * 3);
        for (Thread worker : workers) {
            worker.join(joinMillis);
            if (worker.isAlive()) {
                throw new IllegalStateException("Нить не завершилась, возможна взаимная блокировка: " + worker.getName());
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

    private static boolean isSorted(Iterable<String> list) {
        String prev = null;
        for (String value : list) {
            if (prev != null && prev.compareTo(value) > 0) {
                return false;
            }
            prev = value;
        }
        return true;
    }

    private static Map<String, Integer> bag(Iterable<String> list) {
        Map<String, Integer> counts = new HashMap<>();
        for (String value : list) {
            counts.merge(value, 1, Integer::sum);
        }
        return counts;
    }

    private static Map<String, Integer> bagOf(String... values) {
        Map<String, Integer> counts = new HashMap<>();
        for (String value : values) {
            counts.merge(value, 1, Integer::sum);
        }
        return counts;
    }

    private static List<String> contents(Iterable<String> list) {
        List<String> out = new ArrayList<>();
        for (String value : list) {
            out.add(value);
        }
        return out;
    }

    private static void expect(boolean condition, String message) {
        if (!condition) {
            throw new IllegalStateException(message);
        }
    }

    private record Run(long steps, long elapsedMillis, List<Long> perThread) {
    }
}
