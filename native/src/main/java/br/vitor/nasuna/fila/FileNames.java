package br.vitor.nasuna.fila;

import java.net.URI;
import java.util.Locale;
import java.util.Set;

/** Sanitização, extensão e deduplicação de nomes de arquivos. */
public final class FileNames {
    private static final int MAX_LEN = 120;
    private FileNames() {}

    public static String sanitize(String raw, String fallback) {
        String s = raw == null ? "" : raw;
        s = s.replaceAll("[\\x00-\\x1F\\x7F]", "");
        s = s.replaceAll("[/\\\\:*?\"<>|]", "_");
        s = s.replaceAll("\\s+", " ").trim();
        s = s.replaceAll("^[. ]+|[. ]+$", "");
        if (s.isEmpty() || s.equals(".") || s.equals("..")) s = fallback == null ? "audio" : fallback;
        if (s.length() > MAX_LEN) {
            int dot = s.lastIndexOf('.');
            String ext = dot > 0 && s.length() - dot <= 8 ? s.substring(dot) : "";
            s = s.substring(0, Math.max(1, MAX_LEN - ext.length())).trim() + ext;
        }
        s = s.replaceAll("^[. ]+|[. ]+$", "");
        return s.isEmpty() ? (fallback == null ? "audio" : fallback) : s;
    }

    public static String extension(String name) {
        if (name == null) return "";
        int q = name.indexOf('?');
        if (q >= 0) name = name.substring(0, q);
        int slash = Math.max(name.lastIndexOf('/'), name.lastIndexOf('\\'));
        String base = slash >= 0 ? name.substring(slash + 1) : name;
        int dot = base.lastIndexOf('.');
        if (dot <= 0 || dot == base.length() - 1) return "";
        String ext = base.substring(dot + 1).toLowerCase(Locale.ROOT);
        return ext.matches("[a-z0-9]{2,5}") ? ext : "";
    }

    public static String ensureExtension(String name, String ext) {
        if (ext == null || ext.isEmpty()) return name;
        String e = ext.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]", "");
        if (e.isEmpty()) return name;
        if (name.toLowerCase(Locale.ROOT).endsWith("." + e)) return name;
        return name + "." + e;
    }

    public static String fromUrl(String url, String fallback) {
        try {
            String path = new URI(url).getPath();
            String base = path == null ? "" : path.substring(path.lastIndexOf('/') + 1);
            if (base.isEmpty()) base = fallback;
            // '+' no caminho é literal; URLDecoder só deve decodificar %XX.
            try { base = java.net.URLDecoder.decode(base.replace("+", "%2B"), "UTF-8"); } catch (Exception ignored) {}
            return sanitize(base, fallback);
        } catch (Exception e) {
            return sanitize(fallback, "audio");
        }
    }

    public static String unique(String name, Set<String> existing) {
        if (existing == null || existing.isEmpty()) return name;
        if (!contains(existing, name)) return name;
        int dot = name.lastIndexOf('.');
        String base = dot > 0 ? name.substring(0, dot) : name;
        String ext = dot > 0 ? name.substring(dot) : "";
        for (int n = 2; n < 10000; n++) {
            String cand = base + " (" + n + ")" + ext;
            if (!contains(existing, cand)) return cand;
        }
        return base + " (" + System.currentTimeMillis() + ")" + ext;
    }

    private static boolean contains(Set<String> set, String name) {
        if (set.contains(name)) return true;
        for (String s : set) if (s.equalsIgnoreCase(name)) return true;
        return false;
    }
}
