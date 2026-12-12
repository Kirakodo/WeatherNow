# Eigener App-Code bleibt vollständig erhalten (Reflexion, Widgets, Worker, JSON).
-keep class de.kirakodo.weathernow.** { *; }
# Karte
-keep class org.osmdroid.** { *; }
-dontwarn org.osmdroid.**
# Zeilennummern für lesbare Absturzberichte
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile
