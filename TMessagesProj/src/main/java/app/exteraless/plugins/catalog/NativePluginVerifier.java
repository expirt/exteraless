package app.exteraless.plugins.catalog;

import androidx.annotation.Keep;

import org.telegram.messenger.FileLog;

/**
 * JNI bridge to the Rust `plugin_verify_native` module inside libtgwsproxy.so.
 * Provides constant-RAM streaming SHA-256 verification and safe `.elyx`/`.eaf`
 * archive inspection (path-traversal & zip-bomb checks).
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

    /**
     * Streams the file at {@code path}, checks {@code size <= maxBytes}, and verifies
     * SHA-256 matches {@code expectedHex} (constant-time). Returns JSON string or null
     * if native library is unavailable.
     */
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

    /**
     * Inspects a `.elyx` / `.eaf` / `.zip` archive without extracting it.
     * Rejects path traversal and zip-bomb limits. Returns JSON string or null
     * if native library is unavailable.
     */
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

    private static native String nativePluginVerifyFile(String path, String expectedHex, long maxBytes);

    private static native String nativePluginInspectArchive(String path, int maxEntries, long maxTotalBytes);
}
