package io.github.bytethedragons.terraintrail;

import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.logging.Handler;
import java.util.logging.LogRecord;
import org.bukkit.Bukkit;
import org.bukkit.plugin.java.JavaPlugin;

/** Isolated Paper fixture: verify enable, scheduler, class loading and announcement. */
public final class UpdateCheckerPaperProof extends JavaPlugin {
    private final AtomicBoolean notified = new AtomicBoolean();
    private HttpServer server;

    @Override public void onEnable() {
        try {
            server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
        server.createContext("/latest", exchange -> {
            try (exchange) {
                byte[] json = "{\"tag_name\":\"v2.0.0\",\"draft\":false,\"prerelease\":false}"
                    .getBytes(StandardCharsets.UTF_8);
                exchange.sendResponseHeaders(200, json.length);
                exchange.getResponseBody().write(json);
            }
        });
        server.start();
        getLogger().addHandler(new Handler() {
            @Override public void publish(LogRecord record) {
                if (!record.getMessage().contains("TerrainTrail update available: v2.0.0")) return;
                notified.set(!Bukkit.isPrimaryThread());
            }
            @Override public void flush() {}
            @Override public void close() {}
        });
        new UpdateChecker(this, URI.create("http://127.0.0.1:" + server.getAddress().getPort() + "/latest")).start();
        getServer().getScheduler().runTaskLater(this, () -> {
            if (notified.get()) getLogger().info("UPDATE_PAPER_OK enable -> async fetch -> newer release console notice");
            else getLogger().severe("UPDATE_PAPER_FAIL no asynchronous update notice");
            Bukkit.shutdown();
        }, 140L);
    }

    @Override public void onDisable() { if (server != null) server.stop(0); }
}
