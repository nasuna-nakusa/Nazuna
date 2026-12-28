package br.vitor.nasuna.fila;
import android.app.*;
import android.content.*;
import android.os.*;
import android.webkit.*;
import android.widget.Toast;
public class MainActivity extends Activity {
 public void onCreate(Bundle b){
  super.onCreate(b);
  WebView w=new WebView(this);
  w.setOnApplyWindowInsetsListener((v,i)->{
   v.setPadding(i.getSystemWindowInsetLeft(),i.getSystemWindowInsetTop(),i.getSystemWindowInsetRight(),i.getSystemWindowInsetBottom());return i;
  });
  setContentView(w);
  w.setWebViewClient(new WebViewClient(){
   public boolean shouldOverrideUrlLoading(WebView v,WebResourceRequest r){return true;}
  });
  w.setWebChromeClient(new WebChromeClient());
  w.getSettings().setBlockNetworkLoads(true);
  w.getSettings().setAllowContentAccess(false);
  w.getSettings().setAllowFileAccess(false);
  w.getSettings().setJavaScriptEnabled(true);
  w.addJavascriptInterface(new Object(){
   @JavascriptInterface public String state(){return Fila.status;}
   @JavascriptInterface public void run(String a,String list,int dest){
    runOnUiThread(()->{
     if(a.equals("stop")){Fila.cancel=true;return;}
     if(Fila.busy){Toast.makeText(MainActivity.this,"Aguarde o fim da fila",Toast.LENGTH_SHORT).show();return;}
     if(a.equals("start")&&getSharedPreferences("q",0).contains("items")){
      new AlertDialog.Builder(MainActivity.this).setMessage("Substituir a fila pendente?").setNegativeButton("Voltar",null).setPositiveButton("Substituir",(d,i)->start(a,list,dest)).show();
     }else start(a,list,dest);
    });
   }
  },"Native");
  w.loadUrl("file:///android_asset/index.html");
  if(Build.VERSION.SDK_INT>=33&&checkSelfPermission("android.permission.POST_NOTIFICATIONS")!=android.content.pm.PackageManager.PERMISSION_GRANTED)
   requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"},1);
 }
 void start(String a,String list,int dest){
  if(Fila.busy)return;
  Fila.busy=true;Fila.cancel=false;Fila.input=list;
  try{startForegroundService(new Intent(this,Fila.class).setAction(a).putExtra("dest",dest));}
  catch(RuntimeException e){Fila.busy=false;Toast.makeText(this,"Não foi possível iniciar",Toast.LENGTH_LONG).show();}
 }
}
