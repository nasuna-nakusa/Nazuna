package br.vitor.nasuna.fila;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.io.IOException;

/** Extrai metadados públicos da página embed do Spotify, sem autenticação. */
public final class SpotifyMetadata {
    private static final Pattern NEXT_DATA = Pattern.compile(
            "<script[^>]*id=\"__NEXT_DATA__\"[^>]*>(.*?)</script>", Pattern.DOTALL | Pattern.CASE_INSENSITIVE);

    public static class Playlist {
        public String name = "";
        public String owner = "";
        public String description = "";
        public String coverUrl = "";
        public int totalCount;
        public long totalDurationMs;
        public boolean truncated;
        public String note = "";
        public final List<TrackMeta> tracks = new ArrayList<>();

        void add(TrackMeta track) {
            tracks.add(track);
            totalDurationMs += track.durationMs;
        }
    }

    public static final class PlaylistPage extends Playlist {
        public int nextOffset;
        public int rowCount;
    }

    private SpotifyMetadata() {}

    public static String embedUrl(String kind, String id) {
        return "https://open.spotify.com/embed/" + kind + "/" + id;
    }

    public static TrackMeta parseTrack(String html, String pageUrl) {
        Map<String, Object> entity = entity(html);
        TrackMeta t = new TrackMeta();
        t.source = "Spotify";
        t.pageUrl = pageUrl == null ? "" : pageUrl;
        if (entity == null) return t;
        t.title = Json.asString(entity.get("title"), Json.asString(entity.get("name"), ""));
        t.artist = artists(entity.get("artists"));
        Map<String, Object> release = Json.asMap(entity.get("releaseDate"));
        String iso = Json.asString(release.get("isoString"), "");
        if (iso.length() >= 4) t.year = iso.substring(0, 4);
        t.durationMs = Json.asLong(entity.get("duration"), 0);
        t.isrc = Json.asString(entity.get("isrc"), "");
        t.coverUrl = coverFrom(entity);
        Map<String, Object> album = Json.asMap(entity.get("album"));
        if (album.isEmpty()) album = Json.asMap(entity.get("albumOfTrack"));
        t.album = Json.asString(album.get("name"), "");
        if (t.pageUrl.isEmpty()) {
            String uri = Json.asString(entity.get("uri"), "");
            if (uri.startsWith("spotify:track:")) t.pageUrl = "https://open.spotify.com/track/" + uri.substring("spotify:track:".length());
        }
        return t;
    }

    public static Playlist parsePlaylist(String html, String pageUrl) {
        Playlist p = new Playlist();
        Map<String, Object> entity = entity(html);
        if (entity == null) return p;
        p.name = Json.asString(entity.get("name"), Json.asString(entity.get("title"), ""));
        String cover = coverFrom(entity);
        p.coverUrl = cover;
        for (Object o : Json.asList(entity.get("trackList"))) {
            Map<String, Object> row = Json.asMap(o);
            if (row.isEmpty()) continue;
            TrackMeta t = new TrackMeta();
            t.source = "Spotify";
            t.album = p.name;
            t.title = Json.asString(row.get("title"), Json.asString(row.get("name"), ""));
            String subtitle = Json.asString(row.get("subtitle"), "").replace('\u00a0', ' ').trim();
            t.artist = subtitle.isEmpty() ? artists(row.get("artists")) : subtitle;
            t.durationMs = Json.asLong(row.get("duration"), 0);
            t.isrc = Json.asString(row.get("isrc"), "");
            t.coverUrl = cover;
            String uri = Json.asString(row.get("uri"), "");
            String id = Json.asString(row.get("id"), "");
            if (uri.startsWith("spotify:track:")) id = uri.substring("spotify:track:".length());
            t.pageUrl = id.isEmpty() ? (pageUrl == null ? "" : pageUrl) : "https://open.spotify.com/track/" + id;
            if (!t.title.isEmpty()) p.add(t);
        }
        p.totalCount = Math.max(p.tracks.size(), Json.asInt(entity, "totalCount", 0));
        return p;
    }

    public static PlaylistPage parsePlaylistPage(String json) throws IOException {
        Map<String, Object> playlist;
        try {
            playlist = Json.asMap(Json.asMap(Json.asMap(Json.parse(json)), "data"), "playlistV2");
        } catch (IllegalArgumentException e) {
            throw new IOException("Resposta de playlist inválida", e);
        }
        Map<String, Object> content = Json.asMap(playlist, "content");
        Map<String, Object> paging = Json.asMap(content, "pagingInfo");
        PlaylistPage page = new PlaylistPage();
        page.totalCount = Json.asInt(content, "totalCount", -1);
        if (page.totalCount < 0 || !(content.get("items") instanceof List) || !paging.containsKey("nextOffset")) {
            throw new IOException("Paginação de playlist indisponível");
        }
        page.nextOffset = paging.get("nextOffset") == null ? -1 : Json.asInt(paging, "nextOffset", 0);
        page.name = Json.asString(playlist, "name", "");
        page.description = Json.asString(playlist, "description", "");
        page.owner = Json.asString(Json.asMap(Json.asMap(playlist, "ownerV2"), "data"), "name", "");
        List<?> images = Json.asList(Json.asMap(playlist, "images"), "items");
        if (!images.isEmpty()) page.coverUrl = firstSource(Json.asMap(images.get(0)));
        List<?> rows = Json.asList(content, "items");
        page.rowCount = rows.size();
        for (Object item : rows) {
            Map<String, Object> data = Json.asMap(Json.asMap(Json.asMap(item), "itemV3"), "data");
            String uri = Json.asString(data, "uri", "");
            if (!uri.matches("spotify:track:[A-Za-z0-9]+")) continue;
            Map<String, Object> identity = Json.asMap(data, "identityTrait");
            String title = Json.asString(identity, "name", "");
            if (title.isEmpty()) continue;
            TrackMeta track = TrackMeta.of(title, artists(Json.asMap(identity, "contributors").get("items")),
                    "Spotify", "https://open.spotify.com/track/" + uri.substring("spotify:track:".length()));
            track.album = Json.asString(Json.asMap(Json.asMap(identity, "contentHierarchyParent"), "identityTrait"), "name", "");
            Map<String, Object> duration = Json.asMap(Json.asMap(data, "consumptionExperienceTrait"), "duration");
            track.durationMs = (long) (Math.max(0, Json.asDouble(duration.get("seconds"), 0)) * 1000);
            Map<String, Object> square = Json.asMap(Json.asMap(data, "visualIdentityTrait"), "squareCoverImage");
            track.coverUrl = firstSource(Json.asMap(Json.asMap(square, "image"), "data"));
            page.add(track);
        }
        return page;
    }

    private static String firstSource(Map<String, Object> image) {
        List<?> sources = Json.asList(image, "sources");
        return sources.isEmpty() ? "" : Json.asString(Json.asMap(sources.get(0)), "url", "");
    }

    private static String artists(Object value) {
        List<String> names = new ArrayList<>();
        for (Object o : Json.asList(value)) {
            Map<String, Object> a = Json.asMap(o);
            String n = Json.asString(a.get("name"), "");
            if (!n.isEmpty()) names.add(n);
        }
        return join(names, ", ");
    }

    private static String coverFrom(Map<String, Object> entity) {
        Map<String, Object> visual = Json.asMap(entity.get("visualIdentity"));
        List<?> images = Json.asList(visual.get("image"));
        if (!images.isEmpty()) {
            String u = Json.asString(Json.asMap(images.get(0)).get("url"), "");
            if (!u.isEmpty()) return u;
        }
        Map<String, Object> coverArt = Json.asMap(entity.get("coverArt"));
        List<?> sources = Json.asList(coverArt.get("sources"));
        if (!sources.isEmpty()) {
            String u = Json.asString(Json.asMap(sources.get(0)).get("url"), "");
            if (!u.isEmpty()) return u;
        }
        return "";
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> entity(String html) {
        if (html == null) return null;
        Matcher m = NEXT_DATA.matcher(html);
        if (!m.find()) return null;
        try {
            Object root = Json.parse(m.group(1));
            Object cur = root;
            for (String key : new String[]{"props", "pageProps", "state", "data", "entity"}) {
                cur = Json.asMap(cur).get(key);
                if (cur == null) break;
            }
            if (cur instanceof Map) return (Map<String, Object>) cur;
            return findEntity(root);
        } catch (Exception e) {
            return null;
        }
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> findEntity(Object node) {
        if (node instanceof Map) {
            Map<String, Object> m = (Map<String, Object>) node;
            if (m.containsKey("trackList") && (m.containsKey("name") || m.containsKey("title"))) return m;
            for (Object v : m.values()) {
                Map<String, Object> f = findEntity(v);
                if (f != null) return f;
            }
        } else if (node instanceof List) {
            for (Object v : (List<?>) node) {
                Map<String, Object> f = findEntity(v);
                if (f != null) return f;
            }
        }
        return null;
    }

    private static String join(List<String> items, String sep) {
        StringBuilder b = new StringBuilder();
        for (String s : items) {
            if (b.length() > 0) b.append(sep);
            b.append(s);
        }
        return b.toString();
    }
}
