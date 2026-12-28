package br.vitor.nasuna.fila;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;
import com.sun.net.httpserver.HttpServer;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.*;

public class DownloadCoreTest {
    private HttpServer server;
    private int port;

    @Before public void up() throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        port = server.getAddress().getPort();
        server.start();
    }
    @After public void down() { if (server != null) server.stop(0); }

    private static byte[] mp3(int n) {
        byte[] b = new byte[n];
        b[0] = 'I'; b[1] = 'D'; b[2] = '3';
        for (int i = 3; i < n; i++) b[i] = (byte) (i % 251);
        return b;
    }
    private static File temp(String name) throws IOException {
        File f = File.createTempFile(name, ".part");
        f.deleteOnExit();
        return f;
    }
    private void handler(String path, final HttpHandler h) {
        server.createContext(path, h);
    }
    private static void send(HttpExchange ex, int code, String type, byte[] body, String extraName, String extraValue) throws IOException {
        ex.getResponseHeaders().add("Content-Type", type);
        if (extraName != null) ex.getResponseHeaders().add(extraName, extraValue);
        ex.sendResponseHeaders(code, body.length == 0 ? -1 : body.length);
        if (body.length > 0) try (OutputStream os = ex.getResponseBody()) { os.write(body); }
    }
    private static String sha256(byte[] data) throws Exception {
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        byte[] d = md.digest(data);
        StringBuilder b = new StringBuilder();
        for (byte x : d) b.append(String.format("%02x", x & 0xff));
        return b.toString();
    }

    @Test public void parsesContentRange() {
        HttpFileDownloader.ContentRange r = HttpFileDownloader.parseContentRange("bytes 10-19/100");
        assertNotNull(r);
        assertEquals(10, r.start); assertEquals(19, r.end); assertEquals(100, r.total);
        HttpFileDownloader.ContentRange u = HttpFileDownloader.parseContentRange("bytes 5-9/*");
        assertNotNull(u);
        assertEquals(5, u.start); assertEquals(-1, u.total);
        assertNull(HttpFileDownloader.parseContentRange("lixo"));
    }

    @Test public void backoffAndRetryPolicy() {
        assertEquals(1000, HttpFileDownloader.backoffMillis(1, 1000));
        assertEquals(2000, HttpFileDownloader.backoffMillis(2, 1000));
        assertEquals(4000, HttpFileDownloader.backoffMillis(3, 1000));
        assertEquals(30000, HttpFileDownloader.backoffMillis(10, 1000));
        assertEquals(5000, HttpFileDownloader.retryAfterMillis("5"));
        assertEquals(-1, HttpFileDownloader.retryAfterMillis("x"));
        assertTrue(HttpFileDownloader.shouldRetry(429));
        assertTrue(HttpFileDownloader.shouldRetry(503));
        assertFalse(HttpFileDownloader.shouldRetry(404));
    }

    @Test public void resumesPartialDownloadWithRange() throws Exception {
        final byte[] full = mp3(300);
        handler("/a.mp3", ex -> {
            String range = ex.getRequestHeaders().getFirst("Range");
            if (range != null && range.equals("bytes=3-")) {
                byte[] rest = Arrays.copyOfRange(full, 3, full.length);
                ex.getResponseHeaders().add("Content-Type", "audio/mpeg");
                ex.getResponseHeaders().add("Content-Range", "bytes 3-299/300");
                ex.sendResponseHeaders(206, rest.length);
                try (OutputStream os = ex.getResponseBody()) { os.write(rest); }
            } else {
                send(ex, 200, "audio/mpeg", full, null, null);
            }
        });
        File part = temp("resume");
        try (FileOutputStream out = new FileOutputStream(part)) { out.write(Arrays.copyOfRange(full, 0, 3)); }
        HttpFileDownloader d = new HttpFileDownloader(true, 1);
        final long[] last = new long[1];
        HttpFileDownloader.Result r = d.download("http://127.0.0.1:" + port + "/a.mp3", part,
                (bytes, total, attempt) -> last[0] = bytes, () -> false);
        assertEquals("mp3", r.extension);
        assertEquals(full.length, r.bytes);
        assertEquals(full.length, last[0]);
        assertEquals(sha256(full), r.sha256);
        assertArrayEquals(full, java.nio.file.Files.readAllBytes(part.toPath()));
    }

    @Test public void restartWhenServerIgnoresRange() throws Exception {
        final byte[] full = mp3(120);
        handler("/restart.mp3", ex -> send(ex, 200, "audio/mpeg", full, null, null));
        File part = temp("restart");
        try (FileOutputStream out = new FileOutputStream(part)) { out.write("stale-data".getBytes(StandardCharsets.ISO_8859_1)); }
        HttpFileDownloader.Result r = new HttpFileDownloader(true, 1)
                .download("http://127.0.0.1:" + port + "/restart.mp3", part, (b, t, a) -> {}, () -> false);
        assertEquals(full.length, r.bytes);
        assertArrayEquals(full, java.nio.file.Files.readAllBytes(part.toPath()));
    }

    @Test public void retriesServerErrorsThenSucceeds() throws Exception {
        final byte[] full = mp3(64);
        final AtomicInteger calls = new AtomicInteger();
        handler("/flaky.mp3", ex -> {
            if (calls.incrementAndGet() == 1) send(ex, 500, "text/plain", "erro".getBytes(StandardCharsets.UTF_8), null, null);
            else send(ex, 200, "audio/mpeg", full, null, null);
        });
        File part = temp("flaky");
        HttpFileDownloader.Result r = new HttpFileDownloader(true, 1)
                .download("http://127.0.0.1:" + port + "/flaky.mp3", part, (b, t, a) -> {}, () -> false);
        assertEquals(2, calls.get());
        assertEquals(full.length, r.bytes);
    }

    @Test public void rejectsHtmlDisguisedAsAudio() throws Exception {
        handler("/bad.mp3", ex -> send(ex, 200, "text/html", "<html>não é áudio</html>".getBytes(StandardCharsets.UTF_8), null, null));
        File part = temp("bad");
        try {
            new HttpFileDownloader(true, 1).download("http://127.0.0.1:" + port + "/bad.mp3", part,
                    (b, t, a) -> {}, () -> false);
            fail("deveria recusar HTML");
        } catch (IOException expected) {
            assertFalse(part.exists());
        }
    }

    @Test public void verifiesContentMd5AndRejectsCorruption() throws Exception {
        final byte[] full = mp3(90);
        String good = java.util.Base64.getEncoder().encodeToString(
                MessageDigest.getInstance("MD5").digest(full));
        handler("/md5-ok.mp3", ex -> send(ex, 200, "audio/mpeg", full, "Content-MD5", good));
        handler("/md5-bad.mp3", ex -> send(ex, 200, "audio/mpeg", full, "Content-MD5", "AAAAAAAAAAAAAAAAAAAAAA=="));
        File ok = temp("md5ok");
        HttpFileDownloader.Result r = new HttpFileDownloader(true, 0)
                .download("http://127.0.0.1:" + port + "/md5-ok.mp3", ok, (b, t, a) -> {}, () -> false);
        assertEquals(full.length, r.bytes);
        File bad = temp("md5bad");
        try {
            new HttpFileDownloader(true, 0).download("http://127.0.0.1:" + port + "/md5-bad.mp3", bad,
                    (b, t, a) -> {}, () -> false);
            fail("MD5 divergente deveria falhar");
        } catch (IOException expected) {
            assertFalse(bad.exists());
        }
    }

    @Test public void blocksRedirectDowngradeAndPrivateDestinations() throws Exception {
        handler("/redir.mp3", ex -> {
            ex.getResponseHeaders().add("Location", "http://localhost:" + port + "/a.mp3");
            ex.sendResponseHeaders(302, -1);
            ex.close();
        });
        File part = temp("redir");
        try {
            new HttpFileDownloader(true, 1, 10)
                    .download("http://127.0.0.1:" + port + "/redir.mp3", part, (b, t, a) -> {}, () -> false);
            fail("redirecionamento para host não permitido deveria falhar");
        } catch (IOException expected) {
            assertTrue(expected.getMessage() != null);
        }
        try {
            Http.validateUrl("https://127.0.0.1/a.mp3", false);
            fail("loopback HTTPS deveria ser bloqueado em produção");
        } catch (IOException expected) {
            assertTrue(expected.getMessage().contains("bloqueado"));
        }
        try {
            Http.validateUrl("http://example.com/a.mp3", false);
            fail("HTTP deveria ser bloqueado em produção");
        } catch (IOException expected) {
            assertTrue(expected.getMessage().contains("HTTPS"));
        }
    }

    @Test public void oversizedPartialRestartsFromScratchOn416() throws Exception {
        final byte[] full = mp3(80);
        final AtomicInteger ranged = new AtomicInteger();
        handler("/restart416.mp3", ex -> {
            String range = ex.getRequestHeaders().getFirst("Range");
            if (range != null) {
                ranged.incrementAndGet();
                ex.getResponseHeaders().add("Content-Range", "bytes */" + full.length);
                ex.sendResponseHeaders(416, -1);
                ex.close();
            } else {
                send(ex, 200, "audio/mpeg", full, null, null);
            }
        });
        File part = temp("restart416");
        try (FileOutputStream out = new FileOutputStream(part)) { out.write(mp3(150)); }
        HttpFileDownloader.Result r = new HttpFileDownloader(true, 1, 10)
                .download("http://127.0.0.1:" + port + "/restart416.mp3", part, (b, t, a) -> {}, () -> false);
        assertEquals(1, ranged.get());
        assertEquals(full.length, r.bytes);
        assertArrayEquals(full, java.nio.file.Files.readAllBytes(part.toPath()));
    }

    @Test public void metadataContentTypeAllowsM3uPlaylists() {
        assertFalse(Http.isClearlyNotMetadata("audio/x-mpegurl"));
        assertFalse(Http.isClearlyNotMetadata("audio/mpegurl; charset=utf-8"));
        assertFalse(Http.isClearlyNotMetadata("application/vnd.apple.mpegurl"));
        assertFalse(Http.isClearlyNotMetadata("text/html; charset=utf-8"));
        assertFalse(Http.isClearlyNotMetadata("application/json"));
        assertTrue(Http.isClearlyNotMetadata("audio/mpeg"));
        assertTrue(Http.isClearlyNotMetadata("video/mp4"));
    }

    @Test public void queueItemRoundTrip() {
        QueueItem q = new QueueItem();
        q.id = 42; q.url = "https://x/a.mp3"; q.title = "T"; q.artist = "A"; q.status = "pending"; q.total = 100; q.bytes = 10;
        QueueItem back = QueueItem.fromMap(Json.asMap(Json.parse(Json.stringify(q.toMap()))));
        assertEquals(42, back.id); assertEquals("https://x/a.mp3", back.url); assertEquals("T", back.title);
        assertEquals("pending", back.status); assertEquals(100, back.total); assertEquals(10, back.bytes);
    }

    @Test public void resolverHandlesRawListAndDirectWithoutNetwork() {
        Map<String, Object> list = Resolver.resolveSync("#EXTM3U\n#EXTINF:10,Art - Song\nhttps://cdn.example.org/a.mp3\n");
        assertEquals("done", list.get("status"));
        assertEquals("list", list.get("kind"));
        assertEquals(1, Json.asList(list.get("tracks")).size());
        Map<String, Object> direct = Resolver.resolveSync("https://cdn.example.org/a.mp3");
        assertEquals("direct", direct.get("kind"));
        Map<String, Object> bad = Resolver.resolveSync("https://youtu.be/abc");
        assertEquals("unsupported", bad.get("kind"));
        assertFalse(Json.asString(bad, "message", "").isEmpty());
    }
}
