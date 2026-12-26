# Keep Alive & Background Grant (NotificationListenerService + Shizuku helper)
-keep class com.exteragram.messenger.keepalive.KeepAliveNotificationListenerService { *; }
-keep class com.exteragram.messenger.keepalive.KeepAliveHelper { *; }
-keep class com.exteragram.messenger.keepalive.DhizukuNotificationHelper { *; }
-keep class com.rosan.dhizuku.** { *; }
-keep class rikka.shizuku.** { *; }
-dontwarn rikka.shizuku.**
-dontwarn com.rosan.dhizuku.**

# Keep exteraGram plugin compat shims invoked only from dynamically loaded plugin DEXes (e.g. QuantaPreviewCell)
-keepclassmembers class org.telegram.ui.Cells.BaseCell {
    protected void drawAvatarWithOnlineStatus(android.graphics.Canvas, org.telegram.messenger.ImageReceiver);
}
-keepclassmembers class org.telegram.ui.Cells.DialogCell {
    protected void drawAvatarWithOnlineStatus(android.graphics.Canvas, org.telegram.messenger.ImageReceiver);
}
