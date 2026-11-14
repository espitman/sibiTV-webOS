package com.sibitv.admin;

import android.app.*;
import android.content.*;
import android.content.pm.ServiceInfo;
import android.os.*;
import android.net.wifi.WifiManager;
import android.net.nsd.NsdManager;
import android.net.nsd.NsdServiceInfo;

public final class MediaService extends Service {
    static volatile boolean running;
    static volatile String failure = "";
    private MediaServer server;
    private PowerManager.WakeLock wakeLock;
    private WifiManager.WifiLock wifiLock;
    private NsdManager nsd;
    private NsdManager.RegistrationListener registration;
    @Override public void onCreate() {
        super.onCreate();
        NotificationManager manager = getSystemService(NotificationManager.class);
        manager.createNotificationChannel(new NotificationChannel("server", "Media server", NotificationManager.IMPORTANCE_LOW));
        PendingIntent open = PendingIntent.getActivity(this, 0, new Intent(this, MainActivity.class), PendingIntent.FLAG_IMMUTABLE);
        PendingIntent stop = PendingIntent.getService(this, 1, new Intent(this, MediaService.class).setAction("STOP"), PendingIntent.FLAG_IMMUTABLE);
        Notification notification = new Notification.Builder(this, "server").setContentTitle("SibiTV media server")
            .setContentText("Sharing your library on this network").setSmallIcon(android.R.drawable.ic_media_play)
            .setContentIntent(open).setOngoing(true).addAction(new Notification.Action.Builder(null, "Stop server", stop).build()).build();
        if (Build.VERSION.SDK_INT >= 29) startForeground(1, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC); else startForeground(1, notification);
        new Thread(() -> {
            try {
                MediaServer candidate = new MediaServer(this); candidate.start();
                synchronized (this) {
                    if (destroyed) { candidate.stop(); return; }
                    server = candidate; running = true; failure = "";
                    wakeLock = getSystemService(PowerManager.class).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "SibiTV:Server"); wakeLock.acquire(6 * 60 * 60 * 1000L);
                    WifiManager wifi = (WifiManager)getApplicationContext().getSystemService(WIFI_SERVICE);
                    wifiLock = wifi.createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "SibiTV:WiFi"); wifiLock.acquire();
                    advertise();
                }
            } catch (Exception ex) { failure = "Server could not start. Port 8191 may be in use."; stopSelf(); }
        }, "SibiTV-start").start();
    }
    private boolean destroyed;
    private void advertise() {
        try {
            nsd = getSystemService(NsdManager.class);
            NsdServiceInfo info = new NsdServiceInfo(); info.setServiceName("SibiTV Phone");
            info.setServiceType("_sibitv._tcp."); info.setPort(Credentials.PORT);
            info.setAttribute("id", Credentials.get(this,"serverId")); info.setAttribute("api", "1"); info.setAttribute("dav", "/dav/");
            registration = new NsdManager.RegistrationListener() {
                public void onServiceRegistered(NsdServiceInfo info) {}
                public void onRegistrationFailed(NsdServiceInfo info, int error) {}
                public void onServiceUnregistered(NsdServiceInfo info) {}
                public void onUnregistrationFailed(NsdServiceInfo info, int error) {}
            };
            nsd.registerService(info, NsdManager.PROTOCOL_DNS_SD, registration);
        } catch (RuntimeException ignored) { /* Direct IP connection remains available. */ }
    }
    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && "STOP".equals(intent.getAction())) stopSelf();
        return START_NOT_STICKY;
    }
    @Override public void onTimeout(int startId, int fgsType) { failure = "Android stopped the sharing session. Open the app to restart it."; stopSelf(); }
    @Override public synchronized void onDestroy() {
        destroyed = true; running = false;
        if (server != null) server.stop();
        if (nsd != null && registration != null) try { nsd.unregisterService(registration); } catch (RuntimeException ignored) {}
        if (wakeLock != null && wakeLock.isHeld()) wakeLock.release();
        if (wifiLock != null && wifiLock.isHeld()) wifiLock.release();
        super.onDestroy();
    }
    @Override public IBinder onBind(Intent intent) { return null; }
}
