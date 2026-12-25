package app.exteraless.plugins.catalog;

import androidx.annotation.Keep;

import org.telegram.messenger.FileLog;

/**
 * JNI bridge to the Rust plugin verification, schema validation, universal search,
 * and metadata parsing modules inside libtgwsproxy.so.
 */
@Keep
public final class NativePluginVerifier {

    private static volatile boolean loaded;
    private static volatile boolean loadAttempted;

    private NativePluginVerifier() {}

    public static boolean isAvailable() {
        if (!loadAttempted) {
            synchronized (NativePluginVerifier.class) {
                if (!loadAttempted) {
                    loadAttempted = true;
                    try {
                        System.loadLibrary("tgwsproxy");
                        loaded = true;
                    } catch (Throwable t) {
                        FileLog.e("NativePluginVerifier: libtgwsproxy unavailable", t);
                        loaded = false;
                    }
                }
            }
        }
        return loaded;
    }

    public static String verifyFile(String path, String expectedHex, long maxBytes) {
        if (!isAvailable() || path == null) {
            return null;
        }
        try {
            return nativePluginVerifyFile(path, expectedHex != null ? expectedHex : "", maxBytes);
        } catch (Throwable t) {
            FileLog.e("NativePluginVerifier: verifyFile failed", t);
            return null;
        }
    }

    public static String inspectArchive(String path, int maxEntries, long maxTotalBytes) {
        if (!isAvailable() || path == null) {
            return null;
        }
        try {
            return nativePluginInspectArchive(path, maxEntries, maxTotalBytes);
        } catch (Throwable t) {
            FileLog.e("NativePluginVerifier: inspectArchive failed", t);
            return null;
        }
    }

    public static String validateRepoJson(String json) {
        if (!isAvailable() || json == null) {
            return null;
        }
        try {
            return nativeValidateRepoJson(json);
        } catch (Throwable t) {
            FileLog.e("NativePluginVerifier: validateRepoJson failed", t);
            return null;
        }
    }

    public static String searchPlugins(String query, String itemsJson, int limit) {
        if (!isAvailable() || itemsJson == null) {
            return null;
        }
        try {
            return nativeSearchPlugins(query != null ? query : "", itemsJson, limit);
        } catch (Throwable t) {
            FileLog.e("NativePluginVerifier: searchPlugins failed", t);
            return null;
        }
    }

    public static String parseMetadata(String source) {
        if (!isAvailable() || source == null) {
            return null;
        }
        try {
            return nativeParseMetadata(source);
        } catch (Throwable t) {
            FileLog.e("NativePluginVerifier: parseMetadata failed", t);
            return null;
        }
    }

    private static native String nativePluginVerifyFile(String path, String expectedHex, long maxBytes);

    private static native String nativePluginInspectArchive(String path, int maxEntries, long maxTotalBytes);

    private static native String nativeValidateRepoJson(String json);

    private static native String nativeSearchPlugins(String query, String itemsJson, int limit);

    private static native String nativeParseMetadata(String source);
}
