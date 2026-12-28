package br.vitor.nasuna.fila;

import org.junit.Test;
import java.nio.charset.StandardCharsets;
import java.util.*;
import static org.junit.Assert.*;

public class MatchingAndMetadataTest {
    private static TrackMeta meta(String title, String artist, long durationMs, String isrc) {
        TrackMeta m = TrackMeta.of(title, artist, "teste", "");
        m.durationMs = durationMs;
        m.isrc = isrc;
        return m;
    }
    private static AudioSourceResolver.Candidate cand(String title, String artist, long durationMs, String isrc, String url) {
        AudioSourceResolver.Candidate c = new AudioSourceResolver.Candidate();
        c.title = title; c.artist = artist; c.durationMs = durationMs; c.isrc = isrc; c.url = url; c.source = "Internet Archive";
        return c;
    }

    @Test public void exactMatchIsConfident() {
        TrackMeta t = meta("Never Gonna Give You Up", "Rick Astley", 213000, "GBARL9300135");
        List<AudioSourceResolver.Candidate> list = Arrays.asList(
                cand("Never Gonna Give You Up", "Rick Astley", 213560, "GBARL9300135", "https://archive.org/download/a/x.mp3"),
                cand("Never Gonna Give You Up (Live)", "Rick Astley", 260000, "", "https://archive.org/download/b/y.mp3"));
        AudioSourceResolver.MatchResult r = AudioSourceResolver.resolve(t, list);
        assertTrue(r.confident);
        assertFalse(r.ambiguous);
        assertEquals("https://archive.org/download/a/x.mp3", r.best.url);
        assertTrue(r.best.confidence >= 0.9);
        assertEquals("https://archive.org/download/b/y.mp3", r.ranked.get(1).url);
    }

    @Test public void coverOrRemixIsNotConfidentForOriginal() {
        TrackMeta t = meta("Song Name", "Artist", 200000, "");
        List<AudioSourceResolver.Candidate> list = Collections.singletonList(
                cand("Song Name (Cover)", "Other Artist", 200000, "", "https://archive.org/download/a/c.mp3"));
        AudioSourceResolver.MatchResult r = AudioSourceResolver.resolve(t, list);
        assertFalse(r.confident);
        assertFalse(r.ranked.isEmpty());
        assertTrue(r.ranked.get(0).confidence < 0.75);
    }

    @Test public void pitchEditInFileNameIsNotAnOriginalMatch() {
        TrackMeta target = meta("Canção", "Artista", 200000, "");
        AudioSourceResolver.Candidate edit = cand("Canção", "Artista", 200000, "",
                "https://archive.org/download/item/Cancao%20(High%20Pitch%20Version).mp3");
        AudioSourceResolver.MatchResult match = AudioSourceResolver.resolve(target, Collections.singletonList(edit));
        assertFalse(match.confident);
        assertEquals("pitch", edit.versionTag);
    }

    @Test public void archiveRequiresAnExplicitRecognizedLicenseForSpotifyMatching() {
        assertTrue(ArchiveSource.hasOpenLicense("{\"metadata\":{\"licenseurl\":\"https://creativecommons.org/licenses/by/4.0/\"}}"));
        assertFalse(ArchiveSource.hasOpenLicense("{\"metadata\":{}}"));
        assertFalse(ArchiveSource.hasOpenLicense("{\"metadata\":{\"licenseurl\":\"https://example.org/creativecommons.org/licenses/by/4.0/\"}}"));
    }

    @Test public void ambiguousCandidatesBlockAutoDownload() {
        TrackMeta t = meta("Song Name", "Artist", 200000, "");
        List<AudioSourceResolver.Candidate> list = Arrays.asList(
                cand("Song Name", "Artist", 200500, "", "https://archive.org/download/a/1.mp3"),
                cand("Song Name", "Artist", 201000, "", "https://archive.org/download/a/2.mp3"));
        AudioSourceResolver.MatchResult r = AudioSourceResolver.resolve(t, list);
        assertTrue(r.ambiguous);
        assertFalse(r.confident);
    }

    @Test public void durationAndIsrcMismatchReduceConfidence() {
        TrackMeta t = meta("Song Name", "Artist", 200000, "ISRC1");
        List<AudioSourceResolver.Candidate> list = Collections.singletonList(
                cand("Song Name", "Artist", 260000, "ISRC2", "https://archive.org/download/a/1.mp3"));
        AudioSourceResolver.MatchResult r = AudioSourceResolver.resolve(t, list);
        assertFalse(r.confident);
        assertTrue(r.best.confidence < 0.75);
    }

    @Test public void parsesSpotifyTrackEmbed() {
        String html = "<html><script id=\"__NEXT_DATA__\" type=\"application/json\">" +
                "{\"props\":{\"pageProps\":{\"state\":{\"data\":{\"entity\":{\"type\":\"track\",\"name\":\"Never Gonna Give You Up\",\"uri\":\"spotify:track:4cOdK2wGLETKBW3PvgPWqT\",\"id\":\"4cOdK2wGLETKBW3PvgPWqT\",\"title\":\"Never Gonna Give You Up\",\"artists\":[{\"name\":\"Rick Astley\"}],\"releaseDate\":{\"isoString\":\"1987-11-12T00:00:00Z\"},\"duration\":213560,\"visualIdentity\":{\"image\":[{\"url\":\"https://image-cdn.example/a.jpg\"}]}}}}}}}</script></html>";
        TrackMeta t = SpotifyMetadata.parseTrack(html, "https://open.spotify.com/track/4cOdK2wGLETKBW3PvgPWqT");
        assertEquals("Never Gonna Give You Up", t.title);
        assertEquals("Rick Astley", t.artist);
        assertEquals("1987", t.year);
        assertEquals(213560L, t.durationMs);
        assertEquals("https://image-cdn.example/a.jpg", t.coverUrl);
        assertEquals("Spotify", t.source);
    }

    @Test public void parsesSpotifyPlaylistEmbed() {
        String html = "<script id=\"__NEXT_DATA__\" type=\"application/json\">" +
                "{\"props\":{\"pageProps\":{\"state\":{\"data\":{\"entity\":{\"type\":\"playlist\",\"name\":\"Minha Lista\",\"trackList\":[" +
                "{\"uri\":\"spotify:track:aaa\",\"title\":\"Um\",\"subtitle\":\"Artista A\",\"duration\":180000}," +
                "{\"uri\":\"spotify:track:bbb\",\"title\":\"Dois\",\"subtitle\":\"Artista B\",\"duration\":200000}]}}}}}}</script>";
        SpotifyMetadata.Playlist p = SpotifyMetadata.parsePlaylist(html, "https://open.spotify.com/playlist/xyz");
        assertEquals("Minha Lista", p.name);
        assertEquals(2, p.tracks.size());
        assertEquals("Um", p.tracks.get(0).title);
        assertEquals("Artista A", p.tracks.get(0).artist);
        assertEquals("https://open.spotify.com/track/aaa", p.tracks.get(0).pageUrl);
        assertEquals(200000L, p.tracks.get(1).durationMs);
    }

    @Test public void parsesArchiveSearchAndFiles() {
        String search = "{\"response\":{\"docs\":[{\"identifier\":\"blue-danube\",\"title\":\"Blue Danube\",\"creator\":\"Orchestra\"}]}}";
        List<ArchiveSource.Item> items = ArchiveSource.parseSearch(search);
        assertEquals(1, items.size());
        assertEquals("blue-danube", items.get(0).identifier);
        String filesJson = "{\"metadata\":{\"title\":\"Blue Danube\",\"creator\":\"Orchestra\",\"date\":\"1950-01-01\"},\"files\":[" +
                "{\"name\":\"sub/track one.mp3\",\"format\":\"VBR MP3\",\"length\":\"123.4\",\"title\":\"Blue Danube\",\"artist\":\"Orchestra\",\"track\":\"1\"}," +
                "{\"name\":\"cover.jpg\",\"format\":\"JPEG\"}]}";
        List<AudioSourceResolver.Candidate> cs = ArchiveSource.parseFiles(filesJson, "blue-danube");
        assertEquals(1, cs.size());
        assertEquals("https://archive.org/download/blue-danube/sub/track%20one.mp3", cs.get(0).url);
        assertEquals("Blue Danube", cs.get(0).title);
        assertEquals("Orchestra", cs.get(0).artist);
        assertEquals(123400L, cs.get(0).durationMs);
        assertEquals("1", String.valueOf(cs.get(0).trackNo));
        assertEquals("1950", cs.get(0).year);
    }

    @Test public void buildsId3v23TagWithCover() {
        TrackMeta m = meta("Título", "Artista", 0, "BRXYZ1234567");
        m.album = "Álbum";
        m.year = "2024";
        m.trackNo = 3;
        byte[] cover = new byte[]{(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, 1, 2, 3};
        byte[] tag = Id3Tag.build(m, cover, "image/jpeg");
        assertEquals('I', tag[0]); assertEquals('D', tag[1]); assertEquals('3', tag[2]);
        assertEquals(3, tag[3]); assertEquals(0, tag[4]);
        int size = ((tag[6] & 0x7f) << 21) | ((tag[7] & 0x7f) << 14) | ((tag[8] & 0x7f) << 7) | (tag[9] & 0x7f);
        assertEquals(tag.length - 10, size);
        String latin = new String(tag, StandardCharsets.ISO_8859_1);
        assertTrue(latin.contains("TIT2"));
        assertTrue(latin.contains("TPE1"));
        assertTrue(latin.contains("TALB"));
        assertTrue(latin.contains("TYER"));
        assertTrue(latin.contains("TRCK"));
        assertTrue(latin.contains("TSRC"));
        assertTrue(latin.contains("APIC"));
        assertTrue(latin.indexOf("image/jpeg") > 0);
        assertEquals(0L, Id3Tag.existingTagLength(new byte[]{1, 2, 3}));
        assertEquals(tag.length, Id3Tag.existingTagLength(tag));
    }

    @Test public void id3ReplacesExistingTagWithoutTouchingAudio() throws Exception {
        java.io.File dir = java.nio.file.Files.createTempDirectory("nasuna-id3-").toFile();
        java.io.File mp3 = new java.io.File(dir, "track.mp3");
        byte[] oldTag = Id3Tag.build(meta("Antigo", "Velho", 0, ""), null, null);
        byte[] audio = new byte[]{(byte) 0xFF, (byte) 0xFB, (byte) 0x90, 0x64, 1, 2, 3, 4, 5, 6, 7, 8};
        java.io.ByteArrayOutputStream original = new java.io.ByteArrayOutputStream();
        original.write(oldTag);
        original.write(audio);
        java.nio.file.Files.write(mp3.toPath(), original.toByteArray());

        TrackMeta novo = meta("Novo Título", "Nova Artista", 0, "");
        novo.album = "Novo Álbum";
        novo.year = "2026";
        novo.trackNo = 2;
        assertTrue(Id3Tag.applyToMp3(mp3, novo, null, "image/jpeg"));
        byte[] once = java.nio.file.Files.readAllBytes(mp3.toPath());
        int tagLen = (int) Id3Tag.existingTagLength(once);
        assertEquals('I', once[0]); assertEquals('D', once[1]); assertEquals('3', once[2]);
        assertArrayEquals(audio, Arrays.copyOfRange(once, tagLen, once.length));
        String latin = new String(once, StandardCharsets.ISO_8859_1);
        assertTrue(latin.contains("TIT2"));
        assertTrue(latin.contains("TALB"));
        assertFalse(latin.contains("Antigo"));
        assertFalse(latin.contains("Velho"));

        // Reaplicar substitui a tag, sem acumular cabeçalhos ID3.
        assertTrue(Id3Tag.applyToMp3(mp3, novo, null, "image/jpeg"));
        byte[] twice = java.nio.file.Files.readAllBytes(mp3.toPath());
        assertArrayEquals(once, twice);
        assertTrue(mp3.delete());
        assertTrue(dir.delete());
    }

    @Test public void mapsExtensionsAndValidatesMagic() {
        assertEquals("mp3", AudioIdentifiers.extensionFor("https://x/a.MP3", null, null));
        assertEquals("m4a", AudioIdentifiers.extensionFor("https://x/noext", "audio/mp4", null));
        assertEquals("flac", AudioIdentifiers.extensionFor("https://x/noext", "application/octet-stream", "attachment; filename=\"b.flac\""));
        assertNull(AudioIdentifiers.extensionFor("https://x/file.html", "text/html", null));
        assertEquals("audio/mpeg", AudioIdentifiers.mimeForExtension("mp3"));
        assertEquals("b song.mp3", AudioIdentifiers.fileNameFromDisposition("attachment; filename=\"b song.mp3\""));
        assertTrue(AudioIdentifiers.isLikelyAudio("mp3", "ID3\u0003\u0000\u0000\u0000\u0000\u0000\u0000".getBytes(StandardCharsets.ISO_8859_1)));
        assertTrue(AudioIdentifiers.isLikelyAudio("mp3", new byte[]{(byte) 0xFF, (byte) 0xFB, 0x50, 0}));
        assertTrue(AudioIdentifiers.isLikelyAudio("m4a", new byte[]{0, 0, 0, 24, 'f', 't', 'y', 'p', 'M', '4', 'A', ' '}));
        assertTrue(AudioIdentifiers.isLikelyAudio("ogg", "OggS\u0000\u0000\u0000\u0000\u0000\u0000".getBytes(StandardCharsets.ISO_8859_1)));
        assertTrue(AudioIdentifiers.isLikelyAudio("opus", "OggS\u0000\u0000\u0000\u0000\u0000\u0000".getBytes(StandardCharsets.ISO_8859_1)));
        assertTrue(AudioIdentifiers.isLikelyAudio("flac", "fLaC\u0000\u0000\u0000\u0000".getBytes(StandardCharsets.ISO_8859_1)));
        assertTrue(AudioIdentifiers.isLikelyAudio("wav", "RIFF\u0000\u0000\u0000\u0000WAVE".getBytes(StandardCharsets.ISO_8859_1)));
        assertTrue(AudioIdentifiers.isLikelyAudio("aac", new byte[]{(byte) 0xFF, (byte) 0xF1, 0x50, 0}));
        assertFalse(AudioIdentifiers.isLikelyAudio("mp3", "<html>erro</html>".getBytes(StandardCharsets.ISO_8859_1)));
    }
}
