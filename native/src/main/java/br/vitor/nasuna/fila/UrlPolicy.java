package br.vitor.nasuna.fila;

import java.net.InetAddress;
import java.net.URI;
import java.util.Locale;

/** Políticas de URL: HTTPS obrigatório e bloqueio de destinos privados/locais. */
public final class UrlPolicy {
    private UrlPolicy() {}

    public static boolean isSafeHttpsUri(String url) {
        try {
            URI u = new URI(url == null ? "" : url.trim());
            if (!"https".equalsIgnoreCase(u.getScheme()) || u.getUserInfo() != null) return false;
            String h = u.getHost();
            return h != null && !h.trim().isEmpty() && !isPrivateHostLiteral(h);
        } catch (Exception e) {
            return false;
        }
    }

    public static boolean isPrivateHostLiteral(String host) {
        if (host == null) return true;
        String h = host.trim().toLowerCase(Locale.ROOT);
        if (h.startsWith("[") && h.endsWith("]")) h = h.substring(1, h.length() - 1);
        while (h.endsWith(".")) h = h.substring(0, h.length() - 1);
        if (h.isEmpty()) return true;
        if (h.equals("localhost") || h.endsWith(".localhost") || h.endsWith(".local")) return true;
        if (h.contains(":")) return isPrivateIpv6(h);
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("^(\\d{1,3})\\.(\\d{1,3})\\.(\\d{1,3})\\.(\\d{1,3})$").matcher(h);
        if (m.matches()) {
            int[] o = new int[4];
            for (int i = 0; i < 4; i++) {
                o[i] = Integer.parseInt(m.group(i + 1));
                if (o[i] > 255) return true;
            }
            int a = o[0], b = o[1];
            if (a == 0 || a == 10 || a == 127) return true;
            if (a == 100 && b >= 64 && b <= 127) return true;
            if (a == 169 && b == 254) return true;
            if (a == 172 && b >= 16 && b <= 31) return true;
            if (a == 192 && b == 168) return true;
            if (a == 192 && b == 0 && (o[2] == 0 || o[2] == 2)) return true;
            if (a == 198 && (b == 18 || b == 19)) return true;
            if (a == 198 && b == 51 && o[2] == 100) return true;
            if (a == 203 && b == 0 && o[2] == 113) return true;
            if (a >= 224) return true;
            return false;
        }
        // Um rótulo só com dígitos/hex ou forma numérica abreviada pode ser IP local.
        return h.matches("0x[0-9a-f]+|\\d+");
    }

    private static boolean isPrivateIpv6(String h) {
        if (h.equals("::") || h.equals("::1") || h.equals("0:0:0:0:0:0:0:1")) return true;
        if (h.startsWith("fe8") || h.startsWith("fe9") || h.startsWith("fea") || h.startsWith("feb")) return true;
        if (h.startsWith("fc") || h.startsWith("fd")) return true;
        if (h.startsWith("ff")) return true;
        if (h.startsWith("::ffff:")) {
            String tail = h.substring("::ffff:".length());
            return isPrivateHostLiteral(tail);
        }
        return false;
    }

    public static boolean isPrivateAddress(InetAddress a) {
        if (a == null) return true;
        if (a.isAnyLocalAddress() || a.isLoopbackAddress() || a.isLinkLocalAddress()
                || a.isSiteLocalAddress() || a.isMulticastAddress()) return true;
        byte[] b = a.getAddress();
        if (b != null && b.length == 4) {
            int a0 = b[0] & 0xff, a1 = b[1] & 0xff;
            if (a0 == 100 && a1 >= 64 && a1 <= 127) return true;
        }
        if (b != null && b.length == 16) {
            int b0 = b[0] & 0xff;
            if ((b0 & 0xfe) == 0xfc) return true;
            // IPv4-mapeado (::ffff:a.b.c.d): valida os 4 bytes finais como IPv4.
            boolean mapped = true;
            for (int i = 0; i < 10; i++) if (b[i] != 0) { mapped = false; break; }
            if (mapped && (b[10] & 0xff) == 0xff && (b[11] & 0xff) == 0xff) {
                try {
                    return isPrivateAddress(InetAddress.getByAddress(new byte[]{b[12], b[13], b[14], b[15]}));
                } catch (Exception e) {
                    return true;
                }
            }
        }
        return isPrivateHostLiteral(a.getHostAddress());
    }
}
