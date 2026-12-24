package listsync;

import java.util.List;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Список строк, в начало которого пишет родительская нить,
 * а дочерние нити бесконечно сортируют его пузырьком.
 */
public interface SortableList extends Iterable<String> {

    void addFirst(String value);

    /**
     * По одной задаче на сортирующую нить.
     * Каждая задача крутит бесконечный пузырёк, пока нить не прервут.
     *
     * @param stagger для своего списка — начать проходы с разных узлов,
     *                чтобы нити не толпились у головы. Для библиотечного списка
     *                флаг ни на что не влияет: там один замок на весь список.
     */
    List<Runnable> sorters(int threads, long delayMillis, AtomicLong[] steps, boolean stagger);
}
