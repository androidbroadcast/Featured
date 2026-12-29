package demo.reader

import demo.flags.isBannerEnabled
import demo.flags.isRolloutEnabled
import dev.androidbroadcast.featured.ConfigReader

public fun ConfigReader.showBanner(): Boolean = isBannerEnabled() || isRolloutEnabled()
