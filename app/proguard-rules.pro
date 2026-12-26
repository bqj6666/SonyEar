# SonyEar R8 / ProGuard keep rules

# 1. LSPosed entry point (loaded reflectively from META-INF/xposed/java_init.list)
-keep class io.github.bqj6666.sonyear.XposedEntry {
    public <init>();
    public void onModuleLoaded(io.github.libxposed.api.XposedModuleInterface$ModuleLoadedParam);
    public void onPackageReady(io.github.libxposed.api.XposedModuleInterface$PackageReadyParam);
    public boolean onHotReloading(io.github.libxposed.api.XposedModuleInterface$HotReloadingParam);
    public void onHotReloaded(io.github.libxposed.api.XposedModuleInterface$HotReloadedParam);
}

# 2. Hook hosts & DexKit
-keep class io.github.bqj6666.sonyear.hook.** { *; }
-keep class io.github.bqj6666.sonyear.DexKitLocator { *; }
-keep class org.luckypray.dexkit.** { *; }
-dontwarn org.luckypray.dexkit.**

# 3. Cross-process ContentProviders & manifest components
-keep class io.github.bqj6666.sonyear.PrefsProvider { *; }
-keep class io.github.bqj6666.sonyear.HearableSliceProvider { *; }
-keep class io.github.bqj6666.sonyear.DeviceSettingsConfigService { *; }
-keep class io.github.bqj6666.sonyear.DeviceSettingsProviderService { *; }
-keep class com.android.settingslib.bluetooth.devicesettings.** { *; }
-keep class io.github.bqj6666.sonyear.MainActivity { *; }
-keep class io.github.bqj6666.sonyear.PermissionActivity { *; }
-keep class io.github.bqj6666.sonyear.OnboardingActivity { *; }
-keep class io.github.bqj6666.sonyear.EqEditorActivity { *; }
-keep class io.github.bqj6666.sonyear.ThemeSettingsActivity { *; }
-keep class io.github.bqj6666.sonyear.OverviewCardsActivity { *; }
-keep class io.github.bqj6666.sonyear.DebugLogActivity { *; }
-keep class io.github.bqj6666.sonyear.ConnectLogActivity { *; }
-keep class io.github.bqj6666.sonyear.ManualConnectActivity { *; }
-keep class io.github.bqj6666.sonyear.TandemDebugActivity { *; }
-keep class io.github.bqj6666.sonyear.HeadsetDetectService { *; }
-keep class io.github.bqj6666.sonyear.AncTileService { *; }
-keep class io.github.bqj6666.sonyear.BootReceiver { *; }
-keep class io.github.bqj6666.sonyear.AliveReceiver { *; }
-keep class io.github.bqj6666.sonyear.NotifActionReceiver { *; }

# 4. kotlinx.serialization models in Sony Tandem core
-keepattributes *Annotation*, InnerClasses, Signature, Exceptions, SourceFile, LineNumberTable
-keep class dev.sonypods.config.** { *; }
-keepclassmembers class dev.sonypods.config.** {
    *** Companion;
    *** serializer();
}
-keep class kotlinx.serialization.** { *; }

# 5. libxposed API (compileOnly)
-keep class io.github.libxposed.api.** { *; }
-dontwarn io.github.libxposed.api.**
