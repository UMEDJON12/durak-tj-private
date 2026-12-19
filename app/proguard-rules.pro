# Keep Gson serialized models for game state, stats, and Bluetooth protocol
-keep class tj.durak.game.engine.** { *; }
-keep class tj.durak.game.data.** { *; }
-keep class tj.durak.game.bluetooth.** { *; }
-keepattributes Signature
-keepattributes *Annotation*
-keepclassmembers enum * {
    public static **[] values();
    public static ** valueOf(java.lang.String);
}
