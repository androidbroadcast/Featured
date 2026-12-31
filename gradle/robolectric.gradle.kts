// Consume one directory through a project dependency without reading the root project's task model.
val sdks =
    configurations.detachedConfiguration(
        dependencies.project(mapOf("path" to ":", "configuration" to "robolectricSdkElements")),
    )

abstract class RobolectricSdkArguments : CommandLineArgumentProvider {
    @get:InputDirectory
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val directory: DirectoryProperty

    override fun asArguments(): Iterable<String> =
        listOf(
            "-Drobolectric.offline=true",
            "-Drobolectric.dependency.dir=${directory.get().asFile.absolutePath}",
        )
}

val sdkArguments = objects.newInstance<RobolectricSdkArguments>()
sdkArguments.directory.set(layout.dir(sdks.elements.map { it.single().asFile }))

tasks.withType<Test>().configureEach {
    jvmArgumentProviders.add(sdkArguments)
}
