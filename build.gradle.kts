import org.jetbrains.intellij.platform.gradle.TestFrameworkType

plugins {
    kotlin("jvm") version "2.4.20"
    id("org.jetbrains.intellij.platform") version "2.20.1"
}

group = "com.qbyteconsulting.moonbit"
version = providers.gradleProperty("pluginVersion").get()

repositories {
    mavenCentral()
    intellijPlatform {
        defaultRepositories()
    }
}

dependencies {
    intellijPlatform {
        val localPath = providers.gradleProperty("platformLocalPath")
        if (localPath.isPresent) {
            local(localPath.get())
        } else {
            intellijIdea(providers.gradleProperty("platformVersion").get())
        }
        bundledModule("intellij.platform.lsp")
        bundledModule("intellij.platform.smRunner")
        bundledModule("intellij.platform.testRunner")
        testFramework(TestFrameworkType.Platform)
        pluginVerifier()
    }
    testImplementation("junit:junit:4.13.2")
}

kotlin {
    jvmToolchain(25)
}

intellijPlatform {
    buildSearchableOptions = false
    pluginConfiguration {
        ideaVersion {
            sinceBuild = "262"
            // No upper bound, so a new IDE release does not disable the plugin.
            untilBuild = provider { null }
        }
    }
    // Secrets come from the environment, so none are stored in the repository.
    signing {
        certificateChain = providers.environmentVariable("CERTIFICATE_CHAIN")
        privateKey = providers.environmentVariable("PRIVATE_KEY")
        password = providers.environmentVariable("PRIVATE_KEY_PASSWORD")
    }
    publishing {
        token = providers.environmentVariable("PUBLISH_TOKEN")
    }
    pluginVerification {
        ides {
            val localPath = providers.gradleProperty("platformLocalPath")
            if (localPath.isPresent) local(localPath.get()) else recommended()
        }
    }
}

tasks.test {
    // Parser tests sweep real MoonBit sources when these directories exist.
    systemProperty(
        "moonbit.corpus",
        providers.gradleProperty("moonbitCorpus").getOrElse(""),
    )
}
