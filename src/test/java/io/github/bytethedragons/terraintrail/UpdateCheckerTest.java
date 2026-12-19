package io.github.bytethedragons.terraintrail;

import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Objects;

public final class UpdateCheckerTest {
    private static final String VALID = "{\"body\":\"tag_name: v99.0.0\",\"tag_name\":\"v1.10.0\",\"draft\":false,\"prerelease\":false}";
    private static final Duration WAIT = Duration.ofSeconds(3);

    private static void yes(boolean condition, String reason) {
        if (!condition) throw new AssertionError(reason);
    }
    private static void eq(String got, String expected) {
        yes(Objects.equals(got, expected), "Expected " + expected + ", got " + got);
    }
    private interface Checked { void run() throws Exception; }
    private static void io(Checked check) throws Exception {
        try {
            check.run();
            throw new AssertionError("Expected IOException");
        } catch (IOException expected) {}
    }
    private static void endpoint(HttpServer server, String path, int status, String body) {
        server.createContext(path, exchange -> {
            try (exchange) {
                var response = body.getBytes(StandardCharsets.UTF_8);
                exchange.sendResponseHeaders(status, response.length);
                exchange.getResponseBody().write(response);
            }
        });
    }

    public static void main(String[] args) throws Exception {
        yes(UpdateChecker.isNewer("1.9.9", "v1.10.0"), "numerical version comparison");
        yes(!UpdateChecker.isNewer("1.10.0", "v1.9.9"), "no downgrade");
        yes(!UpdateChecker.isNewer("1.10.0", "v1.10.0+build.9"), "ignore build metadata");
        yes(UpdateChecker.isNewer("v1.0.0-rc.2", "1.0.0-rc.10"), "numeric prerelease identifiers");
        yes(UpdateChecker.isNewer("1.0.0-rc.10", "1.0.0"), "final is newer than its RC");
        yes(!UpdateChecker.isNewer("1.0.0", "1.0.0-rc.10"), "RC is older than its final");
        yes(!UpdateChecker.isNewer("1.0.0", "latest"), "unknown tag not a version");
        yes(!UpdateChecker.isNewer("1.0.0", "v01.10.0"), "reject leading zeros");
        eq(UpdateChecker.stableReleaseTag(VALID), "v1.10.0");
        eq(UpdateChecker.stableReleaseTag(VALID.replace("\"prerelease\":false", "\"prerelease\":true")), null);
        eq(UpdateChecker.stableReleaseTag(VALID.replace("\"draft\":false", "\"draft\":true")), null);
        eq(UpdateChecker.stableReleaseTag(VALID.replace("v1.10.0", "v1.10.0-beta.1")), null);
        io(() -> UpdateChecker.stableReleaseTag("{\"tag_name\":\"v3.0.0\"}"));
        io(() -> UpdateChecker.stableReleaseTag("not JSON"));

        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        endpoint(server, "/ok", 200, VALID);
        endpoint(server, "/no-release", 404, "{}");
        endpoint(server, "/rate-limit", 403, "{}");
        endpoint(server, "/bad", 200, "{bad");
        endpoint(server, "/large", 200, "x".repeat(600 * 1024));
        server.createContext("/slow-body", exchange -> {
            try (exchange) {
                exchange.sendResponseHeaders(200, 0);
                exchange.getResponseBody().write('{');
                exchange.getResponseBody().flush();
                Thread.sleep(1000);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
            } catch (IOException clientTimedOut) {}
        });
        server.start();
        try {
            var root = URI.create("http://127.0.0.1:" + server.getAddress().getPort());
            eq(UpdateChecker.fetch(root.resolve("/ok"), WAIT), "v1.10.0");
            eq(UpdateChecker.fetch(root.resolve("/no-release"), WAIT), null);
            io(() -> UpdateChecker.fetch(root.resolve("/rate-limit"), WAIT));
            io(() -> UpdateChecker.fetch(root.resolve("/bad"), WAIT));
            io(() -> UpdateChecker.fetch(root.resolve("/large"), WAIT));
            io(() -> UpdateChecker.fetch(root.resolve("/slow-body"), Duration.ofMillis(100)));
        } finally {
            server.stop(0);
        }
        System.out.println("UPDATE_CHECK_OK version ordering, GitHub JSON, stable channel, 404/403, malformed/oversize and stalled body");
    }
}
