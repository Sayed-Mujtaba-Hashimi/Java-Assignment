import javax.swing.*;
import java.awt.*;
import java.awt.event.*;
import java.io.*;
import java.net.Socket;
import java.nio.charset.StandardCharsets;

/** Swing client for ChatServer. Network reads run off the Swing EDT. */
public class ChatClientGUI extends JFrame {
    private final JTextArea chatArea = new JTextArea();
    private final JTextField messageField = new JTextField();
    private final JTextField hostField = new JTextField("127.0.0.1", 10);
    private final JTextField portField = new JTextField("5000", 5);
    private final JTextField usernameField = new JTextField(10);
    private final JButton connectButton = new JButton("Connect");
    private final JButton sendButton = new JButton("Send");

    private Socket socket;
    private BufferedReader in;
    private PrintWriter out;
    private volatile boolean connected;

    public ChatClientGUI() {
        super("TCP Multi-Client Chat");
        setDefaultCloseOperation(WindowConstants.DO_NOTHING_ON_CLOSE);
        setSize(650, 450);
        setLocationRelativeTo(null);

        chatArea.setEditable(false);
        chatArea.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 13));
        JScrollPane scroll = new JScrollPane(chatArea);

        JPanel connection = new JPanel(new FlowLayout(FlowLayout.LEFT));
        connection.add(new JLabel("Host:"));
        connection.add(hostField);
        connection.add(new JLabel("Port:"));
        connection.add(portField);
        connection.add(new JLabel("Username:"));
        connection.add(usernameField);
        connection.add(connectButton);

        JPanel compose = new JPanel(new BorderLayout(6, 6));
        compose.add(messageField, BorderLayout.CENTER);
        compose.add(sendButton, BorderLayout.EAST);

        add(connection, BorderLayout.NORTH);
        add(scroll, BorderLayout.CENTER);
        add(compose, BorderLayout.SOUTH);

        sendButton.setEnabled(false);
        connectButton.addActionListener(e -> connect());
        sendButton.addActionListener(e -> sendMessage());
        messageField.addActionListener(e -> sendMessage());
        addWindowListener(new WindowAdapter() {
            @Override public void windowClosing(WindowEvent e) {
                disconnect();
                dispose();
            }
        });
    }

    private void connect() {
        if (connected) return;
        String host = hostField.getText().trim();
        String username = usernameField.getText().trim();
        if (username.isEmpty()) {
            append("Enter a username first.");
            return;
        }
        try {
            int port = Integer.parseInt(portField.getText().trim());
            socket = new Socket(host, port);
            in = new BufferedReader(new InputStreamReader(
                    socket.getInputStream(), StandardCharsets.UTF_8));
            out = new PrintWriter(new OutputStreamWriter(
                    socket.getOutputStream(), StandardCharsets.UTF_8), true);
            connected = true;
            out.println("JOIN " + username);
            connectButton.setEnabled(false);
            sendButton.setEnabled(true);
            messageField.requestFocusInWindow();
            Thread reader = new Thread(this::readLoop, "chat-reader");
            reader.setDaemon(true);
            reader.start();
        } catch (Exception ex) {
            append("Connection failed: " + ex.getMessage());
            disconnect();
        }
    }

    private void readLoop() {
        try {
            String line;
            while (connected && (line = in.readLine()) != null) {
                append(line);
                if (line.startsWith("ERROR") && line.contains("Username is already taken")) {
                    SwingUtilities.invokeLater(this::disconnect);
                }
            }
        } catch (IOException ex) {
            if (connected) append("Connection lost: " + ex.getMessage());
        } finally {
            SwingUtilities.invokeLater(this::resetControls);
        }
    }

    private void sendMessage() {
        if (!connected || out == null) return;
        String message = messageField.getText().trim();
        if (message.isEmpty()) return;
        out.println("MSG " + message);
        messageField.setText("");
    }

    private void disconnect() {
        if (connected && out != null) out.println("QUIT");
        connected = false;
        try { if (socket != null) socket.close(); } catch (IOException ignored) { }
        resetControls();
    }

    private void resetControls() {
        connected = false;
        connectButton.setEnabled(true);
        sendButton.setEnabled(false);
    }

    private void append(String line) {
        SwingUtilities.invokeLater(() -> {
            chatArea.append(line + "\n");
            chatArea.setCaretPosition(chatArea.getDocument().getLength());
        });
    }

    public static void main(String[] args) {
        SwingUtilities.invokeLater(() -> new ChatClientGUI().setVisible(true));
    }
}
