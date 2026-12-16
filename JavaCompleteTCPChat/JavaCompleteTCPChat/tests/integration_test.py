#!/usr/bin/env python3
"""Black-box integration test for ChatServer. Requires Java classes in ./out."""
import socket
import subprocess
import sys
import time
import threading
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
OUT = ROOT / "out"

class Peer:
    def __init__(self, port):
        self.sock = socket.create_connection(("127.0.0.1", port), timeout=3)
        self.sock.settimeout(3)
        self.file = self.sock.makefile("r", encoding="utf-8", newline="\n")
        self.pending = []

    def read(self):
        if self.pending:
            return self.pending.pop(0)
        line = self.file.readline()
        if not line:
            raise AssertionError("Unexpected EOF from server")
        return line.rstrip("\r\n")

    def wait_for(self, expected):
        deadline = time.time() + 3
        seen = []
        while time.time() < deadline:
            line = self.read()
            seen.append(line)
            if line == expected or (callable(expected) and expected(line)):
                return line
        raise AssertionError(f"Did not receive {expected!r}; received {seen!r}")

    def send(self, line):
        self.sock.sendall((line + "\n").encode("utf-8"))

    def close_abruptly(self):
        try:
            self.file.close()
        except Exception:
            pass
        self.sock.close()

    def close(self):
        try:
            self.send("QUIT")
            self.wait_for("BYE")
        finally:
            self.close_abruptly()

def check(condition, description):
    if not condition:
        raise AssertionError(description)
    print("[PASS]", description)

def main():
    # Ask the OS for an available TCP port, then release it before starting Java.
    with socket.socket() as probe:
        probe.bind(("127.0.0.1", 0))
        port = probe.getsockname()[1]

    server_log = ROOT / "test-server.log"
    with server_log.open("w", encoding="utf-8") as log:
        server = subprocess.Popen(
            ["java", "-cp", str(OUT), "ChatServer", str(port), "10"],
            cwd=ROOT, stdout=log, stderr=subprocess.STDOUT
        )

    peers = []
    try:
        deadline = time.time() + 5
        while time.time() < deadline:
            try:
                alice = Peer(port)
                break
            except OSError:
                if server.poll() is not None:
                    raise AssertionError("Server process exited during startup")
                time.sleep(0.1)
        else:
            raise AssertionError("Server did not start")
        peers.append(alice)

        check(alice.read().startswith("INFO "), "Server sends connection instructions")
        alice.send("LOGIN Alice")
        check(alice.wait_for("LOGIN_OK Alice") == "LOGIN_OK Alice", "Valid LOGIN is accepted")

        bob = Peer(port)
        peers.append(bob)
        check(bob.read().startswith("INFO "), "Second client receives server greeting")
        bob.send("LOGIN Bob")
        bob.wait_for("LOGIN_OK Bob")
        check(alice.wait_for("EVENT JOIN Bob") == "EVENT JOIN Bob",
              "Join event is broadcast to existing clients")

        alice.send("MSG hello from Alice")
        check(alice.wait_for("MSG Alice: hello from Alice") == "MSG Alice: hello from Alice",
              "Sender receives its own broadcast")
        check(bob.wait_for("MSG Alice: hello from Alice") == "MSG Alice: hello from Alice",
              "Other connected client receives broadcast")

        alice.send("USERS")
        users_line = alice.wait_for(lambda line: line.startswith("USERS "))
        check(users_line == "USERS Alice,Bob", "USERS lists current connected usernames")

        bob.send("PING 42")
        check(bob.wait_for("PONG 42") == "PONG 42", "PING receives matching PONG")

        duplicate = Peer(port)
        peers.append(duplicate)
        duplicate.read()
        duplicate.send("LOGIN aLiCe")
        duplicate_error = duplicate.wait_for(lambda line: line.startswith("ERR "))
        check(duplicate_error.startswith("ERR DUPLICATE_USERNAME"),
              "Duplicate usernames are rejected case-insensitively")

        # Race two fresh sockets for the same username at nearly the same time.
        racer_one = Peer(port)
        racer_two = Peer(port)
        peers.extend([racer_one, racer_two])
        racer_one.read()
        racer_two.read()
        gate = threading.Barrier(3)
        def racing_login(peer):
            gate.wait()
            peer.send("LOGIN SharedRace")
        thread_one = threading.Thread(target=racing_login, args=(racer_one,))
        thread_two = threading.Thread(target=racing_login, args=(racer_two,))
        thread_one.start()
        thread_two.start()
        gate.wait()
        thread_one.join()
        thread_two.join()
        answer_one = racer_one.wait_for(lambda line: line.startswith("LOGIN_OK ") or line.startswith("ERR "))
        answer_two = racer_two.wait_for(lambda line: line.startswith("LOGIN_OK ") or line.startswith("ERR "))
        outcomes = [answer_one.startswith("LOGIN_OK "), answer_two.startswith("LOGIN_OK ")]
        check(sum(outcomes) == 1 and
              (answer_one.startswith("ERR DUPLICATE_USERNAME") or answer_two.startswith("ERR DUPLICATE_USERNAME")),
              "Concurrent duplicate LOGIN race admits exactly one connection")
        for racer, answer in ((racer_one, answer_one), (racer_two, answer_two)):
            if answer.startswith("LOGIN_OK "):
                racer.send("QUIT")
                racer.wait_for("BYE")
            racer.close_abruptly()
            peers.remove(racer)

        bob.send("NOT_A_COMMAND")
        unknown_error = bob.wait_for(lambda line: line.startswith("ERR "))
        check(unknown_error.startswith("ERR UNKNOWN_COMMAND"),
              "Unknown commands return a protocol error")

        bob.send("LOGIN AnotherName")
        logged_error = bob.wait_for(lambda line: line.startswith("ERR "))
        check(logged_error.startswith("ERR ALREADY_LOGGED_IN"),
              "A connection cannot change its username after login")

        bob.send("QUIT")
        check(bob.wait_for("BYE") == "BYE", "QUIT receives BYE acknowledgement")
        check(alice.wait_for("EVENT LEAVE Bob") == "EVENT LEAVE Bob",
              "QUIT broadcasts the leave event")
        bob.close_abruptly()
        peers.remove(bob)

        # Abrupt socket close must remove Alice from the live user registry.
        alice.close_abruptly()
        peers.remove(alice)
        time.sleep(0.25)

        charlie = Peer(port)
        peers.append(charlie)
        charlie.read()
        charlie.send("LOGIN Charlie")
        charlie.wait_for("LOGIN_OK Charlie")
        charlie.send("USERS")
        cleaned_users = charlie.wait_for(lambda line: line.startswith("USERS "))
        check(cleaned_users == "USERS Charlie",
              "Unexpected disconnect removes the stale username from USERS")

        charlie.send("QUIT")
        charlie.wait_for("BYE")
        charlie.close_abruptly()
        peers.remove(charlie)

        # Leave a TCP socket idle before LOGIN. Server shutdown must close it too.
        idle = Peer(port)
        peers.append(idle)
        idle.read()
        server.terminate()
        server.wait(timeout=5)
        idle.sock.settimeout(2)
        shutdown_data = idle.sock.recv(1)
        check(shutdown_data == b"" and server.poll() is not None,
              "Server shutdown closes unauthenticated sockets and terminates the worker pool")
        idle.close_abruptly()
        peers.remove(idle)

        print("\nALL INTEGRATION TESTS PASSED")
    finally:
        for peer in peers:
            peer.close_abruptly()
        server.terminate()
        try:
            server.wait(timeout=5)
        except subprocess.TimeoutExpired:
            server.kill()
            server.wait(timeout=2)

if __name__ == "__main__":
    try:
        main()
    except Exception as exc:
        print("[FAIL]", exc, file=sys.stderr)
        raise
