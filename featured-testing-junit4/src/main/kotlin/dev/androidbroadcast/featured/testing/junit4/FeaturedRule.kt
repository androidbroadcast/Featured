package dev.androidbroadcast.featured.testing.junit4

import dev.androidbroadcast.featured.ConfigParam
import dev.androidbroadcast.featured.FeatureFlag
import dev.androidbroadcast.featured.Featured
import dev.androidbroadcast.featured.testing.TestRemoteConfig
import dev.androidbroadcast.featured.testing.TestSession
import dev.androidbroadcast.featured.testing.TestSessionBuilder
import kotlinx.coroutines.runBlocking
import org.junit.rules.TestRule
import org.junit.runner.Description
import org.junit.runners.model.Statement
import java.util.Collections
import java.util.IdentityHashMap

/** One stable instance per graph. A failed install must leave the graph untouched. */
public fun interface TestEnvironment {
    public fun install(featured: Featured): AutoCloseable
}

/** Use before the Activity rule, after DI setup. The runner must be off Android's UI thread. */
public class FeaturedRule(
    private val environment: TestEnvironment,
    private val configure: TestSessionBuilder.() -> Unit = {},
) : TestRule {
    @Volatile private var current: TestSession? = null
    private val session: TestSession get() = checkNotNull(current) { "FeaturedRule is not active" }

    public val remote: TestRemoteConfig get() = session.remote

    public suspend fun set(
        flag: FeatureFlag,
        value: Boolean,
    ): Unit = session.set(flag, value)

    public suspend fun reset(flag: FeatureFlag): Unit = session.reset(flag)

    public suspend fun <T : Any> set(
        param: ConfigParam<T>,
        value: T,
    ): Unit = session.set(param, value)

    public suspend fun reset(param: ConfigParam<*>): Unit = session.reset(param)

    override fun apply(
        base: Statement,
        description: Description,
    ): Statement =
        object : Statement() {
            override fun evaluate() {
                check(System.getProperty("java.vm.name") != "Dalvik" || Thread.currentThread().name != "main") {
                    "Run FeaturedRule on the instrumentation thread"
                }
                check(installed.add(environment)) { "Featured is already installed in this test graph" }
                try {
                    runBlocking { TestSession.create(configure) }.use { prepared ->
                        environment.install(prepared.featured).use {
                            current = prepared
                            try {
                                base.evaluate()
                            } finally {
                                current = null
                            }
                        }
                    }
                } finally {
                    installed.remove(environment)
                }
            }
        }

    private companion object {
        val installed = Collections.synchronizedSet(Collections.newSetFromMap(IdentityHashMap<TestEnvironment, Boolean>()))
    }
}
