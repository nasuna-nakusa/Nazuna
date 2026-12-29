package br.vitor.nasuna.fila;

import java.util.LinkedHashMap;
import java.util.Map;

/** Item persistente da fila/downloads. */
public final class QueueItem {
    public long id;
    public String url = "";
    public String inputUrl = "";
    public String playlist = "";
    public String title = "";
    public String artist = "";
    public String album = "";
    public String year = "";
    public String coverUrl = "";
    public String source = "";
    public String pageUrl = "";
    public String isrc = "";
    public long durationMs;
    public int trackNo;
    public String status = "pending";
    public String error = "";
    public String fileName = "";
    public String savedUri = "";
    public String savedPath = "";
    public String mimeType = "";
    public String extension = "";
    public String requestedFormat = "";
    public String sha256 = "";
    public long bytes;
    public long total;
    public int progress;
    public int attempt;
    public int dest;
    public long addedAt;
    public long updatedAt;

    public Map<String, Object> toMap() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", id);
        m.put("url", url);
        m.put("inputUrl", inputUrl);
        m.put("playlist", playlist);
        m.put("title", title);
        m.put("artist", artist);
        m.put("album", album);
        m.put("year", year);
        m.put("coverUrl", coverUrl);
        m.put("source", source);
        m.put("pageUrl", pageUrl);
        m.put("isrc", isrc);
        m.put("durationMs", durationMs);
        m.put("trackNo", trackNo);
        m.put("status", status);
        m.put("error", error);
        m.put("fileName", fileName);
        m.put("savedUri", savedUri);
        m.put("savedPath", savedPath);
        m.put("mimeType", mimeType);
        m.put("extension", extension);
        m.put("requestedFormat", requestedFormat);
        m.put("sha256", sha256);
        m.put("bytes", bytes);
        m.put("total", total);
        m.put("progress", progress);
        m.put("attempt", attempt);
        m.put("dest", dest);
        m.put("addedAt", addedAt);
        m.put("updatedAt", updatedAt);
        return m;
    }

    public static QueueItem fromMap(Map<String, Object> m) {
        QueueItem q = new QueueItem();
        if (m == null) return q;
        q.id = Json.asLong(m, "id", 0);
        q.url = Json.asString(m, "url", "");
        q.inputUrl = Json.asString(m, "inputUrl", "");
        q.playlist = Json.asString(m, "playlist", "");
        q.title = Json.asString(m, "title", "");
        q.artist = Json.asString(m, "artist", "");
        q.album = Json.asString(m, "album", "");
        q.year = Json.asString(m, "year", "");
        q.coverUrl = Json.asString(m, "coverUrl", "");
        q.source = Json.asString(m, "source", "");
        q.pageUrl = Json.asString(m, "pageUrl", "");
        q.isrc = Json.asString(m, "isrc", "");
        q.durationMs = Json.asLong(m, "durationMs", 0);
        q.trackNo = Json.asInt(m, "trackNo", 0);
        q.status = Json.asString(m, "status", "pending");
        q.error = Json.asString(m, "error", "");
        q.fileName = Json.asString(m, "fileName", "");
        q.savedUri = Json.asString(m, "savedUri", "");
        q.savedPath = Json.asString(m, "savedPath", "");
        q.mimeType = Json.asString(m, "mimeType", "");
        q.extension = Json.asString(m, "extension", "");
        q.requestedFormat = Json.asString(m, "requestedFormat", "");
        q.sha256 = Json.asString(m, "sha256", "");
        q.bytes = Json.asLong(m, "bytes", 0);
        q.total = Json.asLong(m, "total", 0);
        q.progress = Json.asInt(m, "progress", 0);
        q.attempt = Json.asInt(m, "attempt", 0);
        q.dest = Json.asInt(m, "dest", 0);
        q.addedAt = Json.asLong(m, "addedAt", 0);
        q.updatedAt = Json.asLong(m, "updatedAt", 0);
        return q;
    }

    public TrackMeta toMeta() {
        TrackMeta t = TrackMeta.of(title, artist, source, pageUrl);
        t.album = album;
        t.year = year;
        t.trackNo = trackNo;
        t.isrc = isrc;
        t.durationMs = durationMs;
        t.coverUrl = coverUrl;
        t.fileName = fileName;
        return t;
    }

    public boolean isActive() {
        return "pending".equals(status) || "downloading".equals(status) || "queued".equals(status);
    }
}
