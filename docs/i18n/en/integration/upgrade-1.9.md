# Upgrade to 1.9.0

## Architecture annotations

Version 1.9.0 removes the 16 jfoundry architecture annotation aliases and the
`jfoundry-hexagonal`, `jfoundry-onion`, and `jfoundry-cqrs` artifacts without a deprecation release.
This is a backward-incompatible exception to the normal major-version policy, accepted because
there are few known consumers. Architecture annotations now come directly from jMolecules.

1. Replace `io.huahill.jfoundry.architecture.` with `org.jmolecules.architecture.` in Java imports
   and fully qualified annotations. Package tails, simple names, targets, retention, and CQRS
   attributes are unchanged.
2. Replace the removed dependencies with the corresponding native artifact:

| Removed artifact | Replacement |
|---|---|
| `io.github.huahill:jfoundry-hexagonal` | `org.jmolecules:jmolecules-hexagonal-architecture` |
| `io.github.huahill:jfoundry-onion` | `org.jmolecules:jmolecules-onion-architecture` |
| `io.github.huahill:jfoundry-cqrs` | `org.jmolecules:jmolecules-cqrs-architecture` |

The jfoundry BOM chain manages the replacement versions. Core modules already bring in the native
Onion annotations, so consumers need no extra Onion dependency when it is already available.
Hexagonal and CQRS remain explicit project choices. Unit annotations such as `@Hexagon`, `@Onion`,
and `@Module` remain native jMolecules annotations.

The public rule
`FrameworkModuleRules.framework_should_use_jmolecules_architecture_annotations_internally`
is removed because there are no wrapper annotations to keep out of framework internals. Remove
any explicit field reference. Existing rule entry points continue recognizing native annotations.

See [architecture styles](../framework/architecture-styles.md) and
[architecture rules](../framework/archunit-rules.md) for current usage.
