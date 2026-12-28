package br.vitor.nasuna.fila;

import org.junit.Test;
import java.util.*;
import static org.junit.Assert.*;

public class CoreLogicTest {
    @Test public void jsonRoundTripAndUnicode() {
        String src = "{\"a\":1,\"b\":[true,null,\"x\\n\\u00e9\"],\"c\":-2.5}";
        Object parsed = Json.parse(src);
        Map<?, ?> map = (Map<?, ?>) parsed;
        assertEquals(1L, ((Number) map.get("a")).longValue());
        List<?> list = (List<?>) map.get("b");
        assertEquals(Boolean.TRUE, list.get(0));
        assertNull(list.get(1));
        assertEquals("x\né", list.get(2));
        String again = Json.stringify(parsed);
        assertEquals("x\né", ((List<?>) ((Map<?, ?>) Json.parse(again)).get("b")).get(2));
        Map<String, Object> built = Json.map("k", "v", "n", 2L);
        assertEquals("{\"k\":\"v\",\"n\":2}", Json.stringify(built));
        assertEquals("v", Json.asString(built, "k", ""));
    }

    @Test(expected = IllegalArgumentException.class) public void jsonRejectsTruncated() {
        Json.parse("{\"a\":");
    }

    @Test public void classifiesPlatformsAndDirectAudio() {
        assertEquals(LinkResolver.Kind.SPOTIFY_TRACK, LinkResolver.classify("https://open.spotify.com/intl-pt/track/4cOdK2wGLETKBW3PvgPWqT?si=x"));
        assertEquals(LinkResolver.Kind.SPOTIFY_ALBUM, LinkResolver.classify("https://open.spotify.com/album/abc123"));
        assertEquals(LinkResolver.Kind.SPOTIFY_PLAYLIST, LinkResolver.classify("https://open.spotify.com/playlist/37i9dQZF1DXcBWIGoYBM5M"));
        assertEquals(LinkResolver.Kind.YOUTUBE_MUSIC, LinkResolver.classify("https://music.youtube.com/watch?v=abc"));
        assertEquals(LinkResolver.Kind.YOUTUBE, LinkResolver.classify("https://youtu.be/abc"));
        assertEquals(LinkResolver.Kind.SOUNDCLOUD, LinkResolver.classify("https://soundcloud.com/artist/track"));
        assertEquals(LinkResolver.Kind.BANDCAMP, LinkResolver.classify("https://artist.bandcamp.com/album/x"));
        assertEquals(LinkResolver.Kind.JAMENDO, LinkResolver.classify("https://www.jamendo.com/track/123"));
        assertEquals(LinkResolver.Kind.INTERNET_ARCHIVE, LinkResolver.classify("https://archive.org/details/blue-danube"));
        assertEquals(LinkResolver.Kind.DIRECT_AUDIO, LinkResolver.classify("https://cdn.example.org/a/TRACK.FLAC?x=1"));
        assertEquals(LinkResolver.Kind.DIRECT_AUDIO, LinkResolver.classify("https://cdn.example.org/a/track.aac"));
        assertEquals(LinkResolver.Kind.M3U, LinkResolver.classify("https://cdn.example.org/list.m3u8"));
        assertEquals(LinkResolver.Kind.UNSUPPORTED, LinkResolver.classify("http://cdn.example.org/a.mp3"));
        assertEquals(LinkResolver.Kind.UNSUPPORTED, LinkResolver.classify("https://user:pass@cdn.example.org/a.mp3"));
        assertEquals(LinkResolver.Kind.UNSUPPORTED, LinkResolver.classify("javascript:alert(1)"));
        assertEquals(LinkResolver.Kind.UNSUPPORTED, LinkResolver.classify("https://open.spotify.com/artist/abc"));
    }

    @Test public void extractsSpotifyIdAndCanonicalUrl() {
        assertEquals("4cOdK2wGLETKBW3PvgPWqT", LinkResolver.spotifyId("https://open.spotify.com/intl-pt/track/4cOdK2wGLETKBW3PvgPWqT?si=x"));
        assertEquals("https://cdn.example.org/a.mp3", LinkResolver.canonical("HTTPS://CDN.Example.org:443/a.mp3#frag"));
    }

    @Test public void parsesM3uWithMetadataAndRelativeUrls() {
        String text = "#EXTM3U\n#EXTINF:213,Rick Astley - Never Gonna Give You Up\nhttps://cdn.example.org/a.mp3\n" +
                "#EXTINF:-1,Artista - Título\nfolder/b.ogg\n# comentário\nhttp://inseguro.example/c.mp3\n";
        List<M3uParser.Entry> entries = M3uParser.parse(text, "https://cdn.example.org/list/x.m3u");
        assertEquals(2, entries.size());
        assertEquals("https://cdn.example.org/a.mp3", entries.get(0).url);
        assertEquals("Rick Astley", entries.get(0).artist);
        assertEquals("Never Gonna Give You Up", entries.get(0).title);
        assertEquals(213000L, entries.get(0).durationMs);
        assertEquals("https://cdn.example.org/list/folder/b.ogg", entries.get(1).url);
        assertEquals("Artista", entries.get(1).artist);
        assertEquals("Título", entries.get(1).title);
        assertTrue(M3uParser.looksLikeM3u("#EXTM3U\n#EXTINF:1,A"));
        assertFalse(M3uParser.looksLikeM3u("https://cdn.example.org/a.mp3"));
    }

    @Test public void sanitizesAndDeduplicatesFileNames() {
        assertEquals("_.._evil.mp3", FileNames.sanitize("../../evil.mp3", "audio"));
        assertEquals("song", FileNames.sanitize(" \u0000song\n ", "audio"));
        assertEquals("audio", FileNames.sanitize("...", "audio"));
        assertEquals("song (2).mp3", FileNames.unique("song.mp3", new HashSet<>(Collections.singletonList("song.mp3"))));
        assertEquals("song (3).mp3", FileNames.unique("song.mp3", new HashSet<>(Arrays.asList("song.mp3", "song (2).mp3"))));
        assertEquals("song.mp3", FileNames.ensureExtension("song", "mp3"));
        assertEquals("song.MP3", FileNames.ensureExtension("song.MP3", "mp3"));
    }

    @Test public void blocksPrivateHostLiterals() {
        assertTrue(UrlPolicy.isPrivateHostLiteral("localhost"));
        assertTrue(UrlPolicy.isPrivateHostLiteral("127.0.0.1"));
        assertTrue(UrlPolicy.isPrivateHostLiteral("10.1.2.3"));
        assertTrue(UrlPolicy.isPrivateHostLiteral("192.168.0.5"));
        assertTrue(UrlPolicy.isPrivateHostLiteral("172.16.5.4"));
        assertTrue(UrlPolicy.isPrivateHostLiteral("169.254.169.254"));
        assertTrue(UrlPolicy.isPrivateHostLiteral("::1"));
        assertTrue(UrlPolicy.isPrivateHostLiteral("0.0.0.0"));
        assertFalse(UrlPolicy.isPrivateHostLiteral("example.com"));
        assertFalse(UrlPolicy.isPrivateHostLiteral("8.8.8.8"));
        assertFalse(UrlPolicy.isPrivateHostLiteral("172.32.0.1"));
    }
}
