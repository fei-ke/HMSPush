# XposedKit

Hook-only Kotlin DSL with isolated adapters for:

- legacy `de.robv.android.xposed:api:82`
- modern `io.github.libxposed:api:102.0.0`

The module is self-contained and designed for standalone use and publication as
an Android library.

Member discovery and general reflection live in the sibling `reflect-kit`
module. DexKit, libxposed-helper, or any other resolver can also provide
`Method` and `Constructor` instances; pass the resulting `Executable` to this
module.

## Entry usage

Legacy entry:

```kotlin
class LegacyEntry : IXposedHookLoadPackage {
    private val hookApi = XposedHooks.initialize(LegacyXposedApi())

    override fun handleLoadPackage(param: LoadPackageParam) {
        installHooks(param.classLoader)
    }
}
```

Modern entry:

```kotlin
class ModernEntry : XposedModule() {
    override fun onModuleLoaded(param: ModuleLoadedParam) {
        XposedHooks.initialize(LibXposedApi(this))
    }

    override fun onPackageReady(param: PackageReadyParam) {
        installHooks(param.classLoader)
    }
}
```

## Hook DSL

After entry initialization, shared hook code can use the global `Executable`
extension:

```kotlin
fun installHooks(loader: ClassLoader) {
    val method = resolveTargetMethod(loader) // DexKit or another resolver

    method.hook(HookOptions(id = "target-value")) {
        doBefore {
            args[0] = "replacement argument"
            extras["started"] = System.nanoTime()
        }

        doAfter {
            if (!hasThrowable()) result = "replacement result"
        }
    }
}
```

Multiple hooks can use the global scope form:

```kotlin
hooks {
    firstMethod.hook { doBefore { args[0] = replacement } }
    secondMethod.hook { replace { replacementResult } }
}
```

Explicit `api.hooks { ... }` and `method.hook(api) { ... }` overloads remain
available for tests, dependency injection, and code that must avoid global state.

`XposedHooks` is global only within the current Android process and module
ClassLoader. It intentionally rejects a second, different `HookApi` instance so
accidental double-entry loading cannot silently switch the active backend.

Inside `doBefore`, `doAfter`, and `replace`, `HookParam` exposes familiar names:

- `method`, `thisObject`, and `args`
- mutable `result` and `throwable`
- `hasThrowable()` and `unhook()`
- `extras` for state shared by before/replace and after

Do not reference `LegacyXposedApi` or any `de.robv.android.xposed` type from the
modern entry or shared hook code. Both framework dependencies are `compileOnly`.

`HookHandle.replace` is atomic only on modern API 102. Check
`HookCapability.ATOMIC_REPLACE` before relying on that property.

On modern API 102, installing another hook for the same `Executable` and non-null
hook id atomically replaces it. The prior compatibility `HookHandle` is marked
inactive as soon as that installation succeeds.
