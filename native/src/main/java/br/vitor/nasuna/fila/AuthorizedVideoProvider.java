package br.vitor.nasuna.fila;

import android.content.Context;
import com.yausername.youtubedl_android.YoutubeDL;
import com.yausername.youtubedl_android.YoutubeDLRequest;
import com.yausername.ffmpeg.FFmpeg;
import java.io.*;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.util.concurrent.*;

/** Independent provider for creator-authorized video. Uses no account, cookies or access-control bypass. */
final class AuthorizedVideoProvider {
    private static boolean initialized;
    private static synchronized void init(Context c) throws Exception {
        if (!initialized) {
            YoutubeDL.getInstance().init(c.getApplicationContext());
            FFmpeg.getInstance().init(c.getApplicationContext());
            initialized=true;
        }
    }
    static HttpFileDownloader.Result download(Context c, QueueItem item, File part,
            HttpFileDownloader.ProgressListener listener, HttpFileDownloader.CancelCheck cancel) throws IOException {
        String url=AuthorizedVideoLink.canonical(item.url), format=item.requestedFormat;
        if (!AuthorizedVideoLink.allowed(url,format,true)) throw new IOException("Link ou formato inválido");
        File work=new File(part.getParentFile(),"video-"+item.id);
        String processId="nasuna-video-"+item.id;
        ScheduledExecutorService watcher=Executors.newSingleThreadScheduledExecutor();
        try {
            if(cancel.isCancelled()) throw new HttpFileDownloader.CancelledException();
            if (!work.isDirectory() && !work.mkdirs()) throw new IOException("Não foi possível criar pasta temporária");
            init(c);
            YoutubeDLRequest request=new YoutubeDLRequest(url);
            request.addOption("--ignore-config");
            request.addOption("--no-playlist");
            request.addOption("--no-mtime");
            request.addOption("--socket-timeout","20");
            request.addOption("--retries","2");
            request.addOption("--fragment-retries","2");
            request.addOption("-o",new File(work,"media.%(ext)s").getAbsolutePath());
            if ("mp4".equals(format)) {
                request.addOption("-f","bestvideo[ext=mp4]+bestaudio[ext=m4a]/best[ext=mp4]");
                request.addOption("--merge-output-format","mp4");
            } else {
                request.addOption("-f","bestaudio/best");
                request.addOption("--extract-audio");
                request.addOption("--audio-format","mp3");
            }
            if(cancel.isCancelled()) throw new HttpFileDownloader.CancelledException();
            watcher.scheduleAtFixedRate(() -> {
                if(cancel.isCancelled()) {
                    try { YoutubeDL.getInstance().destroyProcessById(processId); } catch(Exception ignored) {}
                }
            },0,250,TimeUnit.MILLISECONDS);
            YoutubeDL.getInstance().execute(request,processId,(progress, eta, line) -> {
                long bytes=0;
                File[] current=work.listFiles();
                if(current!=null) for(File file:current) if(file.isFile()) bytes+=file.length();
                listener.onProgress(bytes,-1,1);
                return kotlin.Unit.INSTANCE;
            });
            if(cancel.isCancelled()) throw new HttpFileDownloader.CancelledException();
            File output=new File(work,"media."+format);
            if(!output.isFile()||output.length()==0) throw new IOException("O provedor não produziu o formato solicitado");
            MessageDigest digest=MessageDigest.getInstance("SHA-256");
            try(InputStream in=new FileInputStream(output)) {
                byte[] head=new byte[16];
                int n=in.read(head);
                if(n<12 || !("mp4".equals(format)?VideoIdentifiers.isMp4Header(head):AudioIdentifiers.isLikelyAudio(format,head)))
                    throw new IOException("Arquivo de mídia inválido");
                digest.update(head,0,n);
                byte[] buf=new byte[32768];
                while((n=in.read(buf))!=-1) {
                    if(cancel.isCancelled()) throw new HttpFileDownloader.CancelledException();
                    digest.update(buf,0,n);
                }
            }
            Files.move(output.toPath(),part.toPath(),java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            HttpFileDownloader.Result r=new HttpFileDownloader.Result();
            r.extension=format; r.mimeType="mp4".equals(format)?"video/mp4":"audio/mpeg";
            r.fileName=output.getName(); r.finalUrl=url; r.bytes=part.length();
            StringBuilder hex=new StringBuilder(); for(byte b:digest.digest()) hex.append(String.format(java.util.Locale.ROOT,"%02x",b & 255));
            r.sha256=hex.toString(); return r;
        } catch(Exception e) {
            if(cancel.isCancelled() || e instanceof HttpFileDownloader.CancelledException) throw new HttpFileDownloader.CancelledException();
            if(e instanceof IOException) throw (IOException)e;
            throw new IOException("O provedor de vídeo não conseguiu obter conteúdo disponível para download.",e);
        } finally {
            watcher.shutdownNow();
            File[] files=work.listFiles();
            if(files!=null) for(File file:files) file.delete();
            work.delete();
        }
    }
}
