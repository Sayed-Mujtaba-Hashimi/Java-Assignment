package com.example.student.server.service;

import com.example.student.common.Request;
import com.example.student.common.Response;
import com.example.student.server.dao.StudentDao;

import java.sql.SQLException;
import java.util.Locale;
import java.util.regex.Pattern;

/** Validates client input and maps repository results into protocol responses. */
public final class StudentService {
    private static final Pattern EMAIL = Pattern.compile("^[^\\s@]+@[^\\s@]+\\.[^\\s@]+$");
    private final StudentDao dao;

    public StudentService(StudentDao dao) {
        this.dao = dao;
    }

    public Response handle(Request request) {
        if (request == null || request.command() == null) {
            return Response.error("BAD_REQUEST", "A command is required.");
        }
        try {
            return switch (request.command().toUpperCase(Locale.ROOT)) {
                case "ADD" -> add(request);
                case "FIND" -> find(request.id());
                case "LIST" -> Response.withStudents("OK", "Found students.", dao.findAll());
                case "UPDATE" -> update(request);
                case "DELETE" -> delete(request.id());
                case "EXIT" -> Response.success("BYE", "Connection closed.");
                default -> Response.error("UNKNOWN_COMMAND", "Supported commands: ADD, FIND, LIST, UPDATE, DELETE, EXIT.");
            };
        } catch (ValidationException e) {
            return Response.error("VALIDATION_ERROR", e.getMessage());
        } catch (SQLException e) {
            // Keep SQL details on the server; never disclose credentials or SQL text to clients.
            System.err.println("[DB ERROR] " + e.getMessage());
            if (e.getSQLState() != null && e.getSQLState().startsWith("23")) {
                return Response.error("CONFLICT", "A student with that email may already exist.");
            }
            return Response.error("DATABASE_ERROR", "The database operation failed. Contact the server administrator.");
        }
    }

    private Response add(Request request) throws SQLException {
        String[] fields = validateStudent(request.name(), request.email(), request.department());
        return Response.withStudent("CREATED", "Student added successfully.",
                dao.add(fields[0], fields[1], fields[2]));
    }

    private Response find(int id) throws SQLException {
        validateId(id);
        return dao.findById(id)
                .map(student -> Response.withStudent("OK", "Student found.", student))
                .orElseGet(() -> Response.error("NOT_FOUND", "No student exists with ID " + id + "."));
    }

    private Response update(Request request) throws SQLException {
        validateId(request.id());
        String[] fields = validateStudent(request.name(), request.email(), request.department());
        if (!dao.update(request.id(), fields[0], fields[1], fields[2])) {
            return Response.error("NOT_FOUND", "No student exists with ID " + request.id() + ".");
        }
        return dao.findById(request.id())
                .map(student -> Response.withStudent("UPDATED", "Student updated successfully.", student))
                .orElseGet(() -> Response.error("NOT_FOUND", "Student no longer exists."));
    }

    private Response delete(int id) throws SQLException {
        validateId(id);
        return dao.delete(id)
                ? Response.success("DELETED", "Student deleted successfully.")
                : Response.error("NOT_FOUND", "No student exists with ID " + id + ".");
    }

    private static void validateId(int id) {
        if (id <= 0) throw new ValidationException("Student ID must be a positive number.");
    }

    private static String[] validateStudent(String name, String email, String department) {
        String safeName = clean(name, "Name", 120);
        String safeEmail = clean(email, "Email", 254);
        String safeDepartment = clean(department, "Department", 100);
        if (!EMAIL.matcher(safeEmail).matches()) {
            throw new ValidationException("Enter a valid email address, for example name@example.com.");
        }
        return new String[]{safeName, safeEmail, safeDepartment};
    }

    private static String clean(String value, String field, int maxLength) {
        if (value == null || value.trim().isEmpty()) throw new ValidationException(field + " is required.");
        String cleaned = value.trim();
        if (cleaned.length() > maxLength) {
            throw new ValidationException(field + " must be " + maxLength + " characters or fewer.");
        }
        return cleaned;
    }

    private static final class ValidationException extends RuntimeException {
        private static final long serialVersionUID = 1L;
        private ValidationException(String message) { super(message); }
    }
}
