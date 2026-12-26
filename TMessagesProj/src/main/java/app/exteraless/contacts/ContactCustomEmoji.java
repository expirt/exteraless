package app.exteraless.contacts;

import android.content.Context;
import android.content.SharedPreferences;

import org.telegram.messenger.ApplicationLoader;

/**
 * Local-only custom emoji badge attached to a contact's name.
 * Stored per userId without modifying the contact name on Telegram's servers.
 */
public final class ContactCustomEmoji {

    private static final String PREFS_NAME = "contact_custom_emojis";
    private static final String KEY_PREFIX = "u_";

    private ContactCustomEmoji() {}

    private static SharedPreferences prefs() {
        Context ctx = ApplicationLoader.applicationContext;
        return ctx == null ? null : ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
    }

    public static Long get(long userId) {
        if (userId == 0) {
            return null;
        }
        SharedPreferences p = prefs();
        if (p == null) {
            return null;
        }
        long id = p.getLong(KEY_PREFIX + userId, 0L);
        return id != 0L ? id : null;
    }

    public static void set(long userId, long documentId) {
        if (userId == 0) {
            return;
        }
        SharedPreferences p = prefs();
        if (p == null) {
            return;
        }
        if (documentId == 0L) {
            p.edit().remove(KEY_PREFIX + userId).apply();
        } else {
            p.edit().putLong(KEY_PREFIX + userId, documentId).apply();
        }
    }

    public static void clear(long userId) {
        set(userId, 0L);
    }
}
