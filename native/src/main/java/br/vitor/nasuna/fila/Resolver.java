package br.vitor.nasuna.fila;

import java.io.IOException;
import java.net.URI;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

/**
 * Resolve links em metadados e faixas baixáveis. Reconhecer uma plataforma não
 * implica extrair streams dela. O YouTube autorizado possui um provedor separado;
 */
public final class Resolver {
    public static final int MAX_ARCHIVE_ITEMS = 3;
    public static final int MAX_ARCHIVE_CANDIDATES = 24;
    private static final String UNSUPPORTED_YOUTUBE =
            "O YouTube/YouTube Music é reconhecido, mas esta build não extrai streams dessa plataforma. Use um link direto autorizado (HTTPS), M3U, Internet Archive ou Spotify.";
    private static final String UNSUPPORTED_SOUNDCLOUD =
            "O SoundCloud é reconhecido, mas esta build não extrai streams dessa plataforma. Use um link direto de áudio (HTTPS), M3U, Internet Archive ou Spotify.";
    private static final String UNSUPPORTED_BANDCAMP =
            "O Bandcamp é reconhecido, mas a extração de streams não está disponível nesta build. Use um link direto de áudio (HTTPS), M3U, Internet Archive ou Spotify.";
    private static final String UNSUPPORTED_JAMENDO =
            "O Jamendo é reconhecido, mas a extração de streams não está disponível nesta build. Use um link direto de áudio (HTTPS), M3U, Internet Archive ou Spotify.";

    private Resolver() {}

    /** Resolução local sem rede, usada nos testes e para listas M3U coladas. */
    public static Map<String, Object> resolveSync(String input) {
        String text = input == null ? "" : input.trim();
        Map<String, Object> out = baseResult();
        if (text.isEmpty()) {
            out.put("status", "error");
            out.put("message", "Cole um link para começar.");
            return out;
        }
        if (M3uParser.looksLikeM3u(text)) {
            List<M3uParser.Entry> entries = M3uParser.parse(text, null);
            List<Object> tracks = new ArrayList<>();
            for (M3uParser.Entry e : entries) tracks.add(trackMap(entryMeta(e), e.url, "Lista M3U"));
            out.put("kind", "list");
            out.put("status", tracks.isEmpty() ? "error" : "done");
            out.put("source", "Lista M3U");
            out.put("tracks", tracks);
            out.put("message", tracks.isEmpty() ? "A lista não contém links HTTPS de mídia."
                    : tracks.size() + (tracks.size() == 1 ? " faixa encontrada." : " faixas encontradas."));
            return out;
        }
        if (text.contains("\n") || text.contains("\r")) {
            List<Object> tracks = new ArrayList<>();
            int ignored = 0;
            for (String line : text.split("\\r?\\n")) {
                String l = line.trim();
                if (l.isEmpty() || l.startsWith("#")) continue;
                LinkResolver.Kind k = LinkResolver.classify(l);
                if (k == LinkResolver.Kind.DIRECT_AUDIO || k == LinkResolver.Kind.DIRECT_VIDEO) {
                    tracks.add(trackMap(directMeta(l), l, "Link direto"));
                } else ignored++;
            }
            if (!tracks.isEmpty()) {
                out.put("kind", "list");
                out.put("status", "done");
                out.put("source", "Links diretos");
                out.put("tracks", tracks);
                out.put("message", tracks.size() + (tracks.size() == 1 ? " link direto válido" : " links diretos válidos")
                        + (ignored > 0 ? " · " + ignored + " linha(s) ignorada(s)" : "") + ".");
                return out;
            }
        }
        String url = text.split("\\r?\\n")[0].trim();
        LinkResolver.Kind kind = LinkResolver.classify(url);
        if (kind == LinkResolver.Kind.YOUTUBE && AuthorizedVideoLink.canonical(url) != null) return authorizedVideo(url);
        if (kind == LinkResolver.Kind.DIRECT_AUDIO || kind == LinkResolver.Kind.DIRECT_VIDEO) {
            out.put("kind", "direct");
            out.put("status", "done");
            out.put("source", "Link direto");
            TrackMeta meta = directMeta(url);
            setHeader(out, meta);
            out.put("tracks", listOf(trackMap(meta, url, "Link direto")));
            out.put("message", (kind == LinkResolver.Kind.DIRECT_VIDEO ? "Link direto de vídeo reconhecido (" : "Link direto de áudio reconhecido (") + FileNames.extension(url).toUpperCase(java.util.Locale.ROOT) + ").");
            return out;
        }
        if (M3uParser.looksLikeM3u(text) || kind == LinkResolver.Kind.M3U) {
            out.put("kind", "list");
            out.put("status", "error");
            out.put("message", "Use a análise online para carregar a lista M3U.");
            return out;
        }
        if (kind == LinkResolver.Kind.SPOTIFY_TRACK || kind == LinkResolver.Kind.SPOTIFY_ALBUM
                || kind == LinkResolver.Kind.SPOTIFY_PLAYLIST) {
            out.put("kind", kind.name().toLowerCase(java.util.Locale.ROOT));
            out.put("status", "error");
            out.put("message", "Use a análise online para consultar os metadados públicos do Spotify.");
            return out;
        }
        if (kind == LinkResolver.Kind.INTERNET_ARCHIVE) {
            out.put("kind", "archive");
            out.put("status", "error");
            out.put("message", "Use a análise online para consultar o Internet Archive.");
            return out;
        }
        out.put("status", "error");
        out.put("kind", "unsupported");
        out.put("message", unsupportedMessage(kind));
        return out;
    }

    /** Resolução completa com rede (somente HTTPS). */
    public static Map<String, Object> resolve(String input) {
        String text = input == null ? "" : input.trim();
        if (text.isEmpty() || M3uParser.looksLikeM3u(text)) return resolveSync(text);
        if (text.contains("\n") || text.contains("\r")) return resolveSync(text);
        Map<String, Object> out;
        try {
            out = resolveSingle(text);
        } catch (Exception e) {
            out = baseResult();
            LinkResolver.Kind kind = LinkResolver.classify(text);
            out.put("kind", kind == LinkResolver.Kind.UNSUPPORTED ? "unsupported" : kind.name().toLowerCase(java.util.Locale.ROOT));
            out.put("status", "error");
            out.put("message", friendlyError(e));
        }
        return out;
    }

    private static Map<String, Object> resolveSingle(String url) throws IOException {
        LinkResolver.Kind kind = LinkResolver.classify(url);
        switch (kind) {
            case DIRECT_AUDIO:
            case DIRECT_VIDEO: return resolveSync(url);
            case M3U: return resolveM3uUrl(url);
            case SPOTIFY_TRACK:
            case SPOTIFY_ALBUM:
            case SPOTIFY_PLAYLIST: return resolveSpotify(url, kind);
            case INTERNET_ARCHIVE: return resolveArchive(url);
            case YOUTUBE:
                return resolveSync(url);
            case YOUTUBE_MUSIC:
            case SOUNDCLOUD:
            case BANDCAMP:
            case JAMENDO: {
                Map<String, Object> out = baseResult();
                out.put("kind", "unsupported");
                out.put("platform", kind.name().toLowerCase(java.util.Locale.ROOT));
                out.put("status", "error");
                out.put("message", unsupportedMessage(kind));
                return out;
            }
            default: {
                Map<String, Object> out = baseResult();
                out.put("kind", "unsupported");
                out.put("status", "error");
                out.put("message", unsupportedMessage(kind));
                return out;
            }
        }
    }

    private static Map<String, Object> authorizedVideo(String url) {
        String canonical = AuthorizedVideoLink.canonical(url);
        String id = canonical.substring(canonical.length()-11);
        Map<String,Object> out = baseResult();
        out.put("kind","youtube_authorized");
        out.put("source","YouTube");
        out.put("title","Vídeo do YouTube");
        out.put("pageUrl",canonical);
        out.put("message","Escolha MP4 ou MP3 para conteúdo que você possui ou tem autorização para baixar.");
        out.put("status","done");
        List<Object> tracks=new ArrayList<>();
        for(String ext:new String[]{"mp4","mp3"}) {
            TrackMeta meta=TrackMeta.of("YouTube "+id+" ("+ext.toUpperCase(java.util.Locale.ROOT)+")","","YouTube","");
            Map<String,Object> track=trackMap(meta,canonical,"YouTube autorizado");
            track.put("pageUrl",canonical);
            track.put("requestedFormat",ext);
            tracks.add(track);
        }
        out.put("tracks",tracks);
        return out;
    }

    private static Map<String, Object> resolveM3uUrl(String url) throws IOException {
        Http.Response res = Http.get(url, 1024 * 1024, false);
        String text = res.text();
        if (!M3uParser.looksLikeM3u(text)) {
            // Alguns servidores servem uma lista simples de URLs de áudio.
            boolean any = false;
            for (String line : text.split("\\r?\\n")) if (LinkResolver.classify(line.trim()) == LinkResolver.Kind.DIRECT_AUDIO || LinkResolver.classify(line.trim()) == LinkResolver.Kind.DIRECT_VIDEO) { any = true; break; }
            if (!any) throw new IOException("A URL não retornou uma lista M3U válida");
        }
        List<M3uParser.Entry> entries = M3uParser.parse(text, res.finalUrl);
        Map<String, Object> out = baseResult();
        List<Object> tracks = new ArrayList<>();
        for (M3uParser.Entry e : entries) tracks.add(trackMap(entryMeta(e), e.url, "Lista M3U"));
        out.put("kind", "list");
        out.put("source", "Lista M3U");
        out.put("pageUrl", url);
        out.put("tracks", tracks);
        out.put("status", tracks.isEmpty() ? "error" : "done");
        out.put("message", tracks.isEmpty() ? "A lista não contém links HTTPS de áudio."
                : tracks.size() + (tracks.size() == 1 ? " faixa encontrada na lista." : " faixas encontradas na lista."));
        return out;
    }

    private static Map<String, Object> resolveSpotify(String url, LinkResolver.Kind kind) throws IOException {
        String id = LinkResolver.spotifyId(url);
        if (id == null) throw new IOException("ID do Spotify inválido");
        String type = kind == LinkResolver.Kind.SPOTIFY_TRACK ? "track"
                : kind == LinkResolver.Kind.SPOTIFY_ALBUM ? "album" : "playlist";
        String embed = SpotifyMetadata.embedUrl(type, id);
        String html = kind == LinkResolver.Kind.SPOTIFY_PLAYLIST ? "" : Http.getTextWithHeaders(embed,
                Http.headers("Accept", "text/html,application/xhtml+xml"), 2 * 1024 * 1024);
        String pageUrl = "https://open.spotify.com/" + type + "/" + id;
        Map<String, Object> out = baseResult();
        if (kind == LinkResolver.Kind.SPOTIFY_TRACK) {
            TrackMeta meta = SpotifyMetadata.parseTrack(html, pageUrl);
            if (meta.title.trim().isEmpty()) throw new IOException("Metadados públicos da faixa não encontrados no Spotify");
            Map<String, Object> matched = matchToArchive(meta);
            out.put("kind", "spotify_track");
            out.put("source", "Spotify");
            setHeader(out, meta);
            List<Object> tracks = new ArrayList<>();
            tracks.add(matched);
            out.put("tracks", tracks);
            boolean ready = "ready".equals(matched.get("status"));
            out.put("status", ready ? "done" : "needs_review");
            out.put("message", ready ? "Faixa encontrada no Spotify e correspondência confiável no Internet Archive."
                    : "Metadados do Spotify carregados. " + Json.asString(matched, "matchReason", "Confirme um candidato manualmente."));
            return out;
        }
        boolean paged = kind == LinkResolver.Kind.SPOTIFY_PLAYLIST;
        SpotifyMetadata.Playlist playlist = paged ? new SpotifyPlaylistFetcher().fetch(id)
                : SpotifyMetadata.parsePlaylist(html, pageUrl);
        if (playlist.tracks.isEmpty()) throw new IOException("Nenhuma faixa pública encontrada no Spotify");
        List<TrackMeta> metas = new ArrayList<>();
        for (int i = 0; i < playlist.tracks.size(); i++) {
            TrackMeta t = playlist.tracks.get(i);
            if (t.album.isEmpty()) t.album = playlist.name;
            t.trackNo = i + 1;
            metas.add(t);
        }
        List<Map<String, Object>> matched = new ArrayList<>();
        if (paged) {
            for (TrackMeta track : metas) {
                Map<String, Object> row = baseTrackMap(track);
                row.put("status", "matching");
                matched.add(row);
            }
        } else {
            matched = matchAll(metas);
        }
        List<Object> tracks = new ArrayList<>(matched);
        int ready = 0;
        for (Map<String, Object> m : matched) if ("ready".equals(m.get("status"))) ready++;
        out.put("kind", kind == LinkResolver.Kind.SPOTIFY_ALBUM ? "spotify_album" : "spotify_playlist");
        out.put("source", "Spotify");
        out.put("title", playlist.name);
        out.put("subtitle", (kind == LinkResolver.Kind.SPOTIFY_ALBUM ? "Álbum" : "Playlist") + " · " + metas.size() + " faixas");
        out.put("coverUrl", playlist.coverUrl.isEmpty() ? metas.get(0).coverUrl : playlist.coverUrl);
        out.put("owner", playlist.owner);
        out.put("totalCount", playlist.totalCount);
        out.put("totalDurationMs", playlist.totalDurationMs);
        out.put("truncated", playlist.truncated);
        out.put("pageUrl", pageUrl);
        out.put("tracks", tracks);
        out.put("status", ready > 0 ? "done" : "needs_review");
        out.put("message", paged ? playlist.note : "Metadados carregados: " + ready + " de " + metas.size()
                + " faixas com correspondência confiável no Internet Archive. Selecione as faixas ou candidatos antes de baixar."
                );
        return out;
    }

    static List<Map<String, Object>> matchPlaylistBatch(List<?> rows) {
        List<TrackMeta> tracks = new ArrayList<>();
        for (Object row : rows.subList(0, Math.min(12, rows.size()))) {
            tracks.add(TrackMeta.fromMap(Json.asMap(row)));
        }
        return matchAll(tracks);
    }

    private static List<Map<String, Object>> matchAll(List<TrackMeta> metas) {
        List<Map<String, Object>> results = new ArrayList<>();
        if (metas.isEmpty()) return results;
        int n = Math.min(4, metas.size());
        ExecutorService pool = Executors.newFixedThreadPool(n);
        try {
            List<Future<Map<String, Object>>> futures = new ArrayList<>();
            for (final TrackMeta meta : metas) {
                futures.add(pool.submit(() -> matchToArchive(meta)));
            }
            for (Future<Map<String, Object>> f : futures) {
                try {
                    results.add(f.get());
                } catch (Exception e) {
                    Map<String, Object> err = baseTrackMap(metas.get(results.size()));
                    err.put("status", "needs_review");
                    err.put("matchReason", "Falha ao consultar candidatos: " + friendlyError(e));
                    results.add(err);
                }
            }
        } finally {
            pool.shutdownNow();
            try { pool.awaitTermination(2, TimeUnit.SECONDS); } catch (InterruptedException ignored) { Thread.currentThread().interrupt(); }
        }
        return results;
    }

    private static Map<String, Object> matchToArchive(TrackMeta target) {
        Map<String, Object> track = baseTrackMap(target);
        List<AudioSourceResolver.Candidate> candidates = new ArrayList<>();
        String note = "";
        try {
            String searchJson = Http.getText(ArchiveSource.searchUrl(target.title, target.artist), 512 * 1024);
            List<ArchiveSource.Item> items = ArchiveSource.parseSearch(searchJson);
            for (int i = 0; i < items.size() && i < MAX_ARCHIVE_ITEMS; i++) {
                ArchiveSource.Item item = items.get(i);
                try {
                    String metaJson = Http.getText(ArchiveSource.metadataUrl(item.identifier), 2 * 1024 * 1024);
                    if (!ArchiveSource.hasOpenLicense(metaJson)) continue;
                    List<AudioSourceResolver.Candidate> files = ArchiveSource.parseFiles(metaJson, item.identifier);
                    for (AudioSourceResolver.Candidate c : files) {
                        c.coverUrl = target.coverUrl;
                        candidates.add(c);
                        if (candidates.size() >= MAX_ARCHIVE_CANDIDATES) break;
                    }
                } catch (Exception ignored) {}
                if (candidates.size() >= MAX_ARCHIVE_CANDIDATES) break;
            }
        } catch (Exception e) {
            note = "Falha na busca do Internet Archive: " + friendlyError(e);
        }
        AudioSourceResolver.MatchResult match = AudioSourceResolver.resolve(target, candidates);
        track.put("matchReason", note.isEmpty() ? match.reason : note);
        track.put("ambiguous", match.ambiguous);
        track.put("confidence", match.confidence);
        if (match.best != null && match.confident) {
            track.put("status", "ready");
            track.put("url", match.best.url);
            track.put("provider", match.best.source);
            track.put("pageUrl", target.pageUrl);
            track.put("source", target.source);
            track.put("candidateExplanation", match.best.explanation);
        } else {
            track.put("status", "needs_review");
            track.put("url", "");
        }
        List<Object> cands = new ArrayList<>();
        int limit = 0;
        for (AudioSourceResolver.Candidate c : match.ranked) {
            if (limit++ >= 5) break;
            Map<String, Object> cm = new LinkedHashMap<>();
            cm.put("url", c.url);
            cm.put("title", c.title);
            cm.put("artist", c.artist);
            cm.put("album", c.album);
            cm.put("year", c.year);
            cm.put("durationMs", c.durationMs);
            cm.put("source", c.source);
            cm.put("pageUrl", c.pageUrl);
            cm.put("confidence", c.confidence);
            cm.put("versionTag", c.versionTag);
            cm.put("explanation", c.explanation);
            cands.add(cm);
        }
        track.put("candidates", cands);
        return track;
    }

    private static Map<String, Object> resolveArchive(String url) throws IOException {
        Map<String, Object> out = baseResult();
        URI u;
        try { u = new URI(url); } catch (java.net.URISyntaxException e) { throw new IOException("URL inválida"); }
        String path = u.getPath() == null ? "" : u.getPath();
        if (path.contains("/download/") && (AudioIdentifiers.isAudioExtension(FileNames.extension(path)) || VideoIdentifiers.isMp4Url(url))) {
            TrackMeta meta = directMeta(url);
            meta.source = "Internet Archive";
            String id = ArchiveSource.detailsIdentifier(url.replace("/download/", "/details/"));
            meta.pageUrl = id == null ? "https://archive.org/" : "https://archive.org/details/" + id;
            out.put("kind", "direct");
            out.put("status", "done");
            out.put("source", "Internet Archive");
            setHeader(out, meta);
            out.put("tracks", listOf(trackMap(meta, url.trim(), "Internet Archive")));
            out.put("message", VideoIdentifiers.isMp4Url(url) ? "Arquivo de vídeo do Internet Archive reconhecido." : "Arquivo de áudio do Internet Archive reconhecido.");
            return out;
        }
        String identifier = ArchiveSource.detailsIdentifier(url);
        if (identifier == null && path.startsWith("/metadata/")) {
            String rest = path.substring("/metadata/".length());
            int slash = rest.indexOf('/');
            String id = slash >= 0 ? rest.substring(0, slash) : rest;
            if (id.matches("[A-Za-z0-9._-]+")) identifier = id;
        }
        if (identifier == null) {
            // Busca por termo no archive.org (ex.: /search?query=...)
            String q = u.getQuery();
            if (q != null && q.contains("query=")) {
                out.put("kind", "archive");
                out.put("status", "error");
                out.put("message", "Use um link de item do Internet Archive (archive.org/details/...) ou um link direto de áudio.");
                return out;
            }
            throw new IOException("Link do Internet Archive sem identificador de item");
        }
        String json = Http.getText(ArchiveSource.metadataUrl(identifier), 2 * 1024 * 1024);
        List<AudioSourceResolver.Candidate> files = ArchiveSource.parseFiles(json, identifier);
        Map<String, Object> root = Json.asMap(Json.parse(json));
        Map<String, Object> md = Json.asMap(root.get("metadata"));
        String title = Json.asString(md, "title", identifier);
        String creator = Json.asString(md, "creator", "");
        List<Object> tracks = new ArrayList<>();
        for (AudioSourceResolver.Candidate c : files) {
            TrackMeta m = c.toMeta();
            tracks.add(trackMap(m, c.url, "Internet Archive"));
        }
        out.put("kind", "archive");
        out.put("status", tracks.isEmpty() ? "error" : "done");
        out.put("title", title);
        out.put("subtitle", creator);
        out.put("source", "Internet Archive");
        out.put("pageUrl", "https://archive.org/details/" + identifier);
        out.put("tracks", tracks);
        out.put("message", tracks.isEmpty() ? "Nenhum arquivo de áudio compatível encontrado neste item."
                : tracks.size() + (tracks.size() == 1 ? " arquivo de áudio encontrado." : " arquivos de áudio encontrados."));
        return out;
    }

    private static Map<String, Object> baseResult() {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("kind", "unsupported");
        out.put("status", "error");
        out.put("title", "");
        out.put("subtitle", "");
        out.put("coverUrl", "");
        out.put("source", "");
        out.put("pageUrl", "");
        out.put("message", "");
        out.put("tracks", new ArrayList<>());
        return out;
    }

    private static void setHeader(Map<String, Object> out, TrackMeta meta) {
        out.put("title", meta.displayTitle());
        out.put("subtitle", joinNonEmpty(meta.album, meta.year));
        out.put("coverUrl", meta.coverUrl);
        out.put("source", meta.source);
        out.put("pageUrl", meta.pageUrl);
    }

    private static Map<String, Object> baseTrackMap(TrackMeta meta) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("title", meta.title);
        m.put("artist", meta.artist);
        m.put("album", meta.album);
        m.put("year", meta.year);
        m.put("trackNo", meta.trackNo);
        m.put("isrc", meta.isrc);
        m.put("durationMs", meta.durationMs);
        m.put("coverUrl", meta.coverUrl);
        m.put("source", meta.source);
        m.put("pageUrl", meta.pageUrl);
        m.put("url", "");
        m.put("status", "needs_review");
        m.put("providers", new ArrayList<>());
        m.put("candidates", new ArrayList<>());
        return m;
    }

    public static Map<String, Object> trackMap(TrackMeta meta, String url, String provider) {
        Map<String, Object> m = baseTrackMap(meta);
        m.put("url", url == null ? "" : url);
        m.put("status", url == null || url.isEmpty() ? "needs_review" : "ready");
        m.put("provider", provider == null ? "" : provider);
        List<Object> providers = new ArrayList<>();
        if (provider != null && !provider.isEmpty()) providers.add(provider);
        m.put("providers", providers);
        return m;
    }

    private static TrackMeta directMeta(String url) {
        String name = FileNames.fromUrl(url, "audio");
        int dot = name.lastIndexOf('.');
        String title = dot > 0 ? name.substring(0, dot) : name;
        return TrackMeta.of(title, "", "Link direto", "");
    }

    private static TrackMeta entryMeta(M3uParser.Entry e) {
        TrackMeta m = TrackMeta.of(e.title, e.artist, "Lista M3U", "");
        if (m.title.trim().isEmpty() && VideoIdentifiers.isMp4Url(e.url)) m.title = directMeta(e.url).title;
        m.durationMs = e.durationMs;
        return m;
    }

    private static String unsupportedMessage(LinkResolver.Kind kind) {
        switch (kind) {
            case YOUTUBE: return "Use um link HTTPS de um vídeo individual do YouTube (não playlist).";
            case YOUTUBE_MUSIC: return UNSUPPORTED_YOUTUBE;
            case SOUNDCLOUD: return UNSUPPORTED_SOUNDCLOUD;
            case BANDCAMP: return UNSUPPORTED_BANDCAMP;
            case JAMENDO: return UNSUPPORTED_JAMENDO;
            default: return "Link não reconhecido. Use HTTPS direto para MP3, M4A, AAC, Opus, OGG, FLAC ou WAV, uma lista M3U/M3U8, um item do Internet Archive ou uma faixa/álbum/playlist pública do Spotify.";
        }
    }

    private static String friendlyError(Throwable e) {
        String msg = e == null ? "" : e.getMessage();
        if (msg == null || msg.trim().isEmpty()) return "Não foi possível analisar o link.";
        if (msg.startsWith("HTTP ")) return "O servidor respondeu " + msg + ".";
        return msg;
    }

    private static String joinNonEmpty(String... values) {
        StringBuilder b = new StringBuilder();
        for (String v : values) {
            if (v == null || v.trim().isEmpty()) continue;
            if (b.length() > 0) b.append(" · ");
            b.append(v.trim());
        }
        return b.toString();
    }

    private static List<Object> listOf(Object o) {
        List<Object> l = new ArrayList<>();
        l.add(o);
        return l;
    }
}
