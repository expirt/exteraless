package app.exteraless.settings;

import android.content.Context;
import android.content.SharedPreferences;

import org.telegram.messenger.ApplicationLoader;

/**
 * Central configuration for native Telegator Features (ported from popular plugins & Quanta!).
 * All toggles are named by what they do and stored in "telegator_features".
 */
public final class TelegatorFeaturesConfig {

    private static final String PREFS_NAME = "telegator_features";

    // Media & Downloads
    public static final String KEEP_BACKGROUND_DOWNLOADS = "keep_bg_downloads";
    public static final String JPEG_UPLOAD_QUALITY = "jpeg_upload_quality"; // 0=default, 85/90/95/100
    public static final String ALWAYS_SHOW_DOWNLOAD_MANAGER = "always_show_download_manager";
    public static final String RENAME_FILE_BEFORE_SEND = "rename_file_before_send";

    // Chats & Messages
    public static final String ONLINE_DOT_IN_CHAT = "online_dot_in_chat";
    public static final String NO_FORWARD_LIMIT = "no_forward_limit";
    public static final String HIDE_BOT_BUTTON = "hide_bot_button";
    public static final String ALWAYS_SHOW_SCHEDULE = "always_show_schedule";
    public static final String DISABLE_EMOJI_SUGGESTIONS = "disable_emoji_suggestions";
    public static final String NOTIFICATION_CUSTOM_EMOJI_MODE = "notif_custom_emoji_mode"; // 0=Off, 1=Inline PNG, 2=Right Thumbnail
    public static final String HIDE_STAR_REACTION = "hide_star_reaction";
    public static final String DISABLE_LINK_PREVIEW = "disable_link_preview";

    // Privacy & Safety
    public static final String HIDE_PHONE_IN_PROFILE = "hide_phone_in_profile";
    public static final String CONFIRM_EXTERNAL_LINKS = "confirm_external_links";
    public static final String DISABLE_AUTO_WEB_LOGIN = "disable_auto_web_login";

    // Navigation & Profiles
    public static final String UNREAD_BADGE_ON_BACK = "unread_badge_on_back";
    public static final String MUTUAL_CONTACT_INDICATOR = "mutual_contact_indicator";

    private TelegatorFeaturesConfig() {}

    private static SharedPreferences prefs() {
        Context ctx = ApplicationLoader.applicationContext;
        return ctx == null ? null : ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
    }

    public static boolean isEnabled(String key) {
        return isEnabled(key, false);
    }

    public static boolean isEnabled(String key, boolean defaultValue) {
        SharedPreferences p = prefs();
        return p == null ? defaultValue : p.getBoolean(key, defaultValue);
    }

    public static void setEnabled(String key, boolean enabled) {
        SharedPreferences p = prefs();
        if (p != null) {
            p.edit().putBoolean(key, enabled).apply();
        }
    }

    public static boolean toggle(String key) {
        boolean next = !isEnabled(key, false);
        setEnabled(key, next);
        return next;
    }

    public static int getJpegQuality() {
        SharedPreferences p = prefs();
        return p == null ? 0 : p.getInt(JPEG_UPLOAD_QUALITY, 0);
    }

    public static void setJpegQuality(int quality) {
        SharedPreferences p = prefs();
        if (p != null) {
            p.edit().putInt(JPEG_UPLOAD_QUALITY, quality).apply();
        }
    }

    public static int getNotificationCustomEmojiMode() {
        SharedPreferences p = prefs();
        return p == null ? 0 : p.getInt(NOTIFICATION_CUSTOM_EMOJI_MODE, 0);
    }

    public static void setNotificationCustomEmojiMode(int mode) {
        SharedPreferences p = prefs();
        if (p != null) {
            p.edit().putInt(NOTIFICATION_CUSTOM_EMOJI_MODE, mode).apply();
        }
    }

    public static String getNotificationCustomEmojiModeLabel() {
        int mode = getNotificationCustomEmojiMode();
        if (mode == 1) return "Small Inline PNG";
        if (mode == 2) return "Right Thumbnail";
        return "Off";
    }

    public static String getJpegQualityLabel() {
        int q = getJpegQuality();
        return q <= 0 ? "Default" : (q + "%");
    }
}
