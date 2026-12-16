# Java Multi-Client TCP Chat System

## Contents
- `src/ChatServer.java` — TCP server using `ServerSocket`, a fixed thread pool and a concurrent client registry.
- `src/ChatClientGUI.java` — optional Swing GUI client.
- `screenshots/` — add your own runtime screenshots here before submission.

## Requirements
JDK 11 or later. No third-party libraries are required.

## Compile
From the project directory:

```bash
javac -encoding UTF-8 -d out src/ChatServer.java src/ChatClientGUI.java
```

## Run
Terminal 1 (server):

```bash
java -cp out ChatServer 5000
```

Terminal 2 and 3 (start two separate clients):

```bash
java -cp out ChatClientGUI
```

In each window, enter a unique username and click **Connect**. Type a message and press Enter or click **Send**. Open additional windows to test multiple clients.

The server binds to port 5000 by default. For clients on other computers, replace `127.0.0.1` in the GUI Host field with the server computer's LAN IP and allow inbound TCP port 5000 through the firewall.

## Application protocol

The protocol is UTF-8, line-based: each command and each server event ends with a newline. The first client command must be JOIN. Usernames are case-insensitive for uniqueness and must contain 3–20 letters, digits or underscores.

| Direction | Line | Meaning |
|---|---|---|
| Client → Server | `JOIN <username>` | Register a unique username |
| Server → Client | `OK JOINED <username>` | Join accepted |
| Server → Client | `ERROR <reason>` | Invalid command or rejected username |
| Client → Server | `MSG <text>` | Send a chat message |
| Server → Clients | `MSG <username>: <text>` | Broadcast message to everyone, including sender |
| Client → Server | `USERS` | Request connected usernames |
| Server → Client | `USERS name1,name2,...` | Current connected-user list |
| Client → Server | `QUIT` | Leave the chat |
| Server → Client | `OK BYE` | Quit acknowledgement |
| Server → Other clients | `SYSTEM <username> joined/left the chat.` | Presence notification |

A client that closes its socket without sending QUIT is removed when the server detects EOF or an I/O exception.

## Architecture

1. `ChatServer` accepts TCP sockets using `ServerSocket`.
2. Each accepted socket is submitted to `Executors.newFixedThreadPool(100)`. Each worker runs one `ClientHandler`, so clients can communicate concurrently while the number of worker threads is bounded.
3. `ConcurrentHashMap<String, ClientHandler>` stores connected clients. `putIfAbsent` atomically enforces username uniqueness; `remove(key, value)` prevents an old connection from removing a newer mapping.
4. Each handler reads one line at a time and dispatches JOIN, MSG, USERS or QUIT. Broadcast iterates the concurrent map and writes to each connected client.
5. The handler's synchronized `send` method serializes writes to an individual socket. This avoids two worker threads interleaving output to the same client.
6. The Swing client uses a dedicated background reader thread. UI updates are posted to Swing's Event Dispatch Thread with `SwingUtilities.invokeLater`, keeping the interface responsive.

## Concurrency and failure handling

- **Race condition (username registration):** two clients may request the same username simultaneously. A non-atomic `containsKey` followed by `put` could admit both. `putIfAbsent` makes the check-and-register operation atomic.
- **Thread safety:** `ConcurrentHashMap` supports concurrent registration, lookup, iteration and removal. The per-client synchronized send method protects each output stream.
- **Disconnects:** EOF, socket closure and I/O exceptions reach the handler's `finally` block. The handler removes only its own map entry and broadcasts a leave event.
- **Shutdown:** the server closes the listening socket, closes active client sockets, asks the executor to shut down, waits briefly, then calls `shutdownNow` if needed.

## Screenshot evidence to capture

Capture these actual runtime screenshots after running the program; do not use editor screenshots as a substitute:
1. `01-server-running.png` — server terminal showing `Chat server listening on port 5000`.
2. `02-two-clients-connected.png` — two GUI windows connected with different usernames; both show the join notification.
3. `03-broadcast-and-users.png` — a message sent by one client appearing in both windows, and the response to a USERS request if tested with a terminal client.
4. `04-disconnect.png` — one client closed and the remaining client showing the leave notification.

Save the images in this `screenshots` folder. The Swing GUI includes chat and connection output. To test `USERS` directly, connect with a terminal client (for example `nc 127.0.0.1 5000`) and send `JOIN tester`, `USERS`, then `QUIT`, each followed by Enter.

## Notes / limitations

This is a teaching/demo application, not a production chat service. It uses plain TCP without TLS or authentication. The server's fixed pool is bounded to 100 worker threads; a worker remains occupied while its client connection is open. For a production server, consider bounded admission/back-pressure, TLS, authentication, message-size limits, heartbeat/timeouts and a non-blocking I/O design.
