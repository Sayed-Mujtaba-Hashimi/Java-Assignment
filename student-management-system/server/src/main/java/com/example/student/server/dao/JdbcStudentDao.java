package com.example.student.server.dao;

import com.example.student.common.Student;
import com.example.student.server.DatabaseConfig;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/** All SQL lives in this DAO. Every value is bound through PreparedStatement. */
public final class JdbcStudentDao implements StudentDao {
    private static final String COLUMNS = "id, name, email, department, created_at";
    private final DatabaseConfig config;

    public JdbcStudentDao(DatabaseConfig config) {
        this.config = config;
    }

    private Connection openConnection() throws SQLException {
        try {
            if (config.driverClass() != null && !config.driverClass().isBlank()) {
                Class.forName(config.driverClass());
            }
        } catch (ClassNotFoundException e) {
            throw new SQLException("JDBC driver not found: " + config.driverClass(), e);
        }
        return DriverManager.getConnection(config.url(), config.username(), config.password());
    }

    @Override
    public Student add(String name, String email, String department) throws SQLException {
        String sql = "INSERT INTO students (name, email, department) VALUES (?, ?, ?)";
        int generatedId;
        try (Connection connection = openConnection();
             PreparedStatement statement = connection.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
            statement.setString(1, name);
            statement.setString(2, email);
            statement.setString(3, department);
            statement.executeUpdate();
            try (ResultSet keys = statement.getGeneratedKeys()) {
                if (!keys.next()) throw new SQLException("The database did not return a generated student ID.");
                generatedId = keys.getInt(1);
            }
        }
        return findById(generatedId).orElseThrow(
                () -> new SQLException("Student was inserted but could not be read back."));
    }

    @Override
    public Optional<Student> findById(int id) throws SQLException {
        String sql = "SELECT " + COLUMNS + " FROM students WHERE id = ?";
        try (Connection connection = openConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setInt(1, id);
            try (ResultSet result = statement.executeQuery()) {
                return result.next() ? Optional.of(mapStudent(result)) : Optional.empty();
            }
        }
    }

    @Override
    public List<Student> findAll() throws SQLException {
        String sql = "SELECT " + COLUMNS + " FROM students ORDER BY id";
        List<Student> students = new ArrayList<>();
        try (Connection connection = openConnection();
             PreparedStatement statement = connection.prepareStatement(sql);
             ResultSet result = statement.executeQuery()) {
            while (result.next()) students.add(mapStudent(result));
        }
        return students;
    }

    @Override
    public boolean update(int id, String name, String email, String department) throws SQLException {
        String sql = "UPDATE students SET name = ?, email = ?, department = ? WHERE id = ?";
        try (Connection connection = openConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setString(1, name);
            statement.setString(2, email);
            statement.setString(3, department);
            statement.setInt(4, id);
            return statement.executeUpdate() > 0;
        }
    }

    @Override
    public boolean delete(int id) throws SQLException {
        String sql = "DELETE FROM students WHERE id = ?";
        try (Connection connection = openConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setInt(1, id);
            return statement.executeUpdate() > 0;
        }
    }

    private Student mapStudent(ResultSet result) throws SQLException {
        Timestamp created = result.getTimestamp("created_at");
        String createdAt = created == null ? "" : created.toLocalDateTime().toString().replace('T', ' ');
        return new Student(result.getInt("id"), result.getString("name"),
                result.getString("email"), result.getString("department"), createdAt);
    }
}
