package keyservice.server;

import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;
import java.util.logging.Logger;
import keyservice.crypto.KeyMaterial;
import keyservice.crypto.RsaCertificateService;

public final class KeyGenerationPool {
    private static final Logger LOG = Logger.getLogger(KeyGenerationPool.class.getName());

    private final LinkedBlockingQueue<String> queue = new LinkedBlockingQueue<>();
    private final Thread[] workers;
    private final RsaCertificateService certificates;
    private volatile KeyRepository repository;
    private volatile boolean running = true;

    public KeyGenerationPool(int workerCount, RsaCertificateService certificates) {
        if (workerCount < 1) {
            throw new IllegalArgumentException("worker count must be >= 1");
        }
        this.certificates = certificates;
        this.workers = new Thread[workerCount];
        for (int i = 0; i < workerCount; i++) {
            Thread worker = new Thread(this::loop, "key-gen-" + i);
            worker.setDaemon(true);
            workers[i] = worker;
        }
    }

    public void setRepository(KeyRepository repository) {
        this.repository = repository;
    }

    public void start() {
        for (Thread worker : workers) {
            worker.start();
        }
        LOG.info(() -> "Started " + workers.length + " key-generation threads");
    }

    public void submit(String name) {
        if (!queue.offer(name)) {
            throw new IllegalStateException("Generation queue rejected name=" + name);
        }
    }

    public void shutdown() {
        running = false;
        for (Thread worker : workers) {
            worker.interrupt();
        }
    }

    private void loop() {
        while (running) {
            String name;
            try {
                name = queue.poll(1, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            }
            if (name == null) {
                continue;
            }
            try {
                LOG.info(() -> Thread.currentThread().getName() + " generating RSA-"
                        + RsaCertificateService.clientKeyBits() + " for " + name);
                KeyMaterial material = certificates.issueFor(name);
                repository.complete(name, material);
            } catch (Exception e) {
                LOG.log(Level.SEVERE, "Worker failed for name=" + name, e);
                repository.fail(name, e);
            }
        }
    }
}
