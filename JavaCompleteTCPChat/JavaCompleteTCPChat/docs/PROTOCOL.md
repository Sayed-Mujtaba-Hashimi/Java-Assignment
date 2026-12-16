# TCP Chat Protocol Specification

## 1. Transport and framing

- Transport: TCP.
- Character encoding: UTF-8.
- Framing: one command or server event per line, terminated by LF (`\n`); CRLF is also accepted by the line reader.
- The server sends an `INFO` greeting immediately after accepting a connection.
- A connection must successfully execute `LOGIN` before using other application commands.
- Username comparison is case-insensitive. Valid usernames contain 3–20 ASCII letters, digits or underscores.
- Maximum accepted command-line length: 4,096 characters.
- Chat messages may contain spaces. The first space separates the command from its payload.

## 2. Client-to-server commands

| Command | Example | Meaning |
|---|---|---|
| `LOGIN <username>` | `LOGIN Mujtaba` | Register a unique username on this TCP connection. |
| `MSG <text>` | `MSG Hello everyone` | Broadcast text to all logged-in clients, including the sender. |
| `USERS` | `USERS` | Request the current list of connected usernames. |
| `PING [token]` | `PING 42` | Check that the connection is responsive; an optional token is echoed. |
| `QUIT` | `QUIT` | Leave the chat and close the connection cleanly. |

## 3. Server-to-client responses and events

| Line | Meaning |
|---|---|
| `INFO <text>` | Initial server greeting / usage instruction. |
| `LOGIN_OK <username>` | Login succeeded. |
| `ERR <code> <description>` | Command or request rejected. |
| `MSG <username>: <text>` | Chat message broadcast. |
| `USERS <name1>,<name2>,...` | Snapshot of currently registered users. |
| `PONG [token]` | Response to `PING`; token is echoed when supplied. |
| `EVENT JOIN <username>` | Another user joined. |
| `EVENT LEAVE <username>` | Another user left or disconnected. |
| `BYE` | Server acknowledged `QUIT`. |

## 4. Error codes

| Code | Cause |
|---|---|
| `LOGIN_REQUIRED` | A command other than LOGIN was sent before login. |
| `BAD_SYNTAX` | Required argument missing or unexpected argument supplied. |
| `INVALID_USERNAME` | Username format is invalid. |
| `DUPLICATE_USERNAME` | Username is already in use (case-insensitive). |
| `ALREADY_LOGGED_IN` | LOGIN was repeated on an authenticated connection. |
| `EMPTY_MESSAGE` | MSG payload is empty. |
| `EMPTY_COMMAND` | Empty command line received. |
| `UNKNOWN_COMMAND` | Command name is not supported. |
| `LINE_TOO_LONG` | Command exceeds the maximum line length. |
| `SERVER_FULL` | Server has reached its configured concurrent-client limit. |
| `SERVER_SHUTTING_DOWN` | Server is no longer accepting logins. |

## 5. Example session

```text
S: INFO Send LOGIN <username> to join.
C: LOGIN Sara
S: LOGIN_OK Sara
C: USERS
S: USERS Sara
C: PING 7
S: PONG 7
C: MSG Hi!
S: MSG Sara: Hi!
C: QUIT
S: BYE
```

## 6. Disconnect rules

A clean client sends `QUIT` and waits for `BYE`. If a TCP socket reaches EOF or an I/O error occurs unexpectedly, the server removes that connection's registry entry and broadcasts `EVENT LEAVE`. The server also closes client sockets during shutdown so blocked receiver threads can exit.
