package probe.rollout

import dev.androidbroadcast.featured.ConfigReader

/** Keep the build decision first so an unsupported build never consults the server gate. */
public fun ConfigReader.canUseRollout(): Boolean = isSupportedEnabled() && isConfirmedEnabled()

/** Comparison only. AllOf combines a build default and an explicit remote value. */
public fun ConfigReader.rolloutWithResolver(): Boolean = isCombinedEnabled()
