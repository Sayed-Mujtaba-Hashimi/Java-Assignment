# Complete Java Client–Server TCP Chat Application

A complete teaching project using Java TCP sockets, a fixed worker pool, a concurrent user registry, a line-based application protocol and a Swing desktop client.

## Features

- `ServerSocket` TCP server with a configurable port.
- Fixed-size `ExecutorService` thread pool.
- `ConcurrentHashMap` registry with case-insensitive unique usernames.
- `LOGIN`, `MSG`, `USERS`, `PING` and `QUIT` operations.
- Broadcast chat messages and JOIN/LEAVE presence events.
- Clear protocol errors for invalid or out-of-order commands.
- Persistent TCP connection and background receiver thread in the Swing client.
- Swing controls for connect/disconnect, chat messages, an automatically refreshed online-user panel, ping and connection status.
- Cleanup for clean QUIT, abrupt disconnect, server shutdown and I/O failures.
- Semaphore admission limit to prevent unlimited accepted sockets waiting in the executor queue.

## Requirements

- JDK 11 or later.
- Python 3.8+ only for the optional automated integration test.
- No third-party Java dependencies.

## Compile

From the project root:

```bash
javac -encoding UTF-8 -d out src/ChatServer.java src/ChatClientGUI.java
```

## Start the server

```bash
java -cp out ChatServer 5000 50
```

The first argument is the port; the second is the maximum number of simultaneous client connections. Both are optional (defaults: port `5000`, maximum `50`).

## Start Swing clients

Run this command in two or more terminals:

```bash
java -cp out ChatClientGUI
```

Enter host `127.0.0.1`, port `5000`, and a unique username, then press **Connect**.

You may also launch and connect a client directly with:

```bash
java -cp out ChatClientGUI 127.0.0.1 5000 Mujtaba
```

For clients on another computer, enter the server computer's LAN IP address instead of `127.0.0.1` and allow inbound TCP traffic to the selected port in the server firewall.

## Run automated integration tests

Compile the project, then run:

```bash
python tests/integration_test.py
```

The test launches its own server instance and validates login, duplicate-name rejection, broadcast to multiple clients, USERS, PING/PONG, invalid commands, QUIT, presence notification and cleanup after an abrupt disconnect.

## Documentation and submission items

- `docs/PROTOCOL.md` — complete protocol specification and examples.
- `docs/ARCHITECTURE.md` — Mermaid and text architecture diagrams, plus concurrency explanation.
- `TEST_REPORT.md` — results of the automated protocol test run.
- `docs/architecture.png` / `docs/architecture.svg` — rendered architecture diagram.
- `screenshots/` — real application/test screenshots. See `screenshots/README.txt`.

## Shutdown

Clients should click **Disconnect**, which sends QUIT and waits for BYE. The server can be stopped with Ctrl+C; its shutdown hook closes the listening socket and active client sockets, then terminates the worker pool.

## Limitations / production hardening

This is a classroom implementation, not a production messenger. It uses plaintext TCP (no TLS), has no authentication beyond a claimed username, and does not persist message history. Production deployment should add TLS, real identity authentication, rate limiting, stronger message-size controls, idle timeouts, observability and preferably a scalable non-blocking network design.
