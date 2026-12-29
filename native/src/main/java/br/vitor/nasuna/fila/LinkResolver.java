package br.vitor.nasuna.fila;

import java.net.URI;
import java.util.Locale;

/** Valida e classifica links fornecidos pelo usuário; classificar não é extrair stream. */
public final class LinkResolver {
    public enum Kind {
        DIRECT_AUDIO, DIRECT_VIDEO, M3U, SPOTIFY_TRACK, SPOTIFY_ALBUM, SPOTIFY_PLAYLIST,
        YOUTUBE_MUSIC, YOUTUBE, SOUNDCLOUD, BANDCAMP, JAMENDO, INTERNET_ARCHIVE, UNSUPPORTED
    }

    private static final String AUDIO_EXT = "(mp3|m4a|aac|ogg|opus|flac|wav)";

    private LinkResolver() {}

    public static Kind classify(String value) {
        try {
            if (value == null) return Kind.UNSUPPORTED;
            URI u = new URI(value.trim());
            if (!"https".equalsIgnoreCase(u.getScheme()) || u.getUserInfo() != null) return Kind.UNSUPPORTED;
            String h = u.getHost();
            if (h == null || h.trim().isEmpty()) return Kind.UNSUPPORTED;
            h = h.toLowerCase(Locale.ROOT);
            if (h.endsWith(".")) h = h.substring(0, h.length() - 1);
            if (UrlPolicy.isPrivateHostLiteral(h)) return Kind.UNSUPPORTED;
            String p = u.getPath() == null ? "" : u.getPath().toLowerCase(Locale.ROOT);
            if (h.equals("open.spotify.com")) {
                if (p.matches("/(intl-[a-z]{2}/)?track/[a-z0-9]+/?")) return Kind.SPOTIFY_TRACK;
                if (p.matches("/(intl-[a-z]{2}/)?album/[a-z0-9]+/?")) return Kind.SPOTIFY_ALBUM;
                if (p.matches("/(intl-[a-z]{2}/)?playlist/[a-z0-9]+/?")) return Kind.SPOTIFY_PLAYLIST;
                return Kind.UNSUPPORTED;
            }
            if (h.equals("music.youtube.com")) return Kind.YOUTUBE_MUSIC;
            if (h.equals("youtube.com") || h.equals("www.youtube.com") || h.equals("m.youtube.com") || h.equals("youtu.be")) return Kind.YOUTUBE;
            if (h.equals("soundcloud.com") || h.equals("www.soundcloud.com") || h.equals("m.soundcloud.com")) return Kind.SOUNDCLOUD;
            if (h.equals("bandcamp.com") || h.endsWith(".bandcamp.com")) return Kind.BANDCAMP;
            if (h.equals("jamendo.com") || h.equals("www.jamendo.com")) return Kind.JAMENDO;
            if (h.equals("archive.org") || h.equals("www.archive.org")) return Kind.INTERNET_ARCHIVE;
            if (p.matches(".*\\.(m3u|m3u8)")) return Kind.M3U;
            if (p.matches(".*\\." + AUDIO_EXT)) return Kind.DIRECT_AUDIO;
            if (VideoIdentifiers.isMp4Url(value.trim())) return Kind.DIRECT_VIDEO;
            return Kind.UNSUPPORTED;
        } catch (Exception e) {
            return Kind.UNSUPPORTED;
        }
    }

    public static String spotifyId(String value) {
        try {
            URI u = new URI(value.trim());
            if (!"open.spotify.com".equalsIgnoreCase(u.getHost())) return null;
            String p = u.getPath();
            if (p == null) return null;
            String[] parts = p.split("/");
            for (int i = 0; i < parts.length - 1; i++) {
                String part = parts[i].toLowerCase(Locale.ROOT);
                if (part.equals("track") || part.equals("album") || part.equals("playlist")) {
                    String id = parts[i + 1];
                    return id.matches("[A-Za-z0-9]+") ? id : null;
                }
            }
            return null;
        } catch (Exception e) {
            return null;
        }
    }

    public static String canonical(String value) {
        try {
            URI u = new URI(value.trim());
            String scheme = u.getScheme() == null ? "https" : u.getScheme().toLowerCase(Locale.ROOT);
            String host = u.getHost() == null ? "" : u.getHost().toLowerCase(Locale.ROOT);
            int port = u.getPort();
            if (port == 443) port = -1;
            String path = u.getRawPath() == null || u.getRawPath().isEmpty() ? "/" : u.getRawPath();
            String query = u.getRawQuery();
            if (query != null) {
                StringBuilder kept = new StringBuilder();
                for (String pair : query.split("&")) {
                    String k = pair.contains("=") ? pair.substring(0, pair.indexOf('=')) : pair;
                    String kl = k.toLowerCase(Locale.ROOT);
                    if (kl.startsWith("utm_") || kl.equals("si") || kl.equals("feature")) continue;
                    if (kept.length() > 0) kept.append('&');
                    kept.append(pair);
                }
                query = kept.length() == 0 ? null : kept.toString();
            }
            StringBuilder b = new StringBuilder();
            b.append(scheme).append("://");
            if (host.contains(":") && !host.startsWith("[")) b.append('[').append(host).append(']');
            else b.append(host);
            if (port != -1) b.append(':').append(port);
            b.append(path);
            if (query != null) b.append('?').append(query);
            return b.toString();
        } catch (Exception e) {
            return value == null ? "" : value.trim();
        }
    }
}
