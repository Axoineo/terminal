/*
 * Test-only host fixture. Run with JDK 17 and pinned sshd-core/sshd-common 2.20.1
 * plus slf4j-api 2.0.20 on the classpath:
 *
 * java --class-path "$FIXTURE_CP" scripts/testing/SshLoopbackFixture.java 22222 22223
 *
 * Both listeners bind 127.0.0.1 only. An Android emulator reaches them through
 * 10.0.2.2. These public fixture credentials are not real account credentials:
 * username fixture / password terminal-fixture-password.
 *
 * SSH starts a byte echo, never a process or a command interpreter. The control
 * port accepts STATS\n and RESET\n and returns a single JSON line. Nothing here
 * is linked into the application or started by production app code.
 */

import java.io.BufferedWriter;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import org.apache.sshd.server.Environment;
import org.apache.sshd.server.ExitCallback;
import org.apache.sshd.server.SshServer;
import org.apache.sshd.server.channel.ChannelSession;
import org.apache.sshd.server.command.Command;
import org.apache.sshd.server.keyprovider.SimpleGeneratorHostKeyProvider;

public final class SshLoopbackFixture {
    private static final AtomicInteger AUTH_ATTEMPTS = new AtomicInteger();
    private static final AtomicInteger ACCEPTED_AUTHENTICATIONS = new AtomicInteger();
    private static final AtomicInteger SHELLS = new AtomicInteger();
    private static final AtomicLong RECEIVED_BYTES = new AtomicLong();

    public static void main(String[] args) throws Exception {
        if (args.length > 2) throw new IllegalArgumentException("Usage: SshLoopbackFixture.java [ssh-port] [control-port]");
        int sshPort = args.length >= 1 ? checkedPort(args[0]) : 22222;
        int controlPort = args.length >= 2 ? checkedPort(args[1]) : 22223;
        if (sshPort == controlPort) throw new IllegalArgumentException("Use different fixture ports");
        Path directory = Files.createTempDirectory("terminal-ssh-fixture-");
        Path hostKey = directory.resolve("host-key");
        SshServer server = SshServer.setUpDefaultServer();
        server.setHost("127.0.0.1");
        server.setPort(sshPort);
        SimpleGeneratorHostKeyProvider provider = new SimpleGeneratorHostKeyProvider(hostKey);
        provider.setAlgorithm("RSA");
        provider.setKeySize(2048);
        server.setKeyPairProvider(provider);
        server.setPasswordAuthenticator((username, password, session) -> {
            AUTH_ATTEMPTS.incrementAndGet();
            boolean accepted = "fixture".equals(username) && "terminal-fixture-password".equals(password);
            if (accepted) ACCEPTED_AUTHENTICATIONS.incrementAndGet();
            return accepted;
        });
        server.setShellFactory(channel -> new EchoCommand());
        ServerSocket control = new ServerSocket(controlPort, 16, InetAddress.getByName("127.0.0.1"));
        try {
            // Resolve the key now so a READY line means key generation succeeded.
            provider.loadKeys(null).iterator().next();
            server.start();
        } catch (Exception error) {
            control.close();
            Files.deleteIfExists(hostKey);
            Files.deleteIfExists(directory);
            throw error;
        }
        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            try { control.close(); } catch (IOException ignored) { }
            try { server.stop(true); } catch (IOException ignored) { }
            try { Files.deleteIfExists(hostKey); } catch (IOException ignored) { }
            try { Files.deleteIfExists(directory); } catch (IOException ignored) { }
        }, "fixture-shutdown"));
        Thread controlThread = new Thread(() -> controlLoop(control), "fixture-control");
        controlThread.setDaemon(true);
        controlThread.start();
        System.out.println("READY ssh=127.0.0.1:" + sshPort + " control=127.0.0.1:" + controlPort);
        System.out.flush();
        new CountDownLatch(1).await();
    }

    private static int checkedPort(String value) {
        int port = Integer.parseInt(value);
        if (port < 1024 || port > 65535) throw new IllegalArgumentException("Fixture port must be 1024..65535");
        return port;
    }

    private static void controlLoop(ServerSocket listener) {
        while (!listener.isClosed()) {
            try (Socket socket = listener.accept()) {
                socket.setSoTimeout(2_000);
                String command = readCommand(socket.getInputStream());
                if ("RESET".equals(command)) {
                    AUTH_ATTEMPTS.set(0);
                    ACCEPTED_AUTHENTICATIONS.set(0);
                    SHELLS.set(0);
                    RECEIVED_BYTES.set(0);
                }
                String response = "STATS".equals(command) || "RESET".equals(command)
                    ? "{\"authAttempts\":" + AUTH_ATTEMPTS.get()
                        + ",\"acceptedAuthentications\":" + ACCEPTED_AUTHENTICATIONS.get()
                        + ",\"shells\":" + SHELLS.get()
                        + ",\"receivedBytes\":" + RECEIVED_BYTES.get() + "}"
                    : "{\"error\":\"Use STATS or RESET\"}";
                BufferedWriter writer = new BufferedWriter(new OutputStreamWriter(socket.getOutputStream(), StandardCharsets.US_ASCII));
                writer.write(response);
                writer.write('\n');
                writer.flush();
            } catch (IOException ignored) {
                // A canceled test/control socket is expected; do not log arbitrary input.
            }
        }
    }

    private static String readCommand(InputStream input) throws IOException {
        StringBuilder command = new StringBuilder();
        for (int index = 0; index < 16; index++) {
            int value = input.read();
            if (value == '\n') return command.toString();
            if (value == -1 || value < 'A' || value > 'Z') return "";
            command.append((char) value);
        }
        return "";
    }

    private static final class EchoCommand implements Command {
        private InputStream input;
        private OutputStream output;
        private ExitCallback exit;
        private Thread worker;

        @Override public void setInputStream(InputStream stream) { input = stream; }
        @Override public void setOutputStream(OutputStream stream) { output = stream; }
        @Override public void setErrorStream(OutputStream stream) { }
        @Override public void setExitCallback(ExitCallback callback) { exit = callback; }

        @Override public void start(ChannelSession channel, Environment environment) {
            SHELLS.incrementAndGet();
            worker = new Thread(() -> {
                try {
                    byte[] buffer = new byte[16_384];
                    int count;
                    while ((count = input.read(buffer)) != -1) {
                        if (count == 0) continue;
                        RECEIVED_BYTES.addAndGet(count);
                        output.write(buffer, 0, count);
                        output.flush();
                    }
                } catch (IOException ignored) {
                    // Connection cancellation is part of the test contract.
                } finally {
                    exit.onExit(0);
                }
            }, "fixture-echo");
            worker.setDaemon(true);
            worker.start();
        }

        @Override public void destroy(ChannelSession channel) {
            try { if (input != null) input.close(); } catch (IOException ignored) { }
            if (worker != null) worker.interrupt();
        }
    }
}
