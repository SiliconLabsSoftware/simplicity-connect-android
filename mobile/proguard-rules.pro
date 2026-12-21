# =============================================================================
# R8 / ProGuard rules — Simplicity Connect (mobile)
# Start with broad, safe keeps for reflection-heavy paths; tighten after smoke tests.
# =============================================================================

# ---- General / Kotlin / annotations -----------------------------------------
-keepattributes *Annotation*, Signature, InnerClasses, EnclosingMethod, Exception
-keepattributes SourceFile, LineNumberTable
-renamesourcefileattribute SourceFile

-keep class kotlin.Metadata { *; }
-dontwarn kotlin.**
-dontwarn kotlinx.coroutines.**

# Parcelize / Parcelable
-keepclassmembers class * implements android.os.Parcelable {
    public static final ** CREATOR;
}

# Enums used via name()/valueOf() (Gson, storage)
-keepclassmembers enum * {
    public static **[] values();
    public static ** valueOf(java.lang.String);
}

# ---- Gson -------------------------------------------------------------------
# Models serialized with Gson / @SerializedName (reliability, GATT, advertiser, Matter prefs).
-keep class com.google.gson.** { *; }
-dontwarn com.google.gson.**

-keepclassmembers,allowobfuscation class * {
    @com.google.gson.annotations.SerializedName <fields>;
}

-keep class com.siliconlabs.bledemo.features.reliability_test.data.** { *; }
-keep class com.siliconlabs.bledemo.features.configure.gatt_configurator.models.** { *; }
-keep class com.siliconlabs.bledemo.features.configure.gatt_configurator.import_export.data.** { *; }
-keep class com.siliconlabs.bledemo.features.configure.advertiser.models.** { *; }
-keep class com.siliconlabs.bledemo.features.demo.matter_demo.model.** { *; }
-keep class com.siliconlabs.bledemo.features.demo.thunderboard_demos.demos.environment.model.** { *; }
-keep class com.siliconlabs.bledemo.features.demo.wifi_provisioning.model.** { *; }
-keep class com.siliconlabs.bledemo.features.demo.devkitsensor917.model.** { *; }

# ---- Retrofit + OkHttp ------------------------------------------------------
-keepattributes RuntimeVisibleAnnotations, RuntimeVisibleParameterAnnotations
-keepclassmembers,allowshrinking,allowobfuscation interface * {
    @retrofit2.http.* <methods>;
}
-dontwarn org.codehaus.mojo.animal_sniffer.IgnoreJRERequirement
-dontwarn javax.annotation.**
-dontwarn kotlin.Unit
-dontwarn retrofit2.KotlinExtensions
-dontwarn retrofit2.KotlinExtensions$*

-keep interface com.siliconlabs.bledemo.features.demo.wifi_provisioning.interfaces.** { *; }
-keep interface com.siliconlabs.bledemo.features.demo.devkitsensor917.interface.** { *; }
-keep class com.siliconlabs.bledemo.features.demo.wifi_provisioning.interfaces.** { *; }
-keep class com.siliconlabs.bledemo.features.demo.devkitsensor917.interface.** { *; }

# ---- Hilt / Dagger (consumer rules usually enough; keep entry points) --------
-keep class dagger.hilt.** { *; }
-keep class javax.inject.** { *; }
-keep class * extends dagger.hilt.android.internal.managers.ViewComponentManager$FragmentContextWrapper { *; }
-keep @dagger.hilt.android.HiltAndroidApp class * { *; }
-keep @dagger.hilt.android.AndroidEntryPoint class * { *; }
-keep @dagger.hilt.android.lifecycle.HiltViewModel class * { *; }

# ---- Room -------------------------------------------------------------------
-keep class * extends androidx.room.RoomDatabase
-keep @androidx.room.Entity class *
-dontwarn androidx.room.paging.**

# ---- LibGDX / JNI (Motion demo) ---------------------------------------------
-keep class com.badlogic.gdx.** { *; }
-keep class com.badlogic.** { *; }
-dontwarn com.badlogic.gdx.**
-keepclasseswithmembernames,includedescriptorclasses class * {
    native <methods>;
}

# ---- Matter / CHIP JNI (local JARs in mobile/libs; no consumer ProGuard rules) -
# libCHIPController.so JNI_OnLoad looks up chip.* Java classes by exact name.
# R8 was renaming ChipClusters$* etc. → JNI_ERR / UnsatisfiedLinkError on MatterDemoActivity.
-keep class chip.** { *; }
-keep interface chip.** { *; }
-keepclassmembers class chip.** { *; }
-keep class matter.** { *; }
-keep interface matter.** { *; }
-keepclassmembers class matter.** { *; }

# ---- App reflection (Matter / Channel Sounding) -----------------------------
# Field access via getDeclaredField("mode") on Matter option objects.
-keepclassmembers class * {
    *** mode;
}

# android.ranging.* is looked up via Class.forName — framework types; no app keep needed.

# ---- MQTT / WorkManager / misc libs -----------------------------------------
-keep class org.eclipse.paho.** { *; }
-dontwarn org.eclipse.paho.**
-dontwarn info.mqtt.android.**

-dontwarn com.google.android.gms.**
-dontwarn com.google.mlkit.**

# OpenCSV
-dontwarn com.opencsv.**
-keep class com.opencsv.** { *; }

# Coil
-dontwarn coil.**

# Guava
-dontwarn com.google.common.**

# ViewBinding property delegate (noreflection variant — still keep generated bindings)
-keep class **.databinding.** { *; }
-keep class **.Binding { *; }

# ---- Logging (optional: keep Timber tags readable) --------------------------
-keep class timber.log.** { *; }

# Optional logging backends pulled in by commons-logging / OpenCSV (not on classpath).
# From AGP missing_rules.txt after first minifySi-ConnectReleaseWithR8 run.
-dontwarn org.apache.logging.log4j.Marker
-dontwarn org.apache.logging.log4j.MarkerManager
-dontwarn org.apache.logging.log4j.spi.AbstractLoggerAdapter
-dontwarn org.apache.logging.log4j.spi.LoggerAdapter
-dontwarn org.slf4j.Logger
-dontwarn org.slf4j.LoggerFactory
-dontwarn org.slf4j.Marker
-dontwarn org.slf4j.MarkerFactory
-dontwarn org.slf4j.spi.LocationAwareLogger
