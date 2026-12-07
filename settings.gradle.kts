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

// COUI-Kit 用本地源码复合构建（不用 Maven 制品，直接编最新源码）
val couiSource = file("../COUI-Kit")
if (couiSource.resolve("settings.gradle.kts").exists()) {
    includeBuild(couiSource) {
        dependencySubstitution {
            substitute(module("io.github.itoseo:coui")).using(project(":coui"))
            substitute(module("io.github.itoseo:coui-icons")).using(project(":coui-icons"))
        }
    }
}
