package br.vitor.nasuna.fila;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;

/** Escritor mínimo de tags ID3v2.3 para MP3. */
public final class Id3Tag {
    private Id3Tag() {}

    public static byte[] build(TrackMeta meta, byte[] cover, String coverMime) {
        ByteArrayOutputStream frames = new ByteArrayOutputStream();
        if (meta != null) {
            putText(frames, "TIT2", meta.title);
            putText(frames, "TPE1", meta.artist);
            putText(frames, "TALB", meta.album);
            putText(frames, "TYER", meta.year);
            if (meta.trackNo > 0) putText(frames, "TRCK", String.valueOf(meta.trackNo));
            putText(frames, "TSRC", meta.isrc);
        }
        if (cover != null && cover.length > 0) putApic(frames, cover, coverMime == null || coverMime.isEmpty() ? "image/jpeg" : coverMime);
        byte[] body = frames.toByteArray();
        ByteArrayOutputStream out = new ByteArrayOutputStream(10 + body.length);
        out.write('I'); out.write('D'); out.write('3');
        out.write(3); out.write(0); out.write(0);
        int size = body.length;
        out.write((size >> 21) & 0x7F);
        out.write((size >> 14) & 0x7F);
        out.write((size >> 7) & 0x7F);
        out.write(size & 0x7F);
        out.write(body, 0, body.length);
        return out.toByteArray();
    }

    private static void putText(ByteArrayOutputStream out, String id, String value) {
        if (value == null || value.trim().isEmpty()) return;
        try {
            ByteArrayOutputStream payload = new ByteArrayOutputStream();
            payload.write(1); // UTF-16 with BOM
            payload.write(0xFF); payload.write(0xFE);
            payload.write(value.trim().getBytes("UTF-16LE"));
            frame(out, id, payload.toByteArray());
        } catch (IOException ignored) {}
    }

    private static void putApic(ByteArrayOutputStream out, byte[] cover, String mime) {
        try {
            ByteArrayOutputStream payload = new ByteArrayOutputStream();
            payload.write(0); // ISO-8859-1 description
            payload.write(mime.getBytes(StandardCharsets.ISO_8859_1));
            payload.write(0);
            payload.write(3); // front cover
            payload.write(0); // empty description
            payload.write(cover);
            frame(out, "APIC", payload.toByteArray());
        } catch (IOException ignored) {}
    }

    private static void frame(ByteArrayOutputStream out, String id, byte[] data) throws IOException {
        if (data.length > 0xFFFFFF) data = java.util.Arrays.copyOf(data, 0xFFFFFF);
        out.write(id.getBytes(StandardCharsets.ISO_8859_1));
        out.write((data.length >> 24) & 0xFF);
        out.write((data.length >> 16) & 0xFF);
        out.write((data.length >> 8) & 0xFF);
        out.write(data.length & 0xFF);
        out.write(0); out.write(0);
        out.write(data);
    }

    /** Tamanho do cabeçalho + tag ID3v2 existente no início dos dados, ou 0. */
    public static long existingTagLength(byte[] data) {
        if (data == null || data.length < 10) return 0;
        if (data[0] != 'I' || data[1] != 'D' || data[2] != '3') return 0;
        int major = data[3] & 0xFF;
        if (major < 2 || major > 4) return 0;
        long size = ((long) (data[6] & 0x7F) << 21) | ((long) (data[7] & 0x7F) << 14)
                | ((long) (data[8] & 0x7F) << 7) | (long) (data[9] & 0x7F);
        long total = 10 + size;
        if (major == 4 && (data[5] & 0x10) != 0) total += 10;
        return Math.min(total, data.length);
    }

    /**
     * Substitui (ou adiciona) a tag ID3v2 no início de um MP3, preservando o áudio.
     * Retorna false quando não há metadados para gravar.
     */
    public static boolean applyToMp3(File file, TrackMeta meta, byte[] cover, String coverMime) throws IOException {
        if (file == null || !file.isFile() || meta == null) return false;
        if (blank(meta.title) && blank(meta.artist) && blank(meta.album) && blank(meta.year)
                && meta.trackNo <= 0 && blank(meta.isrc) && (cover == null || cover.length == 0)) return false;
        byte[] tag = build(meta, cover, coverMime);
        File tmp = new File(file.getParentFile(), file.getName() + ".tagtmp");
        byte[] head = new byte[10];
        long skip;
        try (InputStream in = new FileInputStream(file)) {
            int n = readFully(in, head);
            skip = n >= 10 ? existingTagLength(head) : 0;
            if (skip == 0) {
                // a tag pode ser maior que 10 bytes; recalcula lendo o cabeçalho completo
                skip = 0;
            }
        }
        // Para pular corretamente tags existentes, lê o cabeçalho inteiro em memória se necessário.
        if (skip == 10) {
            try (InputStream in = new FileInputStream(file)) {
                byte[] all = readAllLimited(in, 1024 * 1024);
                skip = existingTagLength(all);
            }
        }
        try (InputStream in = new FileInputStream(file); OutputStream out = new FileOutputStream(tmp)) {
            skipFully(in, skip);
            out.write(tag);
            byte[] buf = new byte[65536];
            for (int n = in.read(buf); n != -1; n = in.read(buf)) out.write(buf, 0, n);
        }
        if (file.delete()) {
            if (!tmp.renameTo(file)) {
                // tenta copiar de volta
                try (InputStream in = new FileInputStream(tmp); OutputStream out = new FileOutputStream(file)) {
                    byte[] buf = new byte[65536];
                    for (int n = in.read(buf); n != -1; n = in.read(buf)) out.write(buf, 0, n);
                }
                tmp.delete();
                return true;
            }
            return true;
        }
        tmp.delete();
        throw new IOException("Não foi possível substituir o MP3 para gravar metadados");
    }

    private static int readFully(InputStream in, byte[] buf) throws IOException {
        int off = 0;
        while (off < buf.length) {
            int n = in.read(buf, off, buf.length - off);
            if (n < 0) break;
            off += n;
        }
        return off;
    }

    private static byte[] readAllLimited(InputStream in, int max) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        while (out.size() < max) {
            int n = in.read(buf, 0, Math.min(buf.length, max - out.size()));
            if (n < 0) break;
            out.write(buf, 0, n);
        }
        return out.toByteArray();
    }

    private static void skipFully(InputStream in, long n) throws IOException {
        long left = n;
        while (left > 0) {
            long s = in.skip(left);
            if (s <= 0) {
                if (in.read() < 0) break;
                s = 1;
            }
            left -= s;
        }
    }

    private static boolean blank(String s) {
        return s == null || s.trim().isEmpty();
    }
}
