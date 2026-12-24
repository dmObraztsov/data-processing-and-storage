package listsync;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Iterator;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.locks.ReentrantLock;

/**
 * Односвязный список со сторожем в голове и отдельным замком на каждую запись.
 *
 * Перестановка меняет ссылки {@code next}, а не текст внутри узлов: поле value
 * объявлено final, обменять содержимое нельзя.
 *
 * Замки тройки (предшественник, левый, правый) всегда берутся слева направо,
 * то есть запись ближе к голове захватывается раньше записи дальше от неё.
 * Предшественника нить блокирует напрямую и идёт только вперёд. Из-за этого
 * нет цикла ожидания, а нити на далёких друг от друга участках не стоят
 * в очереди у головы.
 *
 * Весь список на время сортировки не блокируется. На время задержки между
 * шагами отпускаются все три замка, поэтому обход для печати не ждёт сортировку.
 */
public final class FineGrainedStringList implements SortableList {

    private final Node head = new Node(null);

    @Override
    public void addFirst(String value) {
        Objects.requireNonNull(value, "value");
        Node node = new Node(value);
        head.lock.lock();
        try {
            node.next = head.next;
            head.next = node;
        } finally {
            head.lock.unlock();
        }
    }

    @Override
    public Iterator<String> iterator() {
        return snapshot().iterator();
    }

    /**
     * Согласованный снимок. Замки берутся с головы к хвосту и удерживаются
     * только на текущем ребре, поэтому параллельная перестановка соседних
     * узлов не теряет и не дублирует запись.
     */
    public List<String> snapshot() {
        ArrayList<String> out = new ArrayList<>();
        Node pred = head;
        pred.lock.lock();
        try {
            while (true) {
                Node curr = pred.next;
                if (curr == null) {
                    break;
                }
                curr.lock.lock();
                out.add(curr.value);
                pred.lock.unlock();
                pred = curr;
            }
            return out;
        } finally {
            pred.lock.unlock();
        }
    }

    @Override
    public List<Runnable> sorters(int threads, long delayMillis, AtomicLong[] steps, boolean stagger) {
        if (threads <= 0) {
            throw new IllegalArgumentException("Число нитей должно быть положительным");
        }
        if (delayMillis < 0) {
            throw new IllegalArgumentException("Задержка не может быть отрицательной");
        }
        if (steps.length != threads) {
            throw new IllegalArgumentException("Нужен свой счётчик на каждую нить");
        }
        Node[] starts = new Node[threads];
        if (!stagger || threads == 1) {
            Arrays.fill(starts, head);
        } else {
            int n = snapshot().size();
            for (int t = 0; t < threads; t++) {
                int dataIndex = n == 0 ? 0 : (int) ((long) t * n / threads);
                starts[t] = findPredecessor(dataIndex);
            }
        }
        List<Runnable> tasks = new ArrayList<>(threads);
        for (int t = 0; t < threads; t++) {
            Node start = starts[t];
            AtomicLong counter = steps[t];
            tasks.add(() -> {
                try {
                    sortLoop(delayMillis, counter, start);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            });
        }
        return tasks;
    }

    private void sortLoop(long delayMillis, AtomicLong steps, Node start) throws InterruptedException {
        runPass(start, delayMillis, steps);
        while (!Thread.currentThread().isInterrupted()) {
            runPass(head, delayMillis, steps);
        }
    }

    /**
     * Один проход пузырька от {@code start} до хвоста.
     * Шаг — попытка переставить два соседних элемента, даже если порядок уже верный.
     * Досрочной остановки «список отсортирован» нет.
     */
    private void runPass(Node start, long delayMillis, AtomicLong steps) throws InterruptedException {
        Node pred = start;
        while (!Thread.currentThread().isInterrupted()) {
            Window window = lockTriple(pred);
            if (window == null) {
                Thread.sleep(delayMillis);
                return;
            }
            Node nextPred;
            boolean end;
            try {
                Thread.sleep(delayMillis);
                steps.incrementAndGet();
                if (window.a.value.compareTo(window.b.value) > 0) {
                    Node tail = window.b.next;
                    window.a.next = tail;
                    window.b.next = window.a;
                    window.pred.next = window.b;
                    nextPred = window.b;
                    end = tail == null;
                } else {
                    nextPred = window.a;
                    end = window.b.next == null;
                }
            } finally {
                window.unlockAll();
            }
            Thread.sleep(delayMillis);
            if (end) {
                return;
            }
            pred = nextPred;
        }
    }

    /**
     * Захватывает pred, pred.next и узел за ним. Порядок строго от головы к хвосту.
     * null, если пары для сравнения нет. При прерывании уже взятые замки отпускаются.
     */
    private Window lockTriple(Node pred) throws InterruptedException {
        boolean predLocked = false;
        boolean aLocked = false;
        Node a = null;
        pred.lock.lockInterruptibly();
        predLocked = true;
        try {
            a = pred.next;
            if (a == null) {
                return null;
            }
            a.lock.lockInterruptibly();
            aLocked = true;
            Node b = a.next;
            if (b == null) {
                return null;
            }
            b.lock.lockInterruptibly();
            predLocked = false;
            aLocked = false;
            return new Window(pred, a, b);
        } finally {
            if (aLocked) {
                a.lock.unlock();
            }
            if (predLocked) {
                pred.lock.unlock();
            }
        }
    }

    /** Предшественник элемента с индексом dataIndex. Индекс 0 — сторож. */
    private Node findPredecessor(int dataIndex) {
        Node pred = head;
        pred.lock.lock();
        try {
            for (int i = 0; i < dataIndex; i++) {
                Node next = pred.next;
                if (next == null) {
                    break;
                }
                next.lock.lock();
                pred.lock.unlock();
                pred = next;
            }
            return pred;
        } finally {
            pred.lock.unlock();
        }
    }

    @Override
    public String toString() {
        return snapshot().toString();
    }

    private static final class Node {
        final String value;
        Node next;
        final ReentrantLock lock = new ReentrantLock();

        Node(String value) {
            this.value = value;
        }
    }

    private static final class Window {
        final Node pred;
        final Node a;
        final Node b;

        Window(Node pred, Node a, Node b) {
            this.pred = pred;
            this.a = a;
            this.b = b;
        }

        void unlockAll() {
            b.lock.unlock();
            a.lock.unlock();
            pred.lock.unlock();
        }
    }
}
