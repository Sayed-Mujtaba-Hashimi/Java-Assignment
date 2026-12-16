package com.example.student.common;

/** A command sent by a TCP client. Unused fields are left empty/zero. */
public record Request(String command, int id, String name, String email, String department) {
    public static Request add(String name, String email, String department) {
        return new Request("ADD", 0, name, email, department);
    }

    public static Request find(int id) {
        return new Request("FIND", id, null, null, null);
    }

    public static Request list() {
        return new Request("LIST", 0, null, null, null);
    }

    public static Request update(int id, String name, String email, String department) {
        return new Request("UPDATE", id, name, email, department);
    }

    public static Request delete(int id) {
        return new Request("DELETE", id, null, null, null);
    }

    public static Request exit() {
        return new Request("EXIT", 0, null, null, null);
    }
}
