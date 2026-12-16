# Testing Report

**Project:** Complete Java Client–Server TCP Chat Application  
**Test type:** Black-box socket integration test  
**Environment:** Java Development Kit 21; local TCP loopback; Python integration harness.

## Test cases and final results

The black-box integration test ran against a live Java server and produced **16 passed checks, 0 failed checks**.

| ID | Test | Result |
|---|---|---|
| T01 | Server greeting and valid login | PASS |
| T02 | Second client login and JOIN event | PASS |
| T03 | Message broadcast reaches sender and peer | PASS |
| T04 | USERS lists connected usernames | PASS |
| T05 | PING returns matching PONG token | PASS |
| T06 | Duplicate username rejected case-insensitively | PASS |
| T07 | Two simultaneous attempts for one username admit exactly one | PASS |
| T08 | Unknown command returns `ERR UNKNOWN_COMMAND` | PASS |
| T09 | Repeated LOGIN returns `ERR ALREADY_LOGGED_IN` | PASS |
| T10 | QUIT returns BYE and broadcasts LEAVE | PASS |
| T11 | Abrupt socket disconnect removes stale username | PASS |
| T12 | Shutdown closes unauthenticated sockets and terminates the worker pool | PASS |

The 16 individual assertions and their output are stored in `tests/test-output.txt`. The final server shutdown log is stored in `screenshots/automated-test-server.log`.

## Execution

Run from the project root:

```bash
javac -encoding UTF-8 -d out src/ChatServer.java src/ChatClientGUI.java
python tests/integration_test.py
```

The test script prints one `[PASS]` line per checked behaviour and ends with `ALL INTEGRATION TESTS PASSED` when successful.

## Result

### Final outcome

**PASS — 16/16 automated checks.** Both Java source files compiled successfully with JDK 21. The Swing GUI was also launched with two live clients; the included screenshots show a real broadcast, duplicate-name rejection and graceful disconnect. The GUI screenshots were captured from the running application under a virtual X display, not fabricated mockups.
