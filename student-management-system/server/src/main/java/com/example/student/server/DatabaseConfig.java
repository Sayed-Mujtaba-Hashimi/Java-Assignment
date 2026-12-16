package com.example.student.server;

/** Database settings are read on the server only. System properties override environment variables. */
public record DatabaseConfig(String url, String username, String password, String driverClass) {
    public static DatabaseConfig fromEnvironment() {
        return new DatabaseConfig(
                setting("DB_URL", "jdbc:mysql://localhost:3306/student_management?serverTimezone=UTC"),
                setting("DB_USER", "root"),
                setting("DB_PASSWORD", ""),
                setting("DB_DRIVER", "com.mysql.cj.jdbc.Driver")
        );
    }

    private static String setting(String key, String fallback) {
        String systemValue = System.getProperty("student." + key.toLowerCase());
        if (systemValue != null) return systemValue;
        String environmentValue = System.getenv(key);
        return environmentValue == null ? fallback : environmentValue;
    }
}
