package spring.study.integration;

import org.springframework.data.redis.connection.RedisStandaloneConfiguration;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;

import java.io.IOException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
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
            awaitPort(process, port);
            var factory = new LettuceConnectionFactory(new RedisStandaloneConfiguration("127.0.0.1", port));
            factory.afterPropertiesSet();
            return new RedisTestServer(process, factory);
        } catch (Exception exception) {
            stop(process);
            throw exception;
        }
    }

    private static void awaitPort(Process process, int port) throws Exception {
        for (int attempt = 0; attempt < 200 && process.isAlive(); attempt++) {
            try (Socket ignored = new Socket("127.0.0.1", port)) {
                return;
            } catch (IOException exception) {
                Thread.sleep(25);
            }
        }
        throw new IllegalStateException("Test Redis did not open its loopback port");
    }

    private static void stop(Process process) throws InterruptedException {
        process.destroy();
        if (!process.waitFor(10, TimeUnit.SECONDS)) {
            process.destroyForcibly().waitFor(5, TimeUnit.SECONDS);
        }
    }

    @Override
    public void close() throws InterruptedException {
        try {
            connection.destroy();
        } finally {
            stop(process);
        }
    }
}
