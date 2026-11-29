import java.util.Properties

pluginManagement {
    // 镜像地址定义在 gradle.properties 的 mavenCentralMirrorUrl，插件与依赖两处共用。
    val mavenCentralMirrorUrl: String by settings
    repositories {
        maven("https://api.xposed.info/")
        google()
        maven(mavenCentralMirrorUrl)
        mavenCentral()
        gradlePluginPortal()
    }
}
plugins {
    id("org.gradle.toolchains.foojay-resolver-convention") version "1.0.0"
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    val mavenCentralMirrorUrl: String by settings
    repositories {
        google()
        maven(mavenCentralMirrorUrl)
        mavenCentral()
        maven { url = uri("https://jitpack.io") }
        maven { url = uri("https://s01.oss.sonatype.org/content/repositories/releases/") }

        val properties = Properties()
        val localProperties = File(rootDir, "local.properties")
        if (localProperties.exists()) {
            properties.load(localProperties.inputStream())
        }

        maven {
            url = uri("https://maven.pkg.github.com/compose-miuix-ui/miuix")
            credentials {
                username = properties.getProperty("gpr.user") ?: System.getenv("GITHUB_ACTOR")
                password = properties.getProperty("gpr.key") ?: System.getenv("GITHUB_TOKEN")
            }
        }
    }
}

rootProject.name = "HyperLyrics Enhanced"
include(":app")
