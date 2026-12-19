package io.github.bytethedragons.terraintrail;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.Strictness;
import java.io.IOException;
import java.math.BigInteger;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Flow;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.regex.Pattern;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.plugin.java.JavaPlugin;

/** Read-only, asynchronous notifications for stable public GitHub releases. */
final class UpdateChecker implements Listener {
    private static final URI ENDPOINT = URI.create("https://api.github.com/repos/bytethedragons/TerrainTrail/releases/latest");
    private static final String RELEASES = "https://github.com/bytethedragons/TerrainTrail/releases/latest";
    private static final long PERIOD = 6L * 60L * 60L * 20L;
    private static final int MAX_BYTES = 512 * 1024;
    private static final Gson JSON = new GsonBuilder().setStrictness(Strictness.STRICT).create();
    private static final Pattern SEMVER = Pattern.compile(
        "[vV]?(0|[1-9][0-9]*)\\.(0|[1-9][0-9]*)\\.(0|[1-9][0-9]*)(?:-([0-9A-Za-z-]+(?:\\.[0-9A-Za-z-]+)*))?(?:\\+([0-9A-Za-z-]+(?:\\.[0-9A-Za-z-]+)*))?");
    private static final Pattern NUMERIC = Pattern.compile("[0-9]+");
    private final JavaPlugin plugin;
    private final String installed;
    private final URI endpoint;
    private volatile String latest;
    private String announced;

    UpdateChecker(JavaPlugin plugin) {
        this(plugin, ENDPOINT);
    }

    UpdateChecker(JavaPlugin plugin, URI endpoint) {
        this.plugin = plugin;
        this.installed = plugin.getPluginMeta().getVersion();
        this.endpoint = endpoint;
    }

    void start() {
        plugin.getServer().getPluginManager().registerEvents(this, plugin);
        plugin.getServer().getScheduler().runTaskTimerAsynchronously(plugin, this::check, 40L, PERIOD);
    }

    private void check() {
        try {
            String tag = fetch(endpoint, Duration.ofSeconds(12));
            if (!plugin.isEnabled()) return;
            if (tag == null || !isNewer(installed, tag)) {
                latest = null;
                return;
            }
            latest = tag;
            if (!tag.equals(announced)) {
                announced = tag;
                plugin.getLogger().info("TerrainTrail update available: " + tag +
                        " (installed " + installed + "). Download manually: " + RELEASES);
            }
        } catch (IOException | RuntimeException e) {
            // The trail tools keep working even if GitHub or DNS is unavailable.
            if (plugin.isEnabled()) plugin.getLogger().fine("GitHub update check did not complete: " + e.getClass().getSimpleName());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    @EventHandler public void notifyOperator(PlayerJoinEvent event) {
        String tag = latest;
        var player = event.getPlayer();
        if (tag == null || !(player.isOp() || player.hasPermission("terraintrail.update.notify"))) return;
        player.sendMessage(Component.text("TerrainTrail update available: " + tag + " • GitHub Releases", NamedTextColor.GOLD)
                .clickEvent(ClickEvent.openUrl(RELEASES)));
    }

    // Package-visible URL and timeout parameters allow a local HTTP fixture.
    static String fetch(URI endpoint, Duration timeout) throws IOException, InterruptedException {
        var request = HttpRequest.newBuilder(endpoint).timeout(timeout)
                .header("Accept", "application/vnd.github+json")
                .header("X-GitHub-Api-Version", "2022-11-28")
                .header("User-Agent", "TerrainTrail-UpdateChecker")
                .GET().build();
        try (var client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5))
                .followRedirects(HttpClient.Redirect.NEVER).build()) {
            var pending = client.sendAsync(request, ignored -> new CappedBody());
            HttpResponse<byte[]> response;
            try {
                response = pending.get(timeout.toMillis(), TimeUnit.MILLISECONDS);
            } catch (ExecutionException e) {
                throw new IOException("GitHub update request failed", e.getCause());
            } catch (TimeoutException e) {
                throw new IOException("GitHub update request timed out", e);
            } finally {
                if (!pending.isDone()) {
                    pending.cancel(true);
                    client.shutdownNow();
                }
            }
            if (response.statusCode() == 404) return null;
            if (response.statusCode() != 200) throw new IOException("GitHub returned HTTP " + response.statusCode());
            return stableReleaseTag(new String(response.body(), StandardCharsets.UTF_8));
        }
    }

    static String stableReleaseTag(String body) throws IOException {
        try {
            JsonObject release = JSON.fromJson(body, JsonObject.class);
            if (release == null) throw new IOException("Missing release object");
            if (flag(release.get("draft")) || flag(release.get("prerelease"))) return null;
            var tag = release.get("tag_name");
            if (tag == null || !tag.isJsonPrimitive() || !tag.getAsJsonPrimitive().isString())
                throw new IOException("Missing release version");
            String name = tag.getAsString();
            Version parsed = Version.parse(name);
            return parsed != null && parsed.pre().isEmpty() ? name : null;
        } catch (JsonParseException | IllegalStateException e) {
            throw new IOException("Malformed GitHub release response", e);
        }
    }

    private static boolean flag(JsonElement value) throws IOException {
        if (value == null || !value.isJsonPrimitive() || !value.getAsJsonPrimitive().isBoolean())
            throw new IOException("Invalid GitHub release flags");
        return value.getAsBoolean();
    }

    static boolean isNewer(String installed, String candidate) {
        Version old = Version.parse(installed), available = Version.parse(candidate);
        return old != null && available != null && available.compareTo(old) > 0;
    }

    private record Version(List<BigInteger> parts, List<String> pre) implements Comparable<Version> {
        static Version parse(String version) {
            if (version == null || version.length() > 100) return null;
            var match = SEMVER.matcher(version);
            if (!match.matches()) return null;
            List<BigInteger> nums = new ArrayList<>(3);
            for (int i = 1; i <= 3; i++) nums.add(new BigInteger(match.group(i)));
            var pre = match.group(4) == null ? List.<String>of() : List.of(match.group(4).split("\\."));
            if (pre.stream().anyMatch(a -> num(a) && a.length() > 1 && a.charAt(0) == '0')) return null;
            return new Version(List.copyOf(nums), pre);
        }

        private static boolean num(String id) { return NUMERIC.matcher(id).matches(); }

        @Override public int compareTo(Version other) {
            for (int i = 0; i < 3; i++) {
                int c = parts.get(i).compareTo(other.parts.get(i));
                if (c != 0) return c;
            }
            if (pre.isEmpty() || other.pre.isEmpty())
                return Boolean.compare(pre.isEmpty(), other.pre.isEmpty());
            for (int i = 0; i < Math.min(pre.size(), other.pre.size()); i++) {
                String a = pre.get(i), b = other.pre.get(i);
                boolean na = num(a), nb = num(b);
                int c = na && nb ? new BigInteger(a).compareTo(new BigInteger(b))
                        : na != nb ? (na ? -1 : 1) : a.compareTo(b);
                if (c != 0) return c;
            }
            return Integer.compare(pre.size(), other.pre.size());
        }
    }

    private static final class CappedBody implements HttpResponse.BodySubscriber<byte[]> {
        private final HttpResponse.BodySubscriber<byte[]> sink = HttpResponse.BodySubscribers.ofByteArray();
        private Flow.Subscription subscription;
        private long bytes;
        private boolean done;
        @Override public CompletionStage<byte[]> getBody() { return sink.getBody(); }
        @Override public void onSubscribe(Flow.Subscription s) { subscription = s; sink.onSubscribe(s); }
        @Override public void onNext(List<ByteBuffer> buffers) {
            if (done) return;
            for (ByteBuffer b : buffers) bytes += b.remaining();
            if (bytes <= MAX_BYTES) sink.onNext(buffers);
            else {
                done = true;
                subscription.cancel();
                sink.onError(new IOException("GitHub release response too large"));
            }
        }
        @Override public void onError(Throwable error) { if (!done) { done = true; sink.onError(error); } }
        @Override public void onComplete() { if (!done) { done = true; sink.onComplete(); } }
    }
}
