package com.exteragram.messenger.keepalive;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.admin.DevicePolicyManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.IBinder;
import android.os.RemoteException;

import androidx.annotation.Keep;

import com.rosan.dhizuku.api.Dhizuku;
import com.rosan.dhizuku.api.DhizukuRequestPermissionListener;

import org.telegram.messenger.FileLog;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;

/**
 * Dhizuku (Device Owner) integration scoped strictly to keeping Telegator's
 * notification channel and NotificationListenerService active without
 * interception. Does NOT alter global process limits or kill protections for
 * the rest of the process.
 */
@Keep
public final class DhizukuNotificationHelper {

    public static final String DHIZUKU_PACKAGE = "com.rosan.dhizuku";
    private static final String BIND_NLS_PERMISSION =
            "android.permission.BIND_NOTIFICATION_LISTENER_SERVICE";

    public interface LogCallback {
        void onLog(String line);
    }

    public interface PermissionCallback {
        void onResult(boolean granted, String message);
    }

    private DhizukuNotificationHelper() {}

    public static boolean isInstalled(Context context) {
        try {
            context.getPackageManager().getPackageInfo(DHIZUKU_PACKAGE, 0);
            return true;
        } catch (Throwable ignored) {
            return false;
        }
    }

    public static boolean init(Context context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
            return false;
        }
        try {
            return Dhizuku.init(context.getApplicationContext());
        } catch (Throwable t) {
            FileLog.e("DhizukuNotificationHelper: init failed", t);
            return false;
        }
    }

    public static boolean isPermissionGranted(Context context) {
        try {
            if (!init(context)) {
                return false;
            }
            return Dhizuku.isPermissionGranted();
        } catch (Throwable ignored) {
            return false;
        }
    }

    public static String getStatusSummary(Context context) {
        if (!isInstalled(context)) {
            return "Not installed";
        }
        if (!init(context)) {
            return "Installed (inactive)";
        }
        return isPermissionGranted(context) ? "Permission granted" : "Permission required";
    }

    public static void requestPermission(Context context, PermissionCallback callback) {
        try {
            if (!isInstalled(context)) {
                callback.onResult(false, "Dhizuku (com.rosan.dhizuku) is not installed.");
                return;
            }
            if (!init(context)) {
                callback.onResult(false, "Dhizuku is installed, but its Device Owner service is not active.");
                return;
            }
            if (Dhizuku.isPermissionGranted()) {
                callback.onResult(true, "Dhizuku permission is already granted.");
                return;
            }
            Dhizuku.requestPermission(new DhizukuRequestPermissionListener() {
                @Override
                public void onRequestPermission(int grantResult) throws RemoteException {
                    boolean ok = grantResult == PackageManager.PERMISSION_GRANTED;
                    callback.onResult(ok, ok
                            ? "Dhizuku permission granted."
                            : "Dhizuku permission denied.");
                }
            });
        } catch (Throwable t) {
            FileLog.e("DhizukuNotificationHelper: requestPermission failed", t);
            callback.onResult(false, "Failed to request Dhizuku permission: " + t.getMessage());
        }
    }

    /**
     * Applies notification-channel-only protections via Dhizuku's Device Owner binder.
     * Deliberately avoids modifying global phantom process killer or process-wide limits.
     */
    @SuppressLint("PrivateApi")
    public static void applyNotificationKeepAlive(Context context, LogCallback log) {
        String pkg = context.getPackageName();
        if (!isInstalled(context)) {
            log.onLog("[error] Dhizuku (com.rosan.dhizuku) is not installed.");
            return;
        }
        if (!init(context)) {
            log.onLog("[error] Dhizuku service is not active. Open Dhizuku and activate Device Owner.");
            return;
        }
        if (!Dhizuku.isPermissionGranted()) {
            log.onLog("[error] Dhizuku permission not granted yet.");
            return;
        }

        ComponentName admin = null;
        try {
            admin = Dhizuku.getOwnerComponent();
        } catch (Throwable t) {
            log.onLog("[error] Could not read Dhizuku owner component: " + t.getMessage());
            return;
        }
        if (admin == null) {
            log.onLog("[error] Dhizuku owner component is null.");
            return;
        }
        log.onLog("Dhizuku owner: " + admin.flattenToShortString());

        Object dpmStub = getWrappedDevicePolicyManager();
        if (dpmStub == null) {
            log.onLog("[error] Unable to wrap DevicePolicyManager binder via Dhizuku.");
            return;
        }

        // 1. Grant POST_NOTIFICATIONS runtime permission (Android 13+) so notifications cannot be silenced
        if (Build.VERSION.SDK_INT >= 33) {
            try {
                Method m = dpmStub.getClass().getMethod(
                        "setPermissionGrantState",
                        ComponentName.class, String.class, String.class, String.class, int.class
                );
                Object ok = m.invoke(
                        dpmStub,
                        admin,
                        admin.getPackageName(),
                        pkg,
                        Manifest.permission.POST_NOTIFICATIONS,
                        DevicePolicyManager.PERMISSION_GRANT_STATE_GRANTED
                );
                log.onLog("POST_NOTIFICATIONS grant: " + ok);
            } catch (NoSuchMethodException e) {
                try {
                    Method m = dpmStub.getClass().getMethod(
                            "setPermissionGrantState",
                            ComponentName.class, String.class, String.class, int.class
                    );
                    Object ok = m.invoke(
                            dpmStub,
                            admin,
                            pkg,
                            Manifest.permission.POST_NOTIFICATIONS,
                            DevicePolicyManager.PERMISSION_GRANT_STATE_GRANTED
                    );
                    log.onLog("POST_NOTIFICATIONS grant: " + ok);
                } catch (Throwable t2) {
                    log.onLog("[skip] POST_NOTIFICATIONS grant: " + shortErr(t2));
                }
            } catch (Throwable t) {
                log.onLog("[skip] POST_NOTIFICATIONS grant: " + shortErr(t));
            }
        }

        // 2. Ensure this package is not suspended from delivering notifications
        try {
            Method m = dpmStub.getClass().getMethod(
                    "setPackagesSuspended",
                    ComponentName.class, String.class, String[].class, boolean.class
            );
            m.invoke(dpmStub, admin, admin.getPackageName(), new String[]{pkg}, false);
            log.onLog("Unsuspended package for notifications: OK");
        } catch (NoSuchMethodException e) {
            try {
                Method m = dpmStub.getClass().getMethod(
                        "setPackagesSuspended",
                        ComponentName.class, String[].class, boolean.class
                );
                m.invoke(dpmStub, admin, new String[]{pkg}, false);
                log.onLog("Unsuspended package for notifications: OK");
            } catch (Throwable t2) {
                log.onLog("[skip] setPackagesSuspended: " + shortErr(t2));
            }
        } catch (Throwable t) {
            log.onLog("[skip] setPackagesSuspended: " + shortErr(t));
        }

        // 3. Keep the NotificationListenerService enabled via DevicePolicyManager (notifications channel only)
        List<String> listeners = findNotificationListenerServices(context, pkg);
        if (listeners.isEmpty()) {
            log.onLog("[info] No NotificationListenerService declared.");
        } else {
            Object notifMgr = getWrappedNotificationManager();
            for (String cls : listeners) {
                ComponentName cn = new ComponentName(pkg, cls);
                boolean enabled = false;
                if (notifMgr != null) {
                    try {
                        Method m = notifMgr.getClass().getMethod(
                                "setNotificationListenerAccessGranted",
                                ComponentName.class, boolean.class
                        );
                        m.invoke(notifMgr, cn, true);
                        log.onLog("Notification listener allowed: " + cls);
                        enabled = true;
                    } catch (Throwable t) {
                        log.onLog("[skip] INotificationManager access: " + shortErr(t));
                    }
                }
                if (!enabled) {
                    try {
                        Method m = dpmStub.getClass().getMethod(
                                "setNotificationListenerServiceEnabled",
                                ComponentName.class, String.class, ComponentName.class, boolean.class
                        );
                        m.invoke(dpmStub, admin, admin.getPackageName(), cn, true);
                        log.onLog("DPM listener enabled: " + cls);
                    } catch (Throwable t) {
                        log.onLog("[skip] DPM listener enabled (" + cls + "): " + shortErr(t));
                    }
                }
            }
        }

        log.onLog("Done (notifications only; global process limits untouched).");
    }

    @SuppressLint("PrivateApi")
    private static Object getWrappedDevicePolicyManager() {
        try {
            Class<?> sm = Class.forName("android.os.ServiceManager");
            IBinder raw = (IBinder) sm.getMethod("getService", String.class)
                    .invoke(null, Context.DEVICE_POLICY_SERVICE);
            if (raw == null) {
                return null;
            }
            IBinder wrapped = Dhizuku.binderWrapper(raw);
            Class<?> stub = Class.forName("android.app.admin.IDevicePolicyManager$Stub");
            return stub.getMethod("asInterface", IBinder.class).invoke(null, wrapped);
        } catch (Throwable t) {
            FileLog.e("DhizukuNotificationHelper: getWrappedDevicePolicyManager failed", t);
            return null;
        }
    }

    @SuppressLint("PrivateApi")
    private static Object getWrappedNotificationManager() {
        try {
            Class<?> sm = Class.forName("android.os.ServiceManager");
            IBinder raw = (IBinder) sm.getMethod("getService", String.class)
                    .invoke(null, Context.NOTIFICATION_SERVICE);
            if (raw == null) {
                return null;
            }
            IBinder wrapped = Dhizuku.binderWrapper(raw);
            Class<?> stub = Class.forName("android.app.INotificationManager$Stub");
            return stub.getMethod("asInterface", IBinder.class).invoke(null, wrapped);
        } catch (Throwable t) {
            FileLog.e("DhizukuNotificationHelper: getWrappedNotificationManager failed", t);
            return null;
        }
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
            FileLog.e("DhizukuNotificationHelper: failed to query services", t);
        }
        return result;
    }

    private static String shortErr(Throwable t) {
        Throwable c = t.getCause() != null ? t.getCause() : t;
        return c.getMessage() != null ? c.getMessage() : c.getClass().getSimpleName();
    }
}
