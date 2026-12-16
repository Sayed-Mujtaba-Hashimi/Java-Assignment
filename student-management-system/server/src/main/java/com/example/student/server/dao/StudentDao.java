package com.example.student.server.dao;

import com.example.student.common.Student;
import java.sql.SQLException;
import java.util.List;
import java.util.Optional;

/** Repository boundary between the service layer and JDBC. */
public interface StudentDao {
    Student add(String name, String email, String department) throws SQLException;
    Optional<Student> findById(int id) throws SQLException;
    List<Student> findAll() throws SQLException;
    boolean update(int id, String name, String email, String department) throws SQLException;
    boolean delete(int id) throws SQLException;
}
