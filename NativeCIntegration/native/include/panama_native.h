#ifndef PANAMA_NATIVE_H
#define PANAMA_NATIVE_H

#include <stdint.h>

#ifdef __cplusplus
extern "C" {
#endif

/*
 * Export and calling-convention macros for Windows x64 DLL builds.
 * On Windows x64, __cdecl matches the platform C ABI targeted by Java's Linker.nativeLinker().
 */
#if defined(_WIN32)
    #define PM_NATIVE_EXPORT __declspec(dllexport)
    #define PM_NATIVE_CALL __cdecl
#else
    #define PM_NATIVE_EXPORT
    #define PM_NATIVE_CALL
#endif

/** Operation completed successfully. */
#define PM_STATUS_OK 0

/** One or more required buffer pointers are NULL. */
#define PM_STATUS_NULL_POINTER -1

/** element_count is less than or equal to zero, or exceeds addressable byte-size bounds. */
#define PM_STATUS_INVALID_COUNT -2

/** One or more bid or ask prices are NaN or infinite. */
#define PM_STATUS_NON_FINITE_PRICE -3

/** One or more observations violate market price rules (bid <= 0, ask <= 0, or ask < bid). */
#define PM_STATUS_INVALID_PRICE -4

/** Output buffers overlap with input buffers or with each other. */
#define PM_STATUS_OVERLAPPING_BUFFERS -5

/**
 * Calculates spread (ask - bid) and mid-price (bid + spread / 2.0f) for a batch of market observations.
 *
 * All input prices are validated before any output value is written so that invalid market data
 * never produces partially populated output buffers. Input arrays are treated as read-only and
 * no pointers are retained after this function returns.
 *
 * @param bid_prices    Pointer to an array of at least element_count bid prices (read-only).
 * @param ask_prices    Pointer to an array of at least element_count ask prices (read-only).
 * @param spreads       Pointer to a writable output array of at least element_count floats.
 * @param mid_prices    Pointer to a writable output array of at least element_count floats.
 * @param element_count Number of market observations to process (must be > 0).
 * @return PM_STATUS_OK (0) on success, or a negative PM_STATUS_* error code on failure.
 */
PM_NATIVE_EXPORT int32_t PM_NATIVE_CALL pm_calculate_market_metrics(
    const float* bid_prices,
    const float* ask_prices,
    float* spreads,
    float* mid_prices,
    int64_t element_count
);

#ifdef __cplusplus
}
#endif

#endif /* PANAMA_NATIVE_H */
