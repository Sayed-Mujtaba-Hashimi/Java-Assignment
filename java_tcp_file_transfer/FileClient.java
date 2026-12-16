import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;

/** Sends one local file to a FileServer using TCP. */
public class FileClient {
    private static final int DEFAULT_PORT = 5000;
    private static final int BUFFER_SIZE = 8192; // Must remain fixed-size
    private static final int HASH_LENGTH = 32;
    private static final long MAX_FILE_SIZE = 100L * 1024 * 1024;
    private static final int CONNECT_TIMEOUT_MS = 10_000;
    private static final int SOCKET_TIMEOUT_MS = 120_000;

    public static void main(String[] args) {
        if (args.length < 2 || args.length > 3) {
            System.out.println("Usage: java FileClient <server-host> <file-path> [port]");
            return;
        }

        String host = args[0];
        Path sourceFile = Paths.get(args[1]).toAbsolutePath().normalize();
        int port = DEFAULT_PORT;

        try {
            if (args.length == 3) {
                port = Integer.parseInt(args[2]);
            }
            if (port < 1 || port > 65535) {
                throw new IllegalArgumentException("Port must be between 1 and 65535.");
            }
            if (!Files.isRegularFile(sourceFile) || !Files.isReadable(sourceFile)) {
                throw new IOException("The selected path is not a readable regular file.");
            }

            String fileName = sourceFile.getFileName().toString();
            long fileSize = Files.size(sourceFile);
            if (!isValidFileName(fileName)) {
                throw new IOException("Invalid filename. Rename it using letters, numbers, spaces, dots, _ or -.");
            }
            if (fileSize > MAX_FILE_SIZE) {
                throw new IOException("File is larger than the 100 MB server limit.");
            }

            sendFile(host, port, sourceFile, fileName, fileSize);
        } catch (Exception e) {
            System.err.println("Client error: " + e.getMessage());
        }
    }

    private static void sendFile(String host, int port, Path sourceFile,
                                 String fileName, long fileSize) throws IOException {
        try (Socket socket = new Socket()) {
            socket.connect(new InetSocketAddress(host, port), CONNECT_TIMEOUT_MS);
            socket.setSoTimeout(SOCKET_TIMEOUT_MS);

            try (DataInputStream input = new DataInputStream(
                         new BufferedInputStream(socket.getInputStream()));
                 DataOutputStream output = new DataOutputStream(
                         new BufferedOutputStream(socket.getOutputStream()))) {

                System.out.println("Connected to " + host + ":" + port);
                System.out.println("Sending: " + fileName + " (" + fileSize + " bytes)");

                // Protocol header: modified-UTF filename followed by an 8-byte file size.
                output.writeUTF(fileName);
                output.writeLong(fileSize);
                output.flush();

                boolean accepted = input.readBoolean();
                String serverMessage = input.readUTF();
                System.out.println("Server: " + serverMessage);
                if (!accepted) {
                    return;
                }

                MessageDigest digest = newSha256Digest();
                long sentBytes = 0;
                byte[] buffer = new byte[BUFFER_SIZE];

                try (BufferedInputStream fileInput = new BufferedInputStream(
                        Files.newInputStream(sourceFile))) {
                    while (sentBytes < fileSize) {
                        int bytesToRead = (int) Math.min(buffer.length, fileSize - sentBytes);
                        int bytesRead = fileInput.read(buffer, 0, bytesToRead);

                        if (bytesRead == -1) {
                            throw new EOFException("The source file became shorter during transfer.");
                        }
                        if (bytesRead == 0) {
                            continue;
                        }

                        output.write(buffer, 0, bytesRead);
                        digest.update(buffer, 0, bytesRead);
                        sentBytes += bytesRead;
                        printProgress("Sent", sentBytes, fileSize);
                    }

                    // If the file grew after its size was read, deliberately send an invalid
                    // digest so the server rejects the upload instead of saving a partial file.
                    boolean fileGrew = fileInput.read() != -1;
                    if (fileGrew) {
                        System.out.println("\nWarning: source file changed during transfer.");
                    }

                    byte[] hash = digest.digest();
                    if (fileGrew) {
                        hash[0] = (byte) (hash[0] ^ 0x01);
                    }
                    output.write(hash);
                    output.flush();
                }

                if (fileSize == 0) {
                    printProgress("Sent", 0, 0);
                }
                System.out.println();

                boolean completed = input.readBoolean();
                String finalMessage = input.readUTF();
                System.out.println("Server: " + finalMessage);
                if (!completed) {
                    throw new IOException("The server did not accept the completed upload.");
                }
                System.out.println("SUCCESS: File transferred and verified.");
            }
        }
    }

    private static boolean isValidFileName(String fileName) {
        if (fileName == null || fileName.isBlank() || fileName.length() > 100
                || fileName.startsWith(".") || fileName.endsWith(".") || fileName.endsWith(" ")
                || fileName.contains("/") || fileName.contains("\\") || fileName.equals("..")
                || fileName.getBytes(StandardCharsets.UTF_8).length > 240) {
            return false;
        }
        return fileName.matches("[\\p{L}\\p{N}][\\p{L}\\p{N}._ -]{0,99}");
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
