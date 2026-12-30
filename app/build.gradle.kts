plugins {
    id("com.android.application") version "8.8.2"
    id("org.jetbrains.kotlin.android") version "2.1.10"
    id("org.jetbrains.kotlin.plugin.compose") version "2.1.10"
    id("com.google.devtools.ksp") version "2.1.10-1.0.31"
    id("com.google.dagger.hilt.android") version "2.55"
    jacoco
}

android {
    namespace = "ru.potracheno"
    compileSdk = 35
    defaultConfig {
        applicationId = "ru.potracheno"
        minSdk = 26
        targetSdk = 35
        versionCode = 2
        versionName = "1.1"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }
    sourceSets["androidTest"].assets.srcDir("schemas")
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    buildFeatures {
        compose = true
        buildConfig = true
    }
}

ksp { arg("room.schemaLocation", "$projectDir/schemas") }

dependencies {
    val compose = platform("androidx.compose:compose-bom:2025.02.00")
    implementation(compose)
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-core")
    implementation("androidx.activity:activity-compose:1.10.1")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("androidx.lifecycle:lifecycle-viewmodel-ktx:2.8.7")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.1")
    implementation("com.google.dagger:hilt-android:2.55")
    ksp("com.google.dagger:hilt-compiler:2.55")
    implementation("androidx.room:room-ktx:2.6.1")
    ksp("androidx.room:room-compiler:2.6.1")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.10.1")
    androidTestImplementation(compose)
    androidTestImplementation("androidx.compose.ui:ui-test-junit4")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
    androidTestImplementation("androidx.test:runner:1.6.2")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
}

jacoco { toolVersion = "0.8.13" }
tasks.withType<Test>().configureEach {
    extensions.configure<JacocoTaskExtension> { isEnabled = true }
}
tasks.register<JacocoReport>("jacocoDebugReport") {
    dependsOn("testDebugUnitTest")
    executionData(layout.buildDirectory.file("jacoco/testDebugUnitTest.exec"))
    classDirectories.from(fileTree("build/tmp/kotlin-classes/debug") {
        include("**/domain/**", "**/application/**")
    })
    sourceDirectories.from("src/main/java")
    reports {
        xml.required.set(true)
        html.required.set(true)
    }
}

@org.gradle.work.DisableCachingByDefault(because = "Личные изображения остаются в локальной сборке")
abstract class Branding : DefaultTask() {
    @get:InputFiles @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val images: ConfigurableFileCollection
    @get:InputFile @get:PathSensitive(PathSensitivity.NONE)
    abstract val notebook: RegularFileProperty
    @get:OutputDirectory abstract val output: DirectoryProperty

    @TaskAction fun generate() {
        val root = output.get().asFile
        root.deleteRecursively()
        fun target(path: String) = root.resolve(path).also { it.parentFile.mkdirs() }
        val icon = target("mipmap-anydpi/ic_launcher.xml")
        val scene = images.files.any { it.name == "splash.png" }
        for (png in images) {
            val path = png.parentFile.name + "/" + png.name
            try {
                check(javax.imageio.ImageIO.getImageReadersByFormatName("png").next().run {
                    try {
                        javax.imageio.ImageIO.createImageInputStream(png).use {
                            input = it
                            read(0) != null
                        }
                    } finally { dispose() }
                })
            } catch (e: Exception) {
                throw GradleException("Повреждён PNG local-assets/$path", e)
            }
            png.copyTo(target("drawable-nodpi/personal_" + png.name))
        }
        if (images.files.none { it.name == "icon.png" }) notebook.get().asFile.copyTo(icon)
        else {
            target("drawable/framed.xml").writeText("""
                <inset xmlns:android="http://schemas.android.com/apk/res/android"
                    android:drawable="@drawable/personal_icon" android:inset="25%" />
            """.trimIndent())
            icon.writeText("""
                <adaptive-icon xmlns:android="http://schemas.android.com/apk/res/android">
                    <background android:drawable="@color/frame_background" />
                    <foreground android:drawable="@drawable/framed" />
                </adaptive-icon>
            """.trimIndent())
        }
        target("values/branding.xml").writeText("""
            <resources>
                <color name="frame_background">#543C1D</color>
                <bool name="has_scene">$scene</bool>
                <item type="drawable" name="start_scene">@drawable/${if (scene) "personal_splash" else "ic_notebook"}</item>
            </resources>
        """.trimIndent())
    }
}

val personalImages = rootProject.fileTree("local-assets") { include("launcher/icon.png", "splash/splash.png") }

// Личные файлы попадают также в промежуточные ресурсы и APK.
tasks.configureEach {
    outputs.doNotCacheIf("Сборка с личным оформлением") { !personalImages.isEmpty }
}

androidComponents.onVariants { variant ->
    val branding = tasks.register<Branding>("prepare" + variant.name.replaceFirstChar { it.uppercase() } + "Branding") {
        images.from(personalImages)
        notebook.set(layout.projectDirectory.file("standard/ic_launcher.xml"))
    }
    variant.sources.res!!.addGeneratedSourceDirectory(branding, Branding::output)
}
