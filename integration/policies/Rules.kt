package featured.rules

fun ProductRules.configure() {
    replace(Flags.probe.CheckoutFlags.express) { dynamic() }
}
