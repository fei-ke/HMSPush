# XposedKit Agent Guide

## Scope

These instructions apply to the entire `xposed-kit` module.

This module is a standalone-ready Android library that provides one hook-only
Kotlin DSL over two runtime backends:

- legacy `de.robv.android.xposed:api:82`
- modern `io.github.libxposed:api:102.0.0`

Keep the module standalone. Do not migrate application hooks into it or add
dependencies from application modules unless the user explicitly requests it.

## Design Boundaries

- Keep the public API limited to hooking methods and constructors represented by
  `java.lang.reflect.Executable`.
- Do not add class/member discovery, field access, general reflection helpers,
  DexKit integration, configuration storage, or application-specific behavior.
- Callers are responsible for resolving hook targets with the sibling
  `reflect-kit` module, DexKit, libxposed-helper, standard reflection, or
  another library.
- Keep `HookApi.kt` free of both `de.robv.android.xposed.*` and
  `io.github.libxposed.api.*` types.
- Legacy API references belong only under the `compat.legacy` package.
- Modern API references belong only under the `compat.modern` package.
- Never make shared code load, reflect on, inherit from, annotate with, or expose
  a legacy Xposed type. Modern modules targeting API 102 must not resolve legacy
  API classes at runtime.
- Both framework artifacts must remain `compileOnly`; never package either API
  implementation in the AAR.

## Public DSL

Preserve the public hook DSL vocabulary:

```kotlin
method.hook {
    doBefore {
        args[0] = replacement
    }
    doAfter {
        result = transformedResult
    }
}
```

Explicit dependency-injection forms must also remain available:

```kotlin
method.hook(api) {
    replace { replacementResult }
}
```

- Initialize the global extension backend through `XposedHooks.initialize()` in
  each framework entry before shared hook code runs.
- Treat the global binding as process-local and module-ClassLoader-local, never
  as cross-process application state.
- Initialization with the same `HookApi` object is idempotent. A different
  object must be rejected rather than silently replacing an active backend.
- Do not add a public reset or backend replacement operation. Existing handles
  belong to the backend that created them.

`HookParam` should continue to expose the familiar hook-facing surface:

- `method`
- `thisObject`
- `args`
- mutable `result`
- mutable `throwable`
- `hasThrowable()`
- `unhook()`
- per-invocation `extras`

Do not expose libxposed's `Chain.proceed()` in the shared API. A legacy
implementation based on `XposedBridge.invokeOriginalMethod()` would skip the
remaining hook chain and would not have equivalent semantics.

## Behavioral Invariants

- `replace` takes precedence over `doBefore`.
- `doAfter` runs for normal returns, thrown calls, and early results produced by
  `doBefore` or `replace`.
- Setting `result` clears the throwable outcome; setting a non-null `throwable`
  replaces the result outcome.
- Argument mutations made by a failing callback must be restored when
  `CallbackErrorPolicy.PROTECTIVE` is used.
- `PROTECTIVE` logs callback failures and preserves target execution or its
  existing outcome. `PASSTHROUGH` delivers callback failures to the target
  caller.
- `HookHandle.unhook()` must be idempotent.
- Legacy handle replacement is non-atomic. Install the replacement before
  removing the old hook to avoid an unhooked gap.
- Modern API 102 handle replacement is atomic.
- For modern hooks with a non-null id, identity is the pair
  `(Executable, hookId)`. Installing another hook with the same identity must
  mark the prior compatibility handle inactive.
- Serialize modern framework installation/replacement and local hook-id registry
  updates in the same registry transaction. Otherwise concurrent installations
  can make local handle order disagree with the framework's atomic order.
- A stale modern handle must never unhook or remove the current handle registered
  for the same id.

## Entry Points and Minification

Consumers may package both entry formats in a single APK:

- `assets/xposed_init` for legacy frameworks
- `META-INF/xposed/java_init.list` for modern frameworks

Keep `consumer-rules.pro` responsible for:

- preventing R8 from merging or inlining across the legacy and modern adapter
  boundaries;
- retaining public no-argument constructors for modern `XposedModule` entry
  subclasses;
- retaining public no-argument constructors for all legacy Xposed entry-interface
  implementations;
- adapting both entry-list resource files after obfuscation;
- suppressing missing libxposed annotation warnings.

Do not weaken or remove these rules without adding an equivalent minified
consumer-APK test.

## Testing

Add or update unit tests for every shared semantic change. In particular, retain
coverage for:

- protective and passthrough callback failures;
- argument restoration after protective failures;
- state shared through `extras`;
- result changes in `doAfter`;
- `replace` precedence;
- same-id handle invalidation;
- isolation between different executables or hook ids;
- stale-handle registry removal.

Run the focused verification after every change:

```shell
./gradlew \
  :xposed-kit:testDebugUnitTest \
  :xposed-kit:lintDebug \
  :xposed-kit:assembleRelease
```

Before handing off changes that affect Gradle configuration, dependencies,
consumer rules, or public API, also run:

```shell
./gradlew assembleDebug
git diff --check
```

Inspect the release AAR when changing dependencies or packaging. It must contain
the compatibility classes and consumer rules, but no classes under
`de/robv/android/xposed` or `io/github/libxposed/api`.

## Documentation and Extraction Readiness

- Keep `README.md` examples synchronized with the public DSL.
- Avoid dependencies on root-project extras, application package names,
  resources, or business models in source code.
- Prefer small framework-neutral types and adapter-specific implementations.
- If publication support is added later, keep both framework APIs compile-only
  and document that consumers must provide the API matching each entry class.
