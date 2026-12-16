# Java Multi-Client Task Simulator

## Requirements
- Java Development Kit (JDK) 8 or later.
- Two source files: `ClientTask.java` and `MultiClientTaskSimulator.java`.

## Compile and run
Open a terminal in this folder and execute:

```bash
javac ClientTask.java MultiClientTaskSimulator.java
java MultiClientTaskSimulator
```

The program submits 20 simulated clients to a fixed thread pool of 5 worker threads. Each client sleeps for a random interval to represent work, then reports its status.

## Concurrency concepts

### Race conditions
A race condition occurs when multiple threads access shared data at the same time and the result depends on the timing of their operations. For example, using `completedClients++` on a normal integer could lose updates because the read, increment, and write are not one indivisible operation. The program uses `AtomicInteger.incrementAndGet()` so each successful completion is counted atomically.

### Synchronization and thread safety
The active client IDs are stored in a concurrent set created with `ConcurrentHashMap.newKeySet()`. Its add, remove, and read operations are safe to use from multiple worker threads. A normal `HashSet` would require external synchronization when shared this way. Each task removes its ID in a `finally` block so cleanup also happens if the task is interrupted. No explicit `synchronized` block is needed because the shared structures provide the required thread-safe operations.

### Thread pools
`Executors.newFixedThreadPool(5)` creates a pool with at most five worker threads. The 20 client tasks are queued and reused across those workers instead of creating 20 separate threads. This limits concurrency and reduces thread-creation overhead.

### Orderly shutdown
After all tasks are submitted, `shutdown()` stops the executor from accepting new tasks while allowing submitted work to finish. `awaitTermination()` waits for completion. If the timeout expires, the program requests interruption with `shutdownNow()`.

## Expected result
The console shows worker thread names, each client's status, and a final summary. On a normal run, the summary should report 20 completed clients, an empty active-ID set (`[]`), and a terminated executor. Task order and worker assignment can vary between runs because execution is concurrent.
