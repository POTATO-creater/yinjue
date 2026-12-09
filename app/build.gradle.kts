plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.yinjue.music"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.yinjue.music"
        minSdk = 27            // Android 8.1
        targetSdk = 34
        versionCode = 11
        versionName = "1.0.10"

        // 应用内更新：清单地址从 gradle.properties 的 updateManifestUrl 读，
        // 没配就是空串（功能会提示「未配置」，不影响任何别的功能）。
        // 用 buildConfigField 而不是写死在代码里，是为了换地址不用改源码。
        val updateUrl = (project.findProperty("updateManifestUrl") as String?)?.trim().orEmpty()
        buildConfigField("String", "UPDATE_URL", "\"$updateUrl\"")

        // 注意：这里**不开** vectorDrawables.useSupportLibrary。
        // minSdk 是 27，系统原生支持 VectorDrawable，开兼容模式反而会让每个图标
        // 走 AppCompat 的额外转换路径，减慢了布局 inflate —— 启动阶段尤其明显。
    }

    // ---- 签名：密钥信息只从环境变量读取，绝不写进仓库 ----
    // 本地构建：在 ~/.gradle/gradle.properties 或系统环境变量里设置
    // CI 构建：在 GitHub Secrets 里配置
    val keystorePath = System.getenv("KEYSTORE_PATH")
    val keystorePass = System.getenv("KEYSTORE_PASSWORD")
    val keyAliasEnv = System.getenv("KEY_ALIAS")
    val keyPass = System.getenv("KEY_PASSWORD")

    signingConfigs {
        if (keystorePath != null && keystorePass != null && keyAliasEnv != null && keyPass != null) {
            create("release") {
                storeFile = file(keystorePath)
                storePassword = keystorePass
                keyAlias = keyAliasEnv
                keyPassword = keyPass
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true          // R8 混淆 + 裁剪，压缩包体
            isShrinkResources = true        // 移除无用资源
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            // 有密钥才签名，否则产出 unsigned 包（CI 里一定会有密钥）
            signingConfigs.findByName("release")?.let { signingConfig = it }
        }
        debug {
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
        isCoreLibraryDesugaringEnabled = true   // 兼容 java.time 等 API
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    buildFeatures {
        viewBinding = true
        buildConfig = true       // StartupTimer 里用 BuildConfig.DEBUG 控制启动日志
    }

    testOptions {
        unitTests {
            // 让 Robolectric 能读到真实资源，否则布局测试没有意义
            isIncludeAndroidResources = true
            all {
                // Robolectric 自己要去仓库拉 android-all 运行时，不走 Gradle 的仓库配置，
                // 所以单独给个开关：国内网络慢就在 gradle.properties 里写
                // robolectricRepo=https://maven.aliyun.com/repository/public
                val roboRepo = (project.findProperty("robolectricRepo") as String?)
                    ?: "https://repo1.maven.org/maven2"
                it.systemProperty("robolectric.dependency.repo.url", roboRepo)
                it.testLogging {
                    events("passed", "failed", "skipped")
                    exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
                }
            }
        }
    }

    packaging {
        resources {
            excludes += setOf(
                "/META-INF/{AL2.0,LGPL2.1}",
                "/META-INF/DEPENDENCIES",
                "META-INF/*.kotlin_module"
            )
        }
    }

    lint {
        // MissingClass： androidx.startup.InitializationProvider 由 material 的
        // 传递依赖在 R8 阶段提供，lint 的 debug 类路径看不到它，属于误报。
        // 保留那个 provider 声明是有意的 —— 它用来移除 emoji2 初始化器，省启动时间。
        disable += setOf("MissingClass")
        // 这两条是真问题，不能 disable，已修：
        //   MissingPermission  → DownloadService 通知前检查了 POST_NOTIFICATIONS
        //   UseAppTint         → 所有布局的 android:tint 改成了 app:tint
        abortOnError = true
    }
}

dependencies {
    // 核心库体积都不大，按需引入，不引整个 AndroidX 全家桶
    implementation("androidx.core:core-ktx:1.12.0")
    implementation("androidx.appcompat:appcompat:1.6.1")
    implementation("com.google.android.material:material:1.11.0")
    implementation("androidx.constraintlayout:constraintlayout:2.1.4")
    implementation("androidx.recyclerview:recyclerview:1.3.2")
    implementation("androidx.fragment:fragment-ktx:1.6.2")
    implementation("androidx.lifecycle:lifecycle-viewmodel-ktx:2.7.0")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.7.0")

    // 协程
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.7.3")

    // 网络：OkHttp 单独用，不引 Retrofit（省体积）
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("com.google.code.gson:gson:2.10.1")

    // 图片加载：Coil 比 Glide 轻
    implementation("io.coil-kt:coil:2.5.0")

    // 播放：Media3（ExoPlayer + 后台服务 + 通知）
    implementation("androidx.media3:media3-exoplayer:1.2.1")
    implementation("androidx.media3:media3-session:1.2.1")

    // desugaring 运行时
    coreLibraryDesugaring("com.android.tools:desugar_jdk_libs:2.0.4")

    // 单元测试：Robolectric 让「启动冒烟」和「布局 inflate」能在 JVM 上跑，
    // 不需要手机也不需要模拟器，CI 里几十秒就能拦下「装上就闪退」这类问题。
    // 国内网络首次跑会从 Maven Central 拉 android-all 运行时（约 100MB），
    // 慢的话可在 gradle.properties 里加国内镜像，或直接跳过测试只编译。
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.robolectric:robolectric:4.11.1")
    testImplementation("androidx.test:core:1.5.0")
}
