# Keep kotlinx.serialization generated serializers.
-keepattributes *Annotation*, InnerClasses
-keepclassmembers class com.ori.commute.** {
    *** Companion;
    kotlinx.serialization.KSerializer serializer(...);
}
