package app.exteraless.settings;

import android.content.Context;
import android.content.SharedPreferences;

import org.telegram.messenger.ApplicationLoader;

/**
 * Visibility toggles for Conversation (ChatActivity) and Contact (ProfileActivity)
 * overflow menus. All options default to true so nothing disappears unless toggled off.
 */
public final class MenuOptionsConfig {

    private static final String PREFS_NAME = "menu_options_config";

    // Conversation options
    public static final String CHAT_WALLPAPER = "chat_wallpaper";
    public static final String CHAT_CLEAR_HISTORY = "chat_clear_history";
    public static final String CHAT_TO_BEGINNING = "chat_to_beginning";
    public static final String CHAT_GO_TO_MESSAGE = "chat_go_to_message";
    public static final String CHAT_HIDE_TITLE = "chat_hide_title";
    public static final String CHAT_VIEW_DELETED = "chat_view_deleted";
    public static final String CHAT_CLEAR_DELETED = "chat_clear_deleted";
    public static final String CHAT_DELETE_CHAT = "chat_delete_chat";
    public static final String CHAT_GHOST_EXCLUSION = "chat_ghost_exclusion";
    public static final String CHAT_TRANSLATE = "chat_translate";

    // Contact / Profile options
    public static final String PROFILE_ADD_TO_FOLDER = "profile_add_to_folder";
    public static final String PROFILE_CLEAR_CACHE = "profile_clear_cache";
    public static final String PROFILE_SHARE_CONTACT = "profile_share_contact";
    public static final String PROFILE_SHADOW_BAN = "profile_shadow_ban";
    public static final String PROFILE_BLOCK_USER = "profile_block_user";
    public static final String PROFILE_EDIT_CONTACT = "profile_edit_contact";
    public static final String PROFILE_DELETE_CONTACT = "profile_delete_contact";
    public static final String PROFILE_MANAGE_PRIVACY = "profile_manage_privacy";
    public static final String PROFILE_SEND_GIFT = "profile_send_gift";
    public static final String PROFILE_SEND_MONEY = "profile_send_money";
    public static final String PROFILE_START_SECRET = "profile_start_secret";
    public static final String PROFILE_ADD_SHORTCUT = "profile_add_shortcut";
    public static final String PROFILE_SAVE_GALLERY = "profile_save_gallery";
    public static final String PROFILE_REPORT = "profile_report";

    private MenuOptionsConfig() {}

    private static SharedPreferences prefs() {
        Context ctx = ApplicationLoader.applicationContext;
        return ctx == null ? null : ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
    }

    public static boolean isEnabled(String key) {
        SharedPreferences p = prefs();
        return p == null || p.getBoolean(key, true);
    }

    public static void setEnabled(String key, boolean enabled) {
        SharedPreferences p = prefs();
        if (p != null) {
            p.edit().putBoolean(key, enabled).apply();
        }
    }

    public static boolean toggle(String key) {
        boolean next = !isEnabled(key);
        setEnabled(key, next);
        return next;
    }
}
