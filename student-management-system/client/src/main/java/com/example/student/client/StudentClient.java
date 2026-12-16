package com.example.student.client;

import com.example.student.common.Protocol;
import com.example.student.common.Request;
import com.example.student.common.Response;
import com.example.student.common.Student;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.util.List;
import java.util.Scanner;

/** Console client. It communicates only through the TCP protocol; it has no JDBC code. */
public final class StudentClient {
    private StudentClient() { }

    public static void main(String[] args) {
        String host = args.length >= 1 ? args[0] : System.getenv().getOrDefault("SERVER_HOST", "localhost");
        int port = args.length >= 2 ? Integer.parseInt(args[1])
                : Integer.parseInt(System.getenv().getOrDefault("SERVER_PORT", "5555"));

        try (Socket socket = new Socket(host, port);
             DataInputStream in = new DataInputStream(new BufferedInputStream(socket.getInputStream()));
             DataOutputStream out = new DataOutputStream(new BufferedOutputStream(socket.getOutputStream()));
             Scanner scanner = new Scanner(System.in)) {
            socket.setSoTimeout(30_000);
            System.out.println("Connected to Student Management Server at " + host + ":" + port);
            runMenu(scanner, in, out);
        } catch (SocketTimeoutException e) {
            System.err.println("Server did not respond within 30 seconds. Please try again.");
        } catch (IOException e) {
            System.err.println("Could not communicate with the server: " + e.getMessage());
            System.err.println("Check that the server is running and the host/port are correct.");
        }
    }

    private static void runMenu(Scanner scanner, DataInputStream in, DataOutputStream out) throws IOException {
        boolean running = true;
        while (running) {
            printMenu();
            System.out.print("Select an option: ");
            if (!scanner.hasNextLine()) break;
            String choice = scanner.nextLine().trim();
            Request request;
            switch (choice) {
                case "1" -> request = Request.add(readRequired(scanner, "Name: "),
                        readRequired(scanner, "Email: "), readRequired(scanner, "Department: "));
                case "2" -> request = Request.find(readId(scanner));
                case "3" -> request = Request.list();
                case "4" -> request = Request.update(readId(scanner),
                        readRequired(scanner, "New name: "), readRequired(scanner, "New email: "),
                        readRequired(scanner, "New department: "));
                case "5" -> request = Request.delete(readId(scanner));
                case "0" -> {
                    request = Request.exit();
                    running = false;
                }
                default -> {
                    System.out.println("Please choose a number from 0 to 5.\n");
                    continue;
                }
            }
            Protocol.writeRequest(out, request);
            Response response = Protocol.readResponse(in);
            printResponse(response);
            if (!response.success()) System.out.println("Error code: " + response.code());
            System.out.println();
        }
        System.out.println("Disconnected from server.");
    }

    private static void printMenu() {
        System.out.println("========== STUDENT MANAGEMENT ==========");
        System.out.println("1. Add student");
        System.out.println("2. Find student by ID");
        System.out.println("3. List all students");
        System.out.println("4. Update student");
        System.out.println("5. Delete student");
        System.out.println("0. Exit");
        System.out.println("========================================");
    }

    private static String readRequired(Scanner scanner, String prompt) {
        while (true) {
            System.out.print(prompt);
            String value = scanner.nextLine();
            if (!value.trim().isEmpty()) return value.trim();
            System.out.println("This field cannot be empty.");
        }
    }

    private static int readId(Scanner scanner) {
        System.out.print("Student ID: ");
        String value = scanner.nextLine().trim();
        try {
            return Integer.parseInt(value);
        } catch (NumberFormatException e) {
            System.out.println("That is not a valid integer ID.");
            return -1; // The server returns a structured validation error.
        }
    }

    private static void printResponse(Response response) {
        String status = response.success() ? "SUCCESS" : "ERROR";
        System.out.println("[" + status + "] " + response.message());
        if (response.student() != null) printStudent(response.student());
        List<Student> students = response.students();
        if (!students.isEmpty()) {
            System.out.printf("%-5s %-22s %-30s %-18s %-20s%n",
                    "ID", "NAME", "EMAIL", "DEPARTMENT", "CREATED AT");
            System.out.println("-".repeat(102));
            students.forEach(StudentClient::printStudentRow);
        } else if (response.success() && response.student() == null && "OK".equals(response.code())) {
            System.out.println("No student records found.");
        }
    }

    private static void printStudent(Student student) {
        System.out.println("ID         : " + student.id());
        System.out.println("Name       : " + student.name());
        System.out.println("Email      : " + student.email());
        System.out.println("Department : " + student.department());
        System.out.println("Created at : " + student.createdAt());
    }

    private static void printStudentRow(Student student) {
        System.out.printf("%-5d %-22.22s %-30.30s %-18.18s %-20.20s%n",
                student.id(), student.name(), student.email(), student.department(), student.createdAt());
    }
}
