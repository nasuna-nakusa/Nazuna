package br.vitor.baixador;

import java.net.URI;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Regras de URLs e progresso, independentes do Android e testáveis por javac. */
final class Links {
    private static final Pattern URL = Pattern.compile("https?://[^\\s<>]+", Pattern.CASE_INSENSITIVE);
    private static final Pattern PROGRESSO = Pattern.compile("\\[download\\]\\s+(\\d+(?:\\.\\d+)?)%");

    static String extrair(String texto) {
        if (texto == null) return null;
        Matcher m = URL.matcher(texto);
        if (!m.find()) return null;
        String url = m.group().replaceAll("[.,;)\\]\\\"']+$", "");
        try {
            URI uri = URI.create(url);
            if (uri.getHost() == null || uri.getHost().trim().isEmpty()) return null;
            String scheme = uri.getScheme();
            if (!"https".equalsIgnoreCase(scheme) && !"http".equalsIgnoreCase(scheme)) return null;
            return url;
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    static boolean ehSpotify(String url) {
        try {
            String host = URI.create(url).getHost();
            if (host == null) return false;
            String h = host.toLowerCase(Locale.ROOT);
            return h.equals("spotify.com") || h.endsWith(".spotify.com") || h.equals("spotify.link");
        } catch (Exception e) { return false; }
    }

    static boolean parecePlaylist(String url) {
        if (url == null) return false;
        try {
            URI uri = URI.create(url);
            String host = uri.getHost() == null ? "" : uri.getHost().toLowerCase(Locale.ROOT);
            String path = uri.getPath() == null ? "" : uri.getPath().toLowerCase(Locale.ROOT);
            String query = uri.getRawQuery() == null ? "" : uri.getRawQuery().toLowerCase(Locale.ROOT);
            if (ehSpotify(url)) return path.contains("/playlist/") || path.contains("/album/");
            if (host.endsWith("youtube.com") || host.endsWith("youtu.be") || host.endsWith("youtube-nocookie.com")) {
                return path.startsWith("/playlist") || query.matches("(?:^|.*&)list=[^&]+(?:&.*|$)");
            }
            if (host.equals("soundcloud.com") || host.endsWith(".soundcloud.com")) return path.contains("/sets/");
            if (host.endsWith("bandcamp.com")) return path.contains("/album/");
            return false;
        } catch (Exception e) { return false; }
    }

    static int porcentagem(String linha) {
        if (linha == null) return -1;
        Matcher m = PROGRESSO.matcher(linha);
        if (!m.find()) return -1;
        try { return Math.max(0, Math.min(100, (int) Float.parseFloat(m.group(1)))); }
        catch (NumberFormatException e) { return -1; }
    }
}
