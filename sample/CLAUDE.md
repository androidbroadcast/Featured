# Checkout lab

Use [the sample guide](README.md). Change declarations in the owning feature module. Export shared groups explicitly. Keep the two demo sessions independent, share the QA coordinator only in Android debug, and keep the injected JUnit session isolated from real storage.

The in-repo sample substitutes the compiler and overrides projects before publication. Keep the separate integration builds free of source substitution. Test `:sample:shared:jvmTest`, `:sample:desktop:jvmTest`, Android debug and release, Android UI and affected Apple targets. Run `bash scripts/verify-ir.sh` after changing the JVM probe.
