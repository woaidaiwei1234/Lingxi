package cn.lingxi.companion;

import android.content.Context;
import android.net.ConnectivityManager;
import android.net.LinkAddress;
import android.net.LinkProperties;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.wifi.WifiInfo;
import android.net.wifi.WifiManager;
import org.json.JSONObject;
import java.net.Inet4Address;
import java.net.InetAddress;

/**
 * Reports network status. Android owns Wi-Fi provisioning and credentials.
 */
final class WifiController {
    private final Context context;
    private final WifiManager wifi;
    private final ConnectivityManager connectivity;

    WifiController(Context context) {
        this.context = context.getApplicationContext();
        this.wifi = (WifiManager) this.context.getSystemService(Context.WIFI_SERVICE);
        this.connectivity = (ConnectivityManager) this.context.getSystemService(Context.CONNECTIVITY_SERVICE);
    }

    JSONObject status() {
        JSONObject out = new JSONObject();
        try {
            boolean enabled = wifi != null && wifi.isWifiEnabled();
            String ssid = "";
            String ip = "";
            boolean connected = false;
            String transport = "none";

            if (connectivity != null) {
                Network net = connectivity.getActiveNetwork();
                NetworkCapabilities caps = net == null ? null : connectivity.getNetworkCapabilities(net);
                if (caps != null) {
                    if (caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) {
                        transport = "wifi";
                        connected = true;
                    } else if (caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)) {
                        transport = "cellular";
                        connected = true;
                    } else if (caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)) {
                        transport = "ethernet";
                        connected = true;
                    }
                }
                LinkProperties lp = net == null ? null : connectivity.getLinkProperties(net);
                if (lp != null) {
                    for (LinkAddress la : lp.getLinkAddresses()) {
                        InetAddress addr = la.getAddress();
                        if (addr instanceof Inet4Address && !addr.isLoopbackAddress()) {
                            ip = addr.getHostAddress();
                            break;
                        }
                    }
                }
            }

            if ("wifi".equals(transport) && wifi != null && enabled) {
                WifiInfo info = wifi.getConnectionInfo();
                if (info != null && info.getNetworkId() != -1) {
                    String raw = info.getSSID();
                    if (raw != null && !"<unknown ssid>".equals(raw)) {
                        ssid = stripQuotes(raw);
                    }
                }
            }

            out.put("enabled", enabled);
            out.put("connected", connected);
            out.put("transport", transport);
            out.put("ssid", ssid);
            out.put("ip", ip);
        } catch (Exception ignored) {}
        return out;
    }

    private static String stripQuotes(String s) {
        if (s.length() >= 2 && s.startsWith("\"") && s.endsWith("\"")) {
            return s.substring(1, s.length() - 1);
        }
        return s;
    }

}
