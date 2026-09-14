-keep class com.huawei.android.app.NotificationManagerEx{
    *;
}

-keep class * implements one.yufz.hmspush.hook.fakedevice.IFakeDevice {
    <init>(...);
}
