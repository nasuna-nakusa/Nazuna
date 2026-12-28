package br.vitor.nasuna.fila;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/** Correspondência conservadora entre metadados alvo e candidatos de fontes autorizadas. */
public final class AudioSourceResolver {
    public static final double THRESHOLD = 0.75;
    public static final double AMBIGUITY_GAP = 0.08;

    public static final class Candidate {
        public String title = "";
        public String artist = "";
        public String album = "";
        public String year = "";
        public int trackNo;
        public String url = "";
        public String source = "";
        public String isrc = "";
        public String coverUrl = "";
        public String pageUrl = "";
        public String versionTag = "";
        public long durationMs;
        public double confidence;
        public String explanation = "";

        public static Candidate fromMeta(TrackMeta meta, String url) {
            Candidate c = new Candidate();
            if (meta != null) {
                c.title = meta.title;
                c.artist = meta.artist;
                c.album = meta.album;
                c.year = meta.year;
                c.trackNo = meta.trackNo;
                c.isrc = meta.isrc;
                c.coverUrl = meta.coverUrl;
                c.pageUrl = meta.pageUrl;
                c.source = meta.source;
                c.durationMs = meta.durationMs;
            }
            c.url = url == null ? "" : url;
            return c;
        }

        public TrackMeta toMeta() {
            TrackMeta m = TrackMeta.of(title, artist, source, pageUrl);
            m.album = album;
            m.year = year;
            m.trackNo = trackNo;
            m.isrc = isrc;
            m.durationMs = durationMs;
            m.coverUrl = coverUrl;
            return m;
        }
    }

    public static final class MatchResult {
        public Candidate best;
        public List<Candidate> ranked = new ArrayList<>();
        public boolean ambiguous;
        public boolean confident;
        public double confidence;
        public String reason = "";
    }

    private AudioSourceResolver() {}

    public static MatchResult resolve(TrackMeta target, List<Candidate> candidates) {
        MatchResult result = new MatchResult();
        if (target == null || candidates == null || candidates.isEmpty()) {
            result.reason = "Nenhum candidato encontrado";
            return result;
        }
        List<Candidate> ranked = new ArrayList<>(candidates);
        String tVer = versionOf(target.title);
        for (Candidate c : ranked) {
            c.confidence = score(target, c, tVer, c);
        }
        Collections.sort(ranked, new Comparator<Candidate>() {
            public int compare(Candidate a, Candidate b) { return Double.compare(b.confidence, a.confidence); }
        });
        result.ranked = ranked;
        result.best = ranked.get(0);
        result.confidence = result.best.confidence;
        double second = ranked.size() > 1 ? ranked.get(1).confidence : 0;
        result.ambiguous = ranked.size() > 1 && result.best.confidence >= THRESHOLD
                && (result.best.confidence - second) < AMBIGUITY_GAP;
        String bestVer = result.best.versionTag;
        boolean versionOk = versionOk(tVer, bestVer);
        result.confident = result.best.confidence >= THRESHOLD && !result.ambiguous && versionOk;
        if (result.confident) result.reason = "Correspondência confiável";
        else if (result.ambiguous) result.reason = "Candidatos ambíguos: confirme manualmente";
        else if (!versionOk) result.reason = "Versão divergente (cover/remix/ao vivo)";
        else result.reason = "Confiança insuficiente";
        return result;
    }

    public static String versionOf(String title) {
        String s = normalize(title);
        if (s.matches(".*\\b(remix|rmx|mashup|bootleg)\\b.*")) return "remix";
        if (s.matches(".*\\b(live|ao vivo|unplugged)\\b.*")) return "live";
        if (s.matches(".*\\b(cover|tribute)\\b.*")) return "cover";
        if (s.matches(".*\\b(instrumental|karaoke|backing track)\\b.*")) return "instrumental";
        if (s.matches(".*\\b(acoustic|acustico|acustica)\\b.*")) return "acoustic";
        if (s.matches(".*\\b(sped up|speed up|nightcore)\\b.*")) return "spedup";
        if (s.matches(".*\\bslowed\\b.*")) return "slowed";
        if (s.matches(".*\\b(high pitch|low pitch|pitched up|pitched down|pitch shifted)\\b.*")) return "pitch";
        return "original";
    }

    private static String candidateVersion(Candidate candidate) {
        String titleVersion = versionOf(candidate.title);
        if (!"original".equals(titleVersion)) return titleVersion;
        return versionOf(FileNames.fromUrl(candidate.url, ""));
    }

    private static boolean versionOk(String targetVersion, String candidateVersion) {
        if (targetVersion.equals("original")) return candidateVersion.equals("original");
        return candidateVersion.equals(targetVersion) || candidateVersion.equals("original");
    }

    private static double score(TrackMeta target, Candidate c, String targetVersion, Candidate candidate) {
        double titleSim = similarity(baseTitle(target.title), baseTitle(c.title));
        double artistSim = artistSimilarity(target.artist, c.artist);
        double durationScore = durationScore(target.durationMs, c.durationMs);
        boolean hasIsrc = !blank(target.isrc) && !blank(c.isrc);
        double isrcScore = hasIsrc ? (target.isrc.trim().equalsIgnoreCase(c.isrc.trim()) ? 1.0 : 0.0) : 0.0;

        double weighted = titleSim * 45.0 + artistSim * 25.0 + durationScore * 20.0;
        double totalWeight = 90.0;
        if (hasIsrc) {
            weighted += isrcScore * 10.0;
            totalWeight += 10.0;
        }
        double value = weighted / totalWeight;
        String cVer = candidateVersion(c);
        boolean versionMatches = versionOk(targetVersion, cVer);
        if (!versionMatches) value -= 0.35;
        else if (!targetVersion.equals("original") && !targetVersion.equals(cVer)) value -= 0.10;
        value = Math.max(0.0, Math.min(1.0, value));
        if (candidate != null) {
            candidate.versionTag = cVer;
            candidate.explanation = String.format(Locale.ROOT,
                    "título=%.2f artista=%.2f duração=%.2f isrc=%s versão=%s",
                    titleSim, artistSim, durationScore, hasIsrc ? String.valueOf(isrcScore) : "n/d", cVer);
        }
        return value;
    }

    private static double durationScore(long a, long b) {
        if (a <= 0 || b <= 0) return 0.5;
        long diff = Math.abs(a - b);
        if (diff <= 2000) return 1.0;
        if (diff <= 5000) return 0.8;
        if (diff <= 10000) return 0.5;
        if (diff <= 20000) return 0.2;
        return 0.0;
    }

    private static double artistSimilarity(String a, String b) {
        if (blank(a) || blank(b)) return 0.5;
        String na = normalize(a);
        String nb = normalize(b);
        if (na.equals(nb)) return 1.0;
        if (na.length() >= 3 && nb.contains(na)) return 0.95;
        if (nb.length() >= 3 && na.contains(nb)) return 0.95;
        String[] pa = na.split("\\s*(?:,|&|/|;|\\bfeat\\b|\\bft\\b|\\bwith\\b)\\s*");
        String[] pb = nb.split("\\s*(?:,|&|/|;|\\bfeat\\b|\\bft\\b|\\bwith\\b)\\s*");
        double best = 0;
        for (String x : pa) for (String y : pb) best = Math.max(best, similarity(x, y));
        return best;
    }

    private static String baseTitle(String title) {
        String s = normalize(title);
        s = s.replaceAll("\\([^)]*\\)", " ");
        s = s.replaceAll("\\[[^\\]]*\\]", " ");
        s = s.replaceAll("\\b(feat|ft|featuring|with)\\b.*$", " ");
        return s.replaceAll("\\s+", " ").trim();
    }

    private static String normalize(String s) {
        if (s == null) return "";
        String n = Normalizer.normalize(s, Normalizer.Form.NFD).replaceAll("\\p{M}+", "");
        n = n.toLowerCase(Locale.ROOT).replace('&', ' ');
        n = n.replaceAll("[^a-z0-9]+", " ");
        return n.replaceAll("\\s+", " ").trim();
    }

    private static double similarity(String a, String b) {
        if (a.isEmpty() && b.isEmpty()) return 1.0;
        if (a.isEmpty() || b.isEmpty()) return 0.0;
        if (a.equals(b)) return 1.0;
        int max = Math.max(a.length(), b.length());
        int dist = levenshtein(a, b);
        double sim = 1.0 - (double) dist / max;
        int min = Math.min(a.length(), b.length());
        if (min >= 4 && (a.contains(b) || b.contains(a))) sim = Math.max(sim, 0.9);
        return Math.max(0.0, Math.min(1.0, sim));
    }

    private static int levenshtein(String a, String b) {
        int[] prev = new int[b.length() + 1];
        int[] cur = new int[b.length() + 1];
        for (int j = 0; j <= b.length(); j++) prev[j] = j;
        for (int i = 1; i <= a.length(); i++) {
            cur[0] = i;
            for (int j = 1; j <= b.length(); j++) {
                int cost = a.charAt(i - 1) == b.charAt(j - 1) ? 0 : 1;
                cur[j] = Math.min(Math.min(cur[j - 1] + 1, prev[j] + 1), prev[j - 1] + cost);
            }
            int[] t = prev; prev = cur; cur = t;
        }
        return prev[b.length()];
    }

    private static boolean blank(String s) {
        return s == null || s.trim().isEmpty();
    }
}
