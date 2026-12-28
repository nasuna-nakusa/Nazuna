package br.vitor.nasuna.fila;

import java.io.IOException;
import java.net.URLEncoder;
import java.util.Map;

/** Paginação dos metadados públicos; o token anônimo nunca é usado para áudio. */
final class SpotifyPlaylistFetcher {
    static final String PERSISTED_HASH = "03f129738e6fb8937057a22e59d456fea9583fcc4500ab4abc83532ca0fd992b";
    private static final int PAGE_SIZE = 100;
    private static final int MAX_PAGES = 100;
    private final String tokenUrl;
    private final String queryUrl;
    private final String embedBase;
    private final boolean localTest;
    private final long backoffMs;

    SpotifyPlaylistFetcher() {
        this("https://open.spotify.com/embed/api/token",
                "https://api-partner.spotify.com/pathfinder/v1/query",
                "https://open.spotify.com/embed/playlist/", false, 1000);
    }

    SpotifyPlaylistFetcher(String tokenUrl, String queryUrl, String embedBase, boolean localTest, long backoffMs) {
        this.tokenUrl = tokenUrl;
        this.queryUrl = queryUrl;
        this.embedBase = embedBase;
        this.localTest = localTest;
        this.backoffMs = backoffMs;
    }

    SpotifyMetadata.Playlist fetch(String id) throws IOException {
        if (!id.matches("[A-Za-z0-9]+")) throw new IOException("ID de playlist inválido");
        SpotifyMetadata.Playlist result = null;
        try {
            Map<String, Object> tokenData = Json.asMap(Json.parse(read(tokenUrl, Http.headers("Accept", "application/json"))));
            String token = Json.asString(tokenData, "accessToken", "");
            if (token.isEmpty() || !Json.asBoolean(tokenData, "isAnonymous", false)) {
                throw new IOException("Token público indisponível");
            }
            Map<String, String> headers = Http.headers("Accept", "application/json", "Authorization", "Bearer " + token,
                    "app-platform", "WebPlayer");
            int offset = 0;
            for (int pageIndex = 0; pageIndex < MAX_PAGES; pageIndex++) {
                SpotifyMetadata.PlaylistPage page = SpotifyMetadata.parsePlaylistPage(read(pageUrl(id, offset), headers));
                if (result == null) result = page;
                else {
                    for (TrackMeta track : page.tracks) result.add(track);
                }
                if (page.nextOffset == -1) {
                    if ((long) offset + page.rowCount >= Math.max(result.totalCount, page.totalCount)) return prepare(result);
                    break;
                }
                if (page.nextOffset <= offset) break;
                offset = page.nextOffset;
            }
        } catch (IOException | IllegalArgumentException e) {
            if (Thread.currentThread().isInterrupted()) throw new IOException("Consulta interrompida", e);
        }
        if (result != null) {
            result.truncated = true;
            result.note = "Paginação interrompida: " + result.tracks.size() + " faixas carregadas.";
            return prepare(result);
        }
        result = SpotifyMetadata.parsePlaylist(read(embedBase + id, Http.headers("Accept", "text/html")),
                "https://open.spotify.com/playlist/" + id);
        result.truncated = true;
        result.note = "Paginação indisponível. A lista do embed pode estar incompleta.";
        return result;
    }

    private SpotifyMetadata.Playlist prepare(SpotifyMetadata.Playlist playlist) {
        if (!playlist.coverUrl.isEmpty()) {
            for (TrackMeta track : playlist.tracks) track.coverUrl = playlist.coverUrl;
        }
        return playlist;
    }

    private String pageUrl(String id, int offset) throws IOException {
        String variables = Json.stringify(Json.map("uri", "spotify:playlist:" + id, "limit", PAGE_SIZE, "offset", offset));
        String extensions = Json.stringify(Json.map("persistedQuery", Json.map("version", 1, "sha256Hash", PERSISTED_HASH)));
        return queryUrl + "?operationName=queryPlaylist&variables=" + URLEncoder.encode(variables, "UTF-8")
                + "&extensions=" + URLEncoder.encode(extensions, "UTF-8");
    }

    private String read(String url, Map<String, String> headers) throws IOException {
        for (int attempt = 1; ; attempt++) {
            try {
                return Http.getWithHeaders(url, headers, Http.MAX_METADATA_BYTES, localTest).text();
            } catch (HttpFileDownloader.HttpStatusException e) {
                if (e.status != 429 || attempt >= 3 || e.retryAfterMs > 15000) throw e;
                long wait = e.retryAfterMs >= 0 ? e.retryAfterMs : HttpFileDownloader.backoffMillis(attempt, backoffMs);
                try {
                    Thread.sleep(wait);
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    throw new IOException("Consulta interrompida", interrupted);
                }
            }
        }
    }
}
