# HMSPush Agent Guide

## Scope & Documentation

These instructions apply to the entire repository.

- For architecture, hook chains, Binder bridge design, and troubleshooting, read `docs/TECHNICAL_GUIDE.md`.
- When modifying `xposed-kit` or `reflect-kit`, you must also follow their module-level guides:
  - `xposed-kit/AGENTS.md`
  - `reflect-kit/AGENTS.md`

## Module Boundaries

- `app`: Compose/Mavericks UI, AIDL client, external Zygisk allowlist management, and the Legacy/Modern Xposed entry classes packaged into the final APK.
- `xposed`: Runtime hooks (`system_server`, HMS Core, dynamic Push/Runtime kits, notification backends/handlers, target-app device faking) and the `XPosedX` DSL.
- `xposed-kit`: Standalone framework-neutral hook/runtime abstraction over Legacy API 82 and Modern libxposed API 102. Do not leak HMSPush business logic into it.
- `reflect-kit`: Standalone JVM reflection library. Keep it free of Android, Xposed, and application dependencies.
- `common`: Shared contracts between `app` and `xposed` (AIDL, Parcelables, `BridgeUri`, `BinderCursor`, `ContentModel`).

## Core Invariants & Guardrails

### Xposed Entry Points & Compatibility

- Preserve the dual-entry single-APK packaging:
  - Legacy API 82 via `app/src/main/assets/xposed_init` (`LegacyHmsPushEntry`)
  - Modern libxposed API 102 via `app/src/main/resources/META-INF/xposed/java_init.list` (`ModernHmsPushEntry`), `module.prop`, and `scope.list`
- Note the intentional boundary: frameworks implementing only libxposed API 100/101 are unsupported because they load non-empty `java_init.list` without falling back to `xposed_init`. Evaluate this before changing entry resources or `module.prop`.
- Never reference legacy Xposed or libxposed framework types outside their dedicated adapter packages in `xposed-kit`.

### Process Routing, Dynamic Kits & `system_server` Safety

- Never inject `FakeDevice` hooks into `system_server`, `android`/`system` processes, `Process.SYSTEM_UID`, or `com.android.systemui`. Keep both the Modern `isSystemServer` guard and `HookEntryDispatcher.route()` protections intact.
- Probe target classes and method signatures before installing hooks on `system_server` or dynamic HMS Kits, and degrade gracefully per feature so a single signature change never blocks `system_server` or HMS Core startup.
- Treat dynamic Kit `ClassLoader` hooks as repeatable events: guard them per `ClassLoader` rather than assuming root-level `doOnce` covers dynamic loaders.
- When changing `system_server` permission hooks (`NmsPermissionHooker`, `ShortcutPermissionHooker`), treat caller UID validation, target package scoping, and calling identity restoration as security invariants.

### Reflection & Hook DSL Semantics

- `XPosedX` delegates lookups to `reflect-kit`: `hookMethod` / `findMethodExact` search declared methods only (`findDeclaredMethod`), and missing classes/members throw standard Java reflection exceptions (`ClassNotFoundException`, `NoSuchMethodException`, `NoSuchFieldException`) rather than legacy `XposedHelpers` `*Error` types.
- Setting `result` in `doBefore` (including `null`) skips the original method. Prefer explicit capability checks over broad catches.

### Cross-Process Contracts & R8 Keep Rules

- **AIDL**: Only append new methods to the end of `HmsPushInterface.aidl` to preserve transaction codes. Bump `API_VERSION` whenever cross-process contracts change.
- **`ContentModel`**: Reflection serialization relies on a public no-arg constructor and static `PROPERTIES`. When adding a preference or model field, update the primary constructor, default constructor values, and `PROPERTIES` together.
- **R8 / ProGuard**: Whenever adding a class or member discovered via entry resources or reflection, verify keep rules in `app/proguard-rules.pro`, `xposed/consumer-rules.pro`, `xposed-kit/consumer-rules.pro`, and `common/consumer-rules.pro`.
- **FakeDevice config separation**: Do not confuse `xposed`'s runtime package-strategy map (`FakeDevice.kt`) with `app`'s Zygisk allowlist manager (`FakeDeviceConfig.kt`); Xposed hooks do not read the Zygisk allowlist.

### Documentation Hygiene

- Avoid hardcoding volatile counts or versions (such as exact test counts, toolchain patch versions, or exhaustive per-file path indexes) in docs; point to authoritative build files or describe invariants semantically instead.

## Verification

Run unit tests and formatting checks after code changes:

```shell
./gradlew :reflect-kit:test :xposed-kit:testDebugUnitTest :xposed:testDebugUnitTest :app:testDebugUnitTest
git diff --check
```

For changes affecting Gradle configuration, entry resources, ProGuard/consumer rules, AIDL, or cross-module APIs, also run:

```shell
./gradlew :app:assembleDebug :app:assembleRelease
```

Notes:
- `:app:lintDebug` currently reports a known `POST_NOTIFICATIONS` issue in `SelfNotificationManager` (which executes inside HMS Core's process).
- `:app:assembleRelease` only signs the APK when signing properties are configured in `local.properties`.
- Dynamic HMS Kit and `system_server` hook changes still require real-device verification.
