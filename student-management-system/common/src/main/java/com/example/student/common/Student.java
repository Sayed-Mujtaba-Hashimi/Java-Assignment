package com.example.student.common;

/** Data transferred between the client and server. */
public record Student(int id, String name, String email, String department, String createdAt) {
}
