package br.vitor.nasuna.fila;

import java.util.HashMap;
import java.util.Map;

/** Calcula vagas de trabalho e observa o intervalo de espera pedido por cada host. */
final class ConcurrencyPolicy {
    private final Map<String, Long> cooldowns = new HashMap<>();
    private long reducedUntil;

    static String mode(Object value, String fallback) {
        String mode = Json.asString(value, fallback);
        return mode.matches("1|2|3|4|8|16|32|unlimited|auto") ? mode : fallback;
    }

    synchronized int slots(String mode, int cores, long memoryMiB, long diskMiB, int bandwidthKbps,
                           boolean metered, boolean saver, int thermal, long now) {
        if (diskMiB < 64) return 0;
        long resources = Math.min(memoryMiB / 24, diskMiB / 16);
        resources = Math.min(resources, Math.max(1L, cores) * 8);
        resources = Math.min(resources, bandwidthKbps > 0 ? Math.max(1, bandwidthKbps / 1000) : 2);
        if (saver || metered) resources /= 2;
        if (thermal >= 3) resources = 1;
        int limit = (int) Math.max(1, resources);
        if ("auto".equals(mode)) limit = Math.max(1, limit / 2);
        else if (!"unlimited".equals(mode)) limit = Math.min(limit, Integer.parseInt(mode));
        return now < reducedUntil ? Math.max(1, limit / 2) : limit;
    }

    synchronized boolean canStart(String host, long now) {
        Long until = cooldowns.get(host);
        if (until == null) return true;
        if (now < until) return false;
        cooldowns.remove(host);
        return true;
    }

    synchronized void rateLimited(String host, long delayMs, long now) {
        long wait = delayMs >= 0 ? delayMs : 2000;
        long until = now + Math.min(wait, Long.MAX_VALUE - now - 15000);
        Long previous = cooldowns.get(host);
        cooldowns.put(host, previous == null ? until : Math.max(previous, until));
        reducedUntil = Math.max(reducedUntil, until + 15000);
    }
}
