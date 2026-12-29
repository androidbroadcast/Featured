package demo;

import dev.androidbroadcast.featured.gradle.FeaturedBindingCheckPlugin;
import dev.androidbroadcast.featured.gradle.FeaturedExtension;
import org.gradle.api.Plugin;
import org.gradle.api.Project;

public class FeaturedReader implements Plugin<Project> {
    @Override public void apply(Project project) {
        project.getPluginManager().apply(FeaturedBindingCheckPlugin.class);
        project.getPluginManager().apply("dev.androidbroadcast.featured");
        project.getExtensions().getByType(FeaturedExtension.class).testProfile("development", null);
    }
}
