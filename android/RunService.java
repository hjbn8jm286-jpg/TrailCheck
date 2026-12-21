package local.gpx.checks;

import android.app.*;
import android.content.*;
import android.location.*;
import android.os.*;
import java.util.Locale;

public final class RunService extends Service implements LocationListener {
    static boolean live;
    static long id,base;
    static String status="";
    static long lastSignal;
    private LocationManager gps;
    private final Meter meter=new Meter();
    private long start,notified;
    private static final String CHANNEL="run_tracking";
    static long elapsed(){return live?SystemClock.elapsedRealtime()-base:0;}
    static String info(){
        if(live && lastSignal>0 && SystemClock.elapsedRealtime()-lastSignal>15000)
            return "GPS 信号中断，等待重新定位";
        return status;
    }
    public IBinder onBind(Intent i){return null;}
    private Notification notification(){
        PendingIntent open=PendingIntent.getActivity(this,21,new Intent(this,MainActivity.class)
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),PendingIntent.FLAG_IMMUTABLE);
        PendingIntent stop=PendingIntent.getService(this,22,new Intent(this,RunService.class)
            .setAction("stop"),PendingIntent.FLAG_IMMUTABLE);
        return new Notification.Builder(this,CHANNEL)
            .setContentTitle("正在记录户外轨迹")
            .setContentText(String.format(Locale.ROOT,"%.3f 公里 · %d 个轨迹点",meter.metres/1000,meter.points))
            .setContentIntent(open).setSmallIcon(android.R.drawable.ic_menu_mylocation)
            .setOnlyAlertOnce(true).setOngoing(true)
            .addAction(new Notification.Action.Builder(null,"结束并保存",stop).build()).build();
    }
    @Override public int onStartCommand(Intent i,int f,int seq) {
        if(i==null||!"start".equals(i.getAction())){end();return START_NOT_STICKY;}
        if(live)return START_NOT_STICKY;
        try{
            getSystemService(NotificationManager.class).createNotificationChannel(
                new NotificationChannel(CHANNEL,"户外轨迹记录",NotificationManager.IMPORTANCE_LOW));
            startForeground(23,notification());
            gps=getSystemService(LocationManager.class);
            if(gps==null||!gps.isProviderEnabled(LocationManager.GPS_PROVIDER)){
                status="请在系统设置中开启定位后再开始";end();return START_NOT_STICKY;
            }
            start=System.currentTimeMillis();
            base=SystemClock.elapsedRealtime();id=0;lastSignal=0;
            gps.requestLocationUpdates(LocationManager.GPS_PROVIDER,1000L,0f,this,Looper.getMainLooper());
            live=true;status="等待 GPS 定位，请到室外开阔处";
            Runs.get(this).revision++;
        }catch(RuntimeException e){status="无法启动记录，请检查精确定位权限";end();}
        return START_NOT_STICKY;
    }
    @Override public void onLocationChanged(Location p){
        if(!live)return;
        long t=p.getElapsedRealtimeNanos()/1000000L,now=SystemClock.elapsedRealtime();
        if(t<base||now-t>10000||t>now+1000)return;
        if(p.isFromMockProvider()){status="未使用模拟定位数据";return;}
        if(!p.hasAccuracy()||p.getAccuracy()>25){status="定位精度较低，暂不计入";return;}
        lastSignal=now;
        status="GPS 精度约 "+Math.round(p.getAccuracy())+" 米 · 仅保存在本机";
        int kind=meter.sample(t,p.getLatitude(),p.getLongitude(),p.getAccuracy(),p.hasSpeed()?p.getSpeed():-1);
        if(kind==Meter.SKIP)return;
        try{
            id=Runs.get(this).record(id,start,elapsed(),meter,kind==Meter.FIRST);
            if(now-notified>5000){getSystemService(NotificationManager.class).notify(23,notification());notified=now;}
        }catch(RuntimeException e){end();status="保存中断，请检查可用存储空间";}
    }
    @Override public void onProviderDisabled(String provider){meter.gap();status="系统定位已关闭，暂停累计";lastSignal=0;}
    @Override public void onProviderEnabled(String provider){meter.gap();status="正在重新定位";}
    @Override public void onStatusChanged(String name,int status,Bundle b){}
    private void finish(){
        if(gps!=null)try{gps.removeUpdates(this);}catch(SecurityException ignored){}
        if(live){
            long ms=elapsed();live=false;
            status=id==0?"本次没有有效定位，未保存":"轨迹已保存在本机";
            try{Runs.get(this).finish(id,ms);}catch(RuntimeException e){status="未能保存最终时长";}
        }
        stopForeground(STOP_FOREGROUND_REMOVE);
    }
    private void end(){finish();stopSelf();}
    @Override public void onDestroy(){finish();super.onDestroy();}
}
