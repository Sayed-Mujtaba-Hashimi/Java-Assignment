package com.example.student.server;

import com.example.student.common.Request;
import com.example.student.common.Response;
import com.example.student.server.dao.JdbcStudentDao;
import com.example.student.server.service.StudentService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.Statement;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/** JDBC integration tests against an isolated in-memory H2 database. */
class StudentServiceIntegrationTest {
    private StudentService service;

    @BeforeEach
    void setUp() throws Exception {
        String url = "jdbc:h2:mem:students_" + UUID.randomUUID().toString().replace("-", "")
                + ";MODE=MySQL;DB_CLOSE_DELAY=-1";
        try (Connection connection = DriverManager.getConnection(url, "sa", "");
             Statement statement = connection.createStatement()) {
            statement.execute("CREATE TABLE students ("
                    + "id INT AUTO_INCREMENT PRIMARY KEY, "
                    + "name VARCHAR(120) NOT NULL, "
                    + "email VARCHAR(254) NOT NULL UNIQUE, "
                    + "department VARCHAR(100) NOT NULL, "
                    + "created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP)");
        }
        JdbcStudentDao dao = new JdbcStudentDao(new DatabaseConfig(url, "sa", "", "org.h2.Driver"));
        service = new StudentService(dao);
    }

    @Test
    void addFindListUpdateDeleteLifecycle() {
        Response added = service.handle(Request.add("Mujtaba Hashimi", "mujtaba@example.com", "Software Engineering"));
        assertTrue(added.success());
        assertEquals("CREATED", added.code());
        int id = added.student().id();
        assertTrue(id > 0);

        Response found = service.handle(Request.find(id));
        assertTrue(found.success());
        assertEquals("Mujtaba Hashimi", found.student().name());

        Response listed = service.handle(Request.list());
        assertTrue(listed.success());
        assertEquals(1, listed.students().size());

        Response updated = service.handle(Request.update(id, "Mujtaba H.", "mujtaba.h@example.com", "Computer Science"));
        assertTrue(updated.success());
        assertEquals("Mujtaba H.", updated.student().name());
        assertEquals("Computer Science", updated.student().department());

        Response deleted = service.handle(Request.delete(id));
        assertTrue(deleted.success());
        assertEquals("NOT_FOUND", service.handle(Request.find(id)).code());
    }

    @Test
    void rejectsInvalidEmailAndNonPositiveId() {
        Response invalidEmail = service.handle(Request.add("Test Student", "not-an-email", "IT"));
        assertFalse(invalidEmail.success());
        assertEquals("VALIDATION_ERROR", invalidEmail.code());

        Response invalidId = service.handle(Request.find(0));
        assertFalse(invalidId.success());
        assertEquals("VALIDATION_ERROR", invalidId.code());
    }

    @Test
    void reportsDuplicateEmailAsConflict() {
        assertTrue(service.handle(Request.add("First Student", "same@example.com", "IT")).success());
        Response duplicate = service.handle(Request.add("Second Student", "same@example.com", "Business"));
        assertFalse(duplicate.success());
        assertEquals("CONFLICT", duplicate.code());
    }

    @Test
    void reportsMissingRecord() {
        Response result = service.handle(Request.delete(9999));
        assertFalse(result.success());
        assertEquals("NOT_FOUND", result.code());
    }

    @Test
    void rejectsUnknownCommand() {
        Response result = service.handle(new Request("DROP_TABLE", 0, null, null, null));
        assertFalse(result.success());
        assertEquals("UNKNOWN_COMMAND", result.code());
    }
}
