package br.vitor.nasuna.fila;

import android.content.Context;
import android.content.SharedPreferences;

import java.io.File;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Persistência local da fila, biblioteca e ajustes em SharedPreferences privadas. */
public final class QueueStore {
    public static final String PREFS = "nasuna4";
    private static final String KEY_QUEUE = "queue";
    private static final String KEY_LIBRARY = "library";
    private static final String KEY_SETTINGS = "settings";
    private static final String KEY_NEXT_ID = "nextId";

    private QueueStore() {}

    private static SharedPreferences prefs(Context c) {
        return c.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    public static synchronized Map<String, Object> settings(Context c) {
        Map<String, Object> s = new LinkedHashMap<>();
        try {
            Map<String, Object> stored = Json.asMap(Json.parse(prefs(c).getString(KEY_SETTINGS, "{}")));
            s.putAll(stored);
        } catch (Exception ignored) {}
        s.put("concurrency", clamp(Json.asInt(s.get("concurrency"), 2), 1, 4));
        s.put("concurrencyMode", ConcurrencyPolicy.mode(s.get("concurrencyMode"), s.get("concurrency").toString()));
        for (String key : new String[]{"wifiOnly", "batterySaver", "reduceMotion", "quiet", "contrast"}) {
            s.put(key, Json.asBoolean(s.get(key), false));
        }
        s.put("dest", clamp(Json.asInt(s.get("dest"), 0), 0, 1));
        s.put("embedTags", Json.asBoolean(s.get("embedTags"), true));
        s.put("paused", Json.asBoolean(s.get("paused"), false));
        return s;
    }

    public static synchronized Map<String, Object> saveSettings(Context c, Map<String, Object> patch) {
        Map<String, Object> s = settings(c);
        if (patch != null) {
            if (patch.containsKey("concurrency")) s.put("concurrency", clamp(Json.asInt(patch.get("concurrency"), 2), 1, 4));
            if (patch.containsKey("concurrencyMode")) {
                s.put("concurrencyMode", ConcurrencyPolicy.mode(patch.get("concurrencyMode"), "auto"));
            }
            for (String key : new String[]{"wifiOnly", "batterySaver", "reduceMotion", "quiet", "contrast"}) {
                if (patch.containsKey(key)) s.put(key, Json.asBoolean(patch.get(key), false));
            }
            if (patch.containsKey("dest")) s.put("dest", clamp(Json.asInt(patch.get("dest"), 0), 0, 1));
            if (patch.containsKey("embedTags")) s.put("embedTags", Json.asBoolean(patch.get("embedTags"), true));
            if (patch.containsKey("paused")) s.put("paused", Json.asBoolean(patch.get("paused"), false));
        }
        prefs(c).edit().putString(KEY_SETTINGS, Json.stringify(s)).commit();
        return s;
    }

    public static synchronized boolean isPaused(Context c) {
        return Json.asBoolean(settings(c).get("paused"), false);
    }

    public static synchronized List<QueueItem> queue(Context c) {
        List<QueueItem> out = new ArrayList<>();
        try {
            for (Object o : Json.asList(Json.parse(prefs(c).getString(KEY_QUEUE, "[]")))) {
                Map<String, Object> m = Json.asMap(o);
                if (!m.isEmpty()) out.add(QueueItem.fromMap(m));
            }
        } catch (Exception ignored) {}
        return out;
    }

    private static void saveQueue(Context c, List<QueueItem> items, boolean sync) {
        SharedPreferences.Editor ed = queueEdit(c, items);
        if (sync) ed.commit(); else ed.apply();
    }

    private static SharedPreferences.Editor queueEdit(Context c, List<QueueItem> items) {
        List<Object> maps = new ArrayList<>();
        for (QueueItem q : items) maps.add(q.toMap());
        return prefs(c).edit().putString(KEY_QUEUE, Json.stringify(maps));
    }

    public static synchronized List<QueueItem> library(Context c) {
        List<QueueItem> out = new ArrayList<>();
        try {
            for (Object o : Json.asList(Json.parse(prefs(c).getString(KEY_LIBRARY, "[]")))) {
                Map<String, Object> m = Json.asMap(o);
                if (!m.isEmpty()) out.add(QueueItem.fromMap(m));
            }
        } catch (Exception ignored) {}
        return out;
    }

    private static void saveLibrary(Context c, List<QueueItem> items) {
        List<Object> maps = new ArrayList<>();
        for (QueueItem q : items) maps.add(q.toMap());
        prefs(c).edit().putString(KEY_LIBRARY, Json.stringify(maps)).commit();
    }

    public static final class AddResult extends LinkedHashMap<String, Object> {}

    public static synchronized AddResult addTracks(Context c, List<?> rawTracks, int dest, String inputUrl, String playlist) {
        AddResult result = new AddResult();
        List<QueueItem> items = queue(c);
        List<QueueItem> lib = library(c);
        java.util.Set<String> knownUrls = new java.util.HashSet<>();
        java.util.Set<String> knownPages = new java.util.HashSet<>();
        for (QueueItem q : items) {
            addIdentity(q, knownUrls, knownPages);
        }
        for (QueueItem q : lib) addIdentity(q, knownUrls, knownPages);
        int added = 0, skipped = 0, duplicates = 0;
        List<Object> ids = new ArrayList<>();
        long nextId = prefs(c).getLong(KEY_NEXT_ID, 1L);
        long now = System.currentTimeMillis();
        if (rawTracks != null) {
            for (Object o : rawTracks) {
                Map<String, Object> t = Json.asMap(o);
                String url = Json.asString(t, "url", "").trim();
                String status = Json.asString(t, "status", "ready");
                String format = Json.asString(t, "requestedFormat", "");
                boolean media = AuthorizedVideoLink.allowed(url, format, Json.asBoolean(t.get("authorized"), false));
                if (!"ready".equals(status) || (!media && (!format.isEmpty() || !isDownloadableUrl(url)))) {
                    skipped++;
                    continue;
                }
                if (media) url = AuthorizedVideoLink.canonical(url);
                String pageUrl = Json.asString(t, "pageUrl", "");
                String title = Json.asString(t, "title", "");
                String artist = Json.asString(t, "artist", "");
                String pageKey = identityPage(pageUrl, title, artist);
                if (knownUrls.contains(media ? AuthorizedVideoLink.identity(url, format) : LinkResolver.canonical(url).toLowerCase(java.util.Locale.ROOT))
                        || (!pageKey.isEmpty() && knownPages.contains(pageKey))) {
                    skipped++;
                    duplicates++;
                    continue;
                }
                QueueItem q = new QueueItem();
                q.id = nextId++;
                q.url = url;
                q.requestedFormat = media ? format : "";
                q.inputUrl = inputUrl == null ? pageUrl : inputUrl;
                q.playlist = playlist;
                q.title = title;
                q.artist = artist;
                q.album = Json.asString(t, "album", "");
                q.year = Json.asString(t, "year", "");
                q.coverUrl = Json.asString(t, "coverUrl", "");
                q.source = Json.asString(t, "source", "");
                q.pageUrl = pageUrl;
                q.isrc = Json.asString(t, "isrc", "");
                q.durationMs = Json.asLong(t, "durationMs", 0);
                q.trackNo = Json.asInt(t, "trackNo", 0);
                q.status = "pending";
                q.dest = (VideoIdentifiers.isMp4Url(url) || "mp4".equals(q.requestedFormat)) ? 1 : clamp(dest, 0, 1);
                q.fileName = FileNames.sanitize(displayName(q), "audio");
                q.addedAt = now;
                q.updatedAt = now;
                items.add(q);
                addIdentity(q, knownUrls, knownPages);
                ids.add(q.id);
                added++;
            }
        }
        if (added > 0) {
            queueEdit(c, items).putLong(KEY_NEXT_ID, nextId)
                    .putInt("duplicates", duplicateCount(c) + duplicates).commit();
        }
        if (added == 0 && duplicates > 0) {
            prefs(c).edit().putInt("duplicates", duplicateCount(c) + duplicates).commit();
        }
        result.put("duplicates", duplicates);
        result.put("added", added);
        result.put("skipped", skipped);
        result.put("ids", ids);
        result.put("message", added == 0
                ? (skipped > 0 ? "Nada adicionado: itens duplicados, já baixados ou sem candidato confiável." : "Nenhuma faixa selecionada.")
                : added + (added == 1 ? " faixa adicionada à fila." : " faixas adicionadas à fila.")
                    + (skipped > 0 ? " " + skipped + " ignorada(s) por duplicidade ou falta de correspondência." : ""));
        return result;
    }

    static synchronized int duplicateCount(Context context) {
        return prefs(context).getInt("duplicates", 0);
    }

    /** Aceita links diretos de áudio e arquivos /download/ de áudio do Internet Archive. */
    public static boolean isDownloadableUrl(String url) {
        LinkResolver.Kind kind = LinkResolver.classify(url);
        if (kind == LinkResolver.Kind.DIRECT_AUDIO || kind == LinkResolver.Kind.DIRECT_VIDEO) return true;
        if (kind == LinkResolver.Kind.INTERNET_ARCHIVE) {
            try {
                String path = new java.net.URI(url).getPath();
                return path != null && path.contains("/download/") && (AudioIdentifiers.isAudioExtension(FileNames.extension(path)) || VideoIdentifiers.isMp4Url(url));
            } catch (Exception ignored) {}
        }
        return false;
    }

    private static void addIdentity(QueueItem q, java.util.Set<String> urls, java.util.Set<String> pages) {
        if (q.url != null && !q.url.isEmpty()) urls.add(q.requestedFormat.isEmpty() ? LinkResolver.canonical(q.url).toLowerCase(java.util.Locale.ROOT) : AuthorizedVideoLink.identity(q.url, q.requestedFormat));
        String p = identityPage(q.pageUrl, q.title, q.artist);
        if (!p.isEmpty()) pages.add(p);
    }

    private static String identityPage(String pageUrl, String title, String artist) {
        if (pageUrl == null || pageUrl.isEmpty()) return "";
        // Só usa pageUrl+faixa quando é página de faixa individual (evita bloquear playlist inteira).
        if (!pageUrl.contains("/track/")) return "";
        return LinkResolver.canonical(pageUrl).toLowerCase(java.util.Locale.ROOT) + "|"
                + (title == null ? "" : title.trim().toLowerCase(java.util.Locale.ROOT)) + "|"
                + (artist == null ? "" : artist.trim().toLowerCase(java.util.Locale.ROOT));
    }

    public static String displayName(QueueItem q) {
        if (q.title != null && !q.title.trim().isEmpty()) {
            if (q.artist != null && !q.artist.trim().isEmpty()) return q.artist.trim() + " - " + q.title.trim();
            return q.title.trim();
        }
        return FileNames.fromUrl(q.url, "audio");
    }

    public static synchronized QueueItem find(Context c, long id) {
        for (QueueItem q : queue(c)) if (q.id == id) return q;
        return null;
    }

    public static synchronized boolean saveItem(Context c, QueueItem item, boolean sync) {
        List<QueueItem> items = queue(c);
        boolean found = false;
        for (int i = 0; i < items.size(); i++) {
            if (items.get(i).id == item.id) {
                items.set(i, item);
                found = true;
                break;
            }
        }
        if (!found) return false;
        saveQueue(c, items, sync);
        return true;
    }

    public static synchronized boolean updateProgress(Context c, long id, long bytes, long total) {
        List<QueueItem> items = queue(c);
        for (QueueItem q : items) {
            if (q.id == id) {
                if ("cancelled".equals(q.status)) return false;
                q.bytes = bytes;
                q.total = total;
                q.progress = total > 0 ? (int) Math.min(100L, Math.max(0L, bytes * 100L / total)) : 0;
                q.updatedAt = System.currentTimeMillis();
                saveQueue(c, items, false);
                return true;
            }
        }
        return false;
    }

    public static synchronized boolean markDownloading(Context c, long id) {
        List<QueueItem> items = queue(c);
        for (QueueItem q : items) {
            if (q.id == id) {
                if ("cancelled".equals(q.status)) return false;
                q.status = "downloading";
                q.attempt++;
                q.error = "";
                q.updatedAt = System.currentTimeMillis();
                saveQueue(c, items, true);
                return true;
            }
        }
        return false;
    }

    public static synchronized boolean markDone(Context c, QueueItem done) {
        List<QueueItem> items = queue(c);
        boolean found = false;
        for (int i = 0; i < items.size(); i++) {
            if (items.get(i).id == done.id) {
                if ("cancelled".equals(items.get(i).status)) return false;
                done.status = "done";
                done.progress = 100;
                done.error = "";
                done.updatedAt = System.currentTimeMillis();
                items.set(i, done);
                found = true;
                break;
            }
        }
        if (!found) return false;
        saveQueue(c, items, true);
        List<QueueItem> lib = library(c);
        boolean exists = false;
        for (QueueItem q : lib) {
            if ((!done.savedUri.isEmpty() && done.savedUri.equals(q.savedUri))
                    || (!done.url.isEmpty() && LinkResolver.canonical(done.url).equalsIgnoreCase(LinkResolver.canonical(q.url)))) {
                exists = true;
                break;
            }
        }
        if (!exists) {
            QueueItem entry = done;
            lib.add(0, entry);
            saveLibrary(c, lib);
        }
        return true;
    }

    public static synchronized boolean markFailedOrCancelled(Context c, long id, String status, String error) {
        List<QueueItem> items = queue(c);
        for (QueueItem q : items) {
            if (q.id == id) {
                if ("cancelled".equals(q.status)) status = "cancelled";
                q.status = status;
                q.error = error == null ? "" : error;
                q.updatedAt = System.currentTimeMillis();
                saveQueue(c, items, true);
                return true;
            }
        }
        return false;
    }

    /** Devolve à fila um item interrompido pelo sistema/serviço, preservando o .part para retomada. */
    public static synchronized boolean markPending(Context c, long id, String note) {
        List<QueueItem> items = queue(c);
        for (QueueItem q : items) {
            if (q.id == id) {
                if ("cancelled".equals(q.status) || "done".equals(q.status)) return false;
                if ("downloading".equals(q.status) || "queued".equals(q.status)) {
                    q.status = "pending";
                    q.error = note == null ? "" : note;
                    q.updatedAt = System.currentTimeMillis();
                    saveQueue(c, items, true);
                    return true;
                }
                return false;
            }
        }
        return false;
    }

    public static synchronized int resetInterrupted(Context c) {
        List<QueueItem> items = queue(c);
        int n = 0;
        for (QueueItem q : items) {
            if ("downloading".equals(q.status) || "queued".equals(q.status)) {
                q.status = "pending";
                q.error = "";
                q.updatedAt = System.currentTimeMillis();
                n++;
            }
        }
        if (n > 0) saveQueue(c, items, true);
        return n;
    }

    public static synchronized boolean requestCancel(Context c, long id) {
        List<QueueItem> items = queue(c);
        for (QueueItem q : items) {
            if (q.id == id) {
                if ("done".equals(q.status) || "failed".equals(q.status) || "needs_review".equals(q.status)) return false;
                boolean wasActive = q.isActive();
                q.status = "cancelled";
                if (wasActive) q.error = "Cancelado pelo usuário";
                q.updatedAt = System.currentTimeMillis();
                saveQueue(c, items, true);
                return true;
            }
        }
        return false;
    }

    public static synchronized boolean isCancelRequested(Context c, long id) {
        QueueItem q = find(c, id);
        if (q == null) return true;
        return "cancelled".equals(q.status);
    }

    public static synchronized int cancelAll(Context c) {
        List<QueueItem> items = queue(c);
        int n = 0;
        for (QueueItem q : items) {
            if ("pending".equals(q.status) || "downloading".equals(q.status) || "queued".equals(q.status)) {
                q.status = "cancelled";
                q.error = "Cancelado pelo usuário";
                q.updatedAt = System.currentTimeMillis();
                n++;
            }
        }
        if (n > 0) saveQueue(c, items, true);
        return n;
    }

    public static synchronized int retry(Context c, long id) {
        List<QueueItem> items = queue(c);
        int n = 0;
        for (QueueItem q : items) {
            if ((id <= 0 && "failed".equals(q.status))
                    || (id > 0 && q.id == id && ("failed".equals(q.status) || "cancelled".equals(q.status)))) {
                q.status = "pending";
                q.error = "";
                q.attempt = 0;
                q.updatedAt = System.currentTimeMillis();
                n++;
            }
        }
        if (n > 0) saveQueue(c, items, true);
        return n;
    }

    public static synchronized int clearFinished(Context c) {
        List<QueueItem> items = queue(c);
        List<QueueItem> kept = new ArrayList<>();
        int n = 0;
        for (QueueItem q : items) {
            if (!q.isActive() && !"downloading".equals(q.status) && !"needs_review".equals(q.status)) {
                deletePart(c, q.id);
                n++;
            } else kept.add(q);
        }
        if (n > 0) saveQueue(c, kept, true);
        return n;
    }

    public static synchronized boolean remove(Context c, long id) {
        List<QueueItem> items = queue(c);
        boolean removed = false;
        for (int i = 0; i < items.size(); i++) {
            if (items.get(i).id == id) {
                items.remove(i);
                removed = true;
                break;
            }
        }
        if (removed) {
            saveQueue(c, items, true);
            deletePart(c, id);
        }
        return removed;
    }

    public static synchronized boolean removeLibrary(Context c, String uri) {
        List<QueueItem> lib = library(c);
        for (int i = 0; i < lib.size(); i++) {
            if (uri != null && uri.equals(lib.get(i).savedUri)) {
                lib.remove(i);
                saveLibrary(c, lib);
                return true;
            }
        }
        return false;
    }

    public static File partFile(Context c, long id) {
        File dir = new File(c.getFilesDir(), "downloads");
        if (!dir.exists()) {
            //noinspection ResultOfMethodCallIgnored
            dir.mkdirs();
        }
        return new File(dir, "track-" + id + ".part");
    }

    public static void deletePart(Context c, long id) {
        File f = partFile(c, id);
        if (f.exists()) {
            //noinspection ResultOfMethodCallIgnored
            f.delete();
        }
        File tagTmp = new File(f.getParentFile(), f.getName() + ".tagtmp");
        if (tagTmp.exists()) {
            //noinspection ResultOfMethodCallIgnored
            tagTmp.delete();
        }
    }

    private static int clamp(int v, int min, int max) {
        return Math.max(min, Math.min(max, v));
    }
}
