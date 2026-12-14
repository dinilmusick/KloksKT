plugins {
    kotlin("jvm") version "2.0.21"
    `java-library`
    `maven-publish`
}

group = "com.dinilmusick.ultrstarmada"
version = "0.2.0"

repositories {
    mavenLocal()
    mavenCentral()
    maven {
        name = "GitHubPackagesGut"
        url = uri("https://maven.pkg.github.com/dinilmusick/GutKT")
        credentials {
            username = project.findProperty("gpr.user") as String? ?: System.getenv("GITHUB_ACTOR")
            password = project.findProperty("gpr.key") as String? ?: System.getenv("GITHUB_TOKEN")
        }
    }
    maven {
        name = "GitHubPackagesKrnl"
        url = uri("https://maven.pkg.github.com/dinilmusick/KrnlKT")
        credentials {
            username = project.findProperty("gpr.user") as String? ?: System.getenv("GITHUB_ACTOR")
            password = project.findProperty("gpr.key") as String? ?: System.getenv("GITHUB_TOKEN")
        }
    }
    maven {
        name = "GitHubPackagesFrnl"
        url = uri("https://maven.pkg.github.com/dinilmusick/FrnlKT")
        credentials {
            username = project.findProperty("gpr.user") as String? ?: System.getenv("GITHUB_ACTOR")
            password = project.findProperty("gpr.key") as String? ?: System.getenv("GITHUB_TOKEN")
        }
    }
}

dependencies {
    api("com.dinilmusick.ultrstarmada:gut-kt:0.2.0")
    api("com.dinilmusick.ultrstarmada:krnl-kt:0.2.0")
    api("com.dinilmusick.ultrstarmada:frnl-kt:0.2.0")
    testImplementation(kotlin("test"))
}

kotlin {
    jvmToolchain(17)
}

tasks.test {
    useJUnitPlatform()
}

publishing {
    publications {
        create<MavenPublication>("maven") {
            from(components["java"])
            artifactId = "kloks-kt"
        }
    }
    repositories {
        maven {
            name = "GitHubPackages"
            url = uri("https://maven.pkg.github.com/dinilmusick/KloksKT")
            credentials {
                username = project.findProperty("gpr.user") as String? ?: System.getenv("GITHUB_ACTOR")
                password = project.findProperty("gpr.key") as String? ?: System.getenv("GITHUB_TOKEN")
            }
        }
    }
}
