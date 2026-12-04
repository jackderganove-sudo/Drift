# GeckoView ships its own consumer rules in the AAR.
# kotlinx.serialization: keep generated serializers of our model classes
-keepclassmembers @kotlinx.serialization.Serializable class com.jackderganove.drift.** {
    *** Companion;
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class com.jackderganove.drift.**$$serializer { *; }
