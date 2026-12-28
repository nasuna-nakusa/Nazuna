package br.vitor.nasuna.fila;

import java.util.LinkedHashMap;
import java.util.Map;

/** Metadados de uma faixa, compartilhados entre resolução, fila e biblioteca. */
public final class TrackMeta {
    public String title = "";
    public String artist = "";
    public String album = "";
    public String year = "";
    public int trackNo;
    public String isrc = "";
    public long durationMs;
    public String coverUrl = "";
    public String source = "";
    public String pageUrl = "";
    public String fileName = "";

    public TrackMeta() {}

    public static TrackMeta of(String title, String artist, String source, String pageUrl) {
        TrackMeta m = new TrackMeta();
        m.title = title == null ? "" : title;
        m.artist = artist == null ? "" : artist;
        m.source = source == null ? "" : source;
        m.pageUrl = pageUrl == null ? "" : pageUrl;
        return m;
    }

    public String displayTitle() {
        if (!title.equals("") && !artist.equals("")) return artist + " - " + title;
        if (!title.equals("")) return title;
        if (!artist.equals("")) return artist;
        return "Faixa";
    }

    public Map<String, Object> toMap() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("title", title);
        m.put("artist", artist);
        m.put("album", album);
        m.put("year", year);
        m.put("trackNo", trackNo);
        m.put("isrc", isrc);
        m.put("durationMs", durationMs);
        m.put("coverUrl", coverUrl);
        m.put("source", source);
        m.put("pageUrl", pageUrl);
        m.put("fileName", fileName);
        return m;
    }

    public static TrackMeta fromMap(Map<String, Object> m) {
        TrackMeta t = new TrackMeta();
        if (m == null) return t;
        t.title = Json.asString(m, "title", "");
        t.artist = Json.asString(m, "artist", "");
        t.album = Json.asString(m, "album", "");
        t.year = Json.asString(m, "year", "");
        t.trackNo = Json.asInt(m, "trackNo", 0);
        t.isrc = Json.asString(m, "isrc", "");
        t.durationMs = Json.asLong(m, "durationMs", 0);
        t.coverUrl = Json.asString(m, "coverUrl", "");
        t.source = Json.asString(m, "source", "");
        t.pageUrl = Json.asString(m, "pageUrl", "");
        t.fileName = Json.asString(m, "fileName", "");
        return t;
    }
}
