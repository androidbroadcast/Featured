package bench.tracing

/** Single-threaded, session-owned QA prototype. Only the wrapped application call site counts. */
internal class ReadTrace(
    private val maxKeys: Int = 64,
    private val sampleEvery: Int = 0,
    private val maxSites: Int = 8,
) {
    enum class Kind { Live, Snapshot, Group }

    data class Site(
        val key: String,
        val kind: Kind,
        val caller: String,
    )

    private val counts = mutableMapOf<String, LongArray>()
    private val history = ArrayDeque<Site>()
    val sites: List<Site> get() = history.toList()
    var dropped: Long = 0L
        private set

    init {
        require(maxKeys > 0 && sampleEvery >= 0 && maxSites > 0)
    }

    fun count(
        key: String,
        kind: Kind,
    ): Long = counts[key]?.get(kind.ordinal) ?: 0L

    inline fun <T> read(
        key: String,
        kind: Kind,
        block: () -> T,
    ): T {
        record(key, kind)
        return block()
    }

    fun record(
        key: String,
        kind: Kind,
    ) {
        val bucket =
            counts.getOrPut(key) {
                if (counts.size == maxKeys) {
                    dropped++
                    return
                }
                LongArray(Kind.entries.size)
            }
        val index = kind.ordinal
        val count = ++bucket[index]
        if (sampleEvery > 0 && count % sampleEvery == 0L) {
            val caller =
                Throwable()
                    .stackTraceToString()
                    .lineSequence()
                    .drop(1)
                    .map { it.trim().substringBefore('(') }
                    .filter { it.startsWith("at ") && !it.contains("ReadTrace.") }
                    .take(3)
                    .joinToString(" ← ")
                    .ifBlank { "unavailable" }
            if (history.size == maxSites) history.removeFirst()
            history.addLast(Site(key, kind, caller))
        }
    }

    fun clear() {
        counts.clear()
        history.clear()
        dropped = 0
    }
}
