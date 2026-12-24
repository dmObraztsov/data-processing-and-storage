package listsync;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Iterator;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicLong;

/**
 * ArrayList под Collections.synchronizedList.
 * Составной шаг сортировки (сравнение и возможный обмен) вместе с задержкой
 * внутри шага выполняется в synchronized на самом списке — это тот же монитор,
 * которым пользуется обёртка. Задержка между шагами стоит уже вне монитора,
 * чтобы ввод и печать в этот момент не ждали.
 *
 * Переставлять ссылки здесь нельзя: ArrayList не отдаёт узлы. Меняются местами
 * ссылки на строки в массиве через set.
 */
public final class CoarseStringList implements SortableList {

    private final List<String> list = Collections.synchronizedList(new ArrayList<>());

    @Override
    public void addFirst(String value) {
        list.add(0, Objects.requireNonNull(value, "value"));
    }

    @Override
    public Iterator<String> iterator() {
        synchronized (list) {
            return List.copyOf(list).iterator();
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
        List<Runnable> tasks = new ArrayList<>(threads);
        for (int t = 0; t < threads; t++) {
            AtomicLong counter = steps[t];
            tasks.add(() -> {
                try {
                    sortLoop(delayMillis, counter);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            });
        }
        return tasks;
    }

    private void sortLoop(long delayMillis, AtomicLong steps) throws InterruptedException {
        while (!Thread.currentThread().isInterrupted()) {
            int n;
            synchronized (list) {
                n = list.size();
            }
            if (n < 2) {
                Thread.sleep(delayMillis);
                continue;
            }
            for (int i = 0; i < n - 1 && !Thread.currentThread().isInterrupted(); i++) {
                synchronized (list) {
                    if (i >= list.size() - 1) {
                        break;
                    }
                    Thread.sleep(delayMillis);
                    steps.incrementAndGet();
                    String left = list.get(i);
                    String right = list.get(i + 1);
                    if (left.compareTo(right) > 0) {
                        list.set(i, right);
                        list.set(i + 1, left);
                    }
                }
                Thread.sleep(delayMillis);
            }
        }
    }

    @Override
    public String toString() {
        synchronized (list) {
            return list.toString();
        }
    }
}
