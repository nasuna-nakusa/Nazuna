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
    @Test public void adaptiveSlotsReactToDeviceAndProvider() {
        ConcurrencyPolicy policy = new ConcurrencyPolicy();
        int high = policy.slots("unlimited", 8, 1024, 4096, 100_000, false, false, 0, 1000);
        assertTrue(high > 4);
        assertTrue(policy.slots("unlimited", 8, 1024, 4096, 100_000, false, true, 3, 1000) < high);
        assertEquals(0, policy.slots("32", 8, 1024, 10, 100_000, false, false, 0, 1000));
        assertEquals(32, policy.slots("32", 8, 1024, 4096, 100_000, false, false, 0, 1000));
        assertTrue(policy.slots("auto", 8, 1024, 4096, 100_000, false, false, 0, 1000) < high);
        policy.rateLimited("archive.org", 4000, 1000);
        assertFalse(policy.canStart("archive.org", 4999));
        assertTrue(policy.canStart("example.org", 1100));
        assertTrue(policy.canStart("archive.org", 5000));
        assertTrue(policy.slots("unlimited", 8, 1024, 4096, 100_000, false, false, 0, 5000) < high);
    }

    @Test public void downloadsEightLocalFixturesConcurrentlyAndIsolatesFailure() throws Exception {
        java.util.concurrent.ExecutorService serverWorkers = java.util.concurrent.Executors.newCachedThreadPool();
        java.util.concurrent.ExecutorService downloads = java.util.concurrent.Executors.newCachedThreadPool();
        java.util.concurrent.CountDownLatch arrived = new java.util.concurrent.CountDownLatch(8);
        byte[] fixture = mp3(4096);
        server.stop(0);
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.setExecutor(serverWorkers);
        server.createContext("/fixture", exchange -> {
            arrived.countDown();
            try {
                if (!arrived.await(5, java.util.concurrent.TimeUnit.SECONDS)) {
                    exchange.sendResponseHeaders(503, -1);
                } else if (exchange.getRequestURI().getPath().endsWith("bad.mp3")) {
                    exchange.sendResponseHeaders(404, -1);
                } else {
                    exchange.getResponseHeaders().set("Content-Type", "audio/mpeg");
                    exchange.sendResponseHeaders(200, fixture.length);
                    exchange.getResponseBody().write(fixture);
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            } finally {
                exchange.close();
            }
        });
        server.start();
        int fixturePort = server.getAddress().getPort();
        java.util.List<java.util.concurrent.Future<Long>> results = new java.util.ArrayList<>();
        java.util.List<File> files = new java.util.ArrayList<>();
        try {
            for (int i = 0; i < 8; i++) {
                File part = temp("nasuna-parallel");
                files.add(part);
                String name = i == 7 ? "bad.mp3" : i + ".mp3";
                results.add(downloads.submit(() -> {
                    try {
                        return new HttpFileDownloader(true, 0).download(
                                "http://127.0.0.1:" + fixturePort + "/fixture/" + name, part, null, null).bytes;
                    } catch (HttpFileDownloader.HttpStatusException e) {
                        return -(long) e.status;
                    }
                }));
            }
            for (int i = 0; i < 8; i++) {
                assertEquals(i == 7 ? -404L : fixture.length, results.get(i).get(10, java.util.concurrent.TimeUnit.SECONDS).longValue());
            }
            assertEquals(0, arrived.getCount());
        } finally {
            downloads.shutdownNow();
            serverWorkers.shutdownNow();
            for (File file : files) file.delete();
        }
    }

    @Test public void retriesRateLimitedTransferAndNotifiesPolicy() throws Exception {
        AtomicInteger requests = new AtomicInteger();
        byte[] fixture = mp3(4096);
        server.createContext("/limited.mp3", exchange -> {
            try {
                if (requests.incrementAndGet() == 1) {
                    exchange.getResponseHeaders().set("Retry-After", "0");
                    exchange.sendResponseHeaders(429, -1);
                } else {
                    exchange.getResponseHeaders().set("Content-Type", "audio/mpeg");
                    exchange.sendResponseHeaders(200, fixture.length);
                    exchange.getResponseBody().write(fixture);
                }
            } finally {
                exchange.close();
            }
        });
        File part = temp("nasuna-429");
        java.util.List<Long> cooldowns = new java.util.ArrayList<>();
        try {
            HttpFileDownloader.Result result = new HttpFileDownloader(true, 1)
                    .download("http://127.0.0.1:" + port + "/limited.mp3", part, null, null, delay -> {
                        cooldowns.add(delay);
                        return false;
                    });
            assertEquals(fixture.length, result.bytes);
            assertEquals(java.util.Collections.singletonList(0L), cooldowns);
            assertEquals(2, requests.get());
        } finally {
            part.delete();
        }
    }

    @Test public void defersRateLimitedTransferWithoutHoldingWorkerForRetryAfter() throws Exception {
        AtomicInteger requests = new AtomicInteger();
        server.createContext("/cooldown.mp3", exchange -> {
            requests.incrementAndGet();
            exchange.getResponseHeaders().set("Retry-After", "3600");
            exchange.sendResponseHeaders(429, -1);
            exchange.close();
        });
        File part = temp("nasuna-defer");
        try {
            try {
                new HttpFileDownloader(true, 3).download(
                        "http://127.0.0.1:" + port + "/cooldown.mp3", part, null, null, delay -> true);
                fail("O coordenador deveria receber o 429 para liberar a vaga");
            } catch (HttpFileDownloader.HttpStatusException e) {
                assertEquals(429, e.status);
                assertEquals(3600000L, e.retryAfterMs);
            }
            assertEquals(1, requests.get());
        } finally {
            part.delete();
        }
    }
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

    @Test public void directMp4AndAudioCoexistWithoutEnablingPageExtraction() throws Exception {
        assertEquals("DIRECT_VIDEO", LinkResolver.classify("https://cdn.example.org/clip.mp4?token=1").name());
        assertEquals(LinkResolver.Kind.DIRECT_AUDIO, LinkResolver.classify("https://cdn.example.org/track.mp3"));
        assertEquals(LinkResolver.Kind.YOUTUBE, LinkResolver.classify("https://www.youtube.com/watch?v=example"));
        assertEquals(LinkResolver.Kind.UNSUPPORTED, LinkResolver.classify("https://127.0.0.1/clip.mp4"));
        Map<String, Object> mixed = Resolver.resolveSync("https://cdn.example.org/track.mp3\nhttps://cdn.example.org/clip.mp4");
        assertEquals("done", mixed.get("status"));
        assertEquals(2, ((java.util.List<?>) mixed.get("tracks")).size());
        assertTrue(QueueStore.isDownloadableUrl("https://cdn.example.org/clip.mp4"));
        assertFalse(QueueStore.isDownloadableUrl("https://www.youtube.com/watch?v=example"));
        byte[] video = java.util.Base64.getDecoder().decode("AAAAIGZ0eXBpc29tAAACAGlzb21pc28yYXZjMW1wNDEAAAMVbW9vdgAAAGxtdmhkAAAAAAAAAAAAAAAAAAAD6AAAA+gAAQAAAQAAAAAAAAAAAAAAAAEAAAAAAAAAAAAAAAAAAAABAAAAAAAAAAAAAAAAAABAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAgAAAkB0cmFrAAAAXHRraGQAAAADAAAAAAAAAAAAAAABAAAAAAAAA+gAAAAAAAAAAAAAAAAAAAAAAAEAAAAAAAAAAAAAAAAAAAABAAAAAAAAAAAAAAAAAABAAAAAACAAAAAgAAAAAAAkZWR0cwAAABxlbHN0AAAAAAAAAAEAAAPoAAAAAAABAAAAAAG4bWRpYQAAACBtZGhkAAAAAAAAAAAAAAAAAABAAAAAQABVxAAAAAAALWhkbHIAAAAAAAAAAHZpZGUAAAAAAAAAAAAAAABWaWRlb0hhbmRsZXIAAAABY21pbmYAAAAUdm1oZAAAAAEAAAAAAAAAAAAAACRkaW5mAAAAHGRyZWYAAAAAAAAAAQAAAAx1cmwgAAAAAQAAASNzdGJsAAAAv3N0c2QAAAAAAAAAAQAAAK9hdmMxAAAAAAAAAAEAAAAAAAAAAAAAAAAAAAAAACAAIABIAAAASAAAAAAAAAABFUxhdmM2MS4xOS4xMDEgbGlieDI2NAAAAAAAAAAAAAAAGP//AAAANWF2Y0MBZAAK/+EAGGdkAAqs2UlsBEAAAAMAQAAAAwCDxIllgAEABmjr48siwP34+AAAAAAQcGFzcAAAAAEAAAABAAAAFGJ0cnQAAAAAAAAWgAAAAAAAAAAYc3R0cwAAAAAAAAABAAAAAQAAQAAAAAAcc3RzYwAAAAAAAAABAAAAAQAAAAEAAAABAAAAFHN0c3oAAAAAAAAC0AAAAAEAAAAUc3RjbwAAAAAAAAABAAADRQAAAGF1ZHRhAAAAWW1ldGEAAAAAAAAAIWhkbHIAAAAAAAAAAG1kaXJhcHBsAAAAAAAAAAAAAAAALGlsc3QAAAAkqXRvbwAAABxkYXRhAAAAAQAAAABMYXZmNjEuNy4xMDMAAAAIZnJlZQAAAthtZGF0AAACrQYF//+p3EXpvebZSLeWLNgg2SPu73gyNjQgLSBjb3JlIDE2NCByMzEwOCAzMWUxOWY5IC0gSC4yNjQvTVBFRy00IEFWQyBjb2RlYyAtIENvcHlsZWZ0IDIwMDMtMjAyMyAtIGh0dHA6Ly93d3cudmlkZW9sYW4ub3JnL3gyNjQuaHRtbCAtIG9wdGlvbnM6IGNhYmFjPTEgcmVmPTMgZGVibG9jaz0xOjA6MCBhbmFseXNlPTB4MzoweDExMyBtZT1oZXggc3VibWU9NyBwc3k9MSBwc3lfcmQ9MS4wMDowLjAwIG1peGVkX3JlZj0xIG1lX3JhbmdlPTE2IGNocm9tYV9tZT0xIHRyZWxsaXM9MSA4eDhkY3Q9MSBjcW09MCBkZWFkem9uZT0yMSwxMSBmYXN0X3Bza2lwPTEgY2hyb21hX3FwX29mZnNldD0tMiB0aHJlYWRzPTEgbG9va2FoZWFkX3RocmVhZHM9MSBzbGljZWRfdGhyZWFkcz0wIG5yPTAgZGVjaW1hdGU9MSBpbnRlcmxhY2VkPTAgYmx1cmF5X2NvbXBhdD0wIGNvbnN0cmFpbmVkX2ludHJhPTAgYmZyYW1lcz0zIGJfcHlyYW1pZD0yIGJfYWRhcHQ9MSBiX2JpYXM9MCBkaXJlY3Q9MSB3ZWlnaHRiPTEgb3Blbl9nb3A9MCB3ZWlnaHRwPTIga2V5aW50PTI1MCBrZXlpbnRfbWluPTEgc2NlbmVjdXQ9NDAgaW50cmFfcmVmcmVzaD0wIHJjX2xvb2thaGVhZD00MCByYz1jcmYgbWJ0cmVlPTEgY3JmPTIzLjAgcWNvbXA9MC42MCBxcG1pbj0wIHFwbWF4PTY5IHFwc3RlcD00IGlwX3JhdGlvPTEuNDAgYXE9MToxLjAwAIAAAAAbZYiEABX//uzPfgU23/sL8KuHWNd8deN7oQ//");
        byte[] audio = mp3(1024);
        handler("/clip.mp4", ex -> send(ex, 200, "video/mp4", video, null, null));
        handler("/track.mp3", ex -> send(ex, 200, "audio/mpeg", audio, null, null));
        handler("/fake.mp4", ex -> send(ex, 200, "video/mp4", audio, null, null));
        File v = temp("nasuna-video"), a = temp("nasuna-audio"), bad = temp("nasuna-bad");
        java.util.concurrent.ExecutorService pool = java.util.concurrent.Executors.newFixedThreadPool(2);
        try {
            String base = "http://127.0.0.1:" + port;
            java.util.concurrent.Future<HttpFileDownloader.Result> vf = pool.submit(() ->
                    new HttpFileDownloader(true, 0).download(base + "/clip.mp4", v, null, null));
            java.util.concurrent.Future<HttpFileDownloader.Result> af = pool.submit(() ->
                    new HttpFileDownloader(true, 0).download(base + "/track.mp3", a, null, null));
            HttpFileDownloader.Result vr = vf.get(10, java.util.concurrent.TimeUnit.SECONDS);
            HttpFileDownloader.Result ar = af.get(10, java.util.concurrent.TimeUnit.SECONDS);
            assertEquals("video/mp4", vr.mimeType);
            assertEquals("audio/mpeg", ar.mimeType);
            assertArrayEquals(video, java.nio.file.Files.readAllBytes(v.toPath()));
            assertArrayEquals(audio, java.nio.file.Files.readAllBytes(a.toPath()));
            assertEquals(sha256(video), vr.sha256);
            try {
                new HttpFileDownloader(true, 0).download(base + "/fake.mp4", bad, null, null);
                fail("Invalid MP4 was accepted");
            } catch (IOException expected) { assertFalse(bad.exists()); }
        } finally { pool.shutdownNow(); v.delete(); a.delete(); bad.delete(); }
    }
}
