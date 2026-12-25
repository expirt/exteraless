package com.exteragram.messenger.keepalive;

import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.ServiceInfo;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Build;
import android.provider.Settings;
import android.util.TypedValue;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.Keep;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.FileLog;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Cells.TextSettingsCell;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Provides the "Keep Alive & Background Grant" Settings row and dialog.
 * Runs the requested shell commands via Shizuku (reflection-based so the app
 * still compiles cleanly even if the Shizuku SDK dependency isn't in Gradle)
 * and offers standard Android settings fallbacks when Shizuku is unavailable.
 */
@Keep
public final class KeepAliveHelper {

    private static final String BIND_NLS_PERMISSION =
            "android.permission.BIND_NOTIFICATION_LISTENER_SERVICE";
    private static final int SHIZUKU_PERMISSION_REQUEST_CODE = 1444;
    private static final ExecutorService EXECUTOR = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "KeepAliveGrant");
        t.setDaemon(true);
        return t;
    });

    private KeepAliveHelper() {}

    public static void bindSettingsCell(TextSettingsCell cell, Context context) {
        cell.setTextAndValue("Keep Alive & Background Grant", "Dhizuku / Shizuku", true);
    }

    public static void showDialog(Context context) {
        LinearLayout root = new LinearLayout(context);
        root.setOrientation(LinearLayout.VERTICAL);
        int pad = AndroidUtilities.dp(20);
        root.setPadding(pad, AndroidUtilities.dp(12), pad, AndroidUtilities.dp(8));

        TextView desc = new TextView(context);
        desc.setText("Runs background keep-alive exemptions via Shizuku (uid=2000 shell) to help survive Doze, App Standby, OEM battery killers, and phantom process limits.");
        desc.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 13);
        desc.setTextColor(Theme.getColor(Theme.key_dialogTextGray3));
        root.addView(desc);

        CheckBox cbListener = new CheckBox(context);
        cbListener.setText("Grant notification listener access");
        cbListener.setTextColor(Theme.getColor(Theme.key_dialogTextBlack));
        cbListener.setChecked(true); // Default ON
        LinearLayout.LayoutParams cbParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        cbParams.topMargin = AndroidUtilities.dp(10);
        root.addView(cbListener, cbParams);

        CheckBox cbPhantom = new CheckBox(context);
        cbPhantom.setText("Disable phantom process killer (global)");
        cbPhantom.setTextColor(Theme.getColor(Theme.key_dialogTextBlack));
        cbPhantom.setChecked(false); // Default OFF
        root.addView(cbPhantom, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        TextView dhizukuStatus = new TextView(context);
        dhizukuStatus.setText("Dhizuku (Notifications only): " + DhizukuNotificationHelper.getStatusSummary(context));
        dhizukuStatus.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 12);
        dhizukuStatus.setTextColor(Theme.getColor(Theme.key_dialogTextGray3));
        LinearLayout.LayoutParams dsParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        dsParams.topMargin = AndroidUtilities.dp(10);
        root.addView(dhizukuStatus, dsParams);

        Button dhizukuBtn = new Button(context);
        dhizukuBtn.setText("Grant via Dhizuku (Notifications Only)");
        dhizukuBtn.setAllCaps(false);
        root.addView(dhizukuBtn, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        TextView logView = new TextView(context);
        logView.setTypeface(Typeface.MONOSPACE);
        logView.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 11);
        logView.setTextIsSelectable(true);
        logView.setPadding(AndroidUtilities.dp(8), AndroidUtilities.dp(8), AndroidUtilities.dp(8), AndroidUtilities.dp(8));
        logView.setBackgroundColor(0x18000000);
        logView.setTextColor(Theme.getColor(Theme.key_dialogTextBlack));
        logView.setText("Ready. Tap Apply to run commands.");

        ScrollView logScroll = new ScrollView(context);
        logScroll.addView(logView, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        LinearLayout.LayoutParams scrollParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, AndroidUtilities.dp(200));
        scrollParams.topMargin = AndroidUtilities.dp(10);
        root.addView(logScroll, scrollParams);

        AlertDialog dialog = new AlertDialog.Builder(context)
                .setTitle("Keep Alive & Background Grant")
                .setView(root)
                .setPositiveButton("Apply", null)
                .setNeutralButton("Open Settings", null)
                .setNegativeButton("Close", null)
                .create();

        dialog.setOnShowListener(d -> {
            Button applyBtn = dialog.getButton(AlertDialog.BUTTON_POSITIVE);
            Button settingsBtn = dialog.getButton(AlertDialog.BUTTON_NEUTRAL);
            Button closeBtn = dialog.getButton(AlertDialog.BUTTON_NEGATIVE);

            settingsBtn.setOnClickListener(v -> showFallbackSettingsDialog(context));

            dhizukuBtn.setOnClickListener(v -> {
                StringBuilder buf = new StringBuilder();
                logView.setText("Checking Dhizuku permission...\n");
                dhizukuBtn.setEnabled(false);
                DhizukuNotificationHelper.requestPermission(context, (granted, msg) -> {
                    AndroidUtilities.runOnUIThread(() -> {
                        dhizukuStatus.setText("Dhizuku (Notifications only): " + DhizukuNotificationHelper.getStatusSummary(context));
                        appendLine(logView, logScroll, buf, msg);
                        if (!granted) {
                            dhizukuBtn.setEnabled(true);
                            Toast.makeText(context, msg, Toast.LENGTH_LONG).show();
                            return;
                        }
                        EXECUTOR.execute(() -> {
                            DhizukuNotificationHelper.applyNotificationKeepAlive(
                                    context.getApplicationContext(),
                                    line -> appendLine(logView, logScroll, buf, line)
                            );
                            AndroidUtilities.runOnUIThread(() -> dhizukuBtn.setEnabled(true));
                        });
                    });
                });
            });

            applyBtn.setOnClickListener(v -> {
                boolean grantListener = cbListener.isChecked();
                boolean disablePhantom = cbPhantom.isChecked();

                String shizukuStatus = checkShizukuStatus();
                if (shizukuStatus != null) {
                    logView.setText(shizukuStatus + "\n\nTip: Tap \"Open Settings\" to grant Notification Listener and Battery Optimization manually.");
                    Toast.makeText(context, shizukuStatus, Toast.LENGTH_LONG).show();
                    return;
                }

                // Disable dismissing while running
                dialog.setCancelable(false);
                dialog.setCanceledOnTouchOutside(false);
                applyBtn.setEnabled(false);
                settingsBtn.setEnabled(false);
                closeBtn.setEnabled(false);
                cbListener.setEnabled(false);
                cbPhantom.setEnabled(false);
                logView.setText("");

                String pkg = context.getPackageName();
                Context appCtx = context.getApplicationContext();

                EXECUTOR.execute(() -> {
                    StringBuilder out = new StringBuilder();
                    List<String> commands = buildCommandList(appCtx, pkg, grantListener, disablePhantom, out);

                    for (String cmd : commands) {
                        appendLine(logView, logScroll, out, "$ " + cmd);
                        String result = execViaShizuku(cmd);
                        if (result != null && !result.trim().isEmpty()) {
                            appendLine(logView, logScroll, out, result.trim());
                        }
                    }

                    appendLine(logView, logScroll, out, "Done.");

                    AndroidUtilities.runOnUIThread(() -> {
                        dialog.setCancelable(true);
                        dialog.setCanceledOnTouchOutside(true);
                        applyBtn.setEnabled(true);
                        settingsBtn.setEnabled(true);
                        closeBtn.setEnabled(true);
                        cbListener.setEnabled(true);
                        cbPhantom.setEnabled(true);
                    });
                });
            });
        });

        dialog.show();
    }

    private static List<String> buildCommandList(
            Context context,
            String pkg,
            boolean grantListener,
            boolean disablePhantom,
            StringBuilder out
    ) {
        List<String> cmds = new ArrayList<>();
        // 1. Doze / Battery Optimization whitelist
        cmds.add("dumpsys deviceidle whitelist +" + pkg);
        // 2. Allow background execution (AppOps)
        cmds.add("cmd appops set " + pkg + " RUN_ANY_IN_BACKGROUND allow");
        cmds.add("cmd appops set " + pkg + " RUN_IN_BACKGROUND allow");
        // 3. Force App Standby bucket to active
        cmds.add("am set-standby-bucket " + pkg + " active");
        // 4. Android 13+ (API 33+) restricted settings bypass
        cmds.add("cmd appops set " + pkg + " ACCESS_RESTRICTED_SETTINGS allow");

        // 5. Grant notification listener access (if checked)
        if (grantListener) {
            List<String> listeners = findNotificationListenerServices(context, pkg);
            if (listeners.isEmpty()) {
                out.append("[info] No services with BIND_NOTIFICATION_LISTENER_SERVICE declared.\n");
            } else {
                for (String cls : listeners) {
                    cmds.add("cmd notification allow_listener " + pkg + "/" + cls);
                }
            }
        }

        // 6. Disable phantom process killer (global, if checked)
        if (disablePhantom) {
            cmds.add("device_config put activity_manager max_phantom_processes 2147483647");
            cmds.add("settings put global settings_enable_monitor_phantom_procs false");
        }
        return cmds;
    }

    private static List<String> findNotificationListenerServices(Context context, String pkg) {
        List<String> result = new ArrayList<>();
        try {
            PackageManager pm = context.getPackageManager();
            PackageInfo info = pm.getPackageInfo(pkg, PackageManager.GET_SERVICES);
            if (info != null && info.services != null) {
                for (ServiceInfo si : info.services) {
                    if (BIND_NLS_PERMISSION.equals(si.permission)) {
                        result.add(si.name);
                    }
                }
            }
        } catch (Throwable t) {
            FileLog.e("KeepAliveHelper: failed to query services", t);
        }
        return result;
    }

    /**
     * Returns null if Shizuku is installed, running, and granted; otherwise a clear error message.
     */
    private static String checkShizukuStatus() {
        try {
            Class<?> shizuku = Class.forName("rikka.shizuku.Shizuku");
            Method pingBinder = shizuku.getMethod("pingBinder");
            Object alive = pingBinder.invoke(null);
            if (!(alive instanceof Boolean) || !((Boolean) alive)) {
                return "Shizuku is installed, but not running. Start Shizuku first and try again.";
            }
            Method checkSelfPermission = shizuku.getMethod("checkSelfPermission");
            Object perm = checkSelfPermission.invoke(null);
            if (!(perm instanceof Integer) || ((Integer) perm) != PackageManager.PERMISSION_GRANTED) {
                try {
                    Method requestPermission = shizuku.getMethod("requestPermission", int.class);
                    requestPermission.invoke(null, SHIZUKU_PERMISSION_REQUEST_CODE);
                } catch (Throwable ignored) {}
                return "Shizuku permission not granted yet. Approve the prompt and tap Apply again.";
            }
            return null;
        } catch (ClassNotFoundException e) {
            return "Shizuku API is not bundled in this build. Use \"Open Settings\" to grant permissions manually.";
        } catch (Throwable t) {
            return "Shizuku error: " + t.getMessage();
        }
    }

    /**
     * Executes a single shell command via Shizuku.newProcess (uid=2000 shell).
     * Never throws; returns combined stdout/stderr or an error message.
     */
    private static String execViaShizuku(String command) {
        try {
            Class<?> shizuku = Class.forName("rikka.shizuku.Shizuku");
            Method newProcess = shizuku.getDeclaredMethod(
                    "newProcess", String[].class, String[].class, String.class);
            newProcess.setAccessible(true);
            Process proc = (Process) newProcess.invoke(
                    null, new String[]{"sh", "-c", command}, null, null);
            if (proc == null) {
                return "[error] Shizuku returned null process";
            }
            StringBuilder output = new StringBuilder();
            try (BufferedReader br = new BufferedReader(new InputStreamReader(proc.getInputStream()))) {
                String line;
                while ((line = br.readLine()) != null) {
                    output.append(line).append('\n');
                }
            }
            try (BufferedReader err = new BufferedReader(new InputStreamReader(proc.getErrorStream()))) {
                String line;
                while ((line = err.readLine()) != null) {
                    output.append(line).append('\n');
                }
            }
            int code = proc.waitFor();
            if (code != 0) {
                output.append("[exit ").append(code).append("]");
            }
            return output.toString();
        } catch (Throwable t) {
            return "[error] " + (t.getMessage() != null ? t.getMessage() : t.getClass().getSimpleName());
        }
    }

    private static void appendLine(TextView logView, ScrollView scrollView, StringBuilder buf, String line) {
        buf.append(line).append('\n');
        final String text = buf.toString();
        AndroidUtilities.runOnUIThread(() -> {
            logView.setText(text);
            scrollView.post(() -> scrollView.fullScroll(ScrollView.FOCUS_DOWN));
        });
    }

    private static void showFallbackSettingsDialog(Context context) {
        String[] options = new String[]{
                "Notification Listener Settings",
                "Battery Optimization Exemption"
        };
        new AlertDialog.Builder(context)
                .setTitle("Open System Settings")
                .setItems(options, (d, which) -> {
                    try {
                        if (which == 0) {
                            Intent intent = new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS);
                            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                            context.startActivity(intent);
                        } else {
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                                Intent intent = new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS);
                                intent.setData(Uri.parse("package:" + context.getPackageName()));
                                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                                context.startActivity(intent);
                            } else {
                                Toast.makeText(context, "Not required on this Android version.", Toast.LENGTH_SHORT).show();
                            }
                        }
                    } catch (Throwable t) {
                        Toast.makeText(context, "Could not open settings: " + t.getMessage(), Toast.LENGTH_SHORT).show();
                    }
                })
                .setNegativeButton("Cancel", null)
                .show();
    }
}
