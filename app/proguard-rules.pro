# JSch loads its algorithms reflectively
-keep class com.jcraft.jsch.** { *; }
-dontwarn com.jcraft.jsch.**
-dontwarn org.bouncycastle.**
-dontwarn org.slf4j.**
-dontwarn org.apache.logging.**
-dontwarn org.newsclub.**
-dontwarn com.sun.jna.**
-dontwarn org.ietf.jgss.**
