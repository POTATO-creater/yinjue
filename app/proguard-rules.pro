# ============================================================
# 混淆规则
#
# 这份文件的核心目标是「不崩」，其次才是「变小」。
# 下面每条规则后面都写了为什么，不要随手删。
# ============================================================

# ---- 自研代码整体保留 ----
# 我们的代码总共几百 KB，混淆收益很小，但踩坑代价很大：
# - Fragment 被改名后，系统在「进程被回收 → 恢复界面」时用**原始类名**反射重建，
#   找不到类就 ClassNotFoundException 闪退；
# - ViewModel 同样由 FragmentFactory 反射创建；
# - Gson 的数据模型、TypeToken 的匿名子类全靠字段名和泛型签名工作。
# 与其一条条列 keep，不如整包保留，换来确定性。
-keep class com.yinjue.music.** { *; }

# ---- Gson ----
# 少了这三行，`gson.fromJson(raw, object : TypeToken<List<Song>>() {}.type)`
# 会静默解析成 LinkedTreeMap，而不是 Song。
# 编译期完全正常，运行时一取字段就 ClassCastException —— 典型的「release 才崩」。
-keep class com.google.gson.reflect.TypeToken { *; }
-keep class * extends com.google.gson.reflect.TypeToken { *; }
-keepattributes Signature
-keepattributes *Annotation*
-keepattributes EnclosingMethod
-keepattributes InnerClasses

# ---- 枚举（R8 的 enum 优化会改 values()/valueOf 的行为）----
-keepclassmembers enum * {
    public static **[] values();
    public static ** valueOf(java.lang.String);
}

# ---- 序列化 ----
-keepclassmembers class * implements java.io.Serializable {
    static final long serialVersionUID;
    private static final java.io.ObjectStreamField[] serialPersistentFields;
    !static !transient <fields>;
    private void writeObject(java.io.ObjectOutputStream);
    private void readObject(java.io.ObjectInputStream);
    java.lang.Object writeReplace();
    java.lang.Object readResolve();
}

# ---- ServiceLoader ----
# kotlinx-coroutines 靠 META-INF/services 找到 Main 调度器。
# 文件被删或类名对不上，Dispatchers.Main 会直接抛
# "Module with the Main dispatcher had failed to initialize"。
-keep class kotlinx.coroutines.internal.MainDispatcherFactory { *; }
-keep class kotlinx.coroutines.android.AndroidDispatcherFactory { *; }
-keepnames class kotlinx.coroutines.android.AndroidDispatcherFactory

# ---- 第三方库的常规豁免 ----
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn javax.annotation.**
-dontwarn kotlinx.coroutines.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**

# Media3 通过反射加载控制器/渲染器
-keep class androidx.media3.** { *; }
-dontwarn androidx.media3.**

# ---- 崩溃日志可读性 ----
# 保留行号，配合 build/outputs/mapping/release/mapping.txt 能把堆栈还原到具体代码行。
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile
