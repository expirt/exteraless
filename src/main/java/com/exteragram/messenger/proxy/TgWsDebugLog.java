package com.exteragram.messenger.proxy;

import android.content.Context;
import android.os.Environment;
import android.util.Log;

import java.io.File;
import java.io.FileWriter;
import java.io.PrintWriter;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

public final class TgWsDebugLog {
    private static final String TAG = "TGWS_DEBUG";
    private static Context appContext;

    private TgWsDebugLog() {}

    public static void init(Context context) {
        if (context != null) {
            appContext = context.getApplicationContext();
        }
    }

    public static synchronized void log(String msg) {
        String ts = new SimpleDateFormat("HH:mm:ss.SSS", Locale.US).format(new Date());
        String line = ts + " [" + Thread.currentThread().getName() + "] " + msg + "\n";
        Log.d(TAG, msg);
        try {
            File dir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS);
            if (!dir.exists()) dir.mkdirs();
            File f = new File(dir, "tgws_debug.log");
            try (FileWriter fw = new FileWriter(f, true)) {
                fw.write(line);
            }
            return;
        } catch (Throwable ignored) {}
        if (appContext != null) {
            try {
                File f = new File(appContext.getExternalFilesDir(null), "tgws_debug.log");
                try (FileWriter fw = new FileWriter(f, true)) {
                    fw.write(line);
                }
            } catch (Throwable ignored) {}
        }
    }

    public static void logWithStack(String msg) {
        StringBuilder sb = new StringBuilder(msg);
        sb.append("\n  STACK:");
        StackTraceElement[] st = new Throwable().getStackTrace();
        for (int i = 2; i < Math.min(st.length, 10); i++) {
            sb.append("\n    at ").append(st[i].toString());
        }
        log(sb.toString());
    }
}
