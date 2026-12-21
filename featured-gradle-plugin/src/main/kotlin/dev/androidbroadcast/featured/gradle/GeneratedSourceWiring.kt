package dev.androidbroadcast.featured.gradle

import org.gradle.api.Project
import org.gradle.api.file.Directory
import org.gradle.api.provider.Provider
import org.jetbrains.kotlin.gradle.dsl.KotlinJvmProjectExtension
import org.jetbrains.kotlin.gradle.dsl.KotlinMultiplatformExtension

/**
 * Wires [generatedDir] into the KMP `commonMain` source set.
 *
 * `KotlinSourceSet.kotlin` is Gradle's [org.gradle.api.file.SourceDirectorySet], whose
 * `srcDir(Object)` accepts a [Provider]/[Directory]. `com.android.kotlin.multiplatform.library`
 * co-requires `org.jetbrains.kotlin.multiplatform` (`commonMain` exists), so this branch covers it
 * too.
 *
 * [generatedDir] is the producer task's @OutputDirectory provider (`task.flatMap { it.outputDir }`).
 * `srcDir(Provider)` records the producer task as the directory's builder, so Gradle auto-infers the
 * task dependency for every consumer — no explicit `dependsOn` needed.
 */
internal fun wireGeneratedSourcesToKmp(
    project: Project,
    generatedDir: Provider<out Directory>,
) {
    val kotlin = project.extensions.getByType(KotlinMultiplatformExtension::class.java)
    kotlin.sourceSets
        .getByName("commonMain")
        .kotlin
        .srcDir(generatedDir)
}

/**
 * Wires [generatedDir] into the Kotlin/JVM `main` source set.
 *
 * As with [wireGeneratedSourcesToKmp], `KotlinSourceSet.kotlin` is Gradle's
 * [org.gradle.api.file.SourceDirectorySet]. [generatedDir] is the producer task's @OutputDirectory
 * provider (`task.flatMap { it.outputDir }`); `srcDir(Provider)` records the producer task as the
 * directory's builder, so Gradle auto-infers the task dependency for every consumer — no explicit
 * `dependsOn` needed.
 */
internal fun wireGeneratedSourcesToKotlinJvm(
    project: Project,
    generatedDir: Provider<out Directory>,
) {
    val kotlin = project.extensions.getByType(KotlinJvmProjectExtension::class.java)
    kotlin.sourceSets
        .getByName("main")
        .kotlin
        .srcDir(generatedDir)
}

