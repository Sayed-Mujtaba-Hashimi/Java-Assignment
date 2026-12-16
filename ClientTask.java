import java.util.Set;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.atomic.AtomicInteger;

/** A single client's simulated task. Each instance is run by a worker thread. */
public final class ClientTask implements Runnable {
    private final int clientId;
    private final AtomicInteger completedClients;
    private final Set<Integer> activeClientIds;

    public ClientTask(
            int clientId,
            AtomicInteger completedClients,
            Set<Integer> activeClientIds) {
        this.clientId = clientId;
        this.completedClients = completedClients;
        this.activeClientIds = activeClientIds;
    }

    @Override
    public void run() {
        String workerName = Thread.currentThread().getName();
        activeClientIds.add(clientId);
        log(workerName, clientId, "STARTED", "Active clients: " + activeClientIds.size());

        try {
            int workTimeMs = ThreadLocalRandom.current().nextInt(400, 1401);
            log(workerName, clientId, "PROCESSING", "Simulated work: " + workTimeMs + " ms");
            Thread.sleep(workTimeMs);

            int totalCompleted = completedClients.incrementAndGet();
            log(workerName, clientId, "COMPLETED", "Completed total: " + totalCompleted);
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            log(workerName, clientId, "INTERRUPTED", "Task was interrupted");
        } finally {
            activeClientIds.remove(clientId);
            log(workerName, clientId, "CLEANED UP", "Active clients remaining: " + activeClientIds.size());
        }
    }

    private static void log(String worker, int clientId, String status, String detail) {
        // One println per event keeps each log entry on a single console line.
        System.out.println(String.format(
                "[%-16s] Client %02d | %-10s | %s",
                worker, clientId, status, detail));
    }
}
