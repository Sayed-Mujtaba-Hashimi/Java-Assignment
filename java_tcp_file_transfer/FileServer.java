import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;

/**
 * TCP file-transfer server.
 * Receives one file at a time and stores completed uploads in a safe directory.
 */
public class FileServer {
    private static final int DEFAULT_PORT = 5000;
    private static final int BUFFER_SIZE = 8192; // Fixed 8 KB transfer buffer
    private static final int HASH_LENGTH = 32;   // SHA-256 digest length in bytes
    private static final long MAX_FILE_SIZE = 100L * 1024 * 1024; // 100 MB
    private static final int SOCKET_TIMEOUT_MS = 120_000;

    public static void main(String[] args) {
        int port = DEFAULT_PORT;
        Path outputDirectory = Paths.get("received_files").toAbsolutePath().normalize();

        try {
            if (args.length >= 1) {
                port = Integer.parseInt(args[0]);
            }
            if (args.length >= 2) {
                outputDirectory = Paths.get(args[1]).toAbsolutePath().normalize();
            }
            if (port < 1 || port > 65535) {
                throw new IllegalArgumentException("Port must be between 1 and 65535.");
            }
            Files.createDirectories(outputDirectory);
        } catch (Exception e) {
            System.err.println("Server setup error: " + e.getMessage());
            System.err.println("Usage: java FileServer [port] [output-directory]");
            return;
        }

        System.out.println("TCP File Server");
        System.out.println("Saving files to: " + outputDirectory);
        System.out.println("Maximum file size: " + (MAX_FILE_SIZE / (1024 * 1024)) + " MB");

        try (ServerSocket serverSocket = new ServerSocket(port)) {
            System.out.println("Server listening on port " + port + "...");
            while (true) {
                Socket clientSocket = serverSocket.accept();
                System.out.println("\nClient connected: " + clientSocket.getRemoteSocketAddress());
                receiveFile(clientSocket, outputDirectory);
            }
        } catch (IOException e) {
            System.err.println("Server stopped: " + e.getMessage());
        }
    }

    private static void receiveFile(Socket clientSocket, Path outputDirectory) {
        Path temporaryFile = null;

        try (Socket socket = clientSocket) {
            socket.setSoTimeout(SOCKET_TIMEOUT_MS);
            DataInputStream input = new DataInputStream(
                    new BufferedInputStream(socket.getInputStream()));
            DataOutputStream output = new DataOutputStream(
                    new BufferedOutputStream(socket.getOutputStream()));

            try (input; output) {
                boolean readyToReceive = false;
                try {
                    // Read the metadata sent by the client.
                    String fileName = input.readUTF();
                    long fileSize = input.readLong();
                    System.out.println("Requested file: " + fileName + " (" + fileSize + " bytes)");

                    if (!isValidFileName(fileName)) {
                        sendResponse(output, false, "Invalid filename. Only a plain filename is allowed.");
                        return;
                    }
                    if (fileSize < 0 || fileSize > MAX_FILE_SIZE) {
                        sendResponse(output, false, "File size rejected. Maximum allowed size is 100 MB.");
                        return;
                    }

                    Path destination = outputDirectory.resolve(fileName).normalize();
                    if (!outputDirectory.equals(destination.getParent())) {
                        sendResponse(output, false, "Invalid destination filename.");
                        return;
                    }
                    if (Files.exists(destination)) {
                        sendResponse(output, false, "A file with that name already exists. Rename the file and try again.");
                        return;
                    }

                    // Receive into a temporary file. It becomes visible under its final name only
                    // after all bytes and the SHA-256 digest have been checked successfully.
                    temporaryFile = Files.createTempFile(outputDirectory, ".upload-", ".part");
                    sendResponse(output, true, "Accepted. The server is ready to receive the file.");
                    readyToReceive = true;

                    MessageDigest digest = newSha256Digest();
                    long receivedBytes = 0;
                    byte[] buffer = new byte[BUFFER_SIZE];

                    try (BufferedOutputStream fileOutput = new BufferedOutputStream(
                            Files.newOutputStream(temporaryFile))) {
                        while (receivedBytes < fileSize) {
                            int bytesToRead = (int) Math.min(buffer.length, fileSize - receivedBytes);
                            int bytesRead = input.read(buffer, 0, bytesToRead);

                            if (bytesRead == -1) {
                                throw new EOFException("Client disconnected before the complete file arrived.");
                            }
                            if (bytesRead == 0) {
                                continue;
                            }

                            fileOutput.write(buffer, 0, bytesRead);
                            digest.update(buffer, 0, bytesRead);
                            receivedBytes += bytesRead;
                            printProgress("Received", receivedBytes, fileSize);
                        }
                    }
                    if (fileSize == 0) {
                        printProgress("Received", 0, 0);
                    }
                    System.out.println();

                    // Read and verify the 32-byte SHA-256 digest sent after the file data.
                    byte[] clientDigest = new byte[HASH_LENGTH];
                    input.readFully(clientDigest);
                    if (!MessageDigest.isEqual(digest.digest(), clientDigest)) {
                        throw new IOException("SHA-256 verification failed. The file was not saved.");
                    }

                    // No REPLACE_EXISTING option: an existing file is never overwritten.
                    Files.move(temporaryFile, destination);
                    temporaryFile = null;

                    sendResponse(output, true, "Transfer complete. Saved as: " + destination.getFileName());
                    System.out.println("SUCCESS: Saved " + destination.getFileName() + " (" + receivedBytes + " bytes).");

                } catch (EOFException e) {
                    System.err.println("Transfer ended unexpectedly: " +
                            (e.getMessage() == null ? "connection closed before all data arrived" : e.getMessage()));
                    if (readyToReceive) {
                        try {
                            sendResponse(output, false, "Transfer incomplete: the connection ended early.");
                        } catch (IOException ignored) {
                            // The client may have disconnected; temporary-file cleanup still runs.
                        }
                    }
                } catch (IOException e) {
                    System.err.println("Transfer error: " + e.getMessage());
                    if (readyToReceive) {
                        try {
                            sendResponse(output, false, "Transfer failed: " + e.getMessage());
                        } catch (IOException ignored) {
                            // The connection may have been lost while reporting the error.
                        }
                    } else {
                        try {
                            sendResponse(output, false, "Request failed: " + e.getMessage());
                        } catch (IOException ignored) {
                            // The connection may have been lost before a response could be sent.
                        }
                    }
                }
            }
        } catch (IOException e) {
            System.err.println("Connection error: " + e.getMessage());
        } finally {
            if (temporaryFile != null) {
                try {
                    Files.deleteIfExists(temporaryFile);
                    System.out.println("Temporary upload file cleaned up.");
                } catch (IOException cleanupError) {
                    System.err.println("Could not remove temporary file: " + cleanupError.getMessage());
                }
            }
        }
    }

    private static boolean isValidFileName(String fileName) {
        if (fileName == null || fileName.isBlank() || fileName.length() > 100) {
            return false;
        }
        if (fileName.startsWith(".") || fileName.endsWith(".") || fileName.endsWith(" ")) {
            return false;
        }
        if (fileName.contains("/") || fileName.contains("\\") || fileName.equals("..")) {
            return false;
        }
        if (fileName.getBytes(StandardCharsets.UTF_8).length > 240) {
            return false;
        }
        // Permit letters, digits, spaces, dots, underscores and hyphens only.
        return fileName.matches("[\\p{L}\\p{N}][\\p{L}\\p{N}._ -]{0,99}");
    }

    private static void sendResponse(DataOutputStream output, boolean accepted, String message)
            throws IOException {
        output.writeBoolean(accepted);
        output.writeUTF(message);
        output.flush();
    }

    private static MessageDigest newSha256Digest() throws IOException {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException e) {
            throw new IOException("SHA-256 is not available on this Java runtime.", e);
        }
    }

    private static void printProgress(String action, long completed, long total) {
        double percent = total == 0 ? 100.0 : (completed * 100.0 / total);
        System.out.printf("\r%s: %,d / %,d bytes (%.1f%%)", action, completed, total, percent);
    }
}
