package app.exteraless.notifications;

import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.net.Uri;
import android.text.TextUtils;

import androidx.core.app.NotificationCompat;
import androidx.core.app.Person;
import androidx.core.content.FileProvider;

import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.MessageObject;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.Components.AnimatedEmojiDrawable;

import java.io.File;
import java.io.FileOutputStream;
import java.util.List;

import app.exteraless.chats.LinkedCustomEmoji;
import app.exteraless.settings.TelegatorFeaturesConfig;

/**
 * Renders incoming custom emojis (both native TL_messageEntityCustomEmoji and
 * Telegator LinkedCustomEmoji tg://emoji?id=... links) into Android notifications.
 *
 * Modes (TelegatorFeaturesConfig.NOTIFICATION_CUSTOM_EMOJI_MODE):
 *   0 = Off
 *   1 = Small Inline PNG (wide transparent canvas so SystemUI doesn't enlarge it)
 *   2 = Right Thumbnail (compact 96x96 Bitmap set as notification largeIcon)
 */
public final class NotificationCustomEmojiHelper {

    public static final int MODE_OFF = 0;
    public static final int MODE_INLINE_WIDE_PNG = 1;
    public static final int MODE_LARGE_ICON = 2;

    private NotificationCustomEmojiHelper() {}

    public static long extractFirstCustomEmojiId(MessageObject messageObject) {
        if (messageObject == null || messageObject.messageOwner == null) {
            return 0L;
        }
        List<TLRPC.MessageEntity> entities = messageObject.messageOwner.entities;
        if (entities == null || entities.isEmpty()) {
            return 0L;
        }
        for (TLRPC.MessageEntity entity : entities) {
            if (entity instanceof TLRPC.TL_messageEntityCustomEmoji) {
                long docId = ((TLRPC.TL_messageEntityCustomEmoji) entity).document_id;
                if (docId != 0L) {
                    return docId;
                }
            } else if (entity instanceof TLRPC.TL_messageEntityTextUrl) {
                String url = entity.url;
                if (!TextUtils.isEmpty(url) && url.startsWith(LinkedCustomEmoji.PREFIX)) {
                    try {
                        long docId = Long.parseLong(url.substring(LinkedCustomEmoji.PREFIX.length()));
                        if (docId != 0L) {
                            return docId;
                        }
                    } catch (Throwable ignored) {}
                }
            }
        }
        return 0L;
    }

    public static Bitmap renderCachedEmojiBitmap(int account, long documentId, int sizePx) {
        if (documentId == 0L || sizePx <= 0) {
            return null;
        }
        try {
            AnimatedEmojiDrawable drawable = AnimatedEmojiDrawable.make(account, AnimatedEmojiDrawable.CACHE_TYPE_ALERT_PREVIEW, documentId);
            if (drawable == null) {
                return null;
            }
            Bitmap bmp = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888);
            Canvas canvas = new Canvas(bmp);
            drawable.setBounds(0, 0, sizePx, sizePx);
            drawable.draw(canvas);
            return bmp;
        } catch (Throwable ignored) {
            return null;
        }
    }

    public static Uri createWideInlinePngUri(Context context, int account, long documentId) {
        if (context == null || documentId == 0L) {
            return null;
        }
        Bitmap emoji = renderCachedEmojiBitmap(account, documentId, 64);
        if (emoji == null) {
            return null;
        }
        try {
            Bitmap wide = Bitmap.createBitmap(480, 80, Bitmap.Config.ARGB_8888);
            Canvas canvas = new Canvas(wide);
            canvas.drawBitmap(emoji, 8f, 8f, null);
            emoji.recycle();

            File dir = new File(context.getCacheDir(), "notif_emoji");
            if (!dir.exists() && !dir.mkdirs()) {
                wide.recycle();
                return null;
            }
            File out = new File(dir, "ce_" + documentId + ".png");
            try (FileOutputStream fos = new FileOutputStream(out)) {
                wide.compress(Bitmap.CompressFormat.PNG, 100, fos);
            }
            wide.recycle();
            Uri uri = FileProvider.getUriForFile(context, ApplicationLoader.getApplicationId() + ".provider", out);
            context.grantUriPermission("com.android.systemui", uri, Intent.FLAG_GRANT_READ_URI_PERMISSION);
            return uri;
        } catch (Throwable ignored) {
            return null;
        }
    }

    public static NotificationCompat.MessagingStyle.Message buildMessage(
            int account, MessageObject messageObject, CharSequence text, long dateMs, Person person) {
        NotificationCompat.MessagingStyle.Message msg =
                new NotificationCompat.MessagingStyle.Message(text, dateMs, person);
        if (TelegatorFeaturesConfig.getNotificationCustomEmojiMode() == MODE_INLINE_WIDE_PNG) {
            long docId = extractFirstCustomEmojiId(messageObject);
            if (docId != 0L) {
                Uri uri = createWideInlinePngUri(ApplicationLoader.applicationContext, account, docId);
                if (uri != null) {
                    msg.setData("image/png", uri);
                }
            }
        }
        return msg;
    }

    public static Bitmap maybeBuildLargeIcon(int account, MessageObject messageObject) {
        if (TelegatorFeaturesConfig.getNotificationCustomEmojiMode() != MODE_LARGE_ICON) {
            return null;
        }
        long docId = extractFirstCustomEmojiId(messageObject);
        if (docId == 0L) {
            return null;
        }
        return renderCachedEmojiBitmap(account, docId, 96);
    }
}
