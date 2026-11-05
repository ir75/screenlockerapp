package com.screenlocker.poc;

import android.content.Context;
import android.net.wifi.WifiManager;
import android.text.format.Formatter;

import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.util.Collections;
import java.util.Enumeration;

/** Finds the device's Wi-Fi IPv4 address so the web server binds to it exclusively. */
public class NetworkUtil {

    /**
     * WifiManager's view of the currently-associated connection is the
     * authoritative source — unlike scanning NetworkInterface, it can't pick
     * up an unrelated interface (e.g. a dormant AP-mode "ap0") and isn't
     * racy during early boot/reconnect before the IP is fully settled.
     */
    public static String getWifiIpAddress(Context context) {
        try {
            WifiManager wm = (WifiManager) context.getApplicationContext()
                    .getSystemService(Context.WIFI_SERVICE);
            int ipInt = wm.getConnectionInfo().getIpAddress();
            if (ipInt != 0) {
                return Formatter.formatIpAddress(ipInt);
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
