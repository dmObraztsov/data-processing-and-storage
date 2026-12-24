package keyservice.server;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Level;
import java.util.logging.Logger;
import keyservice.crypto.KeyMaterial;

public final class KeyRepository {
    private static final Logger LOG = Logger.getLogger(KeyRepository.class.getName());

    private final ConcurrentHashMap<String, Entry> entries = new ConcurrentHashMap<>();
    private final Object lock = new Object();
    private final KeyGenerationPool pool;

    public KeyRepository(KeyGenerationPool pool) {
        this.pool = pool;
    }

    public void request(String name, ClientSession session) {
        boolean submit = false;
        KeyMaterial cached;
        synchronized (lock) {
            Entry existing = entries.get(name);
            if (existing != null && existing.material != null) {
                cached = existing.material;
            } else {
                cached = null;
                if (existing == null) {
                    existing = new Entry();
                    entries.put(name, existing);
                    submit = true;
                }
                existing.waiters.add(session);
            }
        }
        if (cached != null) {
            session.deliver(cached);
            return;
        }
        if (submit) {
            LOG.info(() -> "Enqueue key generation for name=" + name);
            pool.submit(name);
        }
    }

    public void complete(String name, KeyMaterial material) {
        List<ClientSession> waiters;
        synchronized (lock) {
            Entry existing = entries.get(name);
            if (existing == null) {
                existing = new Entry();
                entries.put(name, existing);
            }
            existing.material = material;
            waiters = new ArrayList<>(existing.waiters);
            existing.waiters.clear();
        }
        LOG.info(() -> "Issued keys for name=" + name + ", clients=" + waiters.size());
        for (ClientSession waiter : waiters) {
            waiter.deliver(material);
        }
    }

    public void fail(String name, Throwable error) {
        List<ClientSession> waiters;
        synchronized (lock) {
            Entry existing = entries.get(name);
            if (existing == null || existing.material != null) {
                waiters = List.of();
            } else {
                waiters = new ArrayList<>(existing.waiters);
                entries.remove(name);
            }
        }
        LOG.log(Level.SEVERE, "Key generation failed for name=" + name, error);
        for (ClientSession waiter : waiters) {
            waiter.fail(error);
        }
    }

    private static final class Entry {
        KeyMaterial material;
        final List<ClientSession> waiters = new ArrayList<>();
    }
}
