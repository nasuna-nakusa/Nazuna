package br.vitor.baixador;

import android.Manifest;
import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.ContentValues;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.media.MediaScannerConnection;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.view.WindowManager;
import android.webkit.JavascriptInterface;
import android.webkit.WebView;
import android.webkit.WebResourceRequest;
import android.webkit.WebViewClient;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

public class MainActivity extends Activity {
    private Motor motor;
    private WebView tela;
    private Uri ultimo;
    private String ultimoTipo;
    private volatile boolean ocupado;
    private boolean carregada;
    private String linkPendente;
    private JSONObject ultimoEstado;

    @Override
    protected void onCreate(Bundle estado) {
        super.onCreate(estado);
        motor = new Motor(this);
        getWindow().setStatusBarColor(0xFF0D0A24);
        getWindow().setNavigationBarColor(0xFF120A30);
        tela = new WebView(this);
        tela.setBackgroundColor(0xFF0D0A24);
        tela.getSettings().setJavaScriptEnabled(true);
        tela.getSettings().setBlockNetworkLoads(true);
        tela.getSettings().setAllowFileAccessFromFileURLs(false);
        tela.getSettings().setAllowUniversalAccessFromFileURLs(false);
        tela.getSettings().setAllowContentAccess(false);
        tela.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView v, String url) {
                return true; // não permite navegação externa via WebView
            }
            @Override
            public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest request) {
                return true;
            }
        });
        tela.addJavascriptInterface(new Ponte(), "Android");
        setContentView(tela);
        receber(getIntent());
        tela.loadUrl("file:///android_asset/ui/index.html");
    }

    /** Chamadas feitas pela interface (chegam fora da thread principal). */
    private class Ponte {
        @JavascriptInterface
        public void pronto() {
            runOnUiThread(new Runnable() {
                public void run() {
                    carregada = true;
                    if (ultimoEstado != null) js("app.estado(" + ultimoEstado + ")");
                    entregarLink();
                }
            });
        }

        @JavascriptInterface
        public String colar() {
            ClipboardManager c = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
            ClipData d = c.getPrimaryClip();
            CharSequence t = d != null && d.getItemCount() > 0 ? d.getItemAt(0).coerceToText(MainActivity.this) : null;
            if (t == null) return "";
            String url = Links.extrair(t.toString());
            return url != null ? url : t.toString().trim();
        }

        @JavascriptInterface
        public void baixar(final String texto, final String formato, final boolean playlist) {
            runOnUiThread(new Runnable() {
                public void run() { iniciar(texto, "mp3".equals(formato), playlist); }
            });
        }

        @JavascriptInterface
        public void spotify(final String texto) {
            runOnUiThread(new Runnable() {
                public void run() {
                    String url = Links.extrair(texto);
                    if (url != null && Links.ehSpotify(url)) {
                        try {
                            startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
                        } catch (Exception e) {
                            estado("erro", "Não há aplicativo para abrir esse link do Spotify.", -1, "", "");
                        }
                    }
                }
            });
        }

        @JavascriptInterface
        public void cancelar() { motor.cancelar(); }

        @JavascriptInterface
        public void abrir() {
            runOnUiThread(new Runnable() {
                public void run() { MainActivity.this.abrir(); }
            });
        }
    }

    private void js(String codigo) {
        if (carregada) tela.evaluateJavascript(codigo, null);
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        receber(intent);
    }

    /** Link vindo do botão "Compartilhar" de outro app. */
    private void receber(Intent i) {
        if (i == null || !Intent.ACTION_SEND.equals(i.getAction()) || ocupado) return;
        String url = Links.extrair(i.getStringExtra(Intent.EXTRA_TEXT));
        if (url != null) {
            linkPendente = url;
            entregarLink();
        }
    }

    private void entregarLink() {
        if (!carregada || linkPendente == null) return;
        js("app.link(" + JSONObject.quote(linkPendente) + ")");
        linkPendente = null;
    }

    private void estado(final String fase, final String texto, final int pct, final String arquivo, final String log) {
        runOnUiThread(new Runnable() {
            public void run() {
                try {
                    ultimoEstado = new JSONObject().put("fase", fase).put("texto", texto).put("pct", pct)
                            .put("arquivo", arquivo).put("log", log).put("abrir", ultimo != null);
                } catch (JSONException e) {
                    throw new IllegalStateException(e);
                }
                js("app.estado(" + ultimoEstado + ")");
            }
        });
    }

    private void iniciar(String texto, final boolean mp3, final boolean playlist) {
        if (ocupado) return;
        final String url = Links.extrair(texto);
        if (url == null) {
            estado("erro", "Cole um link que comece com http:// ou https://", -1, "", "");
            return;
        }
        if (Links.ehSpotify(url)) {
            estado("spotify", "O Spotify não permite exportar suas músicas como MP3. Abra o link no Spotify para ouvir ou usar o download oficial.", -1, "", "");
            return;
        }
        if (Build.VERSION.SDK_INT < 29 && checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE)
                != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.WRITE_EXTERNAL_STORAGE}, 1);
            estado("erro", "Autorize o acesso ao armazenamento e toque em Baixar de novo.", -1, "", "");
            return;
        }
        ocupado = true;
        ultimo = null;
        motor.novaExecucao();
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        estado("ocupado", "Preparando (a primeira vez demora um pouco)…", -1, "", "");
        new Thread(new Runnable() {
            public void run() { trabalhar(url, mp3, playlist); }
        }, "nasuna-download").start();
    }

    private void trabalhar(String url, final boolean mp3, final boolean playlist) {
        File pasta = new File(getCacheDir(), "download");
        final StringBuilder erros = new StringBuilder();
        final int[] faixa = {0};
        final int[] total = {0};
        final String[] titulo = {""};
        try {
            motor.preparar();
            Motor.apagar(pasta);
            if (!pasta.mkdirs()) throw new IOException("Sem espaço para criar a pasta temporária");
            estado("ocupado", playlist ? "Lendo a playlist…" :
                    (mp3 ? "Buscando o áudio…" : "Buscando o vídeo…"), -1, "", "");
            int codigo = motor.baixar(url, mp3, playlist, pasta, new Motor.Saida() {
                public void linha(String l) {
                    if (l.startsWith("NASUNA_ITEM:")) {
                        String[] p = l.substring("NASUNA_ITEM:".length()).split("\\|", 3);
                        if (p.length == 3) {
                            try { faixa[0] = Integer.parseInt(p[0]); } catch (Exception ignored) { faixa[0]++; }
                            try { total[0] = Integer.parseInt(p[1]); } catch (Exception ignored) { total[0] = 0; }
                            titulo[0] = p[2];
                            estado("ocupado", mensagemFaixa(faixa[0], total[0], titulo[0]), -1, "", "");
                        }
                    } else {
                        int pct = Links.porcentagem(l);
                        if (pct >= 0) {
                            String pref = playlist ? ("Faixa " + Math.max(1, faixa[0]) +
                                    (total[0] > 0 ? "/" + total[0] : "") + " · ") : "";
                            estado("ocupado", pref + "Baixando " + pct + "%", pct, "", "");
                        } else if (l.startsWith("[Merger]")) estado("ocupado", "Juntando áudio e vídeo…", -1, "", "");
                        else if (l.startsWith("[ExtractAudio]")) estado("ocupado", "Convertendo para MP3…", -1, "", "");
                    }
                    if (l.startsWith("ERROR") || l.startsWith("WARNING") || l.contains("Error:")
                            || l.startsWith("CANNOT LINK")) {
                        // Limita o log para não ocupar muita memória em playlists grandes.
                        if (erros.length() < 12000) erros.append(l).append('\n');
                    }
                }
            });
            if (motor.foiCancelado()) {
                terminar("pronto", "Download cancelado.", "", "");
                return;
            }
            List<File> arquivos = new ArrayList<>();
            arquivosFinais(pasta, arquivos);
            Collections.sort(arquivos, new Comparator<File>() {
                public int compare(File a, File b) { return a.getAbsolutePath().compareTo(b.getAbsolutePath()); }
            });
            if (arquivos.isEmpty()) {
                terminar("erro", "Nenhum arquivo foi baixado (código " + codigo + ").", "", erros.toString());
                return;
            }
            int salvos = 0, falhas = 0;
            String ultimoNome = "";
            for (File f : arquivos) {
                if (motor.foiCancelado()) break;
                try {
                    String tipo = tipoDe(f.getName());
                    if (tipo == null) continue;
                    String subpasta = subpastaRelativa(pasta, f);
                    estado("ocupado", "Salvando " + (salvos + falhas + 1) + "/" + arquivos.size() + "…", -1, "", "");
                    Uri u = salvar(f, tipo, subpasta);
                    ultimo = u;
                    ultimoTipo = tipo;
                    ultimoNome = f.getName();
                    salvos++;
                } catch (Exception e) {
                    falhas++;
                    if (erros.length() < 12000) erros.append("Falha ao salvar: ").append(f.getName())
                            .append(" — ").append(e.getMessage()).append('\n');
                }
            }
            if (motor.foiCancelado()) {
                terminar("pronto", "Cancelado. " + salvos + " arquivos já haviam sido salvos.", ultimoNome, "");
            } else if (salvos == 0) {
                terminar("erro", "Não foi possível salvar os arquivos.", "", erros.toString());
            } else {
                String resumo = salvos == 1 ? "1 arquivo salvo" : salvos + " arquivos salvos";
                if (falhas > 0 || codigo != 0) resumo += " (alguns itens falharam)";
                terminar("ok", resumo + " em Downloads/Nasuna.",
                        salvos == 1 ? ultimoNome : "Playlist concluída · " + salvos + " itens", erros.toString());
            }
        } catch (Exception e) {
            terminar(motor.foiCancelado() ? "pronto" : "erro",
                    motor.foiCancelado() ? "Download cancelado." : "Erro: " + e.getMessage(), "", erros.toString());
        } finally {
            Motor.apagar(pasta);
        }
    }

    private static String mensagemFaixa(int faixa, int total, String nome) {
        return "Faixa " + Math.max(1, faixa) + (total > 0 ? "/" + total : "") + " · " + nome;
    }

    /** Só salva formatos finais, nunca arquivos .part, .ytdl ou capas intermediárias. */
    private static void arquivosFinais(File dir, List<File> saida) {
        File[] files = dir.listFiles();
        if (files == null) return;
        for (File f : files) {
            if (f.isDirectory()) arquivosFinais(f, saida);
            else if (f.isFile() && tipoDe(f.getName()) != null) saida.add(f);
        }
    }

    private static String subpastaRelativa(File raiz, File arquivo) throws IOException {
        String base = raiz.getCanonicalPath() + File.separator;
        String caminho = arquivo.getCanonicalPath();
        if (!caminho.startsWith(base)) throw new IOException("Arquivo fora da pasta de downloads");
        String relativo = caminho.substring(base.length());
        int pos = relativo.lastIndexOf(File.separatorChar);
        if (pos < 0) return "";
        String[] partes = relativo.substring(0, pos).split("/");
        StringBuilder s = new StringBuilder();
        for (String parte : partes) {
            String limpa = parte.replaceAll("[^\\p{L}\\p{N} _().-]", "_").trim();
            if (limpa.isEmpty() || limpa.equals(".") || limpa.equals("..")) continue;
            if (s.length() > 0) s.append('/');
            s.append(limpa);
        }
        return s.toString();
    }

    private void terminar(final String fase, final String texto, final String arquivo, final String log) {
        runOnUiThread(new Runnable() {
            public void run() {
                ocupado = false;
                getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
                estado(fase, texto, -1, arquivo, log);
            }
        });
    }

    private static String tipoDe(String nome) {
        String n = nome.toLowerCase(Locale.ROOT);
        if (n.endsWith(".webm")) return "video/webm";
        if (n.endsWith(".mkv")) return "video/x-matroska";
        if (n.endsWith(".m4a")) return "audio/mp4";
        if (n.endsWith(".opus")) return "audio/ogg";
        if (n.endsWith(".ogg")) return "audio/ogg";
        if (n.endsWith(".flac")) return "audio/flac";
        if (n.endsWith(".wav")) return "audio/wav";
        if (n.endsWith(".mp3")) return "audio/mpeg";
        if (n.endsWith(".mp4") || n.endsWith(".m4v")) return "video/mp4";
        if (n.endsWith(".mov")) return "video/quicktime";
        return null;
    }

    /** Copia o arquivo para a pasta Downloads do celular. */
    private Uri salvar(File origem, String tipo, String subpasta) throws Exception {
        String diretorio = "Nasuna" + (subpasta.isEmpty() ? "" : "/" + subpasta);
        if (Build.VERSION.SDK_INT >= 29) {
            ContentValues v = new ContentValues();
            v.put("_display_name", origem.getName());
            v.put("mime_type", tipo);
            v.put("relative_path", "Download/" + diretorio);
            v.put("is_pending", 1);
            Uri uri = getContentResolver().insert(Uri.parse("content://media/external/downloads"), v);
            if (uri == null) throw new IOException("O Android recusou criar o arquivo");
            try (InputStream in = new FileInputStream(origem);
                 OutputStream out = getContentResolver().openOutputStream(uri)) {
                Motor.copiar(in, out);
            } catch (Exception e) {
                getContentResolver().delete(uri, null, null);
                throw e;
            }
            ContentValues pronto = new ContentValues();
            pronto.put("is_pending", 0);
            getContentResolver().update(uri, pronto, null, null);
            return uri;
        }
        File dir = new File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), diretorio);
        if (!dir.isDirectory() && !dir.mkdirs()) throw new IOException("Não foi possível criar a pasta");
        File destino = new File(dir, origem.getName());
        String nome = origem.getName();
        int ponto = nome.lastIndexOf('.');
        for (int n = 2; destino.exists() && ponto > 0; n++) {
            destino = new File(dir, nome.substring(0, ponto) + " (" + n + ")" + nome.substring(ponto));
        }
        try (InputStream in = new FileInputStream(origem); OutputStream out = new FileOutputStream(destino)) {
            Motor.copiar(in, out);
        }
        final Uri[] achado = new Uri[1];
        final java.util.concurrent.CountDownLatch espera = new java.util.concurrent.CountDownLatch(1);
        MediaScannerConnection.scanFile(this, new String[]{destino.getAbsolutePath()}, new String[]{tipo},
                new MediaScannerConnection.OnScanCompletedListener() {
                    public void onScanCompleted(String caminho, Uri uri) {
                        achado[0] = uri;
                        espera.countDown();
                    }
                });
        espera.await(10, java.util.concurrent.TimeUnit.SECONDS);
        return achado[0];
    }

    private void abrir() {
        if (ultimo == null) return;
        try {
            startActivity(new Intent(Intent.ACTION_VIEW).setDataAndType(ultimo, ultimoTipo)
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION));
        } catch (Exception e) {
            estado("erro", "Nenhum app para abrir. O arquivo está em Downloads/Nasuna.", -1, "", "");
        }
    }

    @Override
    protected void onDestroy() {
        if (isFinishing()) motor.cancelar();
        tela.destroy();
        super.onDestroy();
    }
}
