#include "panama_native.h"

#include <math.h>
#include <stddef.h>
#include <stdint.h>

/**
 * Returns 1 if the two [ptr, ptr + byte_size) byte ranges overlap or wrap address space, else 0.
 */
static int pm_ranges_overlap(const void* a, const void* b, size_t byte_size) {
    const uintptr_t start_a = (uintptr_t)a;
    const uintptr_t start_b = (uintptr_t)b;

    if (start_a > UINTPTR_MAX - byte_size || start_b > UINTPTR_MAX - byte_size) {
        return 1;
    }

    const uintptr_t end_a = start_a + byte_size;
    const uintptr_t end_b = start_b + byte_size;

    return (start_a < end_b) && (start_b < end_a);
}

PM_NATIVE_EXPORT int32_t PM_NATIVE_CALL pm_calculate_market_metrics(
    const float* bid_prices,
    const float* ask_prices,
    float* spreads,
    float* mid_prices,
    int64_t element_count
) {
    if (bid_prices == NULL || ask_prices == NULL || spreads == NULL || mid_prices == NULL) {
        return PM_STATUS_NULL_POINTER;
    }

    if (element_count <= 0) {
        return PM_STATUS_INVALID_COUNT;
    }

    if ((uint64_t)element_count > (uint64_t)(SIZE_MAX / sizeof(float))) {
        return PM_STATUS_INVALID_COUNT;
    }

    const size_t byte_size = (size_t)element_count * sizeof(float);

    if (pm_ranges_overlap(spreads, mid_prices, byte_size) ||
        pm_ranges_overlap(spreads, bid_prices, byte_size) ||
        pm_ranges_overlap(spreads, ask_prices, byte_size) ||
        pm_ranges_overlap(mid_prices, bid_prices, byte_size) ||
        pm_ranges_overlap(mid_prices, ask_prices, byte_size)) {
        return PM_STATUS_OVERLAPPING_BUFFERS;
    }

    /*
     * Pass 1: Validate all input observations before writing any output so that
     * an invalid element never leaves partially populated output arrays.
     */
    for (int64_t i = 0; i < element_count; ++i) {
        const float bid = bid_prices[i];
        const float ask = ask_prices[i];

        if (!isfinite(bid) || !isfinite(ask)) {
            return PM_STATUS_NON_FINITE_PRICE;
        }

        if (bid <= 0.0f || ask <= 0.0f || ask < bid) {
            return PM_STATUS_INVALID_PRICE;
        }
    }

    /*
     * Pass 2: Compute spread and mid-price directly into caller-owned buffers.
     */
    for (int64_t i = 0; i < element_count; ++i) {
        const float bid = bid_prices[i];
        const float ask = ask_prices[i];
        const float spread = ask - bid;

        spreads[i] = spread;
        mid_prices[i] = bid + (spread / 2.0f);
    }

    return PM_STATUS_OK;
}
