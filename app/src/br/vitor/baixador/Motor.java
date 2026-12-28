package br.vitor.baixador;

import android.content.Context;
import android.system.Os;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/** Prepara e executa Python + yt-dlp + ffmpeg empacotados no APK. */
final class Motor {
    interface Saida { void linha(String texto); }

    private final Context ctx;
    private final File base, python, ffmpeg, bin, ytdlp;
    private volatile Process processo;
    private volatile boolean cancelado;

    Motor(Context c) {
        ctx = c.getApplicationContext();
        base = new File(ctx.getNoBackupFilesDir(), "motor");
        python = new File(base, "python");
        ffmpeg = new File(base, "ffmpeg");
        bin = new File(base, "bin");
        ytdlp = new File(base, "yt-dlp.pyz");
    }

    /** Extrai os componentes na primeira abertura e após cada atualização do app. */
    synchronized void preparar() throws Exception {
        long instalado = ctx.getPackageManager().getPackageInfo(ctx.getPackageName(), 0).lastUpdateTime;
        File marca = new File(base, "ok-" + instalado);
        if (!marca.exists()) {
            apagar(base);
            criarPasta(base);
            extrair("python.zip", python);
            extrair("ffmpeg.zip", ffmpeg);
            try (InputStream in = ctx.getAssets().open("yt-dlp.pyz");
                 OutputStream out = new FileOutputStream(ytdlp)) {
                copiar(in, out);
            }
            if (!marca.createNewFile()) throw new IOException("Falha ao concluir a preparação");
        }
        // Refeitos sempre: a pasta das bibliotecas nativas pode mudar de lugar.
        criarPasta(bin);
        ligar(nativo("libffmpeg.so"), new File(bin, "ffmpeg"));
        ligar(nativo("libffprobe.so"), new File(bin, "ffprobe"));
    }

    private String nativo(String nome) {
        return new File(ctx.getApplicationInfo().nativeLibraryDir, nome).getAbsolutePath();
    }

    private static void ligar(String alvo, File link) throws Exception {
        link.delete();
        Os.symlink(alvo, link.getAbsolutePath());
    }

    private static void criarPasta(File d) throws IOException {
        if (!d.isDirectory() && !d.mkdirs()) throw new IOException("Não foi possível criar " + d);
    }

    private void extrair(String asset, File destino) throws Exception {
        criarPasta(destino);
        String raiz = destino.getCanonicalPath() + File.separator;
        String links = "";
        try (ZipInputStream zip = new ZipInputStream(ctx.getAssets().open(asset))) {
            for (ZipEntry e = zip.getNextEntry(); e != null; e = zip.getNextEntry()) {
                File f = new File(destino, e.getName());
                if (!f.getCanonicalPath().startsWith(raiz)) throw new IOException("Caminho inválido no pacote");
                criarPasta(f.getParentFile());
                try (OutputStream out = new FileOutputStream(f)) {
                    copiar(zip, out);
                }
                if (e.getName().equals("SYMLINKS.txt")) links = ler(f);
            }
        }
        for (String linha : links.split("\n")) {
            String[] p = linha.split("\t");
            if (p.length != 2) continue;
            File link = new File(destino, p[0]);
            criarPasta(link.getParentFile());
            link.delete();
            Os.symlink(p[1], link.getAbsolutePath());
        }
    }

    private static String ler(File f) throws IOException {
        StringBuilder s = new StringBuilder();
        try (BufferedReader r = new BufferedReader(new InputStreamReader(new java.io.FileInputStream(f), "UTF-8"))) {
            for (String l = r.readLine(); l != null; l = r.readLine()) s.append(l).append('\n');
        }
        return s.toString();
    }

    static void copiar(InputStream in, OutputStream out) throws IOException {
        byte[] buf = new byte[65536];
        for (int n = in.read(buf); n != -1; n = in.read(buf)) out.write(buf, 0, n);
    }

    static void apagar(File f) {
        // Não segue links simbólicos para dentro de pastas.
        File[] filhos = f.listFiles();
        if (filhos != null && !ehLink(f)) for (File filho : filhos) apagar(filho);
        f.delete();
    }

    private static boolean ehLink(File f) {
        try {
            return android.system.OsConstants.S_ISLNK(Os.lstat(f.getAbsolutePath()).st_mode);
        } catch (Exception e) {
            return false;
        }
    }

    void novaExecucao() { cancelado = false; }

    boolean foiCancelado() { return cancelado; }

    void cancelar() {
        cancelado = true;
        Process p = processo;
        if (p != null) p.destroy();
    }

    /** Baixa o vídeo (ou só o áudio em MP3) para a pasta indicada e devolve o código de saída do yt-dlp. */
    int baixar(String url, boolean mp3, boolean playlist, File pasta, Saida saida) throws Exception {
        List<String> cmd = new ArrayList<>(Arrays.asList(
                nativo("libpython.so"), ytdlp.getAbsolutePath(),
                "--ignore-config", "--no-cache-dir", playlist ? "--yes-playlist" : "--no-playlist",
                "--newline", "--no-mtime", "--no-overwrites",
                "--no-simulate", "--progress",
                "--ffmpeg-location", bin.getAbsolutePath(),
                "--js-runtimes", "quickjs:" + nativo("libqjs.so"),
                "--print", "before_dl:NASUNA_ITEM:%(playlist_index|1)s|%(playlist_count|0)s|%(title).120S",
                "-o", new File(pasta, playlist
                        ? "%(playlist_title|Playlist).70S/%(playlist_index|1)s - %(title).120S.%(ext)s"
                        : "%(title).120S.%(ext)s").getAbsolutePath()));
        if (playlist) cmd.add("--ignore-errors"); // prossegue após faixas indisponíveis
        if (mp3) cmd.addAll(Arrays.asList("-f", "ba/b", "-x", "--audio-format", "mp3",
                "--audio-quality", "0", "--embed-metadata"));
        // prefere H.264 + AAC, que qualquer celular e o WhatsApp reproduzem
        else cmd.addAll(Arrays.asList("-S", "res:1080,vcodec:h264,acodec:aac", "--merge-output-format", "mp4"));
        cmd.addAll(Arrays.asList("--", url));
        ProcessBuilder pb = new ProcessBuilder(cmd).redirectErrorStream(true);
        Map<String, String> env = pb.environment();
        String usr = new File(python, "usr").getAbsolutePath();
        env.put("LD_LIBRARY_PATH", usr + "/lib:" + new File(ffmpeg, "usr/lib").getAbsolutePath());
        env.put("SSL_CERT_FILE", usr + "/etc/tls/cert.pem");
        env.put("PYTHONHOME", usr);
        env.put("HOME", usr);
        env.put("TMPDIR", ctx.getCacheDir().getAbsolutePath());
        env.put("PYTHONIOENCODING", "utf-8");
        env.put("PATH", System.getenv("PATH") + ":" + bin.getAbsolutePath());
        if (cancelado) return -1;
        Process p = pb.start();
        processo = p;
        if (cancelado) p.destroy();
        try (BufferedReader r = new BufferedReader(new InputStreamReader(p.getInputStream(), "UTF-8"))) {
            for (String l = r.readLine(); l != null; l = r.readLine()) saida.linha(l);
        } catch (IOException e) {
            if (!cancelado) throw e;
        }
        try { return p.waitFor(); }
        finally { processo = null; }
    }
}
