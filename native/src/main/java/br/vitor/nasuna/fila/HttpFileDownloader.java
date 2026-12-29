package br.vitor.nasuna.fila;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Base64;
import java.util.Locale;
import java.util.Map;

/**
 * Downloader com retomada via Range, repetição com backoff exponencial,
 * validação de tipo/assinatura de áudio, tamanho, Content-MD5 e SHA-256.
 */
public final class HttpFileDownloader {
    public interface ProgressListener {
        void onProgress(long bytes, long total, int attempt);
    }

    public interface CancelCheck {
        boolean isCancelled();
    }

    interface RateLimitListener {
        boolean defer(long delayMs);
    }

    public static final class Result {
        public String extension = "";
        public String mimeType = "";
        public String fileName = "";
        public String finalUrl = "";
        public long bytes;
        public String sha256 = "";
    }

    public static final class ContentRange {
        public final long start;
        public final long end;
        public final long total;

        ContentRange(long start, long end, long total) {
            this.start = start;
            this.end = end;
            this.total = total;
        }
    }

    public static class HttpStatusException extends IOException {
        public final int status;
        public final long retryAfterMs;

        HttpStatusException(int status, long retryAfterMs) {
            super("HTTP " + status);
            this.status = status;
            this.retryAfterMs = retryAfterMs;
        }
    }

    public static class CancelledException extends IOException {
        CancelledException() { super("Download cancelado"); }
    }

    private static class NonRetryableException extends IOException {
        NonRetryableException(String message) { super(message); }
    }

    private final boolean allowLocalTest;
    private final int maxRetries;
    private final long baseBackoffMs;
    private final Http.ConnectionFactory connectionFactory;

    public HttpFileDownloader(boolean allowLocalTest, int maxRetries) {
        this(allowLocalTest, maxRetries, 1000L);
    }

    public HttpFileDownloader(boolean allowLocalTest, int maxRetries, long baseBackoffMs) {
        this(allowLocalTest, maxRetries, baseBackoffMs, null);
    }

    HttpFileDownloader(boolean allowLocalTest, int maxRetries, long baseBackoffMs,
                       Http.ConnectionFactory connectionFactory) {
        this.allowLocalTest = allowLocalTest;
        this.maxRetries = Math.max(0, maxRetries);
        this.baseBackoffMs = Math.max(1L, baseBackoffMs);
        this.connectionFactory = connectionFactory;
    }

    public Result download(String url, File part, ProgressListener listener, CancelCheck cancel) throws IOException {
        return download(url, part, listener, cancel, null);
    }

    Result download(String url, File part, ProgressListener listener, CancelCheck cancel,
                    RateLimitListener rateLimit) throws IOException {
        if (url == null || part == null) throw new IOException("Parâmetros de download inválidos");
        File parent = part.getParentFile();
        if (parent != null && !parent.exists() && !parent.mkdirs() && !parent.isDirectory()) {
            throw new IOException("Não foi possível criar a pasta de download");
        }
        IOException last = null;
        for (int attempt = 1; attempt <= maxRetries + 1; attempt++) {
            checkCancelled(cancel);
            try {
                return attemptDownload(url, part, listener, cancel, attempt);
            } catch (CancelledException e) {
                throw e;
            } catch (NonRetryableException e) {
                throw e;
            } catch (HttpStatusException e) {
                last = e;
                if (e.status == 429 && rateLimit != null && rateLimit.defer(e.retryAfterMs)) throw e;
                if (!shouldRetry(e.status) || attempt > maxRetries) {
                    if (e.status >= 400 && e.status < 500 && e.status != 408 && e.status != 429) deleteQuietly(part);
                    throw e;
                }
                sleepBeforeRetry(attempt, e.retryAfterMs, cancel);
            } catch (IOException e) {
                last = e;
                if (attempt > maxRetries) throw e;
                sleepBeforeRetry(attempt, -1, cancel);
            }
        }
        throw last == null ? new IOException("Falha no download") : last;
    }

    private Result attemptDownload(String url, File part, ProgressListener listener, CancelCheck cancel, int attempt)
            throws IOException {
        boolean video = VideoIdentifiers.isMp4Url(url);
        long existing = part.isFile() ? part.length() : 0;
        Map<String, String> headers = existing > 0 ? Http.headers("Range", "bytes=" + existing + "-") : null;
        HttpURLConnection c = Http.open(url, headers, allowLocalTest, connectionFactory);
        try {
            int code = c.getResponseCode();
            String contentType = c.getContentType();
            String disposition = c.getHeaderField("Content-Disposition");
            if (code == 416) {
                String cr = c.getHeaderField("Content-Range");
                long total = parseUnsatisfiedTotal(cr);
                if (existing > 0 && total > 0 && existing == total) {
                    return finish(part, c.getURL().toString(), contentType, disposition, c.getHeaderField("Content-MD5"), video);
                }
                boolean partialTooLarge = existing > 0 && total > 0 && existing > total;
                deleteQuietly(part);
                if (partialTooLarge) throw new IOException("Arquivo parcial maior que o remoto; reiniciando download");
                throw new HttpStatusException(code, -1);
            }
            if (code != 200 && code != 206) {
                long retryAfter = retryAfterMillis(c.getHeaderField("Retry-After"));
                throw new HttpStatusException(code, retryAfter);
            }
            if (isRejectedContentType(contentType) || (video && !VideoIdentifiers.acceptsType(contentType))) {
                deleteQuietly(part);
                throw new NonRetryableException("A resposta não é um arquivo de mídia (" + contentType + ")");
            }
            String finalUrl = c.getURL().toString();
            String ext = video ? "mp4" : AudioIdentifiers.extensionFor(finalUrl, contentType, disposition);
            if (ext == null) {
                deleteQuietly(part);
                throw new NonRetryableException("Formato de áudio não reconhecido");
            }
            boolean append;
            long total;
            if (code == 206) {
                ContentRange range = parseContentRange(c.getHeaderField("Content-Range"));
                if (existing <= 0 || range == null || range.start != existing) {
                    deleteQuietly(part);
                    throw new IOException("Resposta parcial inválida; reiniciando download");
                }
                if (range.total >= 0 && range.total < existing) {
                    deleteQuietly(part);
                    throw new NonRetryableException("Tamanho remoto menor que o arquivo parcial");
                }
                append = true;
                total = range.total;
            } else {
                append = false;
                existing = 0;
                total = c.getContentLengthLong();
                if (part.exists() && !part.delete()) {
                    // tentará sobrescrever via FileOutputStream(false)
                }
            }
            if (listener != null) listener.onProgress(existing, total, attempt);
            long written = existing;
            try (InputStream in = c.getInputStream();
                 OutputStream out = new FileOutputStream(part, append)) {
                byte[] buf = new byte[65536];
                int n;
                while ((n = in.read(buf)) != -1) {
                    checkCancelled(cancel);
                    out.write(buf, 0, n);
                    written += n;
                    if (listener != null) listener.onProgress(written, total, attempt);
                }
            }
            checkCancelled(cancel);
            if (written == 0) {
                deleteQuietly(part);
                throw new NonRetryableException("Arquivo vazio");
            }
            if (total >= 0 && written != total) {
                if (written < total) throw new IOException("Download incompleto"); // tenta retomar
                deleteQuietly(part);
                throw new NonRetryableException("Tamanho recebido maior que o anunciado");
            }
            return finish(part, finalUrl, contentType, disposition, c.getHeaderField("Content-MD5"), video);
        } finally {
            c.disconnect();
        }
    }

    private Result finish(File part, String finalUrl, String contentType, String disposition, String contentMd5, boolean video)
            throws IOException {
        String ext = video ? "mp4" : AudioIdentifiers.extensionFor(finalUrl, contentType, disposition);
        if (ext == null) {
            deleteQuietly(part);
            throw new NonRetryableException("Formato de áudio não reconhecido");
        }
        byte[] magic = readHead(part, 16);
        if (!(video ? VideoIdentifiers.isMp4Header(magic) : AudioIdentifiers.isLikelyAudio(ext, magic))) {
            deleteQuietly(part);
            throw new NonRetryableException("O arquivo baixado não parece uma mídia válida (" + ext + ")");
        }
        verifyContentMd5(part, contentMd5);
        Result r = new Result();
        r.extension = ext;
        r.mimeType = video ? "video/mp4" : AudioIdentifiers.mimeForExtension(ext);
        r.finalUrl = finalUrl == null ? "" : finalUrl;
        r.bytes = part.length();
        String dispName = AudioIdentifiers.fileNameFromDisposition(disposition);
        r.fileName = dispName;
        r.sha256 = sha256Hex(part);
        return r;
    }

    private void sleepBeforeRetry(int attempt, long retryAfterMs, CancelCheck cancel) throws IOException {
        long wait = retryAfterMs >= 0 ? retryAfterMs : backoffMillis(attempt, baseBackoffMs);
        while (wait > 0) {
            checkCancelled(cancel);
            long interval = Math.min(200L, wait);
            try {
                Thread.sleep(interval);
                wait -= interval;
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new CancelledException();
            }
        }
        checkCancelled(cancel);
    }

    private static void checkCancelled(CancelCheck cancel) throws CancelledException {
        if (Thread.currentThread().isInterrupted() || (cancel != null && cancel.isCancelled())) {
            throw new CancelledException();
        }
    }

    private static boolean isRejectedContentType(String type) {
        if (type == null || type.trim().isEmpty()) return false;
        String t = type.trim().toLowerCase(Locale.ROOT);
        if (t.startsWith("text/") || t.startsWith("image/")) return true;
        if (t.startsWith("application/json") || t.startsWith("application/xml")
                || t.startsWith("application/xhtml") || t.startsWith("application/javascript")) return true;
        return false;
    }

    public static long backoffMillis(int attempt, long baseMs) {
        int exp = Math.max(0, Math.min(attempt - 1, 30));
        long value;
        if (exp >= 20) value = Long.MAX_VALUE;
        else value = baseMs * (1L << exp);
        return Math.min(30000L, Math.max(0L, value));
    }

    public static long retryAfterMillis(String header) {
        if (header == null) return -1;
        String t = header.trim();
        if (t.isEmpty()) return -1;
        try {
            long seconds = Long.parseLong(t);
            return seconds < 0 ? -1 : seconds * 1000L;
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    public static boolean shouldRetry(int status) {
        return status == 408 || status == 425 || status == 429 || (status >= 500 && status <= 599);
    }

    public static ContentRange parseContentRange(String value) {
        if (value == null) return null;
        java.util.regex.Matcher m = java.util.regex.Pattern
                .compile("^\\s*bytes\\s+(\\d+)-(\\d+)/(\\d+|\\*)\\s*$", java.util.regex.Pattern.CASE_INSENSITIVE)
                .matcher(value);
        if (!m.matches()) return null;
        try {
            long start = Long.parseLong(m.group(1));
            long end = Long.parseLong(m.group(2));
            long total = "*".equals(m.group(3)) ? -1 : Long.parseLong(m.group(3));
            if (end < start) return null;
            if (total >= 0 && end >= total) return null;
            return new ContentRange(start, end, total);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static long parseUnsatisfiedTotal(String value) {
        if (value == null) return -1;
        java.util.regex.Matcher m = java.util.regex.Pattern
                .compile("^\\s*bytes\\s+\\*/(\\d+)\\s*$", java.util.regex.Pattern.CASE_INSENSITIVE)
                .matcher(value);
        if (!m.matches()) return -1;
        try { return Long.parseLong(m.group(1)); } catch (NumberFormatException e) { return -1; }
    }

    private static byte[] readHead(File file, int max) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (InputStream in = new FileInputStream(file)) {
            byte[] buf = new byte[max];
            int off = 0;
            while (off < max) {
                int n = in.read(buf, off, max - off);
                if (n < 0) break;
                off += n;
            }
            out.write(buf, 0, off);
        }
        return out.toByteArray();
    }

    static byte[] digest(String algorithm, File file) throws IOException {
        try {
            MessageDigest md = MessageDigest.getInstance(algorithm);
            try (InputStream in = new FileInputStream(file)) {
                byte[] buf = new byte[65536];
                int n;
                while ((n = in.read(buf)) != -1) md.update(buf, 0, n);
            }
            return md.digest();
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IOException("Algoritmo de integridade indisponível: " + algorithm);
        }
    }

    private static void verifyContentMd5(File part, String header) throws IOException {
        if (header == null || header.trim().isEmpty()) return;
        byte[] expected;
        try {
            expected = Base64.getDecoder().decode(header.trim());
        } catch (IllegalArgumentException e) {
            deleteQuietly(part);
            throw new NonRetryableException("Cabeçalho Content-MD5 inválido");
        }
        byte[] actual = digest("MD5", part);
        if (!java.util.Arrays.equals(expected, actual)) {
            deleteQuietly(part);
            throw new IOException("Falha de integridade (Content-MD5 divergente)");
        }
    }

    private static String sha256Hex(File file) throws IOException {
        byte[] d = digest("SHA-256", file);
        StringBuilder b = new StringBuilder(d.length * 2);
        for (byte x : d) b.append(String.format(Locale.ROOT, "%02x", x & 0xff));
        return b.toString();
    }

    private static void deleteQuietly(File f) {
        if (f != null && f.exists()) {
            //noinspection ResultOfMethodCallIgnored
            f.delete();
        }
    }
}
