# Java TCP + JDBC Student Management System

A multi-client, console-based student management application. A Java TCP client sends commands to a Java server. **Only the server has JDBC code and database credentials**; the client cannot connect directly to MySQL.

## 1. Requirements

- Java 17 or newer
- Apache Maven 3.9 or newer
- MySQL 8.x (or a compatible MySQL server)
- TCP port `5555` available between the client and server

## 2. Project structure

```text
student-management-system/
├── pom.xml                  # Maven parent project
├── common/                  # Shared DTOs and TCP wire protocol; no JDBC
├── server/                  # TCP server, service, DAO and JDBC driver
├── client/                  # Console client; no JDBC dependency or SQL
├── database/schema.sql      # Database and table creation script
├── screenshots/             # Example console screenshots
└── REPORT.md                # Architecture, protocol, schema and test cases
```

## 3. Database setup

Create the database and table:

```bash
mysql -u root -p < database/schema.sql
```

The schema is in `database/schema.sql`. It creates `student_management.students` with an auto-generated primary key, a unique email, and a database-generated `created_at` timestamp.

Configure the server using environment variables (do not put real passwords in source code):

```bash
export DB_URL='jdbc:mysql://localhost:3306/student_management?serverTimezone=UTC'
export DB_USER='root'
export DB_PASSWORD='your_mysql_password'
```

Optional settings:

```bash
export DB_DRIVER='com.mysql.cj.jdbc.Driver'
export SERVER_PORT='5555'
```

`DB_URL`, `DB_USER`, and `DB_PASSWORD` are read by the **server only**. The default URL is `jdbc:mysql://localhost:3306/student_management?serverTimezone=UTC`.

## 4. Build and run

From the project root:

```bash
mvn clean test package
```

The build creates executable, dependency-inclusive JAR files:

- `server/target/server-1.0.0.jar`
- `client/target/client-1.0.0.jar`

Start the server in terminal 1:

```bash
java -jar server/target/server-1.0.0.jar
```

Start one or more clients in terminal 2 (and any additional client terminals):

```bash
java -jar client/target/client-1.0.0.jar 127.0.0.1 5555
```

The host and port are optional. Without arguments, the client uses `SERVER_HOST` (default `localhost`) and `SERVER_PORT` (default `5555`). Stop the server with `Ctrl+C`.

## 5. Client menu

```text
1. Add student
2. Find student by ID
3. List all students
4. Update student
5. Delete student
0. Exit
```

The server validates all fields even though the client also prevents blank console input. Email values must have a basic valid email shape. Student IDs must be positive. The database additionally enforces unique email addresses.

## 6. Error handling and safety

- Every database operation uses `PreparedStatement` and bound parameters.
- JDBC `Connection`, `PreparedStatement`, and `ResultSet` objects use try-with-resources.
- Server-side SQL details are logged on the server; clients receive a safe error code and message.
- Each client is handled by a fixed 20-thread pool. A client disconnect or EOF closes its socket and streams.
- A client receives `NOT_FOUND`, `VALIDATION_ERROR`, `CONFLICT`, or `DATABASE_ERROR` responses instead of an unhandled SQL exception.
- The server is the trust boundary. Do not expose port `5555` to an untrusted public network without adding authentication, TLS, and request-rate controls.

## 7. Tests

Run the automated JDBC integration tests with:

```bash
mvn test
```

The tests use an isolated in-memory H2 database in MySQL compatibility mode; they do not need a running MySQL service. The application itself uses MySQL Connector/J at runtime. See `REPORT.md` for the test-case matrix and expected responses.

## 8. Screenshots

The `screenshots/` folder contains sample client workflows (ADD, FIND, LIST, UPDATE, DELETE), error scenarios, and server logs. These screenshots demonstrate the real TCP client/server code using a temporary in-memory test repository so they can be shown without MySQL credentials. The delivered production server uses `JdbcStudentDao` and MySQL as described above; the in-memory repository is not included in the production modules.
