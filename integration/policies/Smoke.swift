import Removal

#if FEATURED_QA
precondition(PanelKt.panelCheck() == "QA passed")
#endif

for enabled in [false, true] {
    print(HostKt.render(enabled: enabled))
}
