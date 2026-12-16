# Java TCP File-Transfer Application

## 1. Overview

This project contains a TCP client and server written in standard Java. The client sends a filename, the file size, and the file bytes. The server validates the request and saves the upload in its receiving directory.

The implementation uses `DataInputStream` and `DataOutputStream` for the protocol, buffered file streams for disk access, and a fixed 8 KB byte buffer. Both sides display byte counts and transfer percentages.

**Safety and reliability features**

- Maximum accepted file size: **100 MB**.
- Rejects invalid names and path-traversal attempts such as `../file.txt`.
- Does not overwrite an existing file.
- Writes to a temporary `.part` file and renames it only after a complete, verified transfer.
- Uses SHA-256 to detect corrupted or mismatched file data.
- Detects premature EOF, handles socket/I/O errors, closes streams and sockets with try-with-resources, and deletes incomplete temporary files.
- Socket read timeout: 120 seconds; client connection timeout: 10 seconds.

The server handles one client at a time, which keeps this assignment version easy to follow.

## 2. Project files

- `FileServer.java` — listens for connections, validates metadata, receives bytes, verifies the digest, and saves the file.
- `FileClient.java` — reads a local file and transfers it to the server.
- `screenshots/` — test-run screenshots for the client and server.
- `received_files/` — example output directory. A successful test file is included here.

## 3. Requirements

- JDK 11 or later (tested with the Java compiler/runtime available in the build environment).
- A terminal or command prompt.
- Both computers must be able to reach the server over the network. For a remote server, allow inbound TCP traffic on the chosen port in the firewall.

## 4. Compile

Open a terminal in the project directory:

```bash
javac FileServer.java FileClient.java
```

## 5. Run the server

Start the server first:

```bash
java FileServer
```

The default port is `5000`, and received files are saved in `received_files/`.

Optional port and output directory:

```bash
java FileServer 5000 received_files
```

## 6. Run the client

Open a second terminal in the project directory:

```bash
java FileClient 127.0.0.1 sample_to_send.txt 5000
```

Replace `127.0.0.1` with the server computer's IP address when running across two computers. Replace `sample_to_send.txt` with the path of the file to send.

After a successful transfer, the received copy appears in the server's `received_files/` directory.

## 7. Protocol format

All metadata and status messages are written using Java's `DataOutputStream` methods. The file body is sent as raw bytes, not converted to text.

| Order | Direction | Data | Encoding / size |
|---|---|---|---|
| 1 | Client → Server | Filename | `writeUTF()` / `readUTF()` |
| 2 | Client → Server | File size | `writeLong()` / `readLong()` — 8 bytes |
| 3 | Server → Client | Accepted flag | `writeBoolean()` / `readBoolean()` |
| 4 | Server → Client | Status message | `writeUTF()` / `readUTF()` |
| 5 | Client → Server | File content | Exactly `fileSize` raw bytes |
| 6 | Client → Server | SHA-256 digest | 32 raw bytes |
| 7 | Server → Client | Final success flag | `writeBoolean()` / `readBoolean()` |
| 8 | Server → Client | Final message | `writeUTF()` / `readUTF()` |

The client flushes the header before waiting for the server's acceptance response. The server flushes its response before the file body is sent. The server reads exactly the announced number of bytes, then reads the 32-byte digest. This fixed-length body prevents the receiver from accidentally reading beyond the current file. The digest is an integrity check; it is not encryption.

## 8. I/O classes used

- **`ServerSocket`** — opens the listening TCP port and waits for a connection.
- **`Socket`** — represents the connected client/server communication channel.
- **`DataInputStream`** — reads typed protocol fields (`readUTF`, `readLong`, `readBoolean`) and raw file bytes.
- **`DataOutputStream`** — writes typed protocol fields (`writeUTF`, `writeLong`, `writeBoolean`) and raw file bytes.
- **`BufferedInputStream` / `BufferedOutputStream`** — reduce frequent disk and network I/O operations by buffering data. Buffered file streams are used for reading and writing the file on disk; buffered socket streams are used for protocol communication.
- **`Files` / `Path`** — create directories and temporary files, inspect file size, and move/delete files.
- **`MessageDigest`** — calculates and verifies the SHA-256 digest of the transferred bytes.

## 9. EOF, errors, and cleanup

The receiver loops until it has received exactly the announced file size. If `read()` returns `-1` before that point, the transfer is incomplete and an `EOFException` is raised. Socket timeouts and other I/O failures are handled as transfer errors. The server stores data in a temporary file first; if the connection ends early or verification fails, the temporary file is deleted. Try-with-resources closes the socket and streams even when an exception occurs.

## 10. Test result

The included screenshots show a successful local transfer. The received file is compared with the source file using SHA-256 to confirm that the contents match.
