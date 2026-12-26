# Remote values and defaults

> Earlier Featured contract. For 2.0.0-alpha01 use the [integration guide](specs/2.0-alpha01/07-integration.md) and [current API](specs/2.0-alpha01/08-api.md).

These results apply to `ConfigValues.getValue` with a REMOTE descriptor or an ANY descriptor without a local override. A missing server key can still have an SDK in-app default. Source labels describe the origin reported by each adapter.

| SDK state | Firebase Remote Config | AppMetrica Varioqub | ConfigCat |
|---|---|---|---|
| Key missing and no SDK default configured | SDK static fallback, DEFAULT | SDK fallback, DEFAULT | Declared parameter default, DEFAULT |
| SDK static fallback | SDK typed value, DEFAULT | SDK typed value, DEFAULT | Adapter requests a null fallback, so the declared default wins |
| Vendor in-app default | SDK configured value, REMOTE_DEFAULT | SDK configured value, REMOTE_DEFAULT | Basic lookup exposes no distinct in-app source. A returned non-null value has source REMOTE |
| Server supplies value | Server value, REMOTE | Server value, REMOTE | Server value, REMOTE |

For example, Firebase can return an empty string with source DEFAULT when a descriptor declares a nonempty string. ConfigCat returns the declared string for a missing key. ConfigCat explicit fetch throws on unsuccessful refresh and preserves the SDK error code, message and exception where supplied.

## Firebase coverage

The JVM adapter suite measured 96.7213% line coverage before introducing a 95% floor. Kover excludes classes matching `*Test*`, `*Mock*` and `*Fake*`; no production adapter class matches those patterns. Temporarily skipping the four initialization tests reduced coverage to 93.4426% and failed `:providers:firebase:koverVerify`. The suite stubs SDK values and tasks. Live project configuration, network responses, backend activation and SDK internals require separate integration coverage.
