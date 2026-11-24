package com.screenlocker.poc;

import android.content.Context;
import android.net.wifi.WifiManager;
import android.util.Log;

import java.io.IOException;
import java.net.InetAddress;

import javax.jmdns.JmDNS;
import javax.jmdns.ServiceInfo;

/**
 * Advertises the web admin panel as "<hostname>.local" (spec 3.11) using
 * JmDNS rather than Android's built-in NsdManager. NsdManager only lets you
 * register a discoverable _http._tcp service entry — it does not let an app
 * control the actual mDNS hostname (A record) that a browser resolves when
 * someone types "<hostname>.local" directly into the address bar. JmDNS
 * implements the full mDNS responder itself, so the hostname passed to
 * JmDNS.create() is exactly what answers those A-record queries.
 */
public class MdnsAdvertiser {
    private static final String TAG = "MdnsAdvertiser";

    private static JmDNS jmdns;
    private static WifiManager.MulticastLock multicastLock;
    private static volatile String activeHostname;

    public static synchronized void start(Context context, String hostname, int port) {
        stop();
        String sanitized = sanitizeHostname(hostname);
        try {
            WifiManager wifi = (WifiManager) context.getApplicationContext()
                    .getSystemService(Context.WIFI_SERVICE);
            int ipInt = wifi.getConnectionInfo().getIpAddress();
            if (ipInt == 0) {
                Log.w(TAG, "No Wi-Fi IP yet — not starting mDNS");
                return;
            }
            byte[] bytes = {
                    (byte) (ipInt & 0xff), (byte) (ipInt >> 8 & 0xff),
                    (byte) (ipInt >> 16 & 0xff), (byte) (ipInt >> 24 & 0xff)
            };
            InetAddress addr = InetAddress.getByAddress(bytes);

            // mDNS multicast packets are dropped by the Wi-Fi radio's power-save
            // filtering unless something explicitly asks for them to pass through.
            multicastLock = wifi.createMulticastLock("screenlocker-mdns");
            multicastLock.setReferenceCounted(true);
            multicastLock.acquire();

            jmdns = JmDNS.create(addr, sanitized);
            ServiceInfo info = ServiceInfo.create(
                    "_http._tcp.local.", sanitized, port, "Screen Locker admin panel");
            jmdns.registerService(info);
            activeHostname = sanitized;
            Log.i(TAG, "mDNS advertising as " + sanitized + ".local:" + port
                    + " (" + addr.getHostAddress() + ")");
        } catch (IOException e) {
            Log.e(TAG, "Failed to start mDNS", e);
            releaseLock();
            jmdns = null;
            activeHostname = null;
        }
    }

    public static synchronized void stop() {
        if (jmdns != null) {
            try {
                jmdns.close();
            } catch (IOException e) {
                Log.e(TAG, "Failed to stop mDNS", e);
            }
            jmdns = null;
        }
        releaseLock();
        activeHostname = null;
    }

    private static void releaseLock() {
        if (multicastLock != null) {
            if (multicastLock.isHeld()) multicastLock.release();
            multicastLock = null;
        }
    }

    /** Non-null only while actively advertising; null if off or failed to start. */
    public static String getActiveHostname() {
        return activeHostname;
    }

    /**
     * mDNS hostnames are a single DNS label: lowercase letters, digits, and
     * hyphens, 1-63 chars, can't start/end with a hyphen. Anything else in
     * what the parent typed gets folded into that shape rather than rejected
     * outright, so the dashboard field "just works" for reasonable input.
     */
    static String sanitizeHostname(String raw) {
        if (raw == null) return "screenlocker";
        String cleaned = raw.trim().toLowerCase(java.util.Locale.US).replaceAll("[^a-z0-9-]", "-");
        cleaned = cleaned.replaceAll("-{2,}", "-").replaceAll("^-+|-+$", "");
        if (cleaned.isEmpty()) return "screenlocker";
        return cleaned.length() > 63 ? cleaned.substring(0, 63) : cleaned;
    }
}
