package br.vitor.nasuna.fila;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

/** Reconhecimento de formatos de áudio por extensão, cabeçalho HTTP e assinatura mágica. */
public final class AudioIdentifiers {
    public static final Set<String> EXTENSIONS = new HashSet<>(
            Arrays.asList("mp3", "m4a", "aac", "ogg", "opus", "flac", "wav"));

    private AudioIdentifiers() {}

    public static boolean isAudioExtension(String ext) {
        return ext != null && EXTENSIONS.contains(ext.toLowerCase(Locale.ROOT));
    }

    public static String extensionFor(String url, String contentType, String contentDisposition) {
        String ext = FileNames.extension(url);
        if (isAudioExtension(ext)) return ext;
        String dispName = fileNameFromDisposition(contentDisposition);
        ext = FileNames.extension(dispName);
        if (isAudioExtension(ext)) return ext;
        String type = contentType == null ? "" : contentType.split(";")[0].trim().toLowerCase(Locale.ROOT);
        switch (type) {
            case "audio/mpeg":
            case "audio/mp3":
                return "mp3";
            case "audio/mp4":
            case "audio/x-m4a":
            case "audio/m4a":
                return "m4a";
            case "audio/aac":
            case "audio/aacp":
            case "audio/x-aac":
                return "aac";
            case "audio/opus":
                return "opus";
            case "audio/ogg":
            case "application/ogg":
                return "ogg";
            case "audio/flac":
            case "audio/x-flac":
                return "flac";
            case "audio/wav":
            case "audio/x-wav":
            case "audio/wave":
                return "wav";
            default:
                return null;
        }
    }

    public static String mimeForExtension(String ext) {
        String e = ext == null ? "" : ext.toLowerCase(Locale.ROOT);
        switch (e) {
            case "mp3": return "audio/mpeg";
            case "m4a": return "audio/mp4";
            case "aac": return "audio/aac";
            case "ogg": return "audio/ogg";
            case "opus": return "audio/ogg";
            case "flac": return "audio/flac";
            case "wav": return "audio/wav";
            default: return "application/octet-stream";
        }
    }

    public static String fileNameFromDisposition(String header) {
        if (header == null) return "";
        String h = header.trim();
        // filename*=UTF-8''...
        int star = h.toLowerCase(Locale.ROOT).indexOf("filename*=");
        if (star >= 0) {
            String v = h.substring(star + "filename*=".length()).trim();
            int semi = v.indexOf(';');
            if (semi >= 0) v = v.substring(0, semi).trim();
            int quote = v.indexOf("''");
            if (quote >= 0) v = v.substring(quote + 2);
            try { return java.net.URLDecoder.decode(v, "UTF-8"); } catch (Exception ignored) {}
        }
        int i = h.toLowerCase(Locale.ROOT).indexOf("filename=");
        if (i < 0) return "";
        String v = h.substring(i + "filename=".length()).trim();
        int semi = v.indexOf(';');
        if (semi >= 0) v = v.substring(0, semi).trim();
        if (v.length() >= 2 && v.startsWith("\"") && v.endsWith("\"")) v = v.substring(1, v.length() - 1);
        return v.replace("\\\"", "\"").trim();
    }

    public static boolean isLikelyAudio(String ext, byte[] head) {
        if (head == null) return false;
        String e = ext == null ? "" : ext.toLowerCase(Locale.ROOT);
        int n = head.length;
        switch (e) {
            case "mp3":
                if (n >= 3 && head[0] == 'I' && head[1] == 'D' && head[2] == '3') return true;
                return n >= 2 && (head[0] & 0xFF) == 0xFF && (head[1] & 0xE0) == 0xE0;
            case "aac":
                return n >= 2 && (head[0] & 0xFF) == 0xFF && (head[1] & 0xF6) == 0xF0;
            case "m4a":
                return n >= 8 && head[4] == 'f' && head[5] == 't' && head[6] == 'y' && head[7] == 'p';
            case "ogg":
            case "opus":
                return n >= 4 && head[0] == 'O' && head[1] == 'g' && head[2] == 'g' && head[3] == 'S';
            case "flac":
                return n >= 4 && head[0] == 'f' && head[1] == 'L' && head[2] == 'a' && head[3] == 'C';
            case "wav":
                return n >= 12 && head[0] == 'R' && head[1] == 'I' && head[2] == 'F' && head[3] == 'F'
                        && head[8] == 'W' && head[9] == 'A' && head[10] == 'V' && head[11] == 'E';
            default:
                return false;
        }
    }
}
