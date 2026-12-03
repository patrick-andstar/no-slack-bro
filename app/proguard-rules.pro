# OkHttp 与 Room 正式包混淆保留规则
-dontwarn okhttp3.**
-dontwarn okio.**
-keep class * extends androidx.room.RoomDatabase
-keep @androidx.room.Entity class *
