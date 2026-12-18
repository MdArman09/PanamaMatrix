# Module 3 – Native C Library & FFM Bindings (`NativeCIntegration`)

> **Maintenance Rule:** Update this `README.md` whenever any Module 3 C header, C implementation, Java FFM binding, or integration interface changes. Keep implemented functionality strictly separated from planned work.

---

## 1. Module 3 Objectives

Module 3 (`NativeCIntegration`) bridges Java 25's **Foreign Function & Memory (FFM) API** (`java.lang.foreign`) to a lightweight, compiled **Windows x64 C shared library (DLL)** for high-throughput, zero-copy quantitative market calculations.

Primary objectives:
- Eliminate JNI boilerplate and Java heap-array copying (`float[]` / `double[]`) when computing market metrics over off-heap native buffers.
- Provide a strictly typed, memory-safe FFM downcall boundary (`SymbolLookup`, `Linker`, `FunctionDescriptor`, `MethodHandle`) in Java 25 LTS.
- Enforce defensive pre-call and in-C validation so invalid or non-finite market inputs never corrupt or partially populate output buffers.
- Keep memory ownership cleanly decoupled so Module 3 never closes or mutates arenas owned by Module 1 (`OffHeapEngine`).

---

## 2. Module Responsibilities

| Component | Language | Responsibility |
|---|---|---|
| `panama_native.h` | C11/C17 Header | Declares DLL export macros, calling convention, status codes, and the `pm_calculate_market_metrics` function contract. |
| `panama_native.c` | C11/C17 Source | Validates pointers, counts, buffer non-overlap, and price invariants across all elements before writing `spread` and `mid_price` outputs. |
| `NativeLibrary` | Java 25 | Loads the Windows DLL via `SymbolLookup.libraryLookup(...)`, owns a dedicated lookup `Arena`, resolves required symbols, and implements `AutoCloseable`. |
| `NativeBindings` | Java 25 | Obtains `Linker.nativeLinker()`, defines the exact `FunctionDescriptor`, builds the downcall `MethodHandle`, and performs `invokeExact(...)`. |
| `NativeMathService` | Java 25 | Exposes the clean synchronous Java API, validates segment liveness/nativeness/sizes/writability/non-overlap, invokes bindings, and maps status codes to exceptions. |

---

## 3. Architecture Diagram

```text
+-----------------------------------------------------------------------+
| Caller / Future Module 1 Adapter (Planned: MarketDataBatch)           |
|   - Owns input & output native MemorySegments and their Arena(s)      |
+-----------------------------------+-----------------------------------+
                                    | passes native MemorySegments + count
                                    v
+-----------------------------------------------------------------------+
| NativeMathService (Java)                                              |
|   - Validates elementCount (> 0, no byte-size overflow)               |
|   - Validates segments: non-null, native, alive, byteSize, writable   |
|   - Validates non-overlapping output vs input/output address ranges     |
|   - Translates native status codes to Java exceptions                 |
+-----------------------------------+-----------------------------------+
                                    | calls calculateMarketMetrics(...)
                                    v
+-----------------------------------------------------------------------+
| NativeBindings (Java)                 +-------------------------------+
|   - Linker.nativeLinker()             | NativeLibrary (Java)          |
|   - FunctionDescriptor                |   - Dedicated Arena.ofShared()|
|   - Downcall MethodHandle             |   - SymbolLookup.libraryLookup|
|   - MethodHandle.invokeExact(...)     |   - AutoCloseable (own Arena) |
+-----------------------------------+---+-------------------------------+
                                    | Windows x64 C ABI (__cdecl)
                                    v
+-----------------------------------------------------------------------+
| panama_native.dll (Compiled MSVC x64 C Library)                       |
|   - pm_calculate_market_metrics(bid, ask, spreads, mid_prices, count) |
|   - Pass 1: Validate pointers, count, overlap, finite & valid prices  |
|   - Pass 2: Compute spread = ask - bid, mid = bid + spread / 2.0f     |
+-----------------------------------------------------------------------+
```

---

## 4. Java-to-C Data Flow

1. **Caller Preparation (Off-Heap):** The caller allocates or obtains native `MemorySegment` buffers for `bidPrices`, `askPrices`, `spreads`, and `midPrices` (each at least `elementCount * 4` bytes). No Java heap arrays are used as intermediate storage.
2. **Java Guard Checks (`NativeMathService`):**
   - Verifies `elementCount > 0` and `elementCount * 4` does not overflow `long`.
   - Verifies all four `MemorySegment` instances are non-null, off-heap (`isNative()`), backed by live scopes (`scope().isAlive()`), and large enough (`byteSize() >= elementCount * 4`).
   - Verifies `spreads` and `midPrices` are writable (`!isReadOnly()`).
   - Verifies output segments do not overlap input segments or each other in native virtual address space.
3. **FFM Downcall (`NativeBindings`):**
   - `MethodHandle.invokeExact(...)` marshals each `MemorySegment` directly as a 64-bit native pointer (`ValueLayout.ADDRESS`) and `elementCount` as a 64-bit signed integer (`ValueLayout.JAVA_LONG`).
4. **Native Validation & Computation (`panama_native.c`):**
   - Re-checks `NULL` pointers, `element_count`, byte-size bounds, and pointer range overlap.
   - **Pass 1:** Scans all `element_count` observations to verify `!isnan`/`!isinf` (`isfinite`) and `bid > 0`, `ask > 0`, `ask >= bid`. If any element fails, returns an error status immediately without modifying output memory.
   - **Pass 2:** Computes `spread = ask - bid` and `mid_prices[i] = bid + (spread / 2.0f)` directly in caller-owned native memory.
5. **Status Interpretation (`NativeMathService`):**
   - Returns cleanly on `0` (`PM_STATUS_OK`), or throws an `IllegalArgumentException` / `IllegalStateException` explaining the negative status code.

---

## 5. Folder Structure

```text
NativeCIntegration/
│
├── README.md                                  # Central Module 3 documentation
│
├── native/
│   ├── include/
│   │   └── panama_native.h                    # Public C API, macros, and status codes
│   │
│   └── src/
│       └── panama_native.c                    # Native market metric implementation
│
└── src/
    └── main/
        └── java/
            └── nativeintegration/
                ├── NativeLibrary.java         # DLL loader & dedicated library Arena
                ├── NativeBindings.java        # FFM Linker, FunctionDescriptor, MethodHandle
                └── NativeMathService.java     # Validated Java service & status mapper
```

---

## 6. C Function Documentation

### `pm_calculate_market_metrics`

Declared in [panama_native.h](native/include/panama_native.h) and implemented in [panama_native.c](native/src/panama_native.c):

```c
PM_NATIVE_EXPORT int32_t PM_NATIVE_CALL pm_calculate_market_metrics(
    const float* bid_prices,
    const float* ask_prices,
    float* spreads,
    float* mid_prices,
    int64_t element_count
);
```

- **Export & Calling Convention:**
  - `PM_NATIVE_EXPORT` expands to `__declspec(dllexport)` on Windows (`_WIN32`).
  - `PM_NATIVE_CALL` expands to `__cdecl` on Windows, matching the Windows x64 C ABI used by `Linker.nativeLinker()`.
- **Formulas (`float` precision):**
  - `spread = ask - bid`
  - `mid_price = bid + (spread / 2.0f)`
- **Guarantees:**
  - Fixed-width integer types (`int32_t`, `int64_t`) from `<stdint.h>`.
  - `bid_prices` and `ask_prices` are `const float*` and never modified.
  - No pointers are stored globally or retained after the function returns.
  - Two-pass execution validates all `element_count` observations before writing a single output value.
  - Zero temporary heap allocations or redundant buffer copies.

---

## 7. Native Status Codes

Defined in [panama_native.h](native/include/panama_native.h) and mirrored as constants in [NativeMathService.java](src/main/java/nativeintegration/NativeMathService.java):

| Constant (C) | Constant (Java) | Value | Meaning |
|---|---|---:|---|
| `PM_STATUS_OK` | `STATUS_OK` | `0` | All observations validated and metrics written successfully. |
| `PM_STATUS_NULL_POINTER` | `STATUS_NULL_POINTER` | `-1` | One or more pointer arguments (`bid_prices`, `ask_prices`, `spreads`, `mid_prices`) are `NULL`. |
| `PM_STATUS_INVALID_COUNT` | `STATUS_INVALID_COUNT` | `-2` | `element_count <= 0` or exceeds `SIZE_MAX / sizeof(float)`. |
| `PM_STATUS_NON_FINITE_PRICE` | `STATUS_NON_FINITE_PRICE` | `-3` | At least one bid or ask value is `NaN`, `+Inf`, or `-Inf`. |
| `PM_STATUS_INVALID_PRICE` | `STATUS_INVALID_PRICE` | `-4` | At least one observation has `bid <= 0.0f`, `ask <= 0.0f`, or `ask < bid`. |
| `PM_STATUS_OVERLAPPING_BUFFERS` | `STATUS_OVERLAPPING_BUFFERS` | `-5` | An output buffer (`spreads` or `mid_prices`) overlaps an input buffer or the other output buffer. |

---

## 8. Java FFM API Explanations

Java 25's **Foreign Function & Memory (FFM) API** (`java.lang.foreign`) replaces JNI with pure-Java native interoperation:

- **`Arena`:** Controls the lifetime of native memory allocations and library symbol lookups. Closing an `Arena` deterministically invalidates its associated segments.
- **`MemorySegment`:** Represents a contiguous region of memory (off-heap native memory, or a zero-length address handle for a native function symbol) with bounds and lifetime checks.
- **`SymbolLookup`:** Resolves exported C function addresses inside a dynamically loaded native library (`SymbolLookup.libraryLookup(...)`).
- **`Linker`:** `Linker.nativeLinker()` provides access to the host platform's native C calling convention (Windows x64 ABI on Windows 11).
- **`FunctionDescriptor`:** Describes a C function's return layout and parameter layouts so the `Linker` can generate a matching downcall stub.
- **`MethodHandle`:** A strongly typed, JVM-optimizable handle returned by `Linker.downcallHandle(...)` and invoked via `invokeExact(...)` without JNI wrapper C files.

> **Restricted Operations in JDK 25:** `SymbolLookup.libraryLookup(...)` and `Linker.downcallHandle(...)` are *restricted methods* in Java 25. At compile time with `-Xlint:all`, `javac` emits `[restricted]` notices. At runtime, you must pass `--enable-native-access=ALL-UNNAMED` (or your module name) to `java`.

---

## 9. `FunctionDescriptor` and `MethodHandle` Mapping

In `NativeBindings.java`:

| C Parameter / Return | C Type | Java FFM `ValueLayout` | Java `MethodHandle` Type |
|---|---|---|---|
| Return status | `int32_t` | `ValueLayout.JAVA_INT` | `int` |
| `bid_prices` | `const float*` | `ValueLayout.ADDRESS` | `MemorySegment` |
| `ask_prices` | `const float*` | `ValueLayout.ADDRESS` | `MemorySegment` |
| `spreads` | `float*` | `ValueLayout.ADDRESS` | `MemorySegment` |
| `mid_prices` | `float*` | `ValueLayout.ADDRESS` | `MemorySegment` |
| `element_count` | `int64_t` | `ValueLayout.JAVA_LONG` | `long` |

Descriptor definition:

```java
public static final FunctionDescriptor MARKET_METRICS_DESCRIPTOR = FunctionDescriptor.of(
        ValueLayout.JAVA_INT,
        ValueLayout.ADDRESS,
        ValueLayout.ADDRESS,
        ValueLayout.ADDRESS,
        ValueLayout.ADDRESS,
        ValueLayout.JAVA_LONG
);
```

Because `MethodHandle.invokeExact(...)` enforces exact static call-site types, the invocation explicitly passes `(MemorySegment, MemorySegment, MemorySegment, MemorySegment, long)` and casts the return value to `(int)`.

---

## 10. DLL Compilation Instructions Using MSVC

Open **x64 Native Tools Command Prompt for VS 2022** (or initialize MSVC x64 via `vcvars64.bat`) and compile into an external/temporary build directory so generated binaries do not pollute the Git repository:

```bat
call "C:\Program Files (x86)\Microsoft Visual Studio\2022\BuildTools\VC\Auxiliary\Build\vcvars64.bat"
mkdir "%TEMP%\panama-build\native"

cl /nologo /W4 /WX /O2 /LD ^
  /I"C:\Development Projects\PanamaMatrix\NativeCIntegration\native\include" ^
  "C:\Development Projects\PanamaMatrix\NativeCIntegration\native\src\panama_native.c" ^
  /Fo"%TEMP%\panama-build\native\panama_native.obj" ^
  /Fe"%TEMP%\panama-build\native\panama_native.dll" ^
  /link /IMPLIB:"%TEMP%\panama-build\native\panama_native.lib"
```

Verify the exported DLL symbol with `DUMPBIN`:

```bat
dumpbin /EXPORTS "%TEMP%\panama-build\native\panama_native.dll"
```

Expected export: `pm_calculate_market_metrics` (ordinal `1`, unmangled C name).

---

## 11. Java Compilation and Execution Instructions

### Compile with JDK 25

Compile the Module 3 classes into a temporary output directory:

```powershell
$out = Join-Path $env:TEMP "panama-build\classes"
New-Item -ItemType Directory -Force -Path $out | Out-Null

javac -d $out `
  "NativeCIntegration\src\main\java\nativeintegration\NativeLibrary.java" `
  "NativeCIntegration\src\main\java\nativeintegration\NativeBindings.java" `
  "NativeCIntegration\src\main\java\nativeintegration\NativeMathService.java"
```

To inspect restricted FFM warnings explicitly:

```powershell
javac -Xlint:all -d $out ...
```

### Runtime Execution Requirements (for Future Driver / Tests)

Module 3 currently provides library/service classes (no `main` entry point yet). When running any future driver or test against the compiled classes and DLL, launch Java 25 with native access enabled:

```powershell
java --enable-native-access=ALL-UNNAMED -cp $out <YourDriverOrTestMain>
```

---

## 12. DLL Loading Instructions

`NativeLibrary` supports two loading modes:

1. **Explicit `Path` (recommended for local builds and tests):**
   ```java
   Path dllPath = Path.of(System.getenv("TEMP"), "panama-build", "native", "panama_native.dll");
   try (NativeLibrary library = new NativeLibrary(dllPath)) {
       NativeBindings bindings = new NativeBindings(library);
       NativeMathService mathService = new NativeMathService(bindings);
       // Use mathService with caller-owned MemorySegments...
   }
   ```
   `NativeLibrary(Path)` normalizes the path, verifies the file exists as a regular file, and loads it via `SymbolLookup.libraryLookup(Path, Arena)`.

2. **Platform Library Name:**
   ```java
   try (NativeLibrary library = new NativeLibrary("panama_native")) {
       ...
   }
   ```
   Requires `panama_native.dll` to reside on Windows `PATH` or `-Djava.library.path=...`.

---

## 13. Arena Ownership and Memory Lifecycle

Strict ownership isolation is a core safety invariant of Module 3:

- **`NativeLibrary` Arena:**
  - `NativeLibrary` creates its own private `Arena.ofShared()`.
  - This arena governs **only** the lifetime of the loaded DLL (`SymbolLookup`) and resolved function address segments.
  - `NativeLibrary.close()` closes **only** this internal arena (idempotently via `AtomicBoolean`).
- **Caller / Module 1 Arena:**
  - `NativeMathService` receives `MemorySegment` inputs and outputs created by the caller (e.g., Module 1's `Arena`).
  - `NativeMathService` checks `segment.scope().isAlive()` before invoking C, and **never** calls `close()` on any caller or Module 1 `Arena`.
  - Keep `NativeLibrary` open for as long as `NativeBindings` / `NativeMathService` may be invoked, and close `NativeLibrary` only after all native calls have completed.

---

## 14. Module 1 Integration Strategy

Shatrughna's Module 1 implementation is evolving toward a **Structure of Arrays (SoA)** architecture where one native `MemorySegment` is partitioned into five contiguous typed regions per batch (`MarketDataBatch` in `storage.numeric`, currently under review):

- `timestamp`: `long` (`int64_t`)
- `bidPrice`: `float`
- `askPrice`: `float`
- `bidQuantity`: `long` (`int64_t`)
- `askQuantity`: `long` (`int64_t`)

**Integration Boundary Rules (Current Scaffold):**
- Module 3 does **not** import or depend on Module 1 classes yet because `storage.numeric.MarketDataBatch` is still under owner review.
- `NativeMathService` accepts generic `MemorySegment` slices for `bidPrices`, `askPrices`, `spreads`, and `midPrices`, with **zero hardcoded offsets** into Module 1's internal storage.
- Once `MarketDataBatch` is finalized, a thin adapter or caller will pass `batch.bidPrices()`, `batch.askPrices()`, caller-allocated output segments (`spreads`, `midPrices`), and `batch.elementCount()` directly into `NativeMathService.calculateMarketMetrics(...)`.
- Native calls remain **synchronous** in this stage.

---

## 15. Input and Output Buffer Requirements

Every call to `NativeMathService.calculateMarketMetrics(...)` enforces:

1. **Positive Count:** `elementCount > 0`, and `elementCount * 4` must fit within signed 64-bit `long` (and C `size_t`).
2. **Native Segments Only:** All four segments must satisfy `segment.isNative() == true` (heap-backed segments are rejected).
3. **Live Scopes:** All four segments must have `segment.scope().isAlive() == true`.
4. **Minimum Capacity:** Each segment must have `byteSize() >= elementCount * Float.BYTES`.
5. **Writable Outputs:** `spreads` and `midPrices` must have `isReadOnly() == false`.
6. **Non-Overlapping Regions:** Neither `spreads` nor `midPrices` may overlap `bidPrices`, `askPrices`, or each other over the active `[address, address + elementCount * 4)` byte range.
7. **Valid Market Data (Enforced in C before writing):**
   - All `bid` and `ask` floats must be finite (`!NaN`, `!Infinity`).
   - `bid > 0.0f`, `ask > 0.0f`, and `ask >= bid`.

---

## 16. Error Handling

| Failure Condition | Layer Detected | Java Exception / C Status |
|---|---|---|
| Missing DLL file at `Path` | `NativeLibrary` | `IllegalArgumentException` |
| DLL load failure or missing symbol | `NativeLibrary` | `IllegalStateException` |
| Calling `NativeLibrary` / `NativeBindings` after `close()` | `NativeLibrary` / `NativeBindings` | `IllegalStateException` |
| `null` segment or dependency | All Java classes | `NullPointerException` |
| Non-positive `elementCount` or size overflow | `NativeMathService` / C | `IllegalArgumentException` (`PM_STATUS_INVALID_COUNT = -2`) |
| Heap-backed, undersized, or read-only output segment | `NativeMathService` | `IllegalArgumentException` |
| Closed segment scope | `NativeMathService` | `IllegalStateException` |
| Overlapping input/output or output/output buffers | `NativeMathService` / C | `IllegalArgumentException` (`PM_STATUS_OVERLAPPING_BUFFERS = -5`) |
| `NaN` or `Infinity` in bid/ask | C (`panama_native.c`) | `IllegalArgumentException` (`PM_STATUS_NON_FINITE_PRICE = -3`) |
| `bid <= 0`, `ask <= 0`, or `ask < bid` | C (`panama_native.c`) | `IllegalArgumentException` (`PM_STATUS_INVALID_PRICE = -4`) |
| Unexpected downcall `Throwable` | `NativeBindings` | `IllegalStateException` (or rethrows `Error`) |

---

## 17. Testing Strategy

> **Repository Status Note:** No permanent automated test suite or reproducible test driver is included in the repository yet. The runtime results recorded in Section 19 come from a manually executed temporary verification run whose test driver and compiled DLL have been removed.

### Planned Permanent Test Suite (Not Yet Added to Repository)
1. **C Unit / Boundary Tests:**
   - Valid batch calculation (`spread = ask - bid`, `mid = bid + spread / 2.0f`), including zero-spread (`ask == bid`) cases.
   - `NULL` pointers (`-1`), `element_count <= 0` (`-2`), `NaN`/`Inf` (`-3`), `bid <= 0` / `ask <= 0` / `ask < bid` (`-4`), overlapping pointers (`-5`).
   - Atomicity check: verify output buffers remain unmodified if an invalid observation appears near the end of a batch.
2. **Java FFM Integration Tests:**
   - Valid end-to-end DLL loading, binding, calculation, and cleanup via `try-with-resources`.
   - Rejection of heap segments (`MemorySegment.ofArray(...)`), closed arenas, undersized slices, read-only output slices (`asReadOnly()`), and overlapping slices within a single parent `MemorySegment`.
   - Confirmation that closing `NativeLibrary` does not affect the caller's data `Arena`.

---

## 18. Performance Benchmarking Plan

*(Planned — to be implemented after Module 1 `MarketDataBatch` integration is finalized)*

- **Tooling:** JMH (Java Microbenchmark Harness) running on Oracle JDK 25 with `--enable-native-access=ALL-UNNAMED`.
- **Workloads:** Batch sizes of `1,000`, `10,000`, `100,000`, and `1,000,000` observations.
- **Comparisons:**
  1. Pure Java scalar loop over `MemorySegment`.
  2. Pure Java Vector API (SIMD) baseline (optional comparison).
  3. Module 3 FFM downcall to MSVC `/O2` compiled `panama_native.dll`.
- **Metrics:** Throughput (observations/sec), per-batch latency (ns/op, p50/p99), FFM call overhead crossover point, and GC allocation rate (target: `0 B/op` during steady-state batch calls).

---

## 19. Current Implementation Status

### Implemented Scaffold Files
- `panama_native.h` and `panama_native.c`: `pm_calculate_market_metrics` with strict two-pass validation, documented status codes, and `__declspec(dllexport)` / `__cdecl` export.
- `NativeLibrary.java`, `NativeBindings.java`, and `NativeMathService.java`: Java 25 FFM API integration (`SymbolLookup`, `Linker`, `FunctionDescriptor`, `MethodHandle.invokeExact`, `MemorySegment`, `Arena`).

### Manually Executed Temporary Verification Results (Artifacts Removed)

The build and runtime checks below were executed manually using temporary build artifacts and a temporary Java test driver outside the repository. **Both the temporary DLL and the temporary test driver have been removed**; no permanent automated test suite or test runner is stored in the repository.

#### Verified Environment
- **OS:** Windows 11 x64 (64-bit)
- **Java:** Oracle JDK 25.0.5.1 LTS (`amd64`)
- **C Compiler:** MSVC 19.44.35221, x64
- **Windows SDK:** 10.0.26100.0
- **Native Library:** `panama_native.dll` (x64 / `PE32+`)

#### Build & Export Verification
- **C Compilation (`/W4 /WX /O2 /LD`):** Exit code `0`, zero warnings and zero errors.
- **DLL Export Verification (`DUMPBIN`):** Confirmed x64 `PE32+` DLL (`8664 machine (x64)`) and unmangled exported symbol `pm_calculate_market_metrics`.
- **Java Compilation (`javac`):** All three permanent Java classes compiled with exit code `0` and zero normal `javac` warnings or errors (runtime executed with `--enable-native-access=ALL-UNNAMED`).

#### Positive Runtime Verification (`1 / 1 Passed`)
- Java 25 (`amd64`) successfully loaded `panama_native.dll` through the Java 25 FFM API (`NativeLibrary` / `NativeBindings` / `NativeMathService`).
- Spread and mid-price calculations returned correct results across all test observations:
  - **Input Bid:** `[100.0, 101.5, 50.0, 2450.0]`
  - **Input Ask:** `[101.0, 103.0, 51.0, 2450.5]`
  - **Expected Spread:** `[1.0, 1.5, 1.0, 0.5]`
  - **Expected Mid-Price:** `[100.5, 102.25, 50.5, 2450.25]`
- **Outcome:** One positive end-to-end test passed; actual native outputs matched expected values within `1e-6f`.

#### Negative Runtime Verification (`13 / 13 Passed`)
1. Zero element count (`IllegalArgumentException`).
2. Negative element count (`IllegalArgumentException`).
3. Undersized bid buffer (`IllegalArgumentException`).
4. Undersized ask buffer (`IllegalArgumentException`).
5. Undersized output buffer (`IllegalArgumentException`).
6. Read-only output buffer (`IllegalArgumentException`).
7. Heap-backed input `MemorySegment` (`IllegalArgumentException`).
8. Released input memory (`IllegalStateException`).
9. Overlapping input and output buffers (`IllegalArgumentException`).
10. `NaN` market data (`IllegalArgumentException`, status `-3`).
11. Ask price lower than bid (`IllegalArgumentException`, status `-4`).
12. Invalid later element leaves all outputs unchanged (`IllegalArgumentException`, status `-4`; pre-filled output buffers untouched).
13. Native library closed before another calculation (`IllegalStateException`).

**Overall Temporary Verification Summary:** `14 passed, 0 failed` (one positive end-to-end test passed + thirteen negative tests passed). Temporary test artifacts (the temporary test driver and compiled temporary DLL) were removed; a permanent automated test suite has not yet been added.

### Not Yet Implemented / Pending
- No permanent automated test suite or reproducible test driver has been added to the repository yet.
- No integration code referencing `storage.numeric.MarketDataBatch` has been written yet.
- No JMH performance benchmarks have been run yet.

---

## 20. Pending Work, Future Improvements & Engineering Considerations

### Remaining Tasks
- **Permanent runtime test harness:** Add a repeatable C and Java FFM test suite once permanent test scaffolding is approved.
- **Module 1 `MarketDataBatch` integration:** Connect `NativeMathService` to `storage.numeric.MarketDataBatch` pending Module 1 owner confirmation.
- **Float pointer alignment validation:** Validate 4-byte alignment of `float` `MemorySegment` addresses before crossing the native boundary.
- **Concurrency-safe native library lifecycle:** Coordinate `NativeLibrary` closure with concurrent downcall invocations before introducing multi-threaded execution.
- **Performance benchmarking:** Run JMH benchmarks comparing FFM native calls against pure Java baselines once `MarketDataBatch` integration is finalized.

### Additional Engineering Notes
- Input-input buffer overlap is currently permitted for read-only `bidPrices`/`askPrices` buffers.
- Evaluate additional native quantitative kernels (e.g., VWAP, order-book imbalance, rolling statistics) using the same SoA `MemorySegment` pattern.
- Investigate MSVC auto-vectorization (`/Qvec-report:2`) and AVX2/SIMD tuning for large batches once JMH benchmarks establish baselines.
- Add build automation only when approved alongside project build structure decisions.

---

## 21. Change Log

| Date | Author / Branch | Summary |
|---|---|---|
| 2026-12-17 | `intern-arman` | Initial Module 3 scaffold: added `panama_native.h`, `panama_native.c`, `NativeLibrary.java`, `NativeBindings.java`, `NativeMathService.java`, and `README.md`. Verified MSVC x64 DLL build, `DUMPBIN` export, and JDK 25 compilation. |
| 2026-12-17 | `intern-arman` | Updated `README.md` (Sections 17, 19, 20, 21) to document manually executed temporary x64 runtime verification (`14 passed, 0 failed`) and future engineering considerations. |
