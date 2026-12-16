# Student Management System — Technical Report

## 1. Objective

Build a Java client-server application for student records using TCP sockets and JDBC. The client sends commands over the network. The server validates each command, calls the repository layer, and returns a structured response. The database is never accessed directly by the client.

## 2. Architecture

The project is split into three Maven modules:

```text
+----------------------+          TCP socket          +--------------------------+
| Console Client       | <--------------------------> | StudentServer            |
| StudentClient        |     Request / Response       | ClientHandler (per client)|
| No JDBC / no SQL     |                               +------------+-------------+
+----------------------+                                            |
                                                                    v
                                                         +----------------------+
                                                         | StudentService       |
                                                         | Validation + routing|
                                                         +----------+-----------+
                                                                    |
                                                                    v
                                                         +----------------------+
                                                         | StudentDao interface |
                                                         | JdbcStudentDao       |
                                                         +----------+-----------+
                                                                    |
                                                                    v
                                                         +----------------------+
                                                         | MySQL students table |
                                                         +----------------------+
```

**Module responsibilities**

- `common`: immutable `Student`, `Request`, and `Response` records, plus the shared binary protocol. It contains no JDBC classes.
- `client`: console menu, input collection, socket connection, and response display. It has no SQL statements, JDBC driver, or database configuration.
- `server`: TCP listener, one handler per connected client, service-level validation, DAO interface, JDBC DAO, and server-only database configuration.

**Request flow**

1. The client opens a TCP connection to the server.
2. The client writes a command and its fields using `DataOutputStream`.
3. `ClientHandler` reads the request and passes it to `StudentService`.
4. `StudentService` validates input and calls the `StudentDao` interface.
5. `JdbcStudentDao` runs parameterized SQL against MySQL.
6. The server serializes a `Response`; the client displays it.

The server uses a fixed pool of 20 worker threads, allowing multiple clients to be served concurrently. Each handler owns and closes its socket and buffered data streams.

## 3. Database schema

Database: `student_management`

Table: `students`

| Column | Type | Rules | Purpose |
|---|---|---|---|
| `id` | `INT` | Primary key, auto-increment | Unique student identifier |
| `name` | `VARCHAR(120)` | Not null | Student name |
| `email` | `VARCHAR(254)` | Not null, unique | Student email |
| `department` | `VARCHAR(100)` | Not null | Academic department |
| `created_at` | `TIMESTAMP` | Not null, default current timestamp | Record creation time |

The complete DDL is provided in `database/schema.sql`. The unique email constraint prevents duplicate student email values. The `created_at` value is assigned by the database and is not accepted from the client.

## 4. TCP protocol format

The protocol is a binary request/response protocol built with `DataInputStream` and `DataOutputStream`. All string fields use Java's `writeUTF` / `readUTF` encoding. Each `writeUTF` value is preceded by its two-byte encoded-length field. Integer IDs and list counts are four-byte integers; booleans are one byte. The connection remains open for multiple commands until `EXIT` or client disconnect.

### Request fields

Every request begins with `writeUTF(command)`.

| Command | Fields after command | Meaning |
|---|---|---|
| `ADD` | `writeUTF(name)`, `writeUTF(email)`, `writeUTF(department)` | Insert a student |
| `FIND` | `writeInt(id)` | Return one student by ID |
| `LIST` | None | Return all students, ordered by ID |
| `UPDATE` | `writeInt(id)`, then UTF name, email, department | Change a student's details |
| `DELETE` | `writeInt(id)` | Delete a student by ID |
| `EXIT` | None | Return acknowledgement and close the connection |

### Response fields

Every response is written in this order:

1. `writeBoolean(success)`
2. `writeUTF(code)`
3. `writeUTF(message)`
4. `writeBoolean(hasStudent)`; if true, one student record follows
5. `writeInt(studentCount)`; then `studentCount` student records follow

A student record is `writeInt(id)`, then UTF `name`, `email`, `department`, and `created_at`.

Common response codes:

| Code | Meaning |
|---|---|
| `CREATED` | Student inserted |
| `OK` | Find/list completed |
| `UPDATED` | Student updated |
| `DELETED` | Student deleted |
| `NOT_FOUND` | Requested ID does not exist |
| `VALIDATION_ERROR` | Invalid ID or student fields |
| `CONFLICT` | Duplicate email / database constraint conflict |
| `UNKNOWN_COMMAND` | Command is not supported |
| `DATABASE_ERROR` | Database operation failed; details remain in server log |
| `BYE` | Exit acknowledgement |

`writeUTF` supports up to 65,535 encoded bytes per string. Application field validation applies tighter limits to names, emails, and departments.

## 5. DAO and JDBC implementation

`StudentDao` defines `add`, `findById`, `findAll`, `update`, and `delete`. `JdbcStudentDao` is the only class containing SQL. Every SQL input is bound to a `PreparedStatement` placeholder (`?`); no client-provided value is concatenated into SQL.

Each operation uses try-with-resources for its JDBC connection, statement, and result set. The DAO maps result rows into the shared `Student` record. The `StudentService` separates validation and command handling from persistence, which makes the service testable with an alternate DAO implementation.

## 6. Test cases

The server module includes automated integration tests that execute the JDBC DAO against an isolated H2 database in MySQL compatibility mode. Manual client/server checks can be performed using the menu.

| ID | Scenario | Input/action | Expected result |
|---|---|---|---|
| TC-01 | Add valid student | Valid name, unique email, department | `CREATED`; generated ID and timestamp returned |
| TC-02 | Find existing student | Existing positive ID | `OK`; matching student returned |
| TC-03 | List records | `LIST` | `OK`; all rows returned in ascending ID order |
| TC-04 | Update record | Existing ID and valid fields | `UPDATED`; new values returned |
| TC-05 | Delete record | Existing ID | `DELETED`; subsequent find returns `NOT_FOUND` |
| TC-06 | Required field missing | Empty name/email/department | Client blocks blank input; crafted request returns `VALIDATION_ERROR` |
| TC-07 | Invalid email | `not-an-email` | `VALIDATION_ERROR` |
| TC-08 | Invalid ID | ID `0` or a negative value | `VALIDATION_ERROR` |
| TC-09 | Missing record | An unused positive ID | `NOT_FOUND` |
| TC-10 | Duplicate email | Add the same email twice | Second request returns `CONFLICT` |
| TC-11 | Unknown command | Unsupported command text | `UNKNOWN_COMMAND` |
| TC-12 | Database unavailable | Stop MySQL and issue a database command | `DATABASE_ERROR`; technical detail is logged only on server |
| TC-13 | Client disconnect | Close client while connected | Server handler closes its resources without terminating the server |
| TC-14 | Multiple clients | Connect several clients at once | Server handles connections through its worker pool |

Automated tests cover the add/find/list/update/delete lifecycle, duplicate email, invalid input, missing records, and unknown commands. TC-12 to TC-14 are operational/manual checks.

## 7. Limitations and production hardening

This is a teaching project, not a production-ready public service. It currently uses an unauthenticated TCP connection and does not encrypt traffic. Before deployment outside a trusted lab/LAN, add client authentication, TLS, authorization, database least-privilege credentials, rate limiting, audit logging, and bounded request timeouts. Restrict MySQL network access to the server host. Do not distribute the database password with the client.

## 8. Example screenshots

These terminal captures show the network client interacting with a temporary in-memory test repository. They verify the socket protocol and console workflow without requiring database credentials. The production server uses the JDBC DAO, and the automated tests are designed to exercise it with H2.

![Add, find and list](screenshots/01-client-add-find-list.png)

![Update, delete and missing record](screenshots/02-client-update-delete.png)

![Validation and error responses](screenshots/03-client-error-scenarios.png)

![Server request log](screenshots/04-server-request-log.png)

## 9. Conclusion

The application separates the console client from persistence, uses a TCP request/response protocol, supports all five requested CRUD commands, and places all database access in a JDBC DAO on the server. Parameterized SQL, validation, try-with-resources, structured errors, and automated database integration tests address the main correctness and safety requirements.
