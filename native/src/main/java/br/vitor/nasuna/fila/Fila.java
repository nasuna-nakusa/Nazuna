package br.vitor.nasuna.fila;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.annotation.SuppressLint;
import android.app.Service;
import android.Manifest;
import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ServiceInfo;
import android.database.Cursor;
import android.graphics.Color;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.os.IBinder;
import android.provider.MediaStore;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.FutureTask;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Serviço em primeiro plano da fila NASUNA: downloads concorrentes configuráveis,
 * persistência, retomada, cancelamento, notificações e finalização no MediaStore.
 */
public class Fila extends Service {
    public static final String ACTION_PROCESS = "process";
    public static final String ACTION_PAUSE = "pause";
    public static final String ACTION_CANCEL_ALL = "cancel_all";
    private static final String CHANNEL_PROGRESS = "fila";
    private static final String CHANNEL_DONE = "nasuna_concluidos";
    private static final int NOTIF_ID = 10;
    private static final int NOTIF_DONE_BASE = 2000;
    private static final Object LOCK = new Object();

    public static volatile boolean busy;
    private static boolean restartRequested;
    private static volatile String lastMessage = "Pronto";
    private static final ConcurrentHashMap<Long, Future<?>> futures = new ConcurrentHashMap<>();
    private static final ConcurrentHashMap<Long, long[]> progress = new ConcurrentHashMap<>();

    private ExecutorService pool;
    private Thread coordinator;
    private volatile boolean stopWorkers;
    private NotificationManager nm;
    private long lastPersistAt;
    private long lastNotifyAt;

    public IBinder onBind(Intent intent) {
        return null;
    }

    public static boolean isBusy() {
        return busy;
    }

    public static String getLastMessage() {
        return lastMessage;
    }

    public static void cancelFuture(long id) {
        Future<?> f = futures.remove(id);
        if (f != null) f.cancel(true);
    }

    public static int activeCount() {
        return futures.size();
    }

    private static void cancelAllFutures() {
        for (Map.Entry<Long, Future<?>> e : new ArrayList<>(futures.entrySet())) {
            Future<?> f = e.getValue();
            if (f != null) f.cancel(true);
            futures.remove(e.getKey(), f);
        }
    }

    public static Map<String, Object> snapshot(Context context) {
        Map<String, Object> out = new LinkedHashMap<>();
        List<QueueItem> queue = QueueStore.queue(context);
        List<Object> qMaps = new ArrayList<>();
        int active = 0, pending = 0, done = 0, failed = 0;
        for (QueueItem q : queue) {
            qMaps.add(q.toMap());
            if ("downloading".equals(q.status)) active++;
            else if ("pending".equals(q.status) || "queued".equals(q.status)) pending++;
            else if ("done".equals(q.status)) done++;
            else if ("failed".equals(q.status)) failed++;
        }
        List<Object> libMaps = new ArrayList<>();
        for (QueueItem q : QueueStore.library(context)) libMaps.add(q.toMap());
        out.put("queue", qMaps);
        out.put("library", libMaps);
        out.put("settings", QueueStore.settings(context));
        out.put("busy", busy);
        out.put("active", active);
        out.put("pending", pending);
        out.put("done", done);
        out.put("failed", failed);
        out.put("message", lastMessage);
        return out;
    }

    @Override
    public void onCreate() {
        super.onCreate();
        nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        ensureChannels();
    }

    private void ensureChannels() {
        if (nm == null) return;
        NotificationChannel progressChannel = new NotificationChannel(CHANNEL_PROGRESS, "Downloads",
                NotificationManager.IMPORTANCE_LOW);
        progressChannel.setDescription("Progresso da fila de downloads NASUNA");
        progressChannel.setShowBadge(false);
        nm.createNotificationChannel(progressChannel);
        NotificationChannel doneChannel = new NotificationChannel(CHANNEL_DONE, "Downloads concluídos",
                NotificationManager.IMPORTANCE_DEFAULT);
        doneChannel.setDescription("Avisos quando uma faixa termina de baixar");
        nm.createNotificationChannel(doneChannel);
    }

    private PendingIntent openAppIntent() {
        Intent open = new Intent(this, MainActivity.class);
        open.setFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        return PendingIntent.getActivity(this, 0, open,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    private Notification buildProgressNote(String text, int percent, boolean indeterminate) {
        Notification.Builder b = new Notification.Builder(this, CHANNEL_PROGRESS)
                .setSmallIcon(android.R.drawable.stat_sys_download)
                .setContentTitle("NASUNA")
                .setContentText(text)
                .setContentIntent(openAppIntent())
                .setOnlyAlertOnce(true)
                .setOngoing(true)
                .setCategory(Notification.CATEGORY_PROGRESS)
                .setProgress(100, Math.max(0, Math.min(100, percent)), indeterminate);
        return b.build();
    }

    private void startForegroundSafely(Notification n) {
        // minSdk 29: sempre usa a sobrecarga tipada (dataSync), exigida no Android 14+.
        startForeground(NOTIF_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC);
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        String action = intent == null ? ACTION_PROCESS : intent.getAction();
        startForegroundSafely(buildProgressNote("Preparando fila…", 0, true));
        if (ACTION_PAUSE.equals(action)) {
            QueueStore.saveSettings(this, Json.map("paused", true));
            lastMessage = "Fila pausada";
            updateSummaryNotification();
            if (!busy) finishForegroundIfIdle();
            return START_NOT_STICKY;
        }
        if (ACTION_CANCEL_ALL.equals(action)) {
            int n = QueueStore.cancelAll(this);
            cancelAllFutures();
            lastMessage = n > 0 ? n + " item(ns) cancelado(s)" : lastMessage;
            updateSummaryNotification();
            if (!busy) finishForegroundIfIdle();
            return START_NOT_STICKY;
        }
        startProcessing();
        return START_NOT_STICKY;
    }

    private void finishForegroundIfIdle() {
        if (!busy) {
            stopForeground(STOP_FOREGROUND_REMOVE);
            stopSelf();
        }
    }

    private void startProcessing() {
        synchronized (LOCK) {
            if (busy) {
                restartRequested = true;
                return;
            }
            busy = true;
            restartRequested = false;
        }
        stopWorkers = false;
        coordinator = new Thread(this::runQueue, "nasuna-fila-coordenador");
        coordinator.start();
    }

    private void runQueue() {
        boolean restart = false;
        try {
            if (QueueStore.isPaused(this)) {
                lastMessage = "Fila pausada";
                return;
            }
            QueueStore.resetInterrupted(this);
            int concurrency = Json.asInt(QueueStore.settings(this).get("concurrency"), 2);
            concurrency = Math.max(1, Math.min(4, concurrency));
            final AtomicInteger active = new AtomicInteger();
            pool = Executors.newFixedThreadPool(concurrency, r -> {
                Thread t = new Thread(r, "nasuna-download");
                t.setDaemon(false);
                return t;
            });
            while (!stopWorkers) {
                if (QueueStore.isPaused(this)) break;
                if (active.get() >= concurrency) {
                    Thread.sleep(150);
                    continue;
                }
                QueueItem next = nextPending();
                if (next == null) {
                    if (active.get() == 0) break;
                    Thread.sleep(150);
                    continue;
                }
                if (!QueueStore.markDownloading(this, next.id)) continue;
                final long id = next.id;
                QueueItem refreshed = QueueStore.find(this, id);
                if (refreshed == null) continue;
                active.incrementAndGet();
                progress.put(id, new long[]{0, 0});
                // FutureTask.done() roda também quando a tarefa é cancelada antes de começar,
                // garantindo que o contador de vagas nunca fique preso.
                FutureTask<Void> task = new FutureTask<Void>(() -> {
                    processItem(refreshed);
                    return null;
                }) {
                    @Override
                    protected void done() {
                        active.decrementAndGet();
                        futures.remove(id);
                        progress.remove(id);
                        updateSummaryNotification();
                    }
                };
                futures.put(id, task);
                pool.execute(task);
                updateSummaryNotification();
            }
            if (pool != null) {
                pool.shutdown();
                // aguarda os downloads já iniciados terminarem (pausa não mata o que está em curso)
                while (active.get() > 0) Thread.sleep(100);
            }
            lastMessage = summarizeRun();
            updateSummaryNotification();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            cancelAllFutures();
            if (pool != null) pool.shutdownNow();
            lastMessage = "Fila interrompida";
        } catch (Exception e) {
            cancelAllFutures();
            if (pool != null) pool.shutdownNow();
            lastMessage = "Falha ao processar a fila";
        } finally {
            synchronized (LOCK) {
                busy = false;
                restart = restartRequested;
                restartRequested = false;
            }
            if (restart && !stopWorkers) {
                startProcessing();
            } else {
                stopForeground(STOP_FOREGROUND_REMOVE);
                stopSelf();
            }
        }
    }

    private QueueItem nextPending() {
        for (QueueItem q : QueueStore.queue(this)) {
            if ("pending".equals(q.status)) return q;
        }
        return null;
    }

    private String summarizeRun() {
        List<QueueItem> items = QueueStore.queue(this);
        int done = 0, failed = 0, cancelled = 0, pending = 0;
        for (QueueItem q : items) {
            if ("done".equals(q.status)) done++;
            else if ("failed".equals(q.status)) failed++;
            else if ("cancelled".equals(q.status)) cancelled++;
            else if ("pending".equals(q.status) || "downloading".equals(q.status)) pending++;
        }
        if (QueueStore.isPaused(this)) return "Fila pausada";
        if (failed > 0) return (done > 0 ? done + " concluído(s), " : "") + failed + " falha(s)";
        if (done > 0) return done + (done == 1 ? " download concluído" : " downloads concluídos");
        if (cancelled > 0 && pending == 0) return "Downloads cancelados";
        if (pending > 0) return pending + " item(ns) na fila";
        return "Fila vazia";
    }

    private void processItem(QueueItem item) {
        final long id = item.id;
        File part = QueueStore.partFile(this, id);
        boolean embeds = Json.asBoolean(QueueStore.settings(this).get("embedTags"), true);
        boolean downloaded = false;
        try {
            HttpFileDownloader downloader = new HttpFileDownloader(false, 3, 1000L);
            HttpFileDownloader.Result result = downloader.download(
                    item.url,
                    part,
                    (bytes, total, attempt) -> onProgress(id, bytes, total),
                    () -> stopWorkers || Thread.currentThread().isInterrupted()
                            || QueueStore.isCancelRequested(this, id)
            );
            downloaded = true;
            QueueItem current = QueueStore.find(this, id);
            if (current == null || "cancelled".equals(current.status)) {
                QueueStore.deletePart(this, id);
                return;
            }
            current.extension = result.extension;
            current.mimeType = result.mimeType;
            current.bytes = result.bytes;
            current.total = result.bytes;
            current.progress = 100;
            current.sha256 = result.sha256;
            String base = FileNames.sanitize(QueueStore.displayName(current), "audio");
            if (!result.fileName.isEmpty()) {
                String dispositionBase = FileNames.sanitize(stripExtension(result.fileName), "audio");
                if (!dispositionBase.isEmpty() && (current.title == null || current.title.trim().isEmpty())) base = dispositionBase;
            }
            if (embeds && "mp3".equals(result.extension)) {
                embedMetadata(current, part);
            }
            String unique = uniqueFileName(current.dest, base, result.extension);
            current.fileName = unique;
            Saved saved = saveToDestination(current, part, unique, result.extension, result.mimeType);
            current.savedUri = saved.uri;
            current.mimeType = saved.mimeType;
            boolean marked = QueueStore.markDone(this, current);
            if (!marked) {
                // cancelado durante a finalização: remove o arquivo recém-criado
                try { getContentResolver().delete(Uri.parse(saved.uri), null, null); } catch (Exception ignored) {}
                QueueStore.deletePart(this, id);
                return;
            }
            QueueStore.deletePart(this, id);
            notifyCompleted(current);
        } catch (HttpFileDownloader.CancelledException e) {
            if (stopWorkers && !QueueStore.isCancelRequested(this, id)) {
                // Serviço encerrado pelo sistema/tempo limite: mantém o .part e devolve à fila.
                QueueStore.markPending(this, id, "Interrompido pelo sistema; retomada disponível");
            } else {
                QueueStore.markFailedOrCancelled(this, id, "cancelled", "Cancelado pelo usuário");
            }
        } catch (IOException e) {
            // Se o download já terminou (ex.: falha ao salvar/gravar tag), o .part pode estar
            // modificado e não serve mais para retomada por Range: descarta para recomeçar limpo.
            if (downloaded) QueueStore.deletePart(this, id);
            QueueStore.markFailedOrCancelled(this, id, "failed", friendlyDownloadError(e));
        } catch (Exception e) {
            if (downloaded) QueueStore.deletePart(this, id);
            QueueStore.markFailedOrCancelled(this, id, "failed", "Falha inesperada: " + safeMessage(e));
        }
    }

    private void onProgress(long id, long bytes, long total) {
        progress.put(id, new long[]{bytes, total});
        long now = System.currentTimeMillis();
        if (now - lastPersistAt >= 400 || (total > 0 && bytes >= total)) {
            lastPersistAt = now;
            QueueStore.updateProgress(this, id, bytes, total);
        }
        if (now - lastNotifyAt >= 700) {
            lastNotifyAt = now;
            updateSummaryNotification();
        }
    }

    private void embedMetadata(QueueItem item, File part) {
        byte[] cover = null;
        String coverMime = "image/jpeg";
        if (item.coverUrl != null && item.coverUrl.startsWith("https://")) {
            try {
                Http.Response res = Http.get(item.coverUrl, 400 * 1024, false);
                if (res.body.length > 0) {
                    cover = res.body;
                    String ct = res.contentType;
                    int semi = ct.indexOf(';');
                    if (semi >= 0) ct = ct.substring(0, semi);
                    ct = ct.trim().toLowerCase(java.util.Locale.ROOT);
                    if (ct.equals("image/png") || ct.equals("image/jpeg")) coverMime = ct;
                    else if (looksLikePng(cover)) coverMime = "image/png";
                    else if (!looksLikeJpeg(cover)) cover = null; // APIC só com JPEG/PNG
                }
            } catch (Exception ignored) {
                cover = null;
            }
        }
        TrackMeta meta = item.toMeta();
        if (meta.title == null || meta.title.trim().isEmpty()) meta.title = stripExtension(item.fileName);
        try {
            Id3Tag.applyToMp3(part, meta, cover, coverMime);
        } catch (Exception ignored) {
            // Falha ao gravar tag não deve descartar um download íntegro.
        }
    }

    private static boolean looksLikePng(byte[] b) {
        return b != null && b.length >= 8 && (b[0] & 0xFF) == 0x89 && b[1] == 'P' && b[2] == 'N' && b[3] == 'G';
    }

    private static boolean looksLikeJpeg(byte[] b) {
        return b != null && b.length >= 3 && (b[0] & 0xFF) == 0xFF && (b[1] & 0xFF) == 0xD8 && (b[2] & 0xFF) == 0xFF;
    }

    private static String stripExtension(String name) {
        if (name == null) return "";
        int dot = name.lastIndexOf('.');
        return dot > 0 ? name.substring(0, dot) : name;
    }

    private static String friendlyDownloadError(IOException e) {
        String m = e.getMessage();
        if (m == null || m.trim().isEmpty()) return "Falha no download";
        if (m.startsWith("HTTP ")) return "O servidor respondeu " + m;
        return m;
    }

    private static String safeMessage(Throwable e) {
        String m = e.getMessage();
        return m == null || m.trim().isEmpty() ? e.getClass().getSimpleName() : m;
    }

    private static final class Saved {
        final String uri;
        final String mimeType;
        Saved(String uri, String mimeType) { this.uri = uri; this.mimeType = mimeType; }
    }

    private Uri collectionFor(int dest) {
        if (dest == 1) return MediaStore.Downloads.EXTERNAL_CONTENT_URI;
        return MediaStore.Audio.Media.EXTERNAL_CONTENT_URI;
    }

    private String relativePathFor(int dest) {
        return dest == 1 ? Environment.DIRECTORY_DOWNLOADS + "/NASUNA" : Environment.DIRECTORY_MUSIC + "/NASUNA";
    }

    private String uniqueFileName(int dest, String base, String ext) {
        Set<String> existing = new HashSet<>();
        for (QueueItem lib : QueueStore.library(this)) {
            if (!lib.fileName.isEmpty()) existing.add(lib.fileName);
        }
        Uri collection = collectionFor(dest);
        String folder = relativePathFor(dest) + "/";
        try (Cursor cur = getContentResolver().query(collection,
                new String[]{MediaStore.MediaColumns.DISPLAY_NAME},
                MediaStore.MediaColumns.RELATIVE_PATH + "=?",
                new String[]{folder}, null)) {
            if (cur != null) {
                while (cur.moveToNext()) {
                    String n = cur.getString(0);
                    if (n != null) existing.add(n);
                }
            }
        } catch (Exception ignored) {}
        String name = FileNames.ensureExtension(base, ext);
        return FileNames.unique(name, existing);
    }

    private Saved saveToDestination(QueueItem item, File part, String displayName, String ext, String mime)
            throws IOException {
        int dest = item.dest == 1 ? 1 : 0;
        ContentResolver resolver = getContentResolver();
        Uri collection = collectionFor(dest);
        ContentValues values = new ContentValues();
        values.put(MediaStore.MediaColumns.DISPLAY_NAME, displayName);
        values.put(MediaStore.MediaColumns.MIME_TYPE, mime);
        values.put(MediaStore.MediaColumns.RELATIVE_PATH, relativePathFor(dest));
        values.put(MediaStore.MediaColumns.IS_PENDING, 1);
        // Colunas de título/artista/álbum/faixa/ano só são gravadas na coleção de áudio.
        // A coleção Downloads não possui essas colunas em todas as versões do Android.
        if (dest == 0) {
            if (!item.title.trim().isEmpty()) values.put(MediaStore.Audio.Media.TITLE, item.title.trim());
            if (!item.artist.trim().isEmpty()) values.put(MediaStore.Audio.Media.ARTIST, item.artist.trim());
            if (!item.album.trim().isEmpty()) values.put(MediaStore.Audio.Media.ALBUM, item.album.trim());
            try {
                int year = Integer.parseInt(item.year.trim());
                if (year > 0) values.put(MediaStore.Audio.Media.YEAR, year);
            } catch (Exception ignored) {}
            if (item.trackNo > 0) values.put(MediaStore.Audio.Media.TRACK, item.trackNo);
        }
        Uri uri = resolver.insert(collection, values);
        if (uri == null) throw new IOException("Não foi possível criar o arquivo em " + relativePathFor(dest));
        boolean ok = false;
        try {
            try (InputStream in = new FileInputStream(part);
                 OutputStream out = resolver.openOutputStream(uri)) {
                if (out == null) throw new IOException("Não foi possível abrir o arquivo de destino");
                byte[] buf = new byte[65536];
                int n;
                while ((n = in.read(buf)) != -1) out.write(buf, 0, n);
                out.flush();
            }
            ContentValues finish = new ContentValues();
            finish.put(MediaStore.MediaColumns.IS_PENDING, 0);
            int updated = resolver.update(uri, finish, null, null);
            if (updated != 1) throw new IOException("Não foi possível finalizar o arquivo salvo");
            ok = true;
            return new Saved(uri.toString(), mime == null ? "" : mime);
        } finally {
            if (!ok) {
                try { resolver.delete(uri, null, null); } catch (Exception ignored) {}
            }
        }
    }

    private boolean canPostNotifications() {
        if (Build.VERSION.SDK_INT >= 33) {
            return checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED;
        }
        return true;
    }

    @SuppressLint("MissingPermission")
    private void notifyCompleted(QueueItem item) {
        lastMessage = "Download concluído: " + QueueStore.displayName(item);
        if (nm == null || !canPostNotifications()) return;
        Notification.Builder b = new Notification.Builder(this, CHANNEL_DONE)
                .setSmallIcon(android.R.drawable.stat_sys_download_done)
                .setContentTitle("Download concluído")
                .setContentText(QueueStore.displayName(item) + " · " + item.fileName)
                .setContentIntent(openAppIntent())
                .setAutoCancel(true)
                .setCategory(Notification.CATEGORY_STATUS);
        try {
            nm.notify(NOTIF_DONE_BASE + (int) (item.id % 100000), b.build());
        } catch (SecurityException ignored) {}
    }

    @SuppressLint("MissingPermission")
    private void updateSummaryNotification() {
        if (nm == null || !busy || !canPostNotifications()) return;
        List<QueueItem> items = QueueStore.queue(this);
        int done = 0, failed = 0, waiting = 0, active = 0, total = 0;
        long sumBytes = 0, sumTotal = 0;
        for (QueueItem q : items) {
            boolean counted = "done".equals(q.status) || "downloading".equals(q.status)
                    || "pending".equals(q.status) || "failed".equals(q.status) || "cancelled".equals(q.status);
            if (!counted) continue;
            total++;
            if ("done".equals(q.status)) done++;
            else if ("failed".equals(q.status)) failed++;
            else if ("downloading".equals(q.status)) active++;
            else if ("pending".equals(q.status)) waiting++;
            if ("done".equals(q.status)) { sumBytes += 1; sumTotal += 1; }
            else {
                long[] pr = progress.get(q.id);
                if (pr != null && pr[1] > 0) {
                    sumBytes += pr[0];
                    sumTotal += pr[1];
                } else if (q.total > 0) {
                    sumBytes += Math.min(q.bytes, q.total);
                    sumTotal += q.total;
                }
            }
        }
        int percent = sumTotal > 0 ? (int) Math.min(100L, sumBytes * 100L / sumTotal) : 0;
        String msg = "Baixando: " + active + " ativo(s) · " + waiting + " na fila · " + done + " concluído(s)"
                + (failed > 0 ? " · " + failed + " falha(s)" : "");
        Notification n = buildProgressNote(msg, percent, active > 0 && sumTotal == 0);
        try {
            nm.notify(NOTIF_ID, n);
        } catch (SecurityException ignored) {}
    }

    @android.annotation.TargetApi(35)
    @Override
    public void onTimeout(int startId, int fgsType) {
        stopWorkers = true;
        QueueStore.saveSettings(this, Json.map("paused", true));
        cancelAllFutures();
        lastMessage = "Tempo limite do serviço atingido; fila pausada";
        updateSummaryNotification();
        stopForeground(STOP_FOREGROUND_REMOVE);
        stopSelf();
    }

    @Override
    public void onDestroy() {
        stopWorkers = true;
        cancelAllFutures();
        if (pool != null) pool.shutdownNow();
        if (coordinator != null) coordinator.interrupt();
        synchronized (LOCK) {
            busy = false;
            restartRequested = false;
        }
        super.onDestroy();
    }
}
