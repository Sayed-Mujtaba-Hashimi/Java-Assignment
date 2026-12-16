import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.PrintWriter;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Semaphore;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Multi-user TCP chat server.
 *
 * Protocol is UTF-8, newline-delimited text. A connection must send LOGIN
 * before it can use MSG, USERS, PING or QUIT.
 */
public final class ChatServer implements AutoCloseable {
    private static final int DEFAULT_PORT = 5000;
    private static final int DEFAULT_MAX_CLIENTS = 50;
    private static final int MAX_LINE_LENGTH = 4096;

    private final ServerSocket serverSocket;
    private final ExecutorService clientPool;
    private final Semaphore clientSlots;
    private final ConcurrentMap<String, ClientHandler> users = new ConcurrentHashMap<>();
    // Includes handlers that have not logged in yet; shutdown must close every socket.
    private final java.util.Set<ClientHandler> handlers = ConcurrentHashMap.newKeySet();
    private final AtomicBoolean started = new AtomicBoolean(false);
    private final AtomicBoolean stopping = new AtomicBoolean(false);

    public ChatServer(int port, int maxClients) throws IOException {
        if (maxClients < 1) {
            throw new IllegalArgumentException("maxClients must be at least 1");
        }
        serverSocket = new ServerSocket(port);
        clientSlots = new Semaphore(maxClients);
        AtomicInteger workerNumber = new AtomicInteger(1);
        ThreadFactory factory = task -> {
            Thread thread = new Thread(task, "chat-worker-" + workerNumber.getAndIncrement());
            thread.setDaemon(false);
            return thread;
        };
        clientPool = Executors.newFixedThreadPool(maxClients, factory);
    }

    public int getPort() {
        return serverSocket.getLocalPort();
    }

    public void start() {
        if (!started.compareAndSet(false, true)) {
            throw new IllegalStateException("Server has already been started");
        }

        System.out.println("SERVER_READY port=" + getPort());
        System.out.println("Maximum concurrent clients: " + clientSlots.availablePermits());

        try {
            while (!stopping.get()) {
                Socket socket = serverSocket.accept();
                socket.setTcpNoDelay(true);

                // The semaphore prevents the fixed pool's internal queue from
                // accumulating an unlimited number of live client sockets.
                if (!clientSlots.tryAcquire()) {
                    rejectBusyClient(socket);
                    continue;
                }

                ClientHandler handler = new ClientHandler(socket);
                handlers.add(handler);
                try {
                    clientPool.execute(handler);
                } catch (RuntimeException ex) {
                    handlers.remove(handler);
                    clientSlots.release();
                    closeQuietly(socket);
                    if (!stopping.get()) {
                        System.err.println("Could not schedule client: " + ex.getMessage());
                    }
                }
            }
        } catch (SocketException ex) {
            if (!stopping.get()) {
                System.err.println("Server socket error: " + ex.getMessage());
            }
        } catch (IOException ex) {
            if (!stopping.get()) {
                System.err.println("Accept failed: " + ex.getMessage());
            }
        } finally {
            shutdownResources();
        }
    }

    private void rejectBusyClient(Socket socket) {
        try (Socket rejected = socket;
             PrintWriter writer = new PrintWriter(
                     new OutputStreamWriter(rejected.getOutputStream(), StandardCharsets.UTF_8), true)) {
            writer.println("ERR SERVER_FULL Maximum number of clients reached.");
        } catch (IOException ignored) {
            // The peer may already have closed the connection.
        }
    }

    private void broadcast(String message, String excludedKey) {
        for (Map.Entry<String, ClientHandler> entry : users.entrySet()) {
            if (excludedKey == null || !entry.getKey().equals(excludedKey)) {
                entry.getValue().send(message);
            }
        }
    }

    private String createUsersLine() {
        List<String> names = new ArrayList<>();
        for (ClientHandler handler : users.values()) {
            String name = handler.getUsername();
            if (name != null) {
                names.add(name);
            }
        }
        names.sort(String.CASE_INSENSITIVE_ORDER);
        return "USERS " + String.join(",", names);
    }

    @Override
    public void close() {
        shutdownResources();
    }

    private void shutdownResources() {
        if (!stopping.compareAndSet(false, true)) {
            return;
        }

        System.out.println("SERVER_STOPPING");
        try {
            serverSocket.close();
        } catch (IOException ignored) {
        }

        // Close every accepted handler, including clients that have not logged in.
        // Closing sockets unblocks handlers blocked in readLine().
        for (ClientHandler handler : handlers) {
            handler.closeSocket();
        }

        clientPool.shutdown();
        try {
            if (!clientPool.awaitTermination(3, TimeUnit.SECONDS)) {
                clientPool.shutdownNow();
                if (!clientPool.awaitTermination(2, TimeUnit.SECONDS)) {
                    System.err.println("Some client workers did not terminate promptly.");
                }
            }
        } catch (InterruptedException ex) {
            clientPool.shutdownNow();
            Thread.currentThread().interrupt();
        }

        System.out.println("SERVER_STOPPED");
    }

    private static void closeQuietly(Socket socket) {
        try {
            socket.close();
        } catch (IOException ignored) {
        }
    }

    private final class ClientHandler implements Runnable {
        private final Socket socket;
        private volatile boolean active = true;
        private volatile String username;
        private volatile String userKey;
        private PrintWriter writer;

        ClientHandler(Socket socket) {
            this.socket = socket;
        }

        @Override
        public void run() {
            try (Socket clientSocket = socket;
                 BufferedReader reader = new BufferedReader(new InputStreamReader(
                         clientSocket.getInputStream(), StandardCharsets.UTF_8));
                 PrintWriter output = new PrintWriter(new OutputStreamWriter(
                         clientSocket.getOutputStream(), StandardCharsets.UTF_8), true)) {
                writer = output;
                send("INFO Send LOGIN <username> to join.");
                String line;
                while (active && (line = reader.readLine()) != null) {
                    if (line.length() > MAX_LINE_LENGTH) {
                        send("ERR LINE_TOO_LONG Maximum command length is " + MAX_LINE_LENGTH + ".");
                        break;
                    }
                    if (!handleCommand(line.trim())) {
                        break;
                    }
                }
            } catch (SocketException ex) {
                if (active && !stopping.get()) {
                    System.out.println("Socket closed unexpectedly: " + socket.getRemoteSocketAddress());
                }
            } catch (IOException ex) {
                if (active && !stopping.get()) {
                    System.out.println("Client I/O error: " + ex.getMessage());
                }
            } finally {
                disconnect();
                handlers.remove(this);
                clientSlots.release();
            }
        }

        /**
         * @return false when this handler should stop reading and close.
         */
        private boolean handleCommand(String line) {
            if (line.isEmpty()) {
                send("ERR EMPTY_COMMAND Empty lines are not commands.");
                return true;
            }

            int separator = line.indexOf(' ');
            String command = (separator < 0 ? line : line.substring(0, separator))
                    .toUpperCase(Locale.ROOT);
            String argument = separator < 0 ? "" : line.substring(separator + 1).trim();

            if (username == null) {
                if (!"LOGIN".equals(command)) {
                    send("ERR LOGIN_REQUIRED LOGIN must be the first command.");
                    return true;
                }
                return login(argument);
            }

            switch (command) {
                case "LOGIN":
                    send("ERR ALREADY_LOGGED_IN This connection already has a username.");
                    return true;
                case "MSG":
                    if (argument.isEmpty()) {
                        send("ERR EMPTY_MESSAGE MSG requires message text.");
                    } else {
                        broadcast("MSG " + username + ": " + argument, null);
                    }
                    return true;
                case "USERS":
                    if (!argument.isEmpty()) {
                        send("ERR BAD_SYNTAX USERS takes no arguments.");
                    } else {
                        send(createUsersLine());
                    }
                    return true;
                case "PING":
                    send("PONG" + (argument.isEmpty() ? "" : " " + argument));
                    return true;
                case "QUIT":
                    send("BYE");
                    return false;
                default:
                    send("ERR UNKNOWN_COMMAND Unknown command: " + command);
                    return true;
            }
        }

        private boolean login(String requestedName) {
            if (requestedName.isEmpty()) {
                send("ERR BAD_SYNTAX LOGIN requires a username.");
                return true;
            }
            if (!requestedName.matches("[A-Za-z0-9_]{3,20}")) {
                send("ERR INVALID_USERNAME Use 3-20 letters, digits or underscores.");
                return true;
            }

            String key = requestedName.toLowerCase(Locale.ROOT);
            if (stopping.get() || !active) {
                send("ERR SERVER_SHUTTING_DOWN Server is shutting down.");
                return false;
            }

            // Atomic registration: no containsKey-then-put race.
            ClientHandler previous = users.putIfAbsent(key, this);
            if (previous != null) {
                send("ERR DUPLICATE_USERNAME Username is already in use.");
                return false;
            }

            userKey = key;
            username = requestedName;
            send("LOGIN_OK " + username);
            System.out.println("LOGIN username=" + username
                    + " remote=" + socket.getRemoteSocketAddress()
                    + " worker=" + Thread.currentThread().getName());
            broadcast("EVENT JOIN " + username, userKey);
            return true;
        }

        private synchronized void send(String message) {
            PrintWriter currentWriter = writer;
            if (active && currentWriter != null) {
                currentWriter.println(message);
                if (currentWriter.checkError()) {
                    active = false;
                }
            }
        }

        private void disconnect() {
            active = false;
            String key = userKey;
            String oldUsername = username;
            if (key != null && oldUsername != null) {
                // Conditional remove prevents a stale handler deleting a newer entry.
                users.remove(key, this);
                if (!stopping.get()) {
                    broadcast("EVENT LEAVE " + oldUsername, key);
                }
                System.out.println("LOGOUT username=" + oldUsername);
            }
        }

        private String getUsername() {
            return username;
        }

        private void closeSocket() {
            active = false;
            closeQuietly(socket);
        }
    }

    public static void main(String[] args) throws IOException {
        int port = args.length > 0 ? Integer.parseInt(args[0]) : DEFAULT_PORT;
        int maxClients = args.length > 1 ? Integer.parseInt(args[1]) : DEFAULT_MAX_CLIENTS;

        ChatServer server = new ChatServer(port, maxClients);
        Runtime.getRuntime().addShutdownHook(new Thread(server::close, "chat-server-shutdown"));
        server.start();
    }
}
