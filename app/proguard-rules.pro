# Keep Activity & custom XML-inflated Views intact during R8 shrinking
-keep public class com.autonomous.brsim.ui.MainActivity { *; }
-keep public class com.autonomous.brsim.ui.view.** {
    public <init>(android.content.Context);
    public <init>(android.content.Context, android.util.AttributeSet);
    public <init>(android.content.Context, android.util.AttributeSet, int);
}

# Keep domain models & JSON snapshot fields intact
-keep class com.autonomous.brsim.core.model.** { *; }

# Keep SQLiteOpenHelper subclass & adapter intact
-keep class com.autonomous.brsim.core.storage.MatchDatabase { *; }
-keep class com.autonomous.brsim.ui.adapter.MatchLogAdapter { *; }

# Preserve line numbers for clean crash diagnostics
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile
