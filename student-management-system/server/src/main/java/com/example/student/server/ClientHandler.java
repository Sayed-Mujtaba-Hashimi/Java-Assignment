package com.example.student.server;

import com.example.student.common.Protocol;
import com.example.student.common.Request;
import com.example.student.common.Response;
import com.example.student.server.service.StudentService;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.net.Socket;

/** Handles one connected client. A handler is executed by the server thread pool. */
final class ClientHandler implements Runnable {
    private final Socket socket;
    private final StudentService service;

    ClientHandler(Socket socket, StudentService service) {
        this.socket = socket;
        this.service = service;
    }

    @Override
    public void run() {
        try (Socket client = socket;
             DataInputStream in = new DataInputStream(new BufferedInputStream(client.getInputStream()));
             DataOutputStream out = new DataOutputStream(new BufferedOutputStream(client.getOutputStream()))) {
            while (true) {
                Request request;
                try {
                    request = Protocol.readRequest(in);
                } catch (EOFException truncatedRequest) {
                    System.err.println("Client sent an incomplete request: " + client.getRemoteSocketAddress());
                    break;
                }
                if (request == null) break; // Clean client disconnect.

                Response response = service.handle(request);
                System.out.println("[REQUEST] " + request.command() + " from "
                        + client.getRemoteSocketAddress() + " -> " + response.code());
                Protocol.writeResponse(out, response);
                if ("EXIT".equalsIgnoreCase(request.command())) break;
            }
        } catch (IOException e) {
            System.err.println("Client connection ended: " + e.getMessage());
        }
    }
}
