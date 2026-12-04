# Sectile — AI Engineering & Architecture Guide

> **Core Principle:** Solving the immediate task is not enough. Every change must leave behind a simple, predictable, and observable foundation—with clear ownership, balanced cohesion and coupling, and stage boundaries that make future bugs or latency spikes (e.g., *"boot took 1000ms"*) trivial to pinpoint.

> **Before code anything:** If you need broader architectural context, refer to the Sectile documentation at [sectile-project/website](https://github.com/sectile-project/website/tree/main/src/content/docs), organized in numbered chapters (e.g., `01-introduction/01-why-sectile.mdx`). Individual pages and APIs may evolve over time, so always verify against the current codebase—however, the essential foundation (especially the first two chapters) defines the core concepts and design philosophy behind Sectile.

---

## 1. Simplicity & Structure (KISS / YAGNI)

- **Prefer top-level functions over stateless `object`s or empty wrappers:** When a component holds no mutable state (e.g., file scanning, manifest parsing, graph building), use `internal` or `public` top-level functions rather than inventing `Manager`, `Handler`, `Service`, or `object` singletons.
- **Avoid `companion object` unless strictly necessary:** In Kotlin, a `companion object` compiles into an extra inner class and singleton instance. Put `private` constants (`private const val`), `Regex`es, and helper functions at top-level in the file instead; reserve `companion object` only for public factory/entry points or constants that genuinely belong to the class's public API.
- **Avoid both over-fragmentation and monoliths:**
  - Avoid 6 tiny wrapper classes that just forward calls (`A -> B -> C -> D`).
  - Avoid 500–1000 line God classes/functions where I/O, validation, state mutation, and side effects are tangled together.
  - Aim for a small set of cohesive units composed of short, single-purpose functions (roughly 15–50 lines) that read top-to-bottom like a pipeline.
- **Do not abstract prematurely:** Wait until there are at least 2–3 real implementations or a concrete SPI/testing boundary before introducing interfaces and indirection.

---

## 2. Cohesion, Coupling & Clear Ownership

- **Apply SOLID pragmatically:**
  - **Single Responsibility:** Separate distinct concerns cleanly (e.g., scanning/filtering candidates vs. dependency graph validation vs. runtime lifecycle transitions vs. external event/logging reactions).
  - **Tell, Don't Ask:** Keep decision logic with the data it inspects. If `Selection` owns `mode` and `plugins`, put `accepts(metadata)` on `Selection` instead of pulling its fields into the runtime.
  - **Law of Demeter:** Do not chain deep traversals (`a.getB().getC().doWork()`), and avoid external parallel lookup maps (`Map<Owner, Resource>`) when the `Owner` itself can hold and manage its resource directly and atomically.
- **Decouple core logic from side effects via minimal hooks:** When a core coordinator needs to trigger cross-cutting reactions (logging buffer flushes, metrics, `EventBus` publishing), inject a minimal callback (e.g., `onTransition`) instead of coupling the core class to loggers, buses, or UI layers.
- **Separate pure planning from stateful execution:** Produce immutable plans/results once and pass them forward instead of recomputing the same graph or selection across steps.

---

## 3. Solid Foundation, Observability & Fail-Fast

> **Golden Rule:** If a profiler later reports *"this operation takes 1000ms"*, the code structure must immediately reveal **which stage** spent the time (I/O, parsing, graph resolution, classloading, user callback) without having to dissect a giant function first.

- **Structure complex flows into distinct, inspectable stages:**
  1. **Discovery / I/O:** Read and filter inputs.
  2. **Pure validation & planning:** Check invariants, versions, duplicates, and cycles deterministically in memory.
  3. **Execution / side effects:** Apply state transitions and measure/time critical lifecycle hooks (like startup phases) cleanly.
- **Fail fast before mutating live state:** Validate inputs, manifests, and dependency graphs *before* shutting down, deleting, or altering active runtime entries.
- **Explicit contracts & documentation:**
  - Document the *why* (invariants, locking rules, ownership, and concrete ASCII examples for non-obvious structures like dependency graphs) in English KDoc.
  - Annotate public API methods with `@Throws` when callers depend on checked/documented failure modes.

---

## 4. JVM / Kotlin Performance & Allocation Hygiene

- **Avoid hidden allocations in startup or hot paths:**
  - Prefer direct `for` loops over `.filter { }.map { }.toSet()` chains or Java `Stream` pipelines that allocate intermediate collections and lambdas.
  - Pre-size collections (`ArrayList(size)`, `HashMap(size * 2)`) when bounds are known, or use primitive arrays (`IntArray`, `BooleanArray`) and array indices instead of `Map<Wrapper, List<Wrapper>>`.
  - Do not introduce intermediate wrapper enums/objects (like `DependencyKind` or temporary `Pair`s) if separate typed collections avoid building new sets/lists per lookup.
- **Reuse buffers in sequential I/O:** Allocate a single scratch buffer (e.g., `ByteArray(4096)`) across directory scans instead of allocating per file.
- **Mind standard types:** Use `java.time.Duration` or `kotlin.time.Duration` consistently per module boundary without needless conversions, and never compile `Regex` instances inside loops.

---

## 5. Concurrency, Ownership & Zero Memory Leaks

- **Strict resource ownership:** Every resource with a lifecycle (`ClassLoader`, scopes, executors, listeners, temp files) must have **one clear owner** responsible for idempotent cleanup (`close()` + `AtomicBoolean`).
- **Prevent post-close resurrection:** Check closed state *inside* the synchronization lock before creating or returning dependent resources.
- **Keep locks narrow and never around third-party callbacks:**
  - Synchronize only the minimal state transition or resource swap (using dedicated monitors like `scopeLock` rather than `getClassLoadingLock`).
  - **Never** hold internal locks while invoking user/plugin callbacks (`onLoad`, `onEnable`, event listeners) to prevent deadlocks.
- **Restore thread context cleanly:** Always restore `Thread.currentThread().contextClassLoader` (and any thread-local state) in a `finally` block.

---

## 6. Pre-Completion Checklist

1. Can any wrapper class, parallel `Map`, or indirection be removed by moving logic to its true owner or a top-level function?
2. Is there duplicated logic between two paths (e.g., `install` vs. `reloadAll`) that should share one pure stage helper?
3. If this flow fails midway or takes 1000ms in production, is it obvious which stage failed/slowed down, and are all opened resources closed with zero leaks?
4. Are there avoidable allocations (temporary lists/sets, boxing, streams/lambdas in hot loops)?
5. Do all affected modules compile and pass tests cleanly, with no dead code or stale references left behind?
