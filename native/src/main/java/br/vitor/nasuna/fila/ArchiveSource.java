package br.vitor.nasuna.fila;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** Interpreta respostas da API pública do Internet Archive. */
public final class ArchiveSource {
    static boolean hasOpenLicense(String json) {
        Object license = Json.asMap(Json.asMap(Json.parse(json)), "metadata").get("licenseurl");
        List<?> licenses = license instanceof List ? (List<?>) license : java.util.Collections.singletonList(license);
        for (Object value : licenses) {
            String url = Json.asString(value, "").trim().toLowerCase(java.util.Locale.ROOT);
            if (url.matches("https?://creativecommons\\.org/(?:publicdomain/(?:mark|zero)/1\\.0|licenses/(?:by|by-sa|by-nc|by-nc-sa)/[1-4]\\.0)/?")) {
                return true;
            }
        }
        return false;
    }
    public static final class Item {
        public String identifier = "";
        public String title = "";
        public String creator = "";
    }

    private ArchiveSource() {}

    public static List<Item> parseSearch(String json) {
        List<Item> out = new ArrayList<>();
        try {
            Map<String, Object> root = Json.asMap(Json.parse(json));
            Map<String, Object> response = Json.asMap(root.get("response"));
            for (Object o : Json.asList(response.get("docs"))) {
                Map<String, Object> d = Json.asMap(o);
                Item i = new Item();
                i.identifier = Json.asString(d.get("identifier"), "");
                Object title = d.get("title");
                i.title = title instanceof List ? joinList(Json.asList(title)) : Json.asString(title, "");
                Object creator = d.get("creator");
                i.creator = creator instanceof List ? joinList(Json.asList(creator)) : Json.asString(creator, "");
                if (!i.identifier.isEmpty()) out.add(i);
            }
        } catch (Exception ignored) {}
        return out;
    }

    public static List<AudioSourceResolver.Candidate> parseFiles(String json, String identifier) {
        List<AudioSourceResolver.Candidate> out = new ArrayList<>();
        try {
            Map<String, Object> root = Json.asMap(Json.parse(json));
            Map<String, Object> metadata = Json.asMap(root.get("metadata"));
            String itemTitle = firstString(metadata.get("title"));
            String itemCreator = firstString(metadata.get("creator"));
            String date = firstString(metadata.get("date"));
            String year = date.length() >= 4 ? date.substring(0, 4) : "";
            for (Object o : Json.asList(root.get("files"))) {
                Map<String, Object> f = Json.asMap(o);
                String name = Json.asString(f.get("name"), "");
                String ext = FileNames.extension(name);
                if (!AudioIdentifiers.isAudioExtension(ext)) continue;
                AudioSourceResolver.Candidate c = new AudioSourceResolver.Candidate();
                c.url = "https://archive.org/download/" + identifier + "/" + encodePath(name);
                c.title = firstNonEmpty(firstString(f.get("title")), itemTitle, FileNames.fromUrl(c.url, "audio"));
                c.artist = firstNonEmpty(firstString(f.get("artist")), firstString(f.get("creator")), itemCreator);
                c.album = firstNonEmpty(firstString(f.get("album")), itemTitle);
                c.year = firstNonEmpty(firstString(f.get("year")), year);
                c.trackNo = parseTrack(firstString(f.get("track")));
                c.durationMs = parseLength(firstString(f.get("length")));
                c.coverUrl = "";
                c.source = "Internet Archive";
                c.pageUrl = "https://archive.org/details/" + identifier;
                c.isrc = "";
                out.add(c);
            }
        } catch (Exception ignored) {}
        return out;
    }

    public static String searchUrl(String title, String artist) {
        StringBuilder q = new StringBuilder();
        if (title != null && !title.trim().isEmpty()) q.append("title:(\"").append(escapeQuery(title)).append("\")");
        if (artist != null && !artist.trim().isEmpty()) {
            if (q.length() > 0) q.append(" AND ");
            q.append("creator:(\"").append(escapeQuery(artist)).append("\")");
        }
        if (q.length() == 0) q.append("mediatype:audio");
        else q.append(" AND mediatype:audio");
        try {
            return "https://archive.org/advancedsearch.php?q=" + URLEncoder.encode(q.toString(), "UTF-8")
                    + "&fl%5B%5D=identifier&fl%5B%5D=title&fl%5B%5D=creator&rows=5&page=1&output=json";
        } catch (Exception e) {
            return "https://archive.org/advancedsearch.php?q=mediatype%3Aaudio&rows=5&output=json";
        }
    }

    public static String metadataUrl(String identifier) {
        return "https://archive.org/metadata/" + encodeSegment(identifier);
    }

    public static String detailsIdentifier(String url) {
        try {
            String path = new java.net.URI(url).getPath();
            if (path == null) return null;
            String[] parts = path.split("/");
            for (int i = 0; i < parts.length - 1; i++) {
                if (parts[i].equals("details")) {
                    String id = parts[i + 1];
                    return id.matches("[A-Za-z0-9._-]+") ? id : null;
                }
            }
        } catch (Exception ignored) {}
        return null;
    }

    private static String encodePath(String path) {
        StringBuilder b = new StringBuilder();
        String[] parts = path.split("/");
        for (int i = 0; i < parts.length; i++) {
            if (i > 0) b.append('/');
            b.append(encodeSegment(parts[i]));
        }
        return b.toString();
    }

    private static String encodeSegment(String s) {
        try {
            return URLEncoder.encode(s, "UTF-8").replace("+", "%20");
        } catch (Exception e) {
            return s;
        }
    }

    private static String escapeQuery(String s) {
        return s.replace("\\", " ").replace("\"", " ").replaceAll("\\s+", " ").trim();
    }

    private static String firstString(Object o) {
        if (o == null) return "";
        if (o instanceof List) return joinList((List<?>) o);
        if (o instanceof Map) return "";
        return String.valueOf(o).trim();
    }

    private static String firstNonEmpty(String... values) {
        for (String v : values) if (v != null && !v.trim().isEmpty()) return v.trim();
        return "";
    }

    private static String joinList(List<?> list) {
        StringBuilder b = new StringBuilder();
        for (Object o : list) {
            String s = o == null ? "" : String.valueOf(o).trim();
            if (s.isEmpty()) continue;
            if (b.length() > 0) b.append(", ");
            b.append(s);
        }
        return b.toString();
    }

    private static int parseTrack(String s) {
        try {
            String digits = s.trim().replaceAll("(\\d+).*", "$1");
            return Integer.parseInt(digits);
        } catch (Exception e) {
            return 0;
        }
    }

    static long parseLength(String s) {
        if (s == null) return 0;
        String t = s.trim();
        if (t.isEmpty()) return 0;
        try {
            if (t.contains(":")) {
                String[] p = t.split(":");
                long sec = 0;
                for (String x : p) sec = sec * 60 + Math.round(Double.parseDouble(x));
                return sec * 1000L;
            }
            return Math.round(Double.parseDouble(t) * 1000.0);
        } catch (Exception e) {
            return 0;
        }
    }
}
