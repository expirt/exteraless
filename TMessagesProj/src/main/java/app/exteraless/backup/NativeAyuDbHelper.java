package app.exteraless.backup;

import androidx.annotation.Keep;

import org.telegram.messenger.FileLog;

/**
 * JNI bridge to the Rust `ayu_db_native` module inside libtgwsproxy.so.
 * Performs constant-RAM SQLite header validation, user_version inspection
 * (including v28-v39+), and streaming SHA-256 hashing before staging large backups.
 */
@Keep
public final class NativeAyuDbHelper {

    private static volatile boolean loaded;
    private static volatile boolean loadAttempted;

    private NativeAyuDbHelper() {}

    public static boolean isAvailable() {
        if (!loadAttempted) {
            synchronized (NativeAyuDbHelper.class) {
                if (!loadAttempted) {
                    loadAttempted = true;
                    try {
                        System.loadLibrary("tgwsproxy");
                        loaded = true;
                    } catch (Throwable t) {
                        FileLog.e("NativeAyuDbHelper: libtgwsproxy unavailable", t);
                        loaded = false;
                    }
                }
            }
        }
        return loaded;
    }

    public static String inspectSqliteFile(String path, long maxBytes) {
        if (!isAvailable() || path == null) {
            return null;
        }
        try {
            return nativeInspectSqliteFile(path, maxBytes);
        } catch (Throwable t) {
            FileLog.e("NativeAyuDbHelper: inspectSqliteFile failed", t);
            return null;
        }
    }

    private static native String nativeInspectSqliteFile(String path, long maxBytes);
}
