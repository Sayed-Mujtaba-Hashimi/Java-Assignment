package com.example.student.server;

import com.example.student.server.dao.JdbcStudentDao;
import com.example.student.server.service.StudentService;

import java.io.IOException;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

/** TCP server. Only this process creates JDBC connections. */
public final class StudentServer implements AutoCloseable {
    private final int port;
    private final StudentService service;
    private final ExecutorService clients = Executors.newFixedThreadPool(20);
    private ServerSocket serverSocket;

    public StudentServer(int port, StudentService service) {
        this.port = port;
        this.service = service;
    }

    public void start() throws IOException {
        serverSocket = new ServerSocket(port);
        System.out.println("Student Management Server listening on port " + port);
        System.out.println("Waiting for TCP clients... (Ctrl+C to stop)");
        try {
            while (!serverSocket.isClosed()) {
                Socket socket = serverSocket.accept();
                System.out.println("Client connected: " + socket.getRemoteSocketAddress());
                clients.execute(new ClientHandler(socket, service));
            }
        } catch (SocketException closedDuringShutdown) {
            if (!serverSocket.isClosed()) throw closedDuringShutdown;
        } finally {
            close();
        }
    }

    @Override
    public void close() {
        try {
            if (serverSocket != null && !serverSocket.isClosed()) serverSocket.close();
        } catch (IOException e) {
            System.err.println("Could not close server socket: " + e.getMessage());
        }
        clients.shutdown();
        try {
            if (!clients.awaitTermination(5, TimeUnit.SECONDS)) clients.shutdownNow();
        } catch (InterruptedException e) {
            clients.shutdownNow();
            Thread.currentThread().interrupt();
        }
    }

    public static void main(String[] args) {
        int port = Integer.parseInt(System.getenv().getOrDefault("SERVER_PORT", "5555"));
        DatabaseConfig config = DatabaseConfig.fromEnvironment();
        System.out.println("Database URL: " + config.url());
        System.out.println("Database user: " + config.username());
        // Never print the database password.
        StudentService service = new StudentService(new JdbcStudentDao(config));
        StudentServer server = new StudentServer(port, service);
        Runtime.getRuntime().addShutdownHook(new Thread(server::close, "server-shutdown"));
        try {
            server.start();
        } catch (IOException e) {
            System.err.println("Server stopped: " + e.getMessage());
            System.exit(1);
        }
    }
}
