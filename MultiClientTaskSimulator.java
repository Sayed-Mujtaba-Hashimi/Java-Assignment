import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.ConcurrentHashMap;

/** Runs 20 client tasks using a fixed-size worker thread pool. */
public final class MultiClientTaskSimulator {
    private static final int CLIENT_COUNT = 20;
    private static final int THREAD_POOL_SIZE = 5;
    private static final long SHUTDOWN_TIMEOUT_SECONDS = 30;

    public static void main(String[] args) {
        AtomicInteger completedClients = new AtomicInteger(0);
        Set<Integer> activeClientIds = ConcurrentHashMap.newKeySet();
        ExecutorService executor = Executors.newFixedThreadPool(THREAD_POOL_SIZE);

        System.out.println("============================================================");
        System.out.println("       JAVA MULTI-CLIENT TASK SIMULATOR");
        System.out.println("Clients: " + CLIENT_COUNT + " | Fixed worker threads: " + THREAD_POOL_SIZE);
        System.out.println("============================================================");

        for (int clientId = 1; clientId <= CLIENT_COUNT; clientId++) {
            executor.execute(new ClientTask(clientId, completedClients, activeClientIds));
        }

        // Orderly shutdown: no new tasks are accepted; submitted tasks can finish.
        executor.shutdown();
        System.out.println("[MAIN] Shutdown requested. Waiting for submitted tasks to finish...");

        try {
            boolean finished = executor.awaitTermination(
                    SHUTDOWN_TIMEOUT_SECONDS, TimeUnit.SECONDS);

            if (!finished) {
                System.out.println("[MAIN] Timeout reached. Requesting interruption of remaining tasks...");
                executor.shutdownNow();
                finished = executor.awaitTermination(5, TimeUnit.SECONDS);
            }

            System.out.println("\n==================== FINAL SUMMARY ====================");
            System.out.println("Clients submitted       : " + CLIENT_COUNT);
            System.out.println("Clients completed       : " + completedClients.get());
            System.out.println("Active client IDs        : " + new TreeSet<Integer>(activeClientIds));
            System.out.println("Executor terminated      : " + executor.isTerminated());
            System.out.println("All tasks finished       : " + finished);
            System.out.println("=======================================================");
        } catch (InterruptedException exception) {
            executor.shutdownNow();
            Thread.currentThread().interrupt();
            System.err.println("[MAIN] Main thread interrupted; shutdownNow() was requested.");
        }
    }
}
