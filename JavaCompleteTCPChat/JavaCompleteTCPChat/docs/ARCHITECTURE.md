# Architecture

```mermaid
flowchart TB
    subgraph Clients["Swing client applications"]
      A["Client A GUI<br/>EDT + background receiver"]
      B["Client B GUI<br/>EDT + background receiver"]
      C["Client C GUI<br/>EDT + background receiver"]
    end
    A <-->|"Persistent TCP / UTF-8 lines"| S["ChatServer<br/>ServerSocket accept loop"]
    B <-->|"Persistent TCP / UTF-8 lines"| S
    C <-->|"Persistent TCP / UTF-8 lines"| S
    S --> P["Fixed ExecutorService<br/>one handler task per socket"]
    P --> R["ConcurrentHashMap<br/>case-insensitive username registry"]
    P --> H["ClientHandler<br/>LOGIN / MSG / USERS / PING / QUIT"]
    H --> W["Synchronized per-client writer"]
    W --> S
```

## Components

1. **ChatServer / accept loop:** binds a `ServerSocket`, accepts incoming sockets and schedules a handler task for each accepted connection.
2. **Fixed thread pool:** a fixed-size `ExecutorService` runs the blocking client handlers. A `Semaphore` caps accepted live clients so the executor's internal queue cannot accumulate an unlimited number of open client sockets.
3. **User registry:** a `ConcurrentHashMap` stores normalized usernames and their handlers. `putIfAbsent` atomically enforces uniqueness; `remove(key, handler)` prevents an old connection from deleting a newer registration.
4. **ClientHandler:** owns one socket, reads line-based commands, validates login state and dispatches the protocol operations.
5. **Broadcast path:** the server iterates the concurrent registry and sends each event to the target handlers. Each handler serializes writes to its own output stream.
6. **Swing client:** the Event Dispatch Thread handles components and user actions. A dedicated background receiver thread blocks on socket reads and posts UI updates back to Swing safely.

## Architecture diagram (text)

```text
+--------------------+    TCP connection    +----------------------------+
| Swing Client A     |<--------------------->|                            |
| EDT + receiver     |                       |  ServerSocket accept loop  |
+--------------------+                       |             |              |
                                             |             v              |
+--------------------+    TCP connection    |   Fixed ExecutorService     |
| Swing Client B     |<--------------------->|   (ClientHandler workers)   |
| EDT + receiver     |                       |             |              |
+--------------------+                       |             v              |
                                             |  ConcurrentHashMap users   |
+--------------------+    TCP connection    |             |              |
| Swing Client C     |<--------------------->|             v              |
| EDT + receiver     |                       |  Broadcast / synchronized  |
+--------------------+                       |  per-client output         |
                                             +----------------------------+
```

## Concurrency and safety decisions

- `ConcurrentHashMap.putIfAbsent` resolves simultaneous duplicate-login races atomically.
- `ConcurrentHashMap.remove(key, this)` ensures cleanup is conditional on the exact handler instance.
- A synchronized `send` method prevents writes from separate worker threads from interleaving on one socket.
- The fixed pool bounds worker count; a semaphore applies admission control before a task enters the pool.
- Swing socket reads occur outside the EDT. All component updates use `SwingUtilities.invokeLater`.
- Socket closure in the server shutdown path unblocks handlers waiting in `readLine`; the executor is shut down and awaited.
