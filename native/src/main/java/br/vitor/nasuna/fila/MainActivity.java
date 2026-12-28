package br.vitor.nasuna.fila;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.ClipData;
import android.Manifest;
import android.content.ClipboardManager;
import android.content.Intent;
import android.graphics.Insets;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.util.Base64;
import android.view.WindowInsets;
import android.webkit.JavascriptInterface;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;
import android.widget.Toast;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Activity única: WebView local isolada + ponte segura para fila/resolução. */
public class MainActivity extends Activity {
    private WebView webView;
    private ExecutorService executor;

    // A página é um asset local estático (sem rede, CSP restritiva, navegação bloqueada);
    // a ponte expõe somente operações da fila. O aviso do lint é suprimido com essa justificativa.
    @SuppressLint({"SetJavaScriptEnabled", "JavascriptInterface"})
    @Override
    public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        executor = Executors.newFixedThreadPool(3);
        if (Build.VERSION.SDK_INT >= 30) {
            getWindow().setDecorFitsSystemWindows(false);
        } else {
            getWindow().getDecorView().setSystemUiVisibility(
                    android.view.View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                            | android.view.View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                            | android.view.View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION);
        }
        webView = new WebView(this);
        webView.setBackgroundColor(0xFF080910);
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(0xFF080910);
        root.addView(webView, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        root.setOnApplyWindowInsetsListener((v, insets) -> {
            if (Build.VERSION.SDK_INT >= 30) {
                Insets bars = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.ime());
                v.setPadding(bars.left, bars.top, bars.right, bars.bottom);
                return WindowInsets.CONSUMED;
            }
            v.setPadding(insets.getSystemWindowInsetLeft(), insets.getSystemWindowInsetTop(),
                    insets.getSystemWindowInsetRight(), insets.getSystemWindowInsetBottom());
            return insets;
        });
        setContentView(root);

        WebSettings s = webView.getSettings();
        s.setJavaScriptEnabled(true);
        s.setBlockNetworkLoads(true);
        s.setAllowContentAccess(false);
        s.setAllowFileAccess(false);
        s.setAllowFileAccessFromFileURLs(false);
        s.setAllowUniversalAccessFromFileURLs(false);
        s.setDomStorageEnabled(false);
        s.setDatabaseEnabled(false);
        s.setGeolocationEnabled(false);
        s.setSaveFormData(false);
        s.setBuiltInZoomControls(false);
        s.setDisplayZoomControls(false);
        s.setMediaPlaybackRequiresUserGesture(true);
        s.setCacheMode(WebSettings.LOAD_NO_CACHE);

        webView.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                return true;
            }

            @Override
            public boolean shouldOverrideUrlLoading(WebView view, String url) {
                return true;
            }
        });
        webView.addJavascriptInterface(new Bridge(), "Native");
        webView.loadUrl("file:///android_asset/index.html");

        // Após morte do processo, itens presos em "downloading/queued" voltam a pendente.
        // Só faz isso se o serviço não estiver realmente ativo neste processo.
        if (!Fila.isBusy()) {
            QueueStore.resetInterrupted(this);
            if (!QueueStore.isPaused(this) && hasPending()) {
                startFila(Fila.ACTION_PROCESS);
            }
        }

        if (Build.VERSION.SDK_INT >= 33
                && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 1);
        }
    }

    @Override
    protected void onDestroy() {
        if (executor != null) executor.shutdownNow();
        if (webView != null) {
            webView.removeJavascriptInterface("Native");
            webView.destroy();
            webView = null;
        }
        super.onDestroy();
    }

    private void callback(String function, String callbackId, String jsonPayload) {
        if (webView == null) return;
        final String js = "window." + function + "(" + Json.stringify(callbackId == null ? "" : callbackId)
                + "," + Json.stringify(jsonPayload == null ? "null" : jsonPayload) + ");";
        runOnUiThread(() -> {
            if (webView != null) webView.evaluateJavascript(js, null);
        });
    }

    private void callbackRaw(String function, String callbackId, String rawJsValue) {
        if (webView == null) return;
        final String js = "window." + function + "(" + Json.stringify(callbackId == null ? "" : callbackId)
                + "," + rawJsValue + ");";
        runOnUiThread(() -> {
            if (webView != null) webView.evaluateJavascript(js, null);
        });
    }

    private void toast(final String message, final int duration) {
        runOnUiThread(() -> {
            try { Toast.makeText(this, message, duration).show(); } catch (Exception ignored) {}
        });
    }

    private boolean hasPending() {
        for (QueueItem q : QueueStore.queue(this)) {
            if ("pending".equals(q.status)) return true;
        }
        return false;
    }

    private boolean startFila(String action) {
        Intent intent = new Intent(this, Fila.class).setAction(action);
        try {
            startForegroundService(intent);
            return true;
        } catch (RuntimeException e) {
            toast("Não foi possível iniciar o serviço de download", Toast.LENGTH_LONG);
            return false;
        }
    }

    private Map<String, Object> handleRun(String action, String payloadJson) {
        Map<String, Object> result = new JsonMap();
        Map<String, Object> payload = new JsonMap();
        if (payloadJson != null && !payloadJson.trim().isEmpty()) {
            try { payload = Json.asMap(Json.parse(payloadJson)); }
            catch (Exception e) {
                result.put("ok", false);
                result.put("message", "Dados inválidos.");
                return result;
            }
        }
        String act = action == null ? "" : action;
        switch (act) {
            case "matchPlaylistBatch":
                return Json.map("ok", true, "tracks", Resolver.matchPlaylistBatch(Json.asList(payload, "tracks")));
            case "add": {
                int dest = Json.asInt(payload.get("dest"), Json.asInt(QueueStore.settings(this).get("dest"), 0));
                String inputUrl = Json.asString(payload, "inputUrl", "");
                List<?> tracks = Json.asList(payload.get("tracks"));
                QueueStore.AddResult added = QueueStore.addTracks(this, tracks, dest, inputUrl,
                        Json.asString(payload, "playlist", ""));
                result.putAll(added);
                if (Json.asInt(added.get("added"), 0) > 0 && Json.asBoolean(payload, "resume", false)) {
                    QueueStore.saveSettings(this, Json.map("paused", false));
                }
                boolean shouldStart = Json.asBoolean(payload.get("start"), true) && !QueueStore.isPaused(this);
                if (Json.asInt(added.get("added"), 0) > 0 && shouldStart) {
                    if (!startFila(Fila.ACTION_PROCESS)) result.put("message", added.get("message") + " Toque em Iniciar para baixar.");
                }
                result.put("ok", true);
                return result;
            }
            case "start": {
                QueueStore.saveSettings(this, Json.map("paused", false));
                boolean started = startFila(Fila.ACTION_PROCESS);
                result.put("ok", started);
                result.put("message", started ? "Fila iniciada." : "Não foi possível iniciar a fila.");
                return result;
            }
            case "resume": {
                QueueStore.saveSettings(this, Json.map("paused", false));
                boolean started = startFila(Fila.ACTION_PROCESS);
                result.put("ok", started);
                result.put("message", started ? "Fila retomada." : "Não foi possível retomar a fila.");
                return result;
            }
            case "pause": {
                if (Fila.isBusy()) startFila(Fila.ACTION_PAUSE);
                else QueueStore.saveSettings(this, Json.map("paused", true));
                result.put("ok", true);
                result.put("message", "Fila pausada. Transferências parciais ficam disponíveis para retomar.");
                return result;
            }
            case "cancel": {
                long id = Json.asLong(payload, "id", 0);
                if (id > 0) {
                    boolean cancelled = QueueStore.requestCancel(this, id);
                    Fila.cancelFuture(id);
                    result.put("ok", cancelled);
                    result.put("message", cancelled ? "Item cancelado." : "Este item não pode ser cancelado.");
                } else {
                    boolean started = startFila(Fila.ACTION_CANCEL_ALL);
                    if (!started) {
                        int n = QueueStore.cancelAll(this);
                        result.put("ok", n > 0);
                        result.put("message", n > 0 ? "Fila cancelada." : "Nada para cancelar.");
                    } else {
                        result.put("ok", true);
                        result.put("message", "Cancelamento de toda a fila solicitado.");
                    }
                }
                return result;
            }
            case "retry": {
                long id = Json.asLong(payload, "id", 0);
                int n = QueueStore.retry(this, id);
                result.put("ok", n > 0);
                result.put("message", n > 0 ? n + " item(ns) marcado(s) para tentar novamente." : "Nenhum item para repetir.");
                if (n > 0 && !QueueStore.isPaused(this)) startFila(Fila.ACTION_PROCESS);
                return result;
            }
            case "remove": {
                long id = Json.asLong(payload, "id", 0);
                if (id > 0) {
                    QueueStore.requestCancel(this, id);
                    Fila.cancelFuture(id);
                    boolean removed = QueueStore.remove(this, id);
                    result.put("ok", removed);
                    result.put("message", removed ? "Item removido." : "Item não encontrado.");
                } else {
                    result.put("ok", false);
                    result.put("message", "Item inválido.");
                }
                return result;
            }
            case "clearQueue": {
                int n = QueueStore.clearFinished(this);
                result.put("ok", true);
                result.put("message", n > 0 ? n + " item(ns) finalizado(s) removido(s) da fila." : "Nada para limpar.");
                return result;
            }
            case "settings": {
                Map<String, Object> patch = Json.asMap(payload.get("settings"));
                Map<String, Object> saved = QueueStore.saveSettings(this, patch);
                result.put("ok", true);
                result.put("settings", saved);
                result.put("message", "Ajustes salvos.");
                return result;
            }
            case "libraryRemove": {
                String uri = Json.asString(payload, "uri", "");
                boolean removed = QueueStore.removeLibrary(this, uri);
                result.put("ok", removed);
                result.put("message", removed ? "Registro removido da biblioteca (o arquivo permanece salvo)." : "Registro não encontrado.");
                return result;
            }
            case "open":
            case "share": {
                String uri = Json.asString(payload, "uri", "");
                for (QueueItem item : QueueStore.library(this)) {
                    if (!uri.isEmpty() && uri.equals(item.savedUri)) {
                        boolean opened = openMedia(uri, item.mimeType, "share".equals(act));
                        return Json.map("ok", opened, "message", opened ? "" : "Arquivo indisponível.");
                    }
                }
                result.put("ok", false);
                result.put("message", "Arquivo indisponível.");
                return result;
            }
            case "notificationSettings": {
                runOnUiThread(() -> {
                    try {
                        Intent i = new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                                .putExtra(Settings.EXTRA_APP_PACKAGE, getPackageName());
                        startActivity(i);
                    } catch (Exception e) {
                        toast("Abra as configurações do Android para gerenciar notificações.", Toast.LENGTH_LONG);
                    }
                });
                result.put("ok", true);
                result.put("message", "Abrindo configurações de notificação…");
                return result;
            }
            default:
                result.put("ok", false);
                result.put("message", "Ação desconhecida.");
                return result;
        }
    }

    private boolean openMedia(String uriText, String mime, boolean share) {
        if (uriText == null || !uriText.startsWith("content://")) {
            toast("Arquivo indisponível para abrir.", Toast.LENGTH_SHORT);
            return false;
        }
        try {
            Uri uri = Uri.parse(uriText);
            String type = mime == null || mime.isEmpty() ? "audio/*" : mime;
            Intent view = new Intent(share ? Intent.ACTION_SEND : Intent.ACTION_VIEW);
            if (share) {
                view.setType(type).putExtra(Intent.EXTRA_STREAM, uri);
                view.setClipData(ClipData.newUri(getContentResolver(), "Faixa NASUNA", uri));
            } else view.setDataAndType(uri, type);
            view.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
            runOnUiThread(() -> {
                try { startActivity(share ? Intent.createChooser(view, "Compartilhar faixa") : view); }
                catch (Exception e) { toast("Nenhum aplicativo de áudio disponível.", Toast.LENGTH_LONG); }
            });
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    private final class Bridge {
        @JavascriptInterface
        public String state() {
            return Json.stringify(Fila.snapshot(MainActivity.this));
        }

        @JavascriptInterface
        public String paste() {
            try {
                ClipboardManager cm = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
                if (cm == null || !cm.hasPrimaryClip()) return "";
                ClipData clip = cm.getPrimaryClip();
                if (clip == null || clip.getItemCount() == 0) return "";
                CharSequence cs = clip.getItemAt(0).coerceToText(MainActivity.this);
                String text = cs == null ? "" : cs.toString().trim();
                return text.length() > 8192 ? text.substring(0, 8192) : text;
            } catch (Exception e) {
                return "";
            }
        }

        @JavascriptInterface
        public void run(String action, String payloadJson, String callbackId) {
            executor.execute(() -> {
                Map<String, Object> result;
                try {
                    result = handleRun(action, payloadJson);
                } catch (Exception e) {
                    result = new JsonMap();
                    result.put("ok", false);
                    result.put("message", "Falha: " + (e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage()));
                }
                callback("__nasunaAction", callbackId, Json.stringify(result));
            });
        }

        @JavascriptInterface
        public void resolve(String input, String callbackId) {
            executor.execute(() -> {
                Map<String, Object> result;
                try {
                    result = Resolver.resolve(input);
                } catch (Exception e) {
                    result = new JsonMap();
                    result.put("status", "error");
                    result.put("kind", "unsupported");
                    result.put("message", "Falha ao analisar: " + (e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage()));
                }
                callback("__nasunaResolve", callbackId, Json.stringify(result));
            });
        }

        @JavascriptInterface
        public void cover(String url, String callbackId) {
            executor.execute(() -> {
                String dataUrl = "null";
                try {
                    if (url != null && url.startsWith("https://")) {
                        Http.Response res = Http.get(url, 500 * 1024, false);
                        byte[] img = res.body;
                        String type = res.contentType;
                        int semi = type.indexOf(';');
                        if (semi >= 0) type = type.substring(0, semi);
                        type = type.trim().toLowerCase(java.util.Locale.ROOT);
                        if (!type.equals("image/jpeg") && !type.equals("image/png") && !type.equals("image/webp")) {
                            // Não confia só no Content-Type: aceita apenas assinaturas de imagem conhecidas.
                            type = sniffImage(img);
                        }
                        if (type != null && img.length > 0) {
                            dataUrl = Json.stringify("data:" + type + ";base64,"
                                    + Base64.encodeToString(img, Base64.NO_WRAP));
                        }
                    }
                } catch (Exception ignored) {}
                callbackRaw("__nasunaCover", callbackId, dataUrl);
            });
        }
    }

    private static String sniffImage(byte[] b) {
        if (b == null || b.length < 12) return null;
        if ((b[0] & 0xFF) == 0xFF && (b[1] & 0xFF) == 0xD8 && (b[2] & 0xFF) == 0xFF) return "image/jpeg";
        if ((b[0] & 0xFF) == 0x89 && b[1] == 'P' && b[2] == 'N' && b[3] == 'G') return "image/png";
        if (b[0] == 'R' && b[1] == 'I' && b[2] == 'F' && b[3] == 'F' && b[8] == 'W' && b[9] == 'E'
                && b[10] == 'B' && b[11] == 'P') return "image/webp";
        return null;
    }

    private static final class JsonMap extends java.util.LinkedHashMap<String, Object> {}
}
