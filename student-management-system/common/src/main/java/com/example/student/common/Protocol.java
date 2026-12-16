package com.example.student.common;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/** Binary, length-aware UTF protocol based on DataInputStream/DataOutputStream. */
public final class Protocol {
    private static final int MAX_LIST_SIZE = 10_000;

    private Protocol() { }

    public static Request readRequest(DataInputStream in) throws IOException {
        final String command;
        try {
            command = in.readUTF();
        } catch (EOFException endOfStream) {
            return null; // A clean disconnect between requests.
        }

        return switch (command) {
            case "ADD" -> new Request(command, 0, in.readUTF(), in.readUTF(), in.readUTF());
            case "FIND", "DELETE" -> new Request(command, in.readInt(), null, null, null);
            case "UPDATE" -> new Request(command, in.readInt(), in.readUTF(), in.readUTF(), in.readUTF());
            case "LIST", "EXIT" -> new Request(command, 0, null, null, null);
            default -> new Request(command, 0, null, null, null);
        };
    }

    public static void writeRequest(DataOutputStream out, Request request) throws IOException {
        out.writeUTF(request.command());
        switch (request.command()) {
            case "ADD" -> {
                out.writeUTF(request.name());
                out.writeUTF(request.email());
                out.writeUTF(request.department());
            }
            case "FIND", "DELETE" -> out.writeInt(request.id());
            case "UPDATE" -> {
                out.writeInt(request.id());
                out.writeUTF(request.name());
                out.writeUTF(request.email());
                out.writeUTF(request.department());
            }
            case "LIST", "EXIT" -> { /* No additional fields. */ }
            default -> { /* Unknown command: send its name only. */ }
        }
        out.flush();
    }

    public static void writeResponse(DataOutputStream out, Response response) throws IOException {
        out.writeBoolean(response.success());
        out.writeUTF(response.code() == null ? "UNKNOWN" : response.code());
        out.writeUTF(response.message() == null ? "" : response.message());
        out.writeBoolean(response.student() != null);
        if (response.student() != null) writeStudent(out, response.student());
        out.writeInt(response.students().size());
        for (Student student : response.students()) writeStudent(out, student);
        out.flush();
    }

    public static Response readResponse(DataInputStream in) throws IOException {
        boolean success = in.readBoolean();
        String code = in.readUTF();
        String message = in.readUTF();
        Student student = in.readBoolean() ? readStudent(in) : null;
        int count = in.readInt();
        if (count < 0 || count > MAX_LIST_SIZE) {
            throw new IOException("Invalid student-list size in server response: " + count);
        }
        List<Student> students = new ArrayList<>(count);
        for (int i = 0; i < count; i++) students.add(readStudent(in));
        return new Response(success, code, message, student, students);
    }

    private static void writeStudent(DataOutputStream out, Student student) throws IOException {
        out.writeInt(student.id());
        out.writeUTF(student.name());
        out.writeUTF(student.email());
        out.writeUTF(student.department());
        out.writeUTF(student.createdAt() == null ? "" : student.createdAt());
    }

    private static Student readStudent(DataInputStream in) throws IOException {
        return new Student(in.readInt(), in.readUTF(), in.readUTF(), in.readUTF(), in.readUTF());
    }
}
