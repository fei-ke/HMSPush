# ReflectKit Agent Guide

## Scope

These instructions apply to the entire `reflect-kit` module.

ReflectKit is a small, framework-neutral JVM reflection library. Keep it free
of Android, legacy Xposed, libxposed, DexKit, and application dependencies.

## Design Invariants

- Bind caches to a `Reflector`. `Reflectors` may maintain shared reflectors
  globally, but they must be keyed by ClassLoader identity; do not
  introduce one mutable global "current" ClassLoader.
- Keep `Reflectors.release` and `clearAll` available so explicitly
  unloaded ClassLoaders can release strongly cached reflection objects.
- Accept a nullable ClassLoader so bootstrap classes remain addressable.
- Cache successful lookups only. Dynamically added code must be observable
  after an earlier lookup miss.
- Use the actual declaring `Class` in member cache keys so equal class names
  from different ClassLoaders never collide.
- Keep declared-only and superclass lookup behavior explicit.
- Prefer exact method and constructor signatures. Do not add implicit
  best-match resolution without deterministic rules and focused tests for
  nulls, boxing, primitive widening, varargs, and bridge methods.
- Return standard `Class`, `Method`, `Constructor`, and `Field` objects so the
  library composes with hook frameworks and Dex analyzers.
- Reflection calls are normal calls and must not claim to bypass hooks or call
  the original implementation.
- Preserve standard Java reflection exception behavior, including
  `InvocationTargetException`.

## Verification

Run after every change:

```shell
./gradlew :reflect-kit:test :reflect-kit:check
git diff --check
```
