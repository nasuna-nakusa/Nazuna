package br.vitor.nasuna.fila;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.InetAddress;
import java.net.Proxy;
import java.net.URI;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Cliente HTTP mínimo: somente HTTPS em produção, redirecionamentos manuais e
 * bloqueio de destinos privados/loopback em todos os saltos.
 */
public final class Http {
    interface ConnectionFactory {
        HttpURLConnection open(URL url) throws IOException;
    }
    public static final int MAX_REDIRECTS = 5;
    public static final int CONNECT_TIMEOUT_MS = 12000;
    public static final int READ_TIMEOUT_MS = 20000;
    public static final int MAX_METADATA_BYTES = 2 * 1024 * 1024;
    private static final String USER_AGENT =
            "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0 Mobile Safari/537.36";

    public static final class Response {
        public final String finalUrl;
        public final int status;
        public final String contentType;
        public final String contentDisposition;
        public final long contentLength;
        public final byte[] body;

        Response(String finalUrl, int status, String contentType, String contentDisposition,
                 long contentLength, byte[] body) {
            this.finalUrl = finalUrl;
            this.status = status;
            this.contentType = contentType == null ? "" : contentType;
            this.contentDisposition = contentDisposition == null ? "" : contentDisposition;
            this.contentLength = contentLength;
            this.body = body;
        }

        public String text() {
            return new String(body, StandardCharsets.UTF_8);
        }
    }

    private Http() {}

    /** Abre uma conexão após validar a URL e cada salto de redirecionamento. */
    public static HttpURLConnection open(String url, Map<String, String> headers, boolean allowLocalTest)
            throws IOException {
        return open(url, headers, allowLocalTest, null);
    }

    static HttpURLConnection open(String url, Map<String, String> headers, boolean allowLocalTest,
                                  ConnectionFactory factory) throws IOException {
        String current = url;
        for (int hop = 0; hop <= MAX_REDIRECTS; hop++) {
            validateUrl(current, allowLocalTest);
            URL target = new URL(current);
            HttpURLConnection c = factory == null ? (HttpURLConnection) target.openConnection(Proxy.NO_PROXY)
                    : factory.open(target);
            c.setInstanceFollowRedirects(false);
            c.setConnectTimeout(CONNECT_TIMEOUT_MS);
            c.setReadTimeout(READ_TIMEOUT_MS);
            c.setUseCaches(false);
            c.setRequestProperty("User-Agent", USER_AGENT);
            c.setRequestProperty("Accept-Encoding", "identity");
            if (headers != null) {
                for (Map.Entry<String, String> e : headers.entrySet()) {
                    if (e.getKey() != null && e.getValue() != null) c.setRequestProperty(e.getKey(), e.getValue());
                }
            }
            int code;
            try {
                code = c.getResponseCode();
            } catch (IOException e) {
                c.disconnect();
                throw e;
            }
            if (isRedirect(code)) {
                String location = c.getHeaderField("Location");
                c.disconnect();
                if (location == null || location.trim().isEmpty()) throw new IOException("Redirecionamento sem destino");
                if (hop == MAX_REDIRECTS) throw new IOException("Muitos redirecionamentos");
                URL destination = new URL(target, location);
                if (headers != null && headers.containsKey("Authorization")
                        && (!target.getHost().equalsIgnoreCase(destination.getHost())
                        || target.getPort() != destination.getPort()
                        || !target.getProtocol().equals(destination.getProtocol()))) {
                    throw new IOException("Redirecionamento autenticado para outra origem");
                }
                current = destination.toString();
                continue;
            }
            return c;
        }
        throw new IOException("Muitos redirecionamentos");
    }

    public static boolean isRedirect(int code) {
        return code == 301 || code == 302 || code == 303 || code == 307 || code == 308;
    }

    public static void validateUrl(String url, boolean allowLocalTest) throws IOException {
        URI uri;
        try {
            uri = new URI(url == null ? "" : url.trim());
        } catch (Exception e) {
            throw new IOException("URL inválida");
        }
        String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(java.util.Locale.ROOT);
        String host = uri.getHost();
        if (host == null || host.trim().isEmpty()) throw new IOException("URL sem host");
        if (uri.getUserInfo() != null) throw new IOException("URL com credenciais não é permitida");
        boolean loopbackTest = allowLocalTest && "http".equals(scheme) && "127.0.0.1".equals(host);
        if (!"https".equals(scheme) && !loopbackTest) throw new IOException("Somente links HTTPS são permitidos");
        if (loopbackTest) return;
        if (UrlPolicy.isPrivateHostLiteral(host)) throw new IOException("Destino privado ou local bloqueado");
        try {
            InetAddress[] addresses = InetAddress.getAllByName(host);
            if (addresses == null || addresses.length == 0) throw new IOException("Host não resolvido");
            for (InetAddress address : addresses) {
                if (UrlPolicy.isPrivateAddress(address)) throw new IOException("Destino privado ou local bloqueado");
            }
        } catch (IOException e) {
            throw e;
        } catch (Exception e) {
            throw new IOException("Não foi possível resolver o host");
        }
    }

    public static Response get(String url, int maxBytes, boolean allowLocalTest) throws IOException {
        return getWithHeaders(url, null, maxBytes, allowLocalTest);
    }

    public static Response getWithHeaders(String url, Map<String, String> headers, int maxBytes,
                                          boolean allowLocalTest) throws IOException {
        return getWithHeaders(url, headers, maxBytes, allowLocalTest, null);
    }

    static Response getWithHeaders(String url, Map<String, String> headers, int maxBytes,
                                  boolean allowLocalTest, ConnectionFactory factory) throws IOException {
        if (maxBytes <= 0 || maxBytes > MAX_METADATA_BYTES) maxBytes = MAX_METADATA_BYTES;
        HttpURLConnection c = open(url, headers, allowLocalTest, factory);
        try {
            int code = c.getResponseCode();
            if (code != HttpURLConnection.HTTP_OK) {
                throw new HttpFileDownloader.HttpStatusException(code,
                        HttpFileDownloader.retryAfterMillis(c.getHeaderField("Retry-After")));
            }
            String type = c.getContentType();
            if (isClearlyNotMetadata(type)) throw new IOException("Tipo de resposta inesperado: " + type);
            long declared = c.getContentLengthLong();
            if (declared > maxBytes) throw new IOException("Resposta grande demais");
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            try (InputStream in = c.getInputStream()) {
                byte[] buf = new byte[16384];
                int n;
                while ((n = in.read(buf)) != -1) {
                    if (out.size() + n > maxBytes) throw new IOException("Resposta grande demais");
                    out.write(buf, 0, n);
                }
            }
            return new Response(c.getURL().toString(), code, type, c.getHeaderField("Content-Disposition"),
                    declared, out.toByteArray());
        } finally {
            c.disconnect();
        }
    }

    public static String getText(String url, int maxBytes) throws IOException {
        return get(url, maxBytes, false).text();
    }

    public static String getText(String url, int maxBytes, boolean allowLocalTest) throws IOException {
        return get(url, maxBytes, allowLocalTest).text();
    }

    public static String getTextWithHeaders(String url, Map<String, String> headers, int maxBytes) throws IOException {
        return getWithHeaders(url, headers, maxBytes, false).text();
    }

    public static Map<String, String> headers(String... pairs) {
        Map<String, String> h = new LinkedHashMap<>();
        for (int i = 0; i + 1 < pairs.length; i += 2) h.put(pairs[i], pairs[i + 1]);
        return h;
    }

    static boolean isClearlyNotMetadata(String type) {
        if (type == null) return false;
        String t = type.trim().toLowerCase(java.util.Locale.ROOT);
        // Listas M3U/M3U8 são frequentemente servidas com tipos audio/x-mpegurl.
        if (t.contains("mpegurl") || t.equals("audio/m3u") || t.equals("audio/x-m3u")) return false;
        return t.startsWith("audio/") || t.startsWith("video/");
    }
}
