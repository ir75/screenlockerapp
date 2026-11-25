package com.screenlocker.poc;

import android.content.Context;
import android.net.ConnectivityManager;
import android.net.LinkAddress;
import android.net.LinkProperties;
import android.net.Network;
import android.net.NetworkCapabilities;

import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.util.Collections;
import java.util.Enumeration;

/** Finds the device's Wi-Fi IPv4 address so the web server binds to it exclusively. */
public class NetworkUtil {

    /**
     * The active network's own link properties are the authoritative source
     * — unlike scanning NetworkInterface, it can't pick up an unrelated
     * interface (e.g. a dormant AP-mode "ap0") and isn't racy during early
     * boot/reconnect before the IP is fully settled. Explicitly checks for
     * the Wi-Fi transport rather than assuming the active network is Wi-Fi
     * (P2 #17 — replaces the deprecated WifiManager.getConnectionInfo()).
     */
    public static String getWifiIpAddress(Context context) {
        try {
            ConnectivityManager cm = (ConnectivityManager) context.getApplicationContext()
                    .getSystemService(Context.CONNECTIVITY_SERVICE);
            Network active = cm.getActiveNetwork();
            NetworkCapabilities caps = active != null ? cm.getNetworkCapabilities(active) : null;
            if (caps != null && caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) {
                LinkProperties linkProperties = cm.getLinkProperties(active);
                if (linkProperties != null) {
                    for (LinkAddress linkAddress : linkProperties.getLinkAddresses()) {
                        InetAddress addr = linkAddress.getAddress();
                        if (addr instanceof Inet4Address && !addr.isLoopbackAddress()) {
                            return addr.getHostAddress();
                        }
                    }
                }
            }
        } catch (Exception ignored) {
        }
        return getWifiIpAddressFromInterfaces();
    }

    private static String getWifiIpAddressFromInterfaces() {
        try {
            for (NetworkInterface intf : Collections.list(NetworkInterface.getNetworkInterfaces())) {
                String name = intf.getName();
                if (!"wlan0".equals(name)) {
                    continue;
                }
                Enumeration<InetAddress> addrs = intf.getInetAddresses();
                while (addrs.hasMoreElements()) {
                    InetAddress addr = addrs.nextElement();
                    if (!addr.isLoopbackAddress() && addr instanceof Inet4Address) {
                        return addr.getHostAddress();
                    }
                }
            }
        } catch (Exception ignored) {
        }
        return null;
    }
}
