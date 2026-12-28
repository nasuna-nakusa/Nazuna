package br.vitor.nasuna.fila;

import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Interpreta listas M3U/M3U8 e listas simples de URLs HTTPS, sem acessar a rede. */
public final class M3uParser {
    public static final int MAX_ENTRIES = 1000;

    public static final class Entry {
        public final String url;
        public final String title;
        public final String artist;
        public final long durationMs;
        public Entry(String url, String title, String artist, long durationMs) {
            this.url = url;
            this.title = title == null ? "" : title;
            this.artist = artist == null ? "" : artist;
            this.durationMs = durationMs;
        }
    }

    private M3uParser() {}

    public static boolean looksLikeM3u(String text) {
        if (text == null) return false;
        String t = text.trim();
        return t.startsWith("#EXTM3U") || t.contains("#EXTINF:");
    }

    public static List<Entry> parse(String text, String baseUrl) {
        List<Entry> out = new ArrayList<>();
        if (text == null) return out;
        URI base = null;
        try { if (baseUrl != null) base = new URI(baseUrl); } catch (Exception ignored) {}
        long duration = -1;
        String artist = "";
        String title = "";
        for (String raw : text.split("\\r?\\n")) {
            String line = raw.trim();
            if (line.isEmpty()) continue;
            if (line.startsWith("#")) {
                if (line.toUpperCase(Locale.ROOT).startsWith("#EXTINF:")) {
                    String info = line.substring("#EXTINF:".length());
                    int comma = info.indexOf(',');
                    String d = comma >= 0 ? info.substring(0, comma).trim() : info.trim();
                    String display = comma >= 0 ? info.substring(comma + 1).trim() : "";
                    duration = -1;
                    try {
                        double sec = Double.parseDouble(d);
                        if (sec >= 0) duration = (long) Math.round(sec * 1000);
                    } catch (Exception ignored) {}
                    int dash = display.indexOf(" - ");
                    if (dash > 0) {
                        artist = display.substring(0, dash).trim();
                        title = display.substring(dash + 3).trim();
                    } else {
                        artist = "";
                        title = display;
                    }
                }
                continue;
            }
            String resolved = resolve(line, base);
            if (resolved == null) continue;
            out.add(new Entry(resolved, title, artist, duration));
            if (out.size() >= MAX_ENTRIES) break;
            duration = -1;
            artist = "";
            title = "";
        }
        return out;
    }

    private static String resolve(String line, URI base) {
        try {
            URI u;
            if (line.startsWith("http://") || line.startsWith("https://")) u = new URI(line);
            else if (base != null) u = base.resolve(line);
            else return null;
            if (!"https".equalsIgnoreCase(u.getScheme()) || u.getUserInfo() != null) return null;
            String host = u.getHost();
            if (host == null || host.trim().isEmpty() || UrlPolicy.isPrivateHostLiteral(host)) return null;
            return u.toString();
        } catch (Exception e) {
            return null;
        }
    }
}
