package com.example.student.common;

import java.util.List;

/** A response returned by the server. */
public record Response(boolean success, String code, String message,
                       Student student, List<Student> students) {
    public Response {
        students = students == null ? List.of() : List.copyOf(students);
    }

    public static Response success(String code, String message) {
        return new Response(true, code, message, null, List.of());
    }

    public static Response withStudent(String code, String message, Student student) {
        return new Response(true, code, message, student, List.of());
    }

    public static Response withStudents(String code, String message, List<Student> students) {
        return new Response(true, code, message, null, students);
    }

    public static Response error(String code, String message) {
        return new Response(false, code, message, null, List.of());
    }
}
