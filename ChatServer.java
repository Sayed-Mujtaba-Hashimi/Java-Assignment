import java.io.*;
import java.net.*;
import java.util.*;
import java.util.concurrent.*;

/**
 * Multi-client TCP chat server.
 * Protocol: one UTF-8 command per line; one response/event per line.
 */
public class ChatServer {
    private static final int PORT = 5000;
    private static final int MAX_CLIENTS = 100;

    private final ServerSocket serverSocket;
    private final ExecutorService clientPool =
            Executors.newFixedThreadPool(MAX_CLIENTS);
    private final ConcurrentMap<String, ClientHandler> clients =
            new ConcurrentHashMap<>();

    public ChatServer(int port) throws IOException {
        serverSocket = new ServerSocket(port);
    }

    private void start() {
        System.out.println("Chat server listening on port " + serverSocket.getLocalPort());
        try {
            while (!serverSocket.isClosed()) {
                Socket socket = serverSocket.accept();
                socket.setTcpNoDelay(true);
                clientPool.execute(new ClientHandler(socket));
            }
        } catch (SocketException e) {
            if (!serverSocket.isClosed()) {
                System.err.println("Server socket error: " + e.getMessage());
            }
        } catch (IOException e) {
            System.err.println("Accept failed: " + e.getMessage());
        } finally {
            shutdown();
        }
    }

    private void broadcast(String message, String exceptUsername) {
        for (Map.Entry<String, ClientHandler> entry : clients.entrySet()) {
            if (!entry.getKey().equals(exceptUsername)) {
                entry.getValue().send(message);
            }
        }
    }

    private String usersList() {
        List<String> names = new ArrayList<>(clients.keySet());
        Collections.sort(names, String.CASE_INSENSITIVE_ORDER);
        return "USERS " + String.join(",", names);
    }

    private void shutdown() {
        try {
            if (!serverSocket.isClosed()) serverSocket.close();
        } catch (IOException ignored) { }
        for (ClientHandler client : clients.values()) client.close();
        clientPool.shutdown();
        try {
            if (!clientPool.awaitTermination(3, TimeUnit.SECONDS)) {
                clientPool.shutdownNow();
            }
        } catch (InterruptedException e) {
            clientPool.shutdownNow();
            Thread.currentThread().interrupt();
        }
    }

    private final class ClientHandler implements Runnable {
        private final Socket socket;
        private BufferedReader in;
        private PrintWriter out;
        private String username;
        private volatile boolean active = true;

        ClientHandler(Socket socket) {
            this.socket = socket;
        }

        @Override
        public void run() {
            try (Socket s = socket;
                 BufferedReader reader = new BufferedReader(
                         new InputStreamReader(s.getInputStream(), "UTF-8"));
                 PrintWriter writer = new PrintWriter(
                         new OutputStreamWriter(s.getOutputStream(), "UTF-8"), true)) {
                in = reader;
                out = writer;
                send("INFO Send JOIN <username> to enter the chat.");
                String line;
                while (active && (line = in.readLine()) != null) {
                    handleLine(line.trim());
                }
            } catch (IOException e) {
                if (active) System.out.println("Connection error: " + e.getMessage());
            } finally {
                disconnect();
            }
        }

        private void handleLine(String line) {
            if (line.isEmpty()) return;
            String[] parts = line.split("\\s+", 2);
            String command = parts[0].toUpperCase(Locale.ROOT);
            String argument = parts.length > 1 ? parts[1] : "";

            if (username == null) {
                if (!command.equals("JOIN") || argument.isBlank()) {
                    send("ERROR First command must be JOIN <username>.");
                    return;
                }
                String requested = argument.trim();
                if (!requested.matches("[A-Za-z0-9_]{3,20}")) {
                    send("ERROR Username must be 3-20 letters, digits or underscores.");
                    return;
                }
                if (clients.putIfAbsent(requested.toLowerCase(Locale.ROOT), this) != null) {
                    send("ERROR Username is already taken.");
                    return;
                }
                username = requested;
                send("OK JOINED " + username);
                broadcast("SYSTEM " + username + " joined the chat.", username);
                System.out.println(username + " joined from " + socket.getRemoteSocketAddress());
                return;
            }

            switch (command) {
                case "MSG":
                    if (argument.isBlank()) send("ERROR Message cannot be empty.");
                    else broadcast("MSG " + username + ": " + argument, null);
                    break;
                case "USERS":
                    send(usersList());
                    break;
                case "QUIT":
                    send("OK BYE");
                    active = false;
                    try { socket.close(); } catch (IOException ignored) { }
                    break;
                case "JOIN":
                    send("ERROR You are already joined.");
                    break;
                default:
                    send("ERROR Unknown command. Use MSG, USERS or QUIT.");
            }
        }

        // PrintWriter is synchronized so broadcasts from multiple worker threads
        // cannot interleave characters in the same client's output stream.
        private synchronized void send(String message) {
            if (out != null && active) {
                out.println(message);
                if (out.checkError()) active = false;
            }
        }

        private void disconnect() {
            active = false;
            if (username != null) {
                clients.remove(username.toLowerCase(Locale.ROOT), this);
                broadcast("SYSTEM " + username + " left the chat.", username);
                System.out.println(username + " disconnected.");
            }
        }

        private void close() {
            active = false;
            try { socket.close(); } catch (IOException ignored) { }
        }
    }

    public static void main(String[] args) throws IOException {
        int port = args.length > 0 ? Integer.parseInt(args[0]) : PORT;
        new ChatServer(port).start();
    }
}
