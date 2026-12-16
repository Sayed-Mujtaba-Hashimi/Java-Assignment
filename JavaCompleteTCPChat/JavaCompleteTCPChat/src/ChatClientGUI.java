import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSplitPane;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.SwingUtilities;
import javax.swing.WindowConstants;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.PrintWriter;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Swing chat client. A dedicated receiver thread keeps blocking socket reads
 * away from Swing's Event Dispatch Thread (EDT).
 */
public final class ChatClientGUI extends JFrame {
    private final JTextField hostField = new JTextField("127.0.0.1", 10);
    private final JTextField portField = new JTextField("5000", 5);
    private final JTextField usernameField = new JTextField(10);
    private final JTextField messageField = new JTextField();

    private final JTextArea chatArea = new JTextArea();
    private final JTextArea usersArea = new JTextArea();
    private final JLabel statusLabel = new JLabel("Disconnected");
    private final JButton connectButton = new JButton("Connect");
    private final JButton disconnectButton = new JButton("Disconnect");
    private final JButton sendButton = new JButton("Send");
    private final JButton usersButton = new JButton("Users");
    private final JButton pingButton = new JButton("Ping");

    private final Object outputLock = new Object();
    private final AtomicLong pingCounter = new AtomicLong();

    private volatile Socket socket;
    private volatile BufferedReader reader;
    private volatile PrintWriter writer;
    private volatile boolean connecting;
    private volatile boolean connected;
    private volatile boolean closeRequested;

    public ChatClientGUI() {
        super("Java TCP Chat Client");
        buildWindow();
        setControls();
    }

    private void buildWindow() {
        setDefaultCloseOperation(WindowConstants.DO_NOTHING_ON_CLOSE);
        setSize(820, 540);
        setMinimumSize(new java.awt.Dimension(650, 420));
        setLocationRelativeTo(null);

        JPanel connectionPanel = new JPanel(new GridBagLayout());
        connectionPanel.setBorder(BorderFactory.createTitledBorder("Connection"));
        GridBagConstraints c = new GridBagConstraints();
        c.insets = new Insets(4, 5, 4, 5);
        c.gridy = 0;
        c.anchor = GridBagConstraints.WEST;

        addField(connectionPanel, c, 0, "Host", hostField);
        addField(connectionPanel, c, 2, "Port", portField);
        addField(connectionPanel, c, 4, "Username", usernameField);
        c.gridx = 6;
        connectionPanel.add(connectButton, c);
        c.gridx = 7;
        connectionPanel.add(disconnectButton, c);

        chatArea.setEditable(false);
        chatArea.setLineWrap(true);
        chatArea.setWrapStyleWord(true);
        chatArea.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 13));
        usersArea.setEditable(false);
        usersArea.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 13));
        usersArea.setText("No users yet");

        JScrollPane chatScroll = new JScrollPane(chatArea);
        chatScroll.setBorder(BorderFactory.createTitledBorder("Chat"));
        JScrollPane usersScroll = new JScrollPane(usersArea);
        usersScroll.setBorder(BorderFactory.createTitledBorder("Online users"));
        usersScroll.setPreferredSize(new java.awt.Dimension(175, 300));

        JSplitPane splitPane = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT,
                chatScroll, usersScroll);
        splitPane.setResizeWeight(0.78);

        JPanel composePanel = new JPanel(new BorderLayout(6, 6));
        composePanel.setBorder(BorderFactory.createEmptyBorder(8, 5, 5, 5));
        composePanel.add(messageField, BorderLayout.CENTER);

        JPanel actionPanel = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 0));
        actionPanel.add(usersButton);
        actionPanel.add(pingButton);
        actionPanel.add(sendButton);
        composePanel.add(actionPanel, BorderLayout.EAST);

        JPanel bottomPanel = new JPanel(new BorderLayout());
        statusLabel.setBorder(BorderFactory.createEmptyBorder(5, 8, 5, 8));
        statusLabel.setForeground(new Color(80, 80, 80));
        bottomPanel.add(statusLabel, BorderLayout.NORTH);
        bottomPanel.add(composePanel, BorderLayout.CENTER);

        add(connectionPanel, BorderLayout.NORTH);
        add(splitPane, BorderLayout.CENTER);
        add(bottomPanel, BorderLayout.SOUTH);

        connectButton.addActionListener(event -> connect());
        disconnectButton.addActionListener(event -> disconnectGracefully());
        sendButton.addActionListener(event -> sendMessage());
        messageField.addActionListener(event -> sendMessage());
        usersButton.addActionListener(event -> sendCommand("USERS"));
        pingButton.addActionListener(event ->
                sendCommand("PING " + pingCounter.incrementAndGet()));

        addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosing(WindowEvent event) {
                closeImmediately();
                dispose();
            }
        });
    }

    private static void addField(JPanel panel, GridBagConstraints c,
                                 int x, String label, JTextField field) {
        c.gridx = x;
        panel.add(new JLabel(label + ":"), c);
        c.gridx = x + 1;
        panel.add(field, c);
    }

    private void connect() {
        if (connecting || connected) {
            return;
        }

        String host = hostField.getText().trim();
        String portText = portField.getText().trim();
        String username = usernameField.getText().trim();

        if (host.isEmpty() || !username.matches("[A-Za-z0-9_]{3,20}")) {
            setStatus("Enter a host and a valid 3-20 character username.");
            return;
        }

        final int port;
        try {
            port = Integer.parseInt(portText);
            if (port < 1 || port > 65535) {
                throw new NumberFormatException("out of range");
            }
        } catch (NumberFormatException ex) {
            setStatus("Port must be a number from 1 to 65535.");
            return;
        }

        connecting = true;
        closeRequested = false;
        setStatus("Connecting to " + host + ":" + port + "...");
        setControls();

        Thread receiver = new Thread(
                () -> connectAndReceive(host, port, username),
                "chat-client-receiver");
        receiver.setDaemon(true);
        receiver.start();
    }

    private void connectAndReceive(String host, int port, String username) {
        boolean loginRejected = false;
        Socket attemptSocket = null;
        try {
            attemptSocket = new Socket();
            attemptSocket.connect(new InetSocketAddress(host, port), 5000);
            attemptSocket.setTcpNoDelay(true);
            if (closeRequested) {
                return;
            }
            socket = attemptSocket;
            reader = new BufferedReader(new InputStreamReader(
                    attemptSocket.getInputStream(), StandardCharsets.UTF_8));
            writer = new PrintWriter(new OutputStreamWriter(
                    attemptSocket.getOutputStream(), StandardCharsets.UTF_8), true);
            if (closeRequested) {
                return;
            }

            sendCommand("LOGIN " + username);
            setStatus("TCP connection established; waiting for server login response...");

            String line;
            while ((line = reader.readLine()) != null) {
                handleServerLine(line);
                if (line.equals("BYE")) {
                    break;
                }
                if (line.startsWith("ERR ") && !connected) {
                    loginRejected = true;
                    break;
                }
            }

            if (!closeRequested && !loginRejected && !connected) {
                setStatus("Server closed the connection before login completed.");
            } else if (!closeRequested && !loginRejected && connected) {
                setStatus("Server disconnected unexpectedly.");
            }
        } catch (IOException ex) {
            if (!closeRequested) {
                setStatus("Connection error: " + ex.getMessage());
            }
        } finally {
            if (attemptSocket != null && attemptSocket != socket) {
                try {
                    attemptSocket.close();
                } catch (IOException ignored) {
                }
            }
            closeSocketResources();
            connected = false;
            connecting = false;
            setControls();
            if (closeRequested) {
                setStatus("Disconnected.");
            }
        }
    }

    private void handleServerLine(String line) {
        if (line.startsWith("LOGIN_OK ")) {
            connected = true;
            String name = line.substring("LOGIN_OK ".length());
            setStatus("Connected as " + name);
            appendChat("Connected as " + name);
            setControls();
            sendCommand("USERS");
        } else if (line.startsWith("USERS ")) {
            String csv = line.substring("USERS ".length());
            final String display = csv.isEmpty() ? "No users online" : csv.replace(",", "\n");
            SwingUtilities.invokeLater(() -> usersArea.setText(display));
            appendChat(line);
        } else if (line.startsWith("PONG")) {
            appendChat("Server response: " + line);
        } else {
            appendChat(line);
            if (line.startsWith("ERR ") && !connected) {
                setStatus("Login rejected: " + line.substring(4));
            } else if (line.equals("BYE")) {
                setStatus("Server acknowledged QUIT.");
            } else if (connected && (line.startsWith("EVENT JOIN ")
                    || line.startsWith("EVENT LEAVE "))) {
                // Keep the online-user panel current when presence changes.
                sendCommand("USERS");
            }
        }
    }

    private void sendMessage() {
        String message = messageField.getText().trim();
        if (!message.isEmpty() && connected) {
            sendCommand("MSG " + message);
            messageField.setText("");
        }
    }

    private void sendCommand(String command) {
        synchronized (outputLock) {
            PrintWriter currentWriter = writer;
            if (currentWriter != null && !currentWriter.checkError()) {
                currentWriter.println(command);
                if (currentWriter.checkError()) {
                    setStatus("Unable to write to the server.");
                }
            }
        }
    }

    private void disconnectGracefully() {
        if (!connected && !connecting) {
            return;
        }
        closeRequested = true;
        setStatus("Sending QUIT...");
        sendCommand("QUIT");
        Socket current = socket;
        if (current != null) {
            try {
                // Keep input open so the background receiver can display BYE.
                current.shutdownOutput();
            } catch (IOException ignored) {
            }
        }
    }

    private void closeImmediately() {
        closeRequested = true;
        sendCommand("QUIT");
        closeSocketResources();
        connected = false;
        connecting = false;
        setControls();
    }

    private void closeSocketResources() {
        Socket current = socket;
        socket = null;
        reader = null;
        writer = null;
        if (current != null) {
            try {
                current.close();
            } catch (IOException ignored) {
            }
        }
    }

    private void appendChat(String message) {
        SwingUtilities.invokeLater(() -> {
            chatArea.append(message + "\n");
            chatArea.setCaretPosition(chatArea.getDocument().getLength());
        });
    }

    private void setStatus(String message) {
        SwingUtilities.invokeLater(() -> statusLabel.setText(message));
    }

    private void setControls() {
        SwingUtilities.invokeLater(() -> {
            connectButton.setEnabled(!connecting && !connected);
            disconnectButton.setEnabled(connecting || connected);
            sendButton.setEnabled(connected);
            usersButton.setEnabled(connected);
            pingButton.setEnabled(connected);
            messageField.setEnabled(connected);
            hostField.setEnabled(!connecting && !connected);
            portField.setEnabled(!connecting && !connected);
            usernameField.setEnabled(!connecting && !connected);
        });
    }

    public static void main(String[] args) {
        SwingUtilities.invokeLater(() -> {
            ChatClientGUI gui = new ChatClientGUI();
            if (args.length >= 3) {
                gui.hostField.setText(args[0]);
                gui.portField.setText(args[1]);
                gui.usernameField.setText(args[2]);
            }
            gui.setVisible(true);
            if (args.length >= 5) {
                try {
                    gui.setLocation(Integer.parseInt(args[3]), Integer.parseInt(args[4]));
                } catch (NumberFormatException ignored) {
                    gui.setLocationRelativeTo(null);
                }
            }
            // Optional command-line host/port/username makes classroom demos easy.
            if (args.length >= 3) {
                gui.connectButton.doClick();
            }
        });
    }
}
