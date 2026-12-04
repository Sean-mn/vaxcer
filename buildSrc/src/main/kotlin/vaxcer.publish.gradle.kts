import com.vanniktech.maven.publish.JavadocJar
import com.vanniktech.maven.publish.KotlinJvm

// Maven Central(Central Portal) 배포 설정. 배포하는 모듈만 이 플러그인을 적용한다.
//
// 필요한 값 (~/.gradle/gradle.properties 또는 ORG_GRADLE_PROJECT_ 환경변수):
//   mavenCentralUsername, mavenCentralPassword       Central Portal 의 사용자 토큰
//   signingInMemoryKey, signingInMemoryKeyPassword   ASCII armored GPG 비밀키와 암호
plugins {
    id("com.vanniktech.maven.publish")
}

mavenPublishing {
    configure(KotlinJvm(javadocJar = JavadocJar.Empty(), sourcesJar = true))
    publishToMavenCentral(automaticRelease = false) // 업로드 후 Central Portal 에서 확인하고 공개한다
    if (providers.gradleProperty("signingInMemoryKey").isPresent) {
        signAllPublications()
    }

    coordinates(project.group.toString(), project.name, project.version.toString())
    pom {
        name.set(project.name)
        description.set(provider { project.description ?: "vaxcer: ${project.name}" })
        inceptionYear.set("2026")
        url.set("https://github.com/tmp-it-play/vaxcer")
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
            url.set("https://github.com/tmp-it-play/vaxcer")
            connection.set("scm:git:https://github.com/tmp-it-play/vaxcer.git")
            developerConnection.set("scm:git:ssh://git@github.com/tmp-it-play/vaxcer.git")
        }
    }
}
