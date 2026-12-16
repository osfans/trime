/*
 * SPDX-FileCopyrightText: 2015 - 2025 Rime community
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
import com.android.build.api.dsl.ApplicationExtension
import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.api.artifacts.VersionCatalogsExtension
import org.gradle.api.logging.LogLevel
import org.gradle.api.tasks.TaskAction
import org.gradle.kotlin.dsl.register
import org.jetbrains.kotlin.com.google.common.hash.Hashing
import org.jetbrains.kotlin.com.google.common.io.ByteSource
import java.io.File

@Suppress("unused")
class NativeCacheHashPlugin : Plugin<Project> {
    override fun apply(target: Project) {
        target.tasks.register<NativeCacheHashCalcTask>("calculateNativeCacheHash")
    }

    abstract class NativeCacheHashCalcTask : DefaultTask() {
        companion object {
            fun sha256(file: File): String = ByteSource.wrap(file.readBytes()).hash(Hashing.sha256()).toString()

            fun sha256(string: String) = ByteSource.wrap(string.encodeToByteArray()).hash(Hashing.sha256()).toString()

            private val nativeBuildConfigFiles =
                listOf(
                    "app/build.gradle.kts",
                    "build-logic/convention/build.gradle.kts",
                    "build-logic/convention/src/main/kotlin/NativeBaseConventionPlugin.kt",
                    "build-logic/convention/src/main/kotlin/NativeAppConventionPlugin.kt",
                    "build-logic/convention/src/main/kotlin/NativeCacheHashPlugin.kt",
                    "build-logic/convention/src/main/kotlin/ProjectExtensions.kt",
                    "build-logic/convention/src/main/kotlin/Utils.kt",
                    "build-logic/convention/src/main/kotlin/Versions.kt",
                    "gradle/wrapper/gradle-wrapper.properties",
                )
        }

        @TaskAction
        fun execute() {
            with(project) {
                val magic =
                    buildString {
                        appendLine(cmakeVersion)
                        appendLine(ndkVersion)
                        appendLine(buildAbiOverride)
                        appendLine(extensions.getByType(ApplicationExtension::class.java).defaultConfig.minSdk)
                        appendLine(runCmd("git submodule status"))
                        fileTree("src/main/jni/cmake").forEach { module ->
                            appendLine(sha256(module))
                        }
                        fileTree("src/main/jni/librime_jni").forEach { source ->
                            appendLine(sha256(source))
                        }
                        appendLine(sha256(file("src/main/jni/CMakeLists.txt")))
                        nativeBuildConfigFiles.forEach { path ->
                            val config = rootProject.file(path)
                            appendLine(path)
                            appendLine(if (config.isFile) sha256(config) else "missing")
                        }
                        val agpVersion =
                            extensions.getByType(VersionCatalogsExtension::class.java)
                                .named("libs")
                                .findVersion("androidGradlePlugin")
                                .orElseThrow { GradleException("Missing androidGradlePlugin version in gradle/libs.versions.toml") }
                                .requiredVersion
                        appendLine(sha256(agpVersion))
                    }
                val hash = sha256(magic)
                logger.log(LogLevel.DEBUG, "Native Cache Hash: $hash")
                System.getenv("GITHUB_OUTPUT")?.takeIf { it.isNotBlank() }?.let {
                    File(it).appendText("native-cache-hash=$hash")
                }
            }
        }
    }
}
