package com.exteragram.messenger.proxy;

import android.app.AlertDialog;
import android.content.Context;
import android.content.SharedPreferences;
import android.text.InputType;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.SharedConfig;
import org.telegram.messenger.Utilities;
import org.telegram.tgnet.ConnectionsManager;
import org.telegram.ui.Cells.TextCheckCell;
import org.telegram.ui.Cells.TextSettingsCell;
import org.telegram.utils.proxy.ProxySettings;

import java.lang.reflect.Constructor;
import java.lang.reflect.Method;

public final class TgWsProxyHelper {

    private static final String KEY_AUTO_START = "tgws_auto_start";

    private TgWsProxyHelper() {}

    public static boolean isAutoStartEnabled(Context context) {
        if (context == null) {
            return false;
        }
        return context.getSharedPreferences("mainconfig", Context.MODE_PRIVATE).getBoolean(KEY_AUTO_START, false);
    }

    public static void setAutoStartEnabled(Context context, boolean enabled) {
        if (context == null) {
            return;
        }
        context.getSharedPreferences("mainconfig", Context.MODE_PRIVATE).edit().putBoolean(KEY_AUTO_START, enabled).apply();
    }

    public static void maybeAutoStart(Context context) {
        if (context == null || !isAutoStartEnabled(context)) {
            return;
        }
        if (TgWsProxyBridge.getState() == TgWsProxyBridge.State.RUNNING) {
            return;
        }
        Context appCtx = context.getApplicationContext();
        Utilities.globalQueue.postRunnable(() -> {
            try {
                TgWsProxyConfig cfg = TgWsProxyConfig.load(appCtx);
                TgWsProxyBridge.StartResult res = TgWsProxyBridge.ensureStarted(appCtx, cfg, true);
                if (res.getOk()) {
                    AndroidUtilities.runOnUIThread(() ->
                            applyProxyToTelegram(appCtx, cfg.getBindIp(), res.getBoundPort(), res.getSecretWithPrefix()));
                }
            } catch (Throwable ignored) {}
        });
    }

    public static void bindToggleCell(TextCheckCell cell, Context context) {
        TgWsProxyConfig cfg = TgWsProxyConfig.load(context);
        boolean running = TgWsProxyBridge.getState() == TgWsProxyBridge.State.RUNNING;
        int port = running && TgWsProxyBridge.getBoundPort() > 0 ? TgWsProxyBridge.getBoundPort() : cfg.getPort();
        String sub = running ? (cfg.getBindIp() + ":" + port + " (Running)") : "Disabled";
        cell.setTextAndValueAndCheck("TG WS Proxy", sub, running, true, true);
    }

    public static void bindConfigCell(TextSettingsCell cell, Context context) {
        TgWsProxyConfig cfg = TgWsProxyConfig.load(context);
        String summary = cfg.getCfProxyEnabled() ? "CF Proxy On" : "Direct WS";
        cell.setTextAndValue("TG WS Proxy Settings", summary, true);
    }

    public static void onToggleClicked(TextCheckCell cell, Context context) {
        boolean currentlyRunning = TgWsProxyBridge.getState() == TgWsProxyBridge.State.RUNNING;
        boolean enable = !currentlyRunning;
        cell.setChecked(enable);
        Context appCtx = context.getApplicationContext();

        if (enable) {
            TgWsProxyConfig cfg = TgWsProxyConfig.load(appCtx);
            Utilities.globalQueue.postRunnable(() -> {
                TgWsProxyBridge.StartResult res = TgWsProxyBridge.ensureStarted(appCtx, cfg, true);
                AndroidUtilities.runOnUIThread(() -> {
                    if (res.getOk()) {
                        setAutoStartEnabled(appCtx, true);
                        applyProxyToTelegram(appCtx, cfg.getBindIp(), res.getBoundPort(), res.getSecretWithPrefix());
                    } else {
                        cell.setChecked(false);
                        String err = res.getError() != null ? res.getError() : "Failed to start libtgwsproxy";
                        Toast.makeText(appCtx, "TG WS Proxy error: " + err, Toast.LENGTH_LONG).show();
                    }
                    bindToggleCell(cell, appCtx);
                });
            });
        } else {
            Utilities.globalQueue.postRunnable(() -> {
                setAutoStartEnabled(appCtx, false);
                TgWsProxyBridge.stop(appCtx);
                AndroidUtilities.runOnUIThread(() -> {
                    SharedPreferences.Editor editor = MessagesController.getGlobalMainSettings().edit();
                    editor.putBoolean("proxy_enabled", false);
                    editor.apply();
                    ConnectionsManager.setProxySettings(false, null);
                    NotificationCenter.getGlobalInstance().postNotificationName(NotificationCenter.proxySettingsChanged);
                    bindToggleCell(cell, appCtx);
                });
            });
        }
    }

    public static boolean isInternalEndpoint(ProxySettings settings, Context context) {
        if (settings == null) {
            return false;
        }
        String addr = settings.getAddress();
        if (addr == null) {
            return false;
        }
        boolean isLoopback = "127.0.0.1".equals(addr) || "localhost".equalsIgnoreCase(addr) || "::1".equals(addr);
        if (!isLoopback) {
            return false;
        }
        int port = settings.getPort();
        int activePort = TgWsProxyBridge.getBoundPort();
        if (activePort > 0 && port == activePort) {
            return true;
        }
        if (context != null) {
            try {
                TgWsProxyConfig cfg = TgWsProxyConfig.load(context);
                if (port == cfg.getPort() && (addr.equals(cfg.getBindIp()) || isLoopback)) {
                    return true;
                }
            } catch (Throwable ignored) {}
        }
        return false;
    }

    public static void removeInternalProxyEntries(Context context) {
        try {
            boolean changed = false;
            for (int i = SharedConfig.proxyList.size() - 1; i >= 0; i--) {
                SharedConfig.ProxyInfo info = SharedConfig.proxyList.get(i);
                if (info != null && isInternalEndpoint(info.settings, context)) {
                    if (SharedConfig.currentProxy == info) {
                        SharedConfig.currentProxy = null;
                    }
                    SharedConfig.proxyList.remove(i);
                    changed = true;
                }
            }
            if (changed) {
                SharedConfig.saveProxyList();
            }
        } catch (Throwable ignored) {}
    }

    public static void applyProxyToTelegram(Context context, String host, int port, String secretWithPrefix) {
        SharedPreferences prefs = MessagesController.getGlobalMainSettings();
        SharedPreferences.Editor editor = prefs.edit();
        editor.putBoolean("proxy_enabled", true);
        editor.putInt("proxy_type", ProxySettings.typeToInt(ProxySettings.Type.MTPROTO));
        editor.putString("proxy_ip", host);
        editor.putInt("proxy_port", port);
        editor.putString("proxy_user", "");
        editor.putString("proxy_pass", "");
        editor.putString("proxy_secret", secretWithPrefix != null ? secretWithPrefix : "");
        editor.commit();

        removeInternalProxyEntries(context);
        ProxySettings settings = buildMtprotoSettings(prefs, host, port, secretWithPrefix != null ? secretWithPrefix : "");
        if (settings != null) {
            ConnectionsManager.setProxySettings(true, settings);
        }
        NotificationCenter.getGlobalInstance().postNotificationName(NotificationCenter.proxySettingsChanged);
    }

    /**
     * Builds a ProxySettings instance for MTProto without assuming a specific
     * static factory name (like ProxySettings.mtproto) across fork versions.
     */
    private static ProxySettings buildMtprotoSettings(SharedPreferences prefs, String host, int port, String secret) {
        // 1. Preferred: fromSharedPreferences(prefs) since we already wrote the keys above
        try {
            Method m = ProxySettings.class.getMethod("fromSharedPreferences", SharedPreferences.class);
            Object res = m.invoke(null, prefs);
            if (res instanceof ProxySettings) {
                return (ProxySettings) res;
            }
        } catch (Throwable ignored) {}

        // 2. Try standard constructors (String, int, String, String, String)
        try {
            Constructor<ProxySettings> c = ProxySettings.class.getConstructor(
                    String.class, int.class, String.class, String.class, String.class);
            return c.newInstance(host, port, "", "", secret);
        } catch (Throwable ignored) {}

        // 3. Try (String, int, String)
        try {
            Constructor<ProxySettings> c = ProxySettings.class.getConstructor(
                    String.class, int.class, String.class);
            return c.newInstance(host, port, secret);
        } catch (Throwable ignored) {}

        return null;
    }

    public static void showConfigDialog(Context context, Runnable onSaved) {
        TgWsProxyConfig cfg = TgWsProxyConfig.load(context);

        LinearLayout layout = new LinearLayout(context);
        layout.setOrientation(LinearLayout.VERTICAL);
        int pad = AndroidUtilities.dp(20);
        layout.setPadding(pad, AndroidUtilities.dp(12), pad, 0);

        EditText portInput = addField(context, layout, "Local Port", String.valueOf(cfg.getPort()), InputType.TYPE_CLASS_NUMBER);
        EditText cfDomainInput = addField(context, layout, "Custom CF Domains (optional)", cfg.getCustomCfDomains(), InputType.TYPE_CLASS_TEXT);
        EditText workerInput = addField(context, layout, "CF Worker Domains (optional)", cfg.getCfWorkerDomains(), InputType.TYPE_CLASS_TEXT);
        EditText fakeTlsInput = addField(context, layout, "Fake TLS Domain (optional)", cfg.getFakeTlsDomain(), InputType.TYPE_CLASS_TEXT);
        EditText dcIpsInput = addField(context, layout, "DC IPs override (e.g. 2:149.154.167.220)", cfg.getDcIps(), InputType.TYPE_CLASS_TEXT);

        ScrollView scroll = new ScrollView(context);
        scroll.addView(layout);

        new AlertDialog.Builder(context)
                .setTitle("TG WS Proxy Settings")
                .setView(scroll)
                .setPositiveButton("Save", (d, w) -> {
                    int port = cfg.getPort();
                    try {
                        port = Integer.parseInt(portInput.getText().toString().trim());
                    } catch (Exception ignored) {}
                    TgWsProxyConfig updated = new TgWsProxyConfig(
                            cfg.getBindIp(),
                            port,
                            cfg.getAutoPortFallback(),
                            cfg.getSecret(),
                            cfg.getPoolSize(),
                            cfg.getBufferSizeKb(),
                            cfg.getCfProxyEnabled(),
                            cfg.getCfProxyPriority(),
                            cfDomainInput.getText().toString().trim(),
                            workerInput.getText().toString().trim(),
                            fakeTlsInput.getText().toString().trim(),
                            cfg.getDisableSecure(),
                            cfg.getForceTestDc(),
                            cfg.getProxyProtocol(),
                            dcIpsInput.getText().toString().trim(),
                            cfg.getVerbose()
                    ).sanitized();
                    TgWsProxyConfig.save(context, updated);
                    if (TgWsProxyBridge.getState() == TgWsProxyBridge.State.RUNNING) {
                        Utilities.globalQueue.postRunnable(() -> {
                            TgWsProxyBridge.StartResult res = TgWsProxyBridge.reconfigure(context.getApplicationContext(), updated);
                            if (res.getOk()) {
                                AndroidUtilities.runOnUIThread(() ->
                                        applyProxyToTelegram(context.getApplicationContext(), updated.getBindIp(), res.getBoundPort(), res.getSecretWithPrefix()));
                            }
                        });
                    }
                    if (onSaved != null) onSaved.run();
                })
                .setNeutralButton("New Secret", (d, w) -> {
                    TgWsProxyConfig updated = new TgWsProxyConfig(
                            cfg.getBindIp(),
                            cfg.getPort(),
                            cfg.getAutoPortFallback(),
                            TgWsProxyConfig.generateRandomSecret(),
                            cfg.getPoolSize(),
                            cfg.getBufferSizeKb(),
                            cfg.getCfProxyEnabled(),
                            cfg.getCfProxyPriority(),
                            cfg.getCustomCfDomains(),
                            cfg.getCfWorkerDomains(),
                            cfg.getFakeTlsDomain(),
                            cfg.getDisableSecure(),
                            cfg.getForceTestDc(),
                            cfg.getProxyProtocol(),
                            cfg.getDcIps(),
                            cfg.getVerbose()
                    ).sanitized();
                    TgWsProxyConfig.save(context, updated);
                    Toast.makeText(context, "New secret generated", Toast.LENGTH_SHORT).show();
                    if (onSaved != null) onSaved.run();
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private static EditText addField(Context context, LinearLayout parent, String label, String value, int inputType) {
        TextView tv = new TextView(context);
        tv.setText(label);
        tv.setPadding(0, AndroidUtilities.dp(8), 0, AndroidUtilities.dp(2));
        parent.addView(tv);
        EditText et = new EditText(context);
        et.setInputType(inputType);
        et.setText(value);
        et.setSingleLine(true);
        parent.addView(et);
        return et;
    }
}
