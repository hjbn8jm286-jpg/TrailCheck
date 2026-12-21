package local.gpx.checks;

import android.app.Activity;
import android.app.AlertDialog;
import android.net.VpnService;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import org.json.JSONObject;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.view.View;
import android.webkit.*;
import android.widget.FrameLayout;
import java.io.*;

public final class MainActivity extends Activity {
    private ValueCallback<Uri[]> picker;
    private WebView view;

    private final Handler handler=new Handler(Looper.getMainLooper());
    private final Runnable refresh=new Runnable() {
        public void run() {
            boolean active=FilterService.running;
            String msg=FilterService.message;
            if(Build.VERSION.SDK_INT<29)msg="过滤功能需要 Android 10 或以上版本。";
            else if(!FilterService.installed(MainActivity.this))msg="未检测到运动世界，请先安装并启用官方应用。";
            view.evaluateJavascript("window.updateDNS && window.updateDNS("+active+","+
                FilterService.blocked.get()+","+FilterService.forwarded.get()+","+
                JSONObject.quote(msg)+")",null);
            updateRun();
            handler.postDelayed(this,1000);
        }
    };
    @Override protected void onResume(){super.onResume();handler.post(refresh);}
    @Override protected void onPause(){handler.removeCallbacks(refresh);super.onPause();}
    private int seen=-1;
    private long selection=0;
    private void updateRun() {
        Runs store=Runs.get(this);
        try {
            String data=seen==store.revision?"null":store.json(selection);
            view.evaluateJavascript("window.renderRun && window.renderRun("+data+","+RunService.live+","+
                RunService.elapsed()+","+JSONObject.quote(RunService.info())+")",null);
            seen=store.revision;
        } catch (Exception e){RunService.status="读取记录失败";}
    }
    private boolean fine(){
        return checkSelfPermission(android.Manifest.permission.ACCESS_FINE_LOCATION)==
            android.content.pm.PackageManager.PERMISSION_GRANTED;
    }
    private void startRun(){
        if(RunService.live)return;
        selection=0;seen=-1;
        try{startForegroundService(new Intent(this,RunService.class).setAction("start"));}
        catch(RuntimeException e){RunService.status="无法启动，请保持应用在前台并重试。";}
    }
    private void runAction(){
        if(RunService.live){
            startService(new Intent(this,RunService.class).setAction("stop"));
            selection=0;seen=-1;
            return;
        }
        if(fine()){startRun();return;}
        new AlertDialog.Builder(this).setTitle("开始记录户外轨迹？")
            .setMessage("需要精确定位来计算距离。记录时锁屏仍会使用 GPS，结束后停止定位。轨迹仅存本机，可在历史记录中删除。")
            .setNegativeButton("取消",null).setPositiveButton("继续",(d,i)->{
                String coarse=android.Manifest.permission.ACCESS_COARSE_LOCATION;
                String precise=android.Manifest.permission.ACCESS_FINE_LOCATION;
                requestPermissions(Build.VERSION.SDK_INT>=33?
                    new String[]{precise,coarse,android.Manifest.permission.POST_NOTIFICATIONS}:
                    new String[]{precise,coarse},45);
            }).show();
    }
    @Override public void onRequestPermissionsResult(int req,String[] perms,int[] grants){
        super.onRequestPermissionsResult(req,perms,grants);
        if(req!=45)return;
        if(fine())startRun();
        else new AlertDialog.Builder(this).setTitle("需要精确定位")
            .setMessage("未开始记录。请在权限设置中允许使用期间访问精确位置。")
            .setNegativeButton("返回",null)
            .setPositiveButton("应用设置",(d,i)->startActivity(new Intent(
                android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,Uri.parse("package:"+getPackageName())))).show();
    }
    private void selectRun(Uri uri){
        if(RunService.live)return;
        final long item;
        try{item=Long.parseLong(uri.getLastPathSegment());}catch(Exception e){return;}
        if(item<=0)return;
        if(uri.getPath().startsWith("/delete/")){
            new AlertDialog.Builder(this).setTitle("删除这次记录？")
                .setMessage("本次轨迹和里程将从本机删除，累计距离也会更新。")
                .setNegativeButton("取消",null).setPositiveButton("删除",(d,i)->{
                    Runs.get(this).remove(item);selection=0;seen=-1;RunService.status="";updateRun();
                }).show();
        } else {selection=item;seen=-1;RunService.status="";updateRun();}
    }

    private void enable(){
        try {startForegroundService(new Intent(this,FilterService.class).setAction(FilterService.START));}
        catch(RuntimeException ex){FilterService.message="无法启动过滤服务，请检查系统设置。";}
    }
    private void toggle(){
        if(FilterService.running){
            startService(new Intent(this,FilterService.class).setAction(FilterService.STOP)); return;
        }
        if(Build.VERSION.SDK_INT<29 || !FilterService.installed(this))return;
        new AlertDialog.Builder(this).setTitle("开启运动世界广告过滤？")
            .setMessage("仅在本机处理运动世界的系统 DNS 查询，其他应用不经过此 VPN。开启会替换正在使用的 VPN。不会安装证书或读取 HTTPS 内容。")
            .setNegativeButton("取消",null).setPositiveButton("继续",(d,i)->{
                try{
                    Intent consent=VpnService.prepare(this);
                    if(consent==null)enable(); else startActivityForResult(consent,44);
                }catch(RuntimeException e){FilterService.message="系统暂不允许建立 VPN。";}
            }).show();
    }
    @Override public void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().getDecorView().setSystemUiVisibility(
            View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
        getWindow().setStatusBarColor(0xfff3f6f4);
        getWindow().setNavigationBarColor(0xfff3f6f4);
        FrameLayout root = new FrameLayout(this);
        view = new WebView(this);
        root.addView(view);
        if (android.os.Build.VERSION.SDK_INT >= 35) {
            root.setOnApplyWindowInsetsListener((v,w) -> {
                android.graphics.Insets in = w.getInsets(android.view.WindowInsets.Type.systemBars()
                    | android.view.WindowInsets.Type.displayCutout());
                v.setPadding(in.left,in.top,in.right,in.bottom);
                return android.view.WindowInsets.CONSUMED;
            });
        }
        setContentView(root);
        WebSettings s = view.getSettings();
        s.setBlockNetworkLoads(true);
        s.setAllowFileAccess(false);
        s.setAllowContentAccess(false);
        s.setJavaScriptEnabled(true);
        view.setWebViewClient(new WebViewClient() {
            @Override public void onPageFinished(WebView w,String url){seen=-1;updateRun();}
            @Override public boolean shouldOverrideUrlLoading(WebView w, WebResourceRequest r) {
                if(!r.isForMainFrame() || !r.hasGesture()) return true;
                String link=r.getUrl().toString();
                if(link.equals("https://offline.invalid/run")) runAction();
                else if(link.startsWith("https://offline.invalid/select/")||link.startsWith("https://offline.invalid/delete/"))selectRun(r.getUrl());
                else if(link.equals("https://offline.invalid/toggle")) toggle();
                else if(link.equals("https://github.com/xyj19/ydsjxy-adblock")) {
                    try {startActivity(new Intent(Intent.ACTION_VIEW,r.getUrl()));}
                    catch(android.content.ActivityNotFoundException ignored){
                        new AlertDialog.Builder(MainActivity.this).setTitle("规则来源").setMessage(link).setPositiveButton("确定",null).show();
                    }
                }
                return true;
            }
        });
        view.setWebChromeClient(new WebChromeClient(){
            @Override public boolean onShowFileChooser(WebView w, ValueCallback<Uri[]> result, FileChooserParams opts) {
                if (picker!=null) picker.onReceiveValue(null);
                picker=result;
                Intent choose=new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("*/*")
                    .addCategory(Intent.CATEGORY_OPENABLE).putExtra(Intent.EXTRA_LOCAL_ONLY,true);
                try { startActivityForResult(choose,43); }
                catch (android.content.ActivityNotFoundException e) { picker=null; result.onReceiveValue(null); }
                return true;
            }
        });
        try (InputStream in=getAssets().open("index.html"); ByteArrayOutputStream out=new ByteArrayOutputStream()) {
            byte[] bytes=new byte[8192];
            int n;
            while((n=in.read(bytes))!=-1) out.write(bytes,0,n);
            view.loadDataWithBaseURL("https://offline.invalid/",out.toString("UTF-8"),"text/html","UTF-8",null);
        } catch(IOException e) { throw new IllegalStateException(e); }
    }

    @Override protected void onActivityResult(int request,int result,Intent data) {
        super.onActivityResult(request,result,data);
        if(request==44) {
            if(result==RESULT_OK) enable(); else FilterService.message="未获 VPN 授权，过滤保持关闭。";
        }
        if(request==43 && picker!=null) {
            Uri uri=(result==RESULT_OK && data!=null) ? data.getData() : null;
            picker.onReceiveValue(uri!=null && "content".equals(uri.getScheme()) ? new Uri[]{uri}:null);
            picker=null;
        }
    }
    @Override protected void onDestroy(){
        if(picker!=null) picker.onReceiveValue(null);
        view.destroy();
        super.onDestroy();
    }
}
