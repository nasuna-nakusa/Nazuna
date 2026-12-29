package br.vitor.nasuna.fila;

import java.net.URI;
import java.util.Locale;

/** Strict single-video links; no playlist, credentials or arbitrary host. */
public final class AuthorizedVideoLink {
    private AuthorizedVideoLink() {}
    public static String canonical(String input) {
        try {
            URI u = new URI(input.trim());
            if (!"https".equalsIgnoreCase(u.getScheme()) || u.getUserInfo()!=null ||
                (u.getPort()!=-1 && u.getPort()!=443) || u.getHost()==null) return null;
            String host=u.getHost().toLowerCase(Locale.ROOT), p=u.getRawPath(), id=null;
            if ("youtu.be".equals(host)) {
                if(p!=null && p.matches("/[A-Za-z0-9_-]{11}/?")) id=p.substring(1,12);
            } else if ("youtube.com".equals(host)||"www.youtube.com".equals(host)||"m.youtube.com".equals(host)) {
                if ("/watch".equals(p) && u.getRawQuery()!=null) {
                    for(String pair:u.getRawQuery().split("&")) if(pair.startsWith("v=")) {
                        if(id!=null) return null;
                        id=pair.substring(2);
                    }
                } else if(p!=null && p.matches("/shorts/[A-Za-z0-9_-]{11}/?")) id=p.substring(8,19);
            }
            return id!=null && id.matches("[A-Za-z0-9_-]{11}") ? "https://www.youtube.com/watch?v="+id : null;
        } catch(Exception e) { return null; }
    }
    public static boolean allowed(String url,String format,boolean authorized) {
        return authorized && ("mp4".equals(format)||"mp3".equals(format)) && canonical(url)!=null;
    }
    public static String identity(String url,String format) {
        return canonical(url)+"|"+format;
    }
}
