# Keep Alive & Background Grant (NotificationListenerService + Shizuku helper)
-keep class com.exteragram.messenger.keepalive.KeepAliveNotificationListenerService { *; }
-keep class com.exteragram.messenger.keepalive.KeepAliveHelper { *; }
-keep class com.exteragram.messenger.keepalive.DhizukuNotificationHelper { *; }
-keep class com.rosan.dhizuku.** { *; }
-keep class rikka.shizuku.** { *; }
-dontwarn rikka.shizuku.**
-dontwarn com.rosan.dhizuku.**
