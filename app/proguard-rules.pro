# kotlinx.serialization: keep the generated serializers of the app's @Serializable classes
# (the library's own consumer rules cover the rest).
-keepclassmembers @kotlinx.serialization.Serializable class app.openparcels.** {
    *** Companion;
    *** INSTANCE;
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class app.openparcels.**$$serializer { *; }
