import com.vanniktech.maven.publish.DeploymentValidation
import com.vanniktech.maven.publish.KotlinJvm
import org.gradle.api.publish.maven.MavenPublication

plugins {
    id("com.vanniktech.maven.publish.base")
}

val relocate = providers.gradleProperty("relocateLegacy").isPresent
val targetGroup = project.group.toString()
if (relocate) {
    publishing.publications.create<MavenPublication>("relocation") {
        pom {
            packaging = "pom"
            distributionManagement {
                relocation {
                    groupId.set(targetGroup)
                }
            }
        }
    }
}

mavenPublishing {
    if (!relocate) configure(KotlinJvm())
    publishToMavenCentral(automaticRelease = false, validateDeployment = DeploymentValidation.PUBLISHED)
    if (providers.gradleProperty("signingInMemoryKey").isPresent) {
        signAllPublications()
    }

    coordinates(if (relocate) "io.github.tmp-it-play" else targetGroup, project.name, project.version.toString())
    pom {
        name.set(project.name)
        description.set(provider { project.description ?: "vaxcer: ${project.name}" })
        inceptionYear.set("2026")
        url.set("https://github.com/vaxcer/vaxcer")
        licenses {
            license {
                name.set("MIT License")
                url.set("https://opensource.org/license/mit")
                distribution.set("repo")
            }
        }
        developers {
            developer {
                id.set("snowykte0426")
                name.set("snowykte0426")
                url.set("https://github.com/snowykte0426")
            }
        }
        scm {
            url.set("https://github.com/vaxcer/vaxcer")
            connection.set("scm:git:https://github.com/vaxcer/vaxcer.git")
            developerConnection.set("scm:git:ssh://git@github.com/vaxcer/vaxcer.git")
        }
    }
}
