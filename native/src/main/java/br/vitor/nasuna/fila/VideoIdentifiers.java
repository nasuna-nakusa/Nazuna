package br.vitor.nasuna.fila;

/** Direct MP4 file support. Never extracts streams from a page. */
public final class VideoIdentifiers {
    private VideoIdentifiers() {}
    public static boolean isMp4Url(String url) {
        try {
            return "mp4".equals(FileNames.extension(new java.net.URI(url).getPath()));
        } catch (Exception e) { return false; }
    }
    public static boolean isMp4Header(byte[] b) {
        return b != null && b.length >= 12 && b[4]=='f' && b[5]=='t' && b[6]=='y' && b[7]=='p';
    }
    public static boolean acceptsType(String value) {
        String t=value==null?"":value.split(";")[0].trim().toLowerCase(java.util.Locale.ROOT);
        return t.isEmpty() || t.equals("video/mp4") || t.equals("application/mp4") ||
                t.equals("application/octet-stream") || t.equals("binary/octet-stream");
    }
}
