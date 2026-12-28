package br.vitor.nasuna.fila;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.*;

/** Testes de paginação de playlists Spotify usando um servidor local (sem rede externa). */
public class SpotifyPlaylistTest {
    private HttpServer server;
    private int port;
    private volatile int total = 0;
    private volatile int pageSize = 100;
    private volatile int failPageAtOffset = -1;
    private volatile int rateLimitOnceAtOffset = -1;
    private volatile boolean pathfinderBroken = false;
    private volatile boolean tokenBroken = false;
    private volatile boolean missingCursor = false;
    private final List<Integer> requestedOffsets = new ArrayList<>();
    private final List<Integer> requestedLimits = new ArrayList<>();
    private final AtomicInteger rateLimitHits = new AtomicInteger();

    @Before public void up() throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        port = server.getAddress().getPort();
        server.createContext("/token", ex -> {
            if (tokenBroken) { send(ex, 503, "application/json", "{\"error\":\"indisponivel\"}"); return; }
            send(ex, 200, "application/json", "{\"accessToken\":\"tok-teste\",\"isAnonymous\":true}");
        });
        server.createContext("/pathfinder", this::handlePathfinder);
        server.createContext("/embed/playlist/", ex -> {
            String html = "<html><script id=\"__NEXT_DATA__\" type=\"application/json\">" +
                    embedJson(2) + "</script></html>";
            send(ex, 200, "text/html; charset=utf-8", html);
        });
        server.start();
    }

    @After public void down() { if (server != null) server.stop(0); }

    private static void send(HttpExchange ex, int status, String type, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        ex.getResponseHeaders().set("Content-Type", type);
        ex.sendResponseHeaders(status, bytes.length);
        try (OutputStream os = ex.getResponseBody()) { os.write(bytes); }
    }

    private static String embedJson(int count) {
        StringBuilder sb = new StringBuilder();
        sb.append("{\"props\":{\"pageProps\":{\"state\":{\"data\":{\"entity\":{\"type\":\"playlist\",\"name\":\"Fallback Embed\",\"trackList\":[");
        for (int i = 0; i < count; i++) {
            if (i > 0) sb.append(',');
            sb.append("{\"uri\":\"spotify:track:emb").append(i).append("\",\"title\":\"Embed ").append(i + 1)
                    .append("\",\"subtitle\":\"Artista Embed\",\"duration\":180000}");
        }
        sb.append("]}}}}}}");
        return sb.toString();
    }

    private static String playlistJson(int offset, int returned, int total, int pageSize, boolean includeNonTrack) {
        StringBuilder items = new StringBuilder();
        int emitted = 0;
        for (int i = 0; i < returned; i++) {
            int n = offset + i;
            if (includeNonTrack && i == 1) {
                // Episódio/entidade que não é faixa: precisa ser ignorado sem quebrar a página.
                items.append(",{\"itemV3\":{\"data\":{\"entityTypeTrait\":{\"type\":\"ENTITY_TYPE_EPISODE\"},\"identityTrait\":{\"name\":\"Episódio\"},\"uri\":\"spotify:episode:x\"}}}");
            }
            if (emitted++ > 0) items.append(',');
            items.append("{\"itemV3\":{\"data\":{")
                    .append("\"entityTypeTrait\":{\"type\":\"ENTITY_TYPE_TRACK\"},")
                    .append("\"identityTrait\":{\"name\":\"Faixa ").append(n + 1).append("\",")
                    .append("\"contributors\":{\"items\":[{\"name\":\"Artista ").append((n % 7) + 1).append("\"},{\"name\":\"Convidado\"}]},")
                    .append("\"contentHierarchyParent\":{\"identityTrait\":{\"name\":\"Álbum ").append((n % 5) + 1).append("\"}}},")
                    .append("\"consumptionExperienceTrait\":{\"duration\":{\"seconds\":").append(150 + (n % 60)).append("}},")
                    .append("\"uri\":\"spotify:track:t").append(n + 1).append("\",")
                    .append("\"visualIdentityTrait\":{\"squareCoverImage\":{\"image\":{\"data\":{\"sources\":[{\"url\":\"https://img.local/c").append(n + 1).append(".jpg\"}]}}}}")
                    .append("}}}");
        }
        int next = offset + returned;
        boolean hasNext = returned > 0 && next < total && offset + pageSize < total + pageSize && next > offset;
        if (next >= total || returned == 0) hasNext = false;
        int consumed = offset + returned;
        if (consumed >= total) hasNext = false;
        return "{\"data\":{\"playlistV2\":{\"name\":\"Playlist de Teste\",\"description\":\"Descrição pública\","
                + "\"ownerV2\":{\"data\":{\"name\":\"Dona da Lista\"}},"
                + "\"images\":{\"items\":[{\"sources\":[{\"url\":\"https://img.local/capa.jpg\"}]}]},"
                + "\"content\":{\"totalCount\":" + total + ",\"items\":[" + items + "],"
                + "\"pagingInfo\":{\"nextOffset\":" + (hasNext ? String.valueOf(next) : "null") + "}}}}}";
    }

    private void handlePathfinder(HttpExchange ex) throws IOException {
        if (pathfinderBroken) { send(ex, 500, "application/json", "{\"error\":\"falha\"}"); return; }
        String auth = ex.getRequestHeaders().getFirst("Authorization");
        String platform = ex.getRequestHeaders().getFirst("app-platform");
        if (!"Bearer tok-teste".equals(auth) || !"WebPlayer".equals(platform)) {
            send(ex, 401, "application/json", "{\"error\":\"auth\"}");
            return;
        }
        Map<String, String> q = parseQuery(ex.getRequestURI().getRawQuery());
        String variablesJson = q.get("variables");
        String persisted = q.get("extensions");
        if (variablesJson == null || persisted == null || !persisted.contains(SpotifyPlaylistFetcher.PERSISTED_HASH)) {
            send(ex, 400, "application/json", "{\"error\":\"query\"}");
            return;
        }
        Map<String, Object> vars = Json.asMap(Json.parse(variablesJson));
        int offset = Json.asInt(vars, "offset", 0);
        int limit = Json.asInt(vars, "limit", 100);
        requestedOffsets.add(offset);
        requestedLimits.add(limit);
        if (rateLimitOnceAtOffset == offset && rateLimitHits.compareAndSet(0, 1)) {
            ex.getResponseHeaders().set("Retry-After", "0");
            send(ex, 429, "application/json", "{\"error\":\"rate\"}");
            return;
        }
        if (failPageAtOffset == offset) {
            send(ex, 503, "application/json", "{\"error\":\"falha\"}");
            return;
        }
        int remaining = Math.max(0, total - offset);
        int returned = Math.min(Math.min(limit, 100), remaining);
        // Insere um item não-faixa extra na primeira página para testar filtragem.
        String json = playlistJson(offset, returned, total, limit, offset == 0);
        if (missingCursor) json = json.replace("\"nextOffset\":100", "\"nextOffset\":null");
        send(ex, 200, "application/json", json);
    }

    private static Map<String, String> parseQuery(String raw) {
        Map<String, String> out = new LinkedHashMap<>();
        if (raw == null) return out;
        for (String pair : raw.split("&")) {
            int eq = pair.indexOf('=');
            try {
                String k = eq > 0 ? URLDecoder.decode(pair.substring(0, eq), "UTF-8") : pair;
                String v = eq > 0 ? URLDecoder.decode(pair.substring(eq + 1), "UTF-8") : "";
                out.put(k, v);
            } catch (Exception ignored) {}
        }
        return out;
    }

    private SpotifyPlaylistFetcher fetcher() {
        String base = "http://127.0.0.1:" + port;
        return new SpotifyPlaylistFetcher(base + "/token", base + "/pathfinder", base + "/embed/playlist/", true, 5L);
    }

    @Test public void parsesPathfinderPlaylistPageFields() throws Exception {
        String json = "{\"data\":{\"playlistV2\":{\"name\":\"Minha Playlist\",\"description\":\"Noite\","
                + "\"ownerV2\":{\"data\":{\"name\":\"Nazuna\"}},"
                + "\"images\":{\"items\":[{\"sources\":[{\"url\":\"https://img.local/cover.jpg\"}]}]},"
                + "\"content\":{\"totalCount\":2,\"pagingInfo\":{\"nextOffset\":100},\"items\":["
                + "{\"itemV3\":{\"data\":{\"entityTypeTrait\":{\"type\":\"ENTITY_TYPE_TRACK\"},"
                + "\"identityTrait\":{\"name\":\"Faixa Um\",\"contributors\":{\"items\":[{\"name\":\"A\"},{\"name\":\"B\"}]},"
                + "\"contentHierarchyParent\":{\"identityTrait\":{\"name\":\"Álbum X\"}}},"
                + "\"consumptionExperienceTrait\":{\"duration\":{\"seconds\":201}},"
                + "\"uri\":\"spotify:track:abc\","
                + "\"visualIdentityTrait\":{\"squareCoverImage\":{\"image\":{\"data\":{\"sources\":[{\"url\":\"https://img.local/t.jpg\"}]}}}}}}},"
                + "{\"itemV3\":{\"data\":{\"entityTypeTrait\":{\"type\":\"ENTITY_TYPE_TRACK\"},\"identityTrait\":{\"name\":\"Sem Duração\"},\"uri\":\"spotify:track:def\"}}}"
                + "]}}}}";
        SpotifyMetadata.PlaylistPage page = SpotifyMetadata.parsePlaylistPage(json);
        assertEquals("Minha Playlist", page.name);
        assertEquals("Noite", page.description);
        assertEquals("Nazuna", page.owner);
        assertEquals("https://img.local/cover.jpg", page.coverUrl);
        assertEquals(2, page.totalCount);
        assertEquals(100, page.nextOffset);
        assertEquals(2, page.tracks.size());
        TrackMeta first = page.tracks.get(0);
        assertEquals("Faixa Um", first.title);
        assertEquals("A, B", first.artist);
        assertEquals("Álbum X", first.album);
        assertEquals(201000L, first.durationMs);
        assertEquals("https://open.spotify.com/track/abc", first.pageUrl);
        assertEquals("https://img.local/t.jpg", first.coverUrl);
        TrackMeta second = page.tracks.get(1);
        assertEquals(0L, second.durationMs);
        assertEquals("", second.coverUrl);
    }

    @Test public void parserKeepsEmbedFallbackWorking() {
        String html = "<script id=\"__NEXT_DATA__\" type=\"application/json\">" + embedJson(2) + "</script>";
        SpotifyMetadata.Playlist p = SpotifyMetadata.parsePlaylist(html, "https://open.spotify.com/playlist/abc");
        assertEquals("Fallback Embed", p.name);
        assertEquals(2, p.tracks.size());
        assertEquals(360000L, p.totalDurationMs);
        assertEquals(2, p.totalCount);
    }

    @Test public void fetchesPlaylistsOf10And50Tracks() throws Exception {
        for (int count : new int[]{10, 50}) {
            total = count; pageSize = 100; requestedOffsets.clear(); requestedLimits.clear();
            SpotifyMetadata.Playlist p = fetcher().fetch("pl" + count);
            assertEquals("Playlist de Teste", p.name);
            assertEquals(count, p.tracks.size());
            assertEquals(count, p.totalCount);
            assertEquals("Dona da Lista", p.owner);
            assertEquals("https://img.local/capa.jpg", p.coverUrl);
            assertFalse(p.truncated);
            // Capa da playlist prevalece sobre a capa individual das faixas.
            assertEquals("https://img.local/capa.jpg", p.tracks.get(0).coverUrl);
            assertEquals("Artista 1, Convidado", p.tracks.get(0).artist);
            assertEquals("Faixa 1", p.tracks.get(0).title);
            assertEquals("Álbum 1", p.tracks.get(0).album);
            assertEquals(150000L + 1000L, p.tracks.get(1).durationMs);
            assertEquals("https://open.spotify.com/track/t" + count, p.tracks.get(count - 1).pageUrl);
            assertTrue(p.totalDurationMs > 0);
            assertEquals(Arrays.asList(0), requestedOffsets);
            assertEquals(Arrays.asList(100), requestedLimits);
        }
    }

    @Test public void fetches100TracksInSinglePage() throws Exception {
        total = 100; pageSize = 100; requestedOffsets.clear();
        SpotifyMetadata.Playlist p = fetcher().fetch("pl100");
        assertEquals(100, p.tracks.size());
        assertEquals(Arrays.asList(0), requestedOffsets);
        assertEquals("Faixa 100", p.tracks.get(99).title);
        assertFalse(p.truncated);
    }

    @Test public void paginates250TracksAcrossThreePages() throws Exception {
        total = 250; pageSize = 100; requestedOffsets.clear(); requestedLimits.clear();
        SpotifyMetadata.Playlist p = fetcher().fetch("pl250");
        assertEquals(250, p.tracks.size());
        assertEquals(Arrays.asList(0, 100, 200), requestedOffsets);
        assertEquals(Arrays.asList(100, 100, 100), requestedLimits);
        assertEquals("Faixa 1", p.tracks.get(0).title);
        assertEquals("Faixa 101", p.tracks.get(100).title);
        assertEquals("Faixa 250", p.tracks.get(249).title);
        // Página 1 tem um item não-faixa extra; ainda assim as 100 faixas são preservadas.
        assertEquals(250, p.totalCount);
        assertFalse(p.truncated);
        assertTrue(p.totalDurationMs >= 250L * 150000L);
    }

    @Test public void paginates500TracksAcrossFivePagesWithoutDuplicates() throws Exception {
        total = 500; pageSize = 100; requestedOffsets.clear(); requestedLimits.clear();
        SpotifyMetadata.Playlist p = fetcher().fetch("pl500");
        assertEquals(500, p.tracks.size());
        assertEquals(500, p.totalCount);
        assertEquals(Arrays.asList(0, 100, 200, 300, 400), requestedOffsets);
        java.util.Set<String> ids = new java.util.HashSet<>();
        for (int i = 0; i < p.tracks.size(); i++) {
            assertEquals("Faixa " + (i + 1), p.tracks.get(i).title);
            ids.add(p.tracks.get(i).pageUrl);
        }
        assertEquals(500, ids.size());
        assertFalse(p.truncated);
    }

    @Test public void retriesOn429WithRetryAfter() throws Exception {
        total = 150; requestedOffsets.clear(); rateLimitOnceAtOffset = 100; rateLimitHits.set(0);
        SpotifyMetadata.Playlist p = fetcher().fetch("pl429");
        assertEquals(150, p.tracks.size());
        assertEquals(Arrays.asList(0, 100, 100), requestedOffsets);
        assertEquals(1, rateLimitHits.get());
        assertFalse(p.truncated);
    }

    @Test public void midPaginationFailureKeepsCollectedTracksAndMarksTruncated() throws Exception {
        total = 250; requestedOffsets.clear(); failPageAtOffset = 100;
        SpotifyMetadata.Playlist p = fetcher().fetch("plfail");
        assertEquals(100, p.tracks.size());
        assertEquals(250, p.totalCount);
        assertTrue(p.truncated);
        assertTrue(p.note.toLowerCase().contains("100"));
        assertEquals("Faixa 100", p.tracks.get(99).title);
    }

    @Test public void missingCursorCannotPassOffFirstPageAsEntirePlaylist() throws Exception {
        total = 250;
        missingCursor = true;
        SpotifyMetadata.Playlist playlist = fetcher().fetch("plmissing");
        assertEquals(100, playlist.tracks.size());
        assertEquals(250, playlist.totalCount);
        assertTrue(playlist.truncated);
    }

    @Test public void fallsBackToEmbedWhenTokenOrPathfinderFails() throws Exception {
        total = 10; pathfinderBroken = true;
        SpotifyMetadata.Playlist p = fetcher().fetch("plfallback");
        assertEquals("Fallback Embed", p.name);
        assertEquals(2, p.tracks.size());
        assertTrue(p.truncated);
        assertTrue(p.note.toLowerCase().contains("embed"));
        pathfinderBroken = false; tokenBroken = true;
        SpotifyMetadata.Playlist p2 = fetcher().fetch("plfallback2");
        assertEquals("Fallback Embed", p2.name);
        assertEquals(2, p2.tracks.size());
    }
}
