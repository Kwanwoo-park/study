package spring.study.integration;

import org.springframework.data.redis.connection.RedisConnection;
import org.springframework.data.redis.connection.RedisServerCommands.ShutdownOption;
import org.springframework.data.redis.connection.RedisStandaloneConfiguration;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.concurrent.TimeUnit;

record RedisTestServer(Process process, LettuceConnectionFactory connection) implements AutoCloseable {
    static int availablePort() throws IOException {
        try (ServerSocket socket = new ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))) {
            return socket.getLocalPort();
        }
    }

    static RedisTestServer start(Path directory, int port, String appendOnly) throws Exception {
        String executable = System.getenv().getOrDefault("STUDY_TEST_REDIS_EXECUTABLE", "redis-server");
        Process process = new ProcessBuilder(executable, "--bind", "127.0.0.1", "--port", Integer.toString(port),
                "--dir", directory.toString(), "--appendonly", appendOnly, "--appendfsync", "always",
                "--maxmemory-policy", "noeviction")
                .redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.appendTo(directory.resolve("redis.log").toFile()))
                .start();

        try {
            awaitReady(process, port);
            LettuceConnectionFactory factory = new LettuceConnectionFactory(new RedisStandaloneConfiguration("127.0.0.1", port));
            factory.afterPropertiesSet();
            return new RedisTestServer(process, factory);
        } catch (Exception exception) {
            stop(process);
            throw exception;
        }
    }

    private static void awaitReady(Process process, int port) throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        IOException lastFailure = null;
        while (process.isAlive() && System.nanoTime() < deadline) {
            try (Socket socket = new Socket("127.0.0.1", port)) {
                socket.setSoTimeout(500);
                socket.getOutputStream().write("PING\r\n".getBytes(StandardCharsets.US_ASCII));
                BufferedReader reply = new BufferedReader(
                        new InputStreamReader(socket.getInputStream(), StandardCharsets.US_ASCII));
                if ("+PONG".equals(reply.readLine())) return;
            } catch (IOException failure) {
                lastFailure = failure;
            }
            Thread.sleep(25);
        }
        throw new IllegalStateException("Test Redis did not respond to PING on port " + port, lastFailure);
    }

    private static void stop(Process process) throws InterruptedException {
        process.destroy();
        if (!process.waitFor(10, TimeUnit.SECONDS)) {
            process.destroyForcibly().waitFor(5, TimeUnit.SECONDS);
        }
    }

    @Override
    public void close() throws InterruptedException {
        try (RedisConnection client = connection.getConnection()) {
            client.serverCommands().shutdown(ShutdownOption.NOSAVE);
        } finally {
            try {
                connection.destroy();
            } finally {
                if (!process.waitFor(2, TimeUnit.SECONDS)) stop(process);
            }
        }
    }
}
