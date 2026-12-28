package br.vitor.nasuna.fila;
import android.app.*;
import android.content.*;
import android.os.*;
import android.net.Uri;
import android.content.ContentValues;
import android.provider.MediaStore;
import java.io.*;
import java.net.*;
import java.util.*;
import java.util.concurrent.*;
import org.json.*;
public class Fila extends Service {
 static volatile boolean busy,cancel;
 static volatile String input,status="[0,\"Pronto\"]";
 SharedPreferences prefs;
 Map<Integer,String> pending=new LinkedHashMap<>();
 int total,done,dest;
 String error="";
 NotificationManager nm;
 public IBinder onBind(Intent i){return null;}
 Notification note(String msg){
  return new Notification.Builder(this,"fila").setSmallIcon(android.R.drawable.stat_sys_download)
   .setContentTitle("NASUNA").setContentText(msg).setProgress(total,done,total==0)
   .setContentIntent(PendingIntent.getActivity(this,0,new Intent(this,MainActivity.class),PendingIntent.FLAG_IMMUTABLE)).build();
 }
 public int onStartCommand(Intent i,int flags,int id){
  nm=getSystemService(NotificationManager.class);
  nm.createNotificationChannel(new NotificationChannel("fila","Downloads",NotificationManager.IMPORTANCE_LOW));
  startForeground(10,note("Preparando"));
  prefs=getSharedPreferences("q",0);
  new Thread(()->{
   try{
    boolean fresh="start".equals(i.getAction());
    JSONArray items=new JSONArray(fresh?input:prefs.getString("items","[]"));
    dest=fresh?i.getIntExtra("dest",0):prefs.getInt("dest",0);
    total=items.length();
    for(int k=0;k<total;k++)pending.put(k,items.getString(k));
    save();show("Baixando");
    ExecutorService pool=Executors.newFixedThreadPool(2);
    for(Map.Entry<Integer,String> entry:new LinkedHashMap<>(pending).entrySet())
     pool.submit(()->fetch(entry.getKey(),entry.getValue()));
    pool.shutdown();pool.awaitTermination(Long.MAX_VALUE,TimeUnit.MILLISECONDS);
    show(total==0?"Sem pendências":pending.isEmpty()?"Concluído":cancel?"Cancelado":"Pendentes: "+pending.size());
   }catch(Exception e){show("Falha ao processar a fila");}
   new Handler(Looper.getMainLooper()).post(()->{stopForeground(true);stopSelf(id);busy=false;});
  }).start();
  return START_NOT_STICKY;
 }
 public void onTimeout(int id,int type){cancel=true;stopSelf();}
 void save(){
  SharedPreferences.Editor ed=prefs.edit().putInt("dest",dest);
  if(pending.isEmpty())ed.remove("items");else ed.putString("items",new JSONArray(pending.values()).toString());
  ed.commit();
 }
 synchronized void show(String msg){
  String s=msg+" · "+done+"/"+total;
  status=new JSONArray().put(total==0?0:100L*done/total).put(s+error).toString();
  nm.notify(10,note(s));
 }
 void fetch(int key,String url){
  for(int n=0;n<4&&!cancel;n++){
   try{
    copy(url);
    synchronized(this){pending.remove(key);done++;save();show("Baixando");}
    return;
   }catch(Exception e){
    if(n==3){synchronized(this){error=" • Item "+(key+1)+" ("+(e.getMessage()!=null&&e.getMessage().matches("HTTP [0-9]+")?e.getMessage():"falha na cópia")+")";}return;}
    for(int t=0;t<(10<<n)&&!cancel;t++)SystemClock.sleep(100);
   }
  }
 }
 void copy(String link)throws Exception{
  URL u=new URL(link);
  if(!"https".equals(u.getProtocol()))throw new IOException();
  HttpURLConnection c=(HttpURLConnection)u.openConnection();
  Uri uri=null;File file=null;boolean owned=false,ok=false;
  try{
   c.setConnectTimeout(12000);c.setReadTimeout(15000);
   c.setRequestProperty("Accept-Encoding","identity");
   int code=c.getResponseCode();
   if(code!=200)throw new IOException("HTTP "+code);
   String type=c.getContentType();
   if(type==null||!(type.startsWith("audio/")||type.startsWith("application/octet-stream")||type.startsWith("application/ogg")))throw new IOException();
   String name=Uri.parse(link).getLastPathSegment().replaceAll("[^\\p{L}\\p{N} ._()-]","_");
   String ext=name.substring(name.lastIndexOf('.')+1).toLowerCase(Locale.ROOT);
   String mime=android.webkit.MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext);
   if(mime==null)mime="audio/"+ext;
   ContentResolver r=getContentResolver();
   ContentValues v=new ContentValues();
   if(dest==0){
    v.put("_display_name",name);v.put("relative_path","Music/NASUNA");v.put("mime_type",mime);v.put("is_pending",1);
    uri=r.insert(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,v);
    if(uri==null)throw new IOException();
   }else{
    File dir=getExternalFilesDir(Environment.DIRECTORY_MUSIC);
    if(dir==null)throw new IOException();
    file=new File(dir,name);
    for(int k=2;!file.createNewFile();k++)file=new File(dir,k+"-"+name);
    owned=true;
   }
   long size=0;
   try(InputStream in=c.getInputStream();OutputStream out=file==null?r.openOutputStream(uri):new FileOutputStream(file)){
    byte[] buf=new byte[65536];int len;
    while(!cancel&&(len=in.read(buf))!=-1){out.write(buf,0,len);size+=len;}
   }
   if(cancel||size==0||(c.getContentLengthLong()>=0&&size!=c.getContentLengthLong()))throw new IOException();
   if(uri!=null){v.clear();v.put("is_pending",0);if(r.update(uri,v,null,null)!=1)throw new IOException();}
   ok=true;
  }finally{
   c.disconnect();
   if(!ok&&uri!=null)getContentResolver().delete(uri,null,null);
   if(!ok&&file!=null&&owned)file.delete();
  }
 }
}
