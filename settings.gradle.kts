pluginManagement {
    repositories {
        maven { url = uri("https://repo1.maven.org/maven2") }
        gradlePluginPortal()
        maven { url = uri("https://maven.aliyun.com/repository/gradle-plugin") }
        maven { url = uri("https://maven.aliyun.com/repository/google") }
        maven { url = uri("https://maven.aliyun.com/repository/public") }
        google()
        mavenCentral()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        maven { url = uri("https://repo1.maven.org/maven2") }
        mavenLocal()
        maven { url = uri("https://maven.aliyun.com/repository/google") }
        maven { url = uri("https://maven.aliyun.com/repository/public") }
        google()
        mavenCentral()
    }
}

rootProject.name = "AgyUI"
include(":app")

// COUI-Kit：
//   若同级目录存在 COUI-Kit 源码，则复合构建（用最新源码）；
//   否则回退到 Maven 制品 io.github.itoseo:coui（见 app/build.gradle.kts 的 dependencies）。
val couiCandidates = listOf(file("../COUI-Kit"), file("COUI-Kit"))
val couiSource = couiCandidates.firstOrNull { it.resolve("settings.gradle.kts").exists() }
if (couiSource != null) {
    includeBuild(couiSource) {
        dependencySubstitution {
            substitute(module("io.github.itoseo:coui")).using(project(":coui"))
            substitute(module("io.github.itoseo:coui-icons")).using(project(":coui-icons"))
        }
    }
}
