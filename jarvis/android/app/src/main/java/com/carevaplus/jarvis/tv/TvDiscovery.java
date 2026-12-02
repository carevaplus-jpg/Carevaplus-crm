package com.carevaplus.jarvis.tv;

import android.content.Context;
import android.net.nsd.NsdManager;
import android.net.nsd.NsdServiceInfo;
import android.net.wifi.WifiManager;
import android.os.Handler;
import android.os.Looper;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

/** Finds Android TVs on the Wi-Fi (mDNS service _androidtvremote2._tcp). */
public final class TvDiscovery {
    private TvDiscovery() {}

    /** A TV on the network: its name and its IP address literal. */
    public static final class FoundTv {
        public final String name;
        public final String host;

        FoundTv(String name, String host) {
            this.name = name;
            this.host = host;
        }
    }

    private static final String SERVICE_TYPE = "_androidtvremote2._tcp.";

    /** Looks for timeoutMs, then calls back once on the main thread with every TV found (maybe none). */
    public static void find(Context context, int timeoutMs, Consumer<List<FoundTv>> done) {
        Context app = context.getApplicationContext();
        Handler main = new Handler(Looper.getMainLooper());
        NsdManager nsd = (NsdManager) app.getSystemService(Context.NSD_SERVICE);
        if (nsd == null) {
            main.post(() -> done.accept(new ArrayList<>()));
            return;
        }
        WifiManager wifi = (WifiManager) app.getSystemService(Context.WIFI_SERVICE);
        WifiManager.MulticastLock lock = wifi == null ? null : wifi.createMulticastLock("jarvis-tv");
        if (lock != null) {
            lock.setReferenceCounted(false);
            try { lock.acquire(); } catch (RuntimeException e) { lock = null; }
        }
        final WifiManager.MulticastLock held = lock;

        final List<FoundTv> found = new ArrayList<>();
        final ArrayDeque<NsdServiceInfo> queue = new ArrayDeque<>();
        final boolean[] resolving = {false};
        final boolean[] finished = {false};

        final Runnable[] next = new Runnable[1];
        final NsdManager.ResolveListener resolver = new NsdManager.ResolveListener() {
            @Override public void onResolveFailed(NsdServiceInfo info, int code) {
                main.post(() -> { resolving[0] = false; next[0].run(); });
            }
            @Override public void onServiceResolved(NsdServiceInfo info) {
                main.post(() -> {
                    resolving[0] = false;
                    if (!finished[0] && info.getHost() != null) {
                        String host = preferIpv4(info).getHostAddress();
                        boolean dup = false;
                        for (FoundTv t : found) if (t.host.equals(host)) dup = true;
                        if (!dup) found.add(new FoundTv(info.getServiceName(), host));
                    }
                    next[0].run();
                });
            }
        };
        next[0] = () -> {
            if (finished[0] || resolving[0] || queue.isEmpty()) return;
            resolving[0] = true;
            try {
                nsd.resolveService(queue.poll(), resolver); // one at a time: older Android refuses overlap
            } catch (RuntimeException e) {
                resolving[0] = false;
            }
        };

        final NsdManager.DiscoveryListener listener = new NsdManager.DiscoveryListener() {
            @Override public void onStartDiscoveryFailed(String type, int code) {}
            @Override public void onStopDiscoveryFailed(String type, int code) {}
            @Override public void onDiscoveryStarted(String type) {}
            @Override public void onDiscoveryStopped(String type) {}
            @Override public void onServiceFound(NsdServiceInfo info) {
                main.post(() -> { queue.add(info); next[0].run(); });
            }
            @Override public void onServiceLost(NsdServiceInfo info) {}
        };
        try {
            nsd.discoverServices(SERVICE_TYPE, NsdManager.PROTOCOL_DNS_SD, listener);
        } catch (RuntimeException e) {
            if (held != null && held.isHeld()) held.release();
            main.post(() -> done.accept(new ArrayList<>()));
            return;
        }
        main.postDelayed(() -> {
            finished[0] = true;
            try { nsd.stopServiceDiscovery(listener); } catch (RuntimeException ignored) { /* already stopped */ }
            if (held != null && held.isHeld()) held.release();
            done.accept(found);
        }, timeoutMs);
    }

    /** Blocking: the IP address of the TV called {@code name}, or null. Not for the main thread. */
    public static String findHost(Context context, String name, int timeoutMs) {
        CountDownLatch latch = new CountDownLatch(1);
        String[] result = {null};
        find(context, timeoutMs, list -> {
            for (FoundTv t : list) if (t.name.equals(name)) result[0] = t.host;
            latch.countDown();
        });
        try {
            latch.await(timeoutMs + 2000L, TimeUnit.MILLISECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        return result[0];
    }

    /** An IPv4 address of the TV when NSD offers one (Android 14+ lists them all); else the one it gave. */
    private static java.net.InetAddress preferIpv4(NsdServiceInfo info) {
        if (android.os.Build.VERSION.SDK_INT >= 34) {
            for (java.net.InetAddress a : info.getHostAddresses()) {
                if (a instanceof java.net.Inet4Address) return a;
            }
        }
        return info.getHost();
    }
}
