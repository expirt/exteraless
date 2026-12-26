package app.exteraless.notifications;

import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.net.Uri;
import android.text.TextUtils;

import androidx.core.app.NotificationCompat;
import androidx.core.app.Person;
import androidx.core.content.FileProvider;

import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.FileLoader;
import org.telegram.messenger.ImageLoader;
import org.telegram.messenger.MessageObject;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.Components.AnimatedEmojiDrawable;

import java.io.File;
import java.io.FileOutputStream;
import java.util.List;

import app.exteraless.chats.LinkedCustomEmoji;
import app.exteraless.settings.TelegatorFeaturesConfig;

/**
 * Renders incoming custom emojis (native TL_messageEntityCustomEmoji and
 * Telegator LinkedCustomEmoji tg://emoji?id=... links) into Android notifications
 * by decoding their real cached static frame/thumb file (never an unattached drawable).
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
            TLRPC.Document doc = AnimatedEmojiDrawable.findDocument(account, documentId);
            if (doc != null) {
                // 1. Try decoding the cached static image/webp directly
                File docFile = FileLoader.getInstance(account).getPathToAttach(doc, true);
                if (docFile != null && docFile.isFile() && docFile.length() > 0) {
                    String lower = docFile.getName().toLowerCase();
                    if (lower.endsWith(".webp") || lower.endsWith(".png") || lower.endsWith(".jpg") || lower.endsWith(".jpeg")) {
                        Bitmap decoded = BitmapFactory.decodeFile(docFile.getAbsolutePath());
                        if (decoded != null) {
                            Bitmap scaled = Bitmap.createScaledBitmap(decoded, sizePx, sizePx, true);
                            if (scaled != decoded) decoded.recycle();
                            return scaled;
                        }
                    }
                }
                // 2. Try document thumbnails (works for .tgs and .webm custom emojis!)
                if (doc.thumbs != null) {
                    for (TLRPC.PhotoSize thumb : doc.thumbs) {
                        if (thumb instanceof TLRPC.TL_photoSize || thumb instanceof TLRPC.TL_photoCachedSize) {
                            if (thumb.bytes != null && thumb.bytes.length > 0) {
                                Bitmap decoded = BitmapFactory.decodeByteArray(thumb.bytes, 0, thumb.bytes.length);
                                if (decoded != null) {
                                    Bitmap scaled = Bitmap.createScaledBitmap(decoded, sizePx, sizePx, true);
                                    if (scaled != decoded) decoded.recycle();
                                    return scaled;
                                }
                            }
                            File tFile = FileLoader.getInstance(account).getPathToAttach(thumb, true);
                            if (tFile != null && tFile.isFile() && tFile.length() > 0) {
                                Bitmap decoded = BitmapFactory.decodeFile(tFile.getAbsolutePath());
                                if (decoded != null) {
                                    Bitmap scaled = Bitmap.createScaledBitmap(decoded, sizePx, sizePx, true);
                                    if (scaled != decoded) decoded.recycle();
                                    return scaled;
                                }
                            }
                        }
                    }
                }
                // 3. Last resort: check ImageLoader memory cache for this document thumb
                TLRPC.PhotoSize best = FileLoader.getClosestPhotoSizeWithSize(doc.thumbs, 90);
                if (best != null) {
                    Bitmap cached = ImageLoader.getInstance().getImageFromMemory(best.location, null, "90_90") != null
                            ? ImageLoader.getInstance().getImageFromMemory(best.location, null, "90_90").getBitmap()
                            : null;
                    if (cached != null) {
                        return Bitmap.createScaledBitmap(cached, sizePx, sizePx, true);
                    }
                }
            }
        } catch (Throwable ignored) {}
        return null;
    }

    public static Uri createWideInlinePngUri(Context context, int account, long documentId) {
        if (context == null || documentId == 0L) {
            return null;
        }
        Bitmap emoji = renderCachedEmojiBitmap(account, documentId, 96);
        if (emoji == null) {
            return null;
        }
        try {
            File dir = new File(context.getCacheDir(), "notif_emoji");
            if (!dir.exists() && !dir.mkdirs()) {
                emoji.recycle();
                return null;
            }
            File out = new File(dir, "ce_" + documentId + ".png");
            try (FileOutputStream fos = new FileOutputStream(out)) {
                emoji.compress(Bitmap.CompressFormat.PNG, 100, fos);
            }
            emoji.recycle();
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
