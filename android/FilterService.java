package local.gpx.checks;

import android.app.*;
import android.content.*;
import android.net.*;
import android.os.*;
import android.system.OsConstants;
import com.xyj19.ydsjxy.adblock.RuleSet;
import com.xyj19.ydsjxy.adblock.TunPacket;
import java.io.*;
import java.util.concurrent.atomic.AtomicInteger;

// Only the synthetic resolver's /32 is routed here. The filter process itself
// stays outside the VPN, so DnsResolver uses the system's configured network.
public final class FilterService extends VpnService {
    static final String TARGET = "com.zjwh.android_wh_physicalfitness";
    static final String START = "local.gpx.checks.START_FILTER";
    static final String STOP = "local.gpx.checks.STOP_FILTER";
    static volatile boolean running;
    static volatile String message = "";
    static final AtomicInteger blocked = new AtomicInteger(), forwarded = new AtomicInteger();
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Object lock = new Object();
    private ParcelFileDescriptor iface;
    private FileOutputStream writer;
    private volatile boolean closed;
    private RuleSet rules;
    private static final String CHANNEL = "dns_local";
    private static final String DNS = "192.0.2.2";

    static boolean installed(Context c) {
        try {return c.getPackageManager().getApplicationInfo(TARGET,0).enabled;}
        catch (android.content.pm.PackageManager.NameNotFoundException e) {return false;}
    }
    private void notifyRunning() {
        getSystemService(NotificationManager.class).createNotificationChannel(
            new NotificationChannel(CHANNEL,"本地广告过滤",NotificationManager.IMPORTANCE_LOW));
        PendingIntent open = PendingIntent.getActivity(this,1,new Intent(this,MainActivity.class),
            PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT);
        PendingIntent stop = PendingIntent.getService(this,2,
            new Intent(this,FilterService.class).setAction(STOP),PendingIntent.FLAG_IMMUTABLE);
        startForeground(12,new Notification.Builder(this, CHANNEL)
            .setContentTitle("运动世界 · 本地广告过滤").setContentText("仅处理此应用的系统 DNS 查询")
            .setContentIntent(open).setOngoing(true).setSmallIcon(android.R.drawable.ic_lock_lock)
            .addAction(new Notification.Action.Builder(null,"关闭过滤",stop).build()).build());
    }
    @Override public int onStartCommand(Intent intent,int flags,int id) {
        if(intent==null || !START.equals(intent.getAction())) {
            shutdown(""); return START_NOT_STICKY;
        }
        if (iface!=null) return START_NOT_STICKY;
        try {
            notifyRunning();
            if(Build.VERSION.SDK_INT<29 || !installed(this) || prepare(this)!=null) {
                shutdown("请确认已安装运动世界并授权本地 VPN"); return START_NOT_STICKY;
            }
            rules=RuleSet.Companion.load(this);
            if (rules.getBlockCount()==0) throw new IOException();
            Builder builder=new Builder().setSession("运动世界广告过滤")
                .setMtu(1500).setBlocking(true).addAddress("192.0.2.1",32)
                .addDnsServer(DNS).addRoute(DNS,32).allowFamily(OsConstants.AF_INET6)
                .setMetered(false);
            builder.addAllowedApplication(TARGET);
            iface=builder.establish();
            if(iface==null) throw new IOException();
            writer=new FileOutputStream(iface.getFileDescriptor());
            FileInputStream reader=new FileInputStream(iface.getFileDescriptor());
            blocked.set(0); forwarded.set(0);
            closed=false; message=""; running=true;
            new Thread(()->readLoop(reader),"Local DNS").start();
        } catch(Exception e) {shutdown("未能建立本地 VPN，请检查系统授权和其他 VPN。");}
        return START_NOT_STICKY;
    }
    private void readLoop(FileInputStream reader) {
        byte[] packet=new byte[65535];
        try {
            while(!closed) {
                int n=reader.read(packet);
                if(n<0) break;
                if(n<28 || packet[9]!=17 || (packet[0]&0xf0)!=0x40) continue;
                TunPacket.Query q=TunPacket.INSTANCE.parseDnsQuery(packet,n);
                if(q==null || !DNS.equals(q.getServerIp().getHostAddress())) continue;
                if(rules.decide(q.getQuestion().getHost())==RuleSet.Decision.BLOCK) {
                    if(send(TunPacket.INSTANCE.buildBlockedReply(q))) blocked.incrementAndGet();
                } else forward(q);
            }
        } catch(IOException | RuntimeException e) { /* tear down on error */ }
        if(!closed) handler.post(()->{if(!closed)shutdown("过滤已中断，请重新开启。");});
    }
    private void forward(TunPacket.Query q) {
        byte[] request=q.getPayload();
        try {
            DnsResolver.getInstance().rawQuery(null,request,DnsResolver.FLAG_EMPTY,
                Runnable::run,null,new DnsResolver.Callback<byte[]>() {
                    @Override public void onAnswer(byte[] response,int rcode) {
                        if(closed) return;
                        if(response.length<12 || response.length>1472){ fail(q);return; }
                        response[0]=request[0]; response[1]=request[1];
                        if(send(TunPacket.INSTANCE.buildForwardedReply(q,response))) forwarded.incrementAndGet();
                    }
                    @Override public void onError(DnsResolver.DnsException e) {fail(q);}
                });
        } catch(RuntimeException e) {fail(q);}
    }
    private void fail(TunPacket.Query q) {
        if(closed) return;
        byte[] error=java.util.Arrays.copyOf(q.getPayload(),q.getQuestion().getQuestionEnd());
        error[2]=(byte)0x81; error[3]=(byte)0x82;
        java.util.Arrays.fill(error,6,12,(byte)0);
        send(TunPacket.INSTANCE.buildForwardedReply(q,error));
    }
    private boolean send(byte[] packet) {
        synchronized(lock) {
            if(closed) return false;
            try {writer.write(packet); return true;}
            catch(IOException e) {return false;}
        }
    }
    private void release() {
        closed=true; running=false;
        if(iface!=null) {try{iface.close();}catch(IOException ignored){} iface=null;}
        stopForeground(STOP_FOREGROUND_REMOVE);
    }
    private void shutdown(String reason) {message=reason;release();stopSelf();}
    @Override public void onRevoke(){handler.post(()->shutdown("VPN 授权已撤销或已被其他 VPN 替换。"));}
    @Override public void onDestroy(){release();super.onDestroy();}
}
