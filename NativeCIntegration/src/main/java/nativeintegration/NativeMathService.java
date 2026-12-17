package nativeintegration;

import java.lang.foreign.MemorySegment;
import java.lang.foreign.ValueLayout;
import java.util.Objects;

/**
 * High-level Java service for invoking native off-heap market math calculations.
 *
 * <p>Accepts caller-owned native {@link MemorySegment} inputs and outputs without assuming
 * any fixed storage offsets from Module 1, validates segment liveness, bounds, writability,
 * and non-overlap before crossing the FFM boundary, and translates native status codes into
 * descriptive Java exceptions. This service never closes memory owned by another component.
 */
public final class NativeMathService {

    /** Native status code indicating successful calculation. */
    public static final int STATUS_OK = 0;

    /** Native status code indicating one or more NULL pointers were passed. */
    public static final int STATUS_NULL_POINTER = -1;

    /** Native status code indicating an invalid or out-of-range element count. */
    public static final int STATUS_INVALID_COUNT = -2;

    /** Native status code indicating one or more bid or ask prices are NaN or infinite. */
    public static final int STATUS_NON_FINITE_PRICE = -3;

    /** Native status code indicating invalid market pricing (non-positive or crossed bid/ask). */
    public static final int STATUS_INVALID_PRICE = -4;

    /** Native status code indicating overlapping input/output buffers. */
    public static final int STATUS_OVERLAPPING_BUFFERS = -5;

    private final NativeBindings nativeBindings;

    /**
     * Constructs a service backed by pre-configured {@link NativeBindings}.
     *
     * @param nativeBindings FFM downcall bindings for Module 3
     * @throws NullPointerException if {@code nativeBindings} is {@code null}
     */
    public NativeMathService(NativeBindings nativeBindings) {
        this.nativeBindings = Objects.requireNonNull(nativeBindings, "nativeBindings must not be null.");
    }

    /**
     * Convenience constructor that creates {@link NativeBindings} from a loaded {@link NativeLibrary}.
     *
     * @param nativeLibrary open native library instance (lifecycle remains owned by the caller)
     * @throws NullPointerException  if {@code nativeLibrary} is {@code null}
     * @throws IllegalStateException if {@code nativeLibrary} is closed or binding fails
     */
    public NativeMathService(NativeLibrary nativeLibrary) {
        this(new NativeBindings(Objects.requireNonNull(nativeLibrary, "nativeLibrary must not be null.")));
    }

    /**
     * Synchronously calculates spread ({@code ask - bid}) and mid-price ({@code bid + spread / 2})
     * across {@code elementCount} observations stored in native {@link MemorySegment} buffers.
     *
     * <p>All input segments are read-only from the native function's perspective, and output
     * segments are only written after every observation passes native validation.
     *
     * @param bidPrices    native segment containing at least {@code elementCount} {@code float} bid prices
     * @param askPrices    native segment containing at least {@code elementCount} {@code float} ask prices
     * @param spreads      writable native segment with space for at least {@code elementCount} {@code float} values
     * @param midPrices    writable native segment with space for at least {@code elementCount} {@code float} values
     * @param elementCount number of market observations to process (must be {@code > 0})
     * @throws NullPointerException     if any {@link MemorySegment} parameter is {@code null}
     * @throws IllegalArgumentException if {@code elementCount <= 0}, any segment is heap-backed,
     *                                  undersized, read-only (for outputs), overlapping, or
     *                                  contains invalid/non-finite market prices
     * @throws IllegalStateException    if any segment's scope is closed, the native library is closed,
     *                                  or the native call fails unexpectedly
     */
    public void calculateMarketMetrics(
            MemorySegment bidPrices,
            MemorySegment askPrices,
            MemorySegment spreads,
            MemorySegment midPrices,
            long elementCount
    ) {
        if (elementCount <= 0) {
            throw new IllegalArgumentException(
                    "elementCount must be positive, but got: " + elementCount
            );
        }

        final long requiredBytes;
        try {
            requiredBytes = Math.multiplyExact(elementCount, ValueLayout.JAVA_FLOAT.byteSize());
        } catch (ArithmeticException ex) {
            throw new IllegalArgumentException(
                    "elementCount exceeds maximum addressable float buffer size: " + elementCount,
                    ex
            );
        }

        validateSegment("bidPrices", bidPrices, requiredBytes, false);
        validateSegment("askPrices", askPrices, requiredBytes, false);
        validateSegment("spreads", spreads, requiredBytes, true);
        validateSegment("midPrices", midPrices, requiredBytes, true);

        // Require non-overlapping input/output buffers and distinct output buffers over the active byte range.
        requireNonOverlapping("spreads", spreads, "midPrices", midPrices, requiredBytes);
        requireNonOverlapping("spreads", spreads, "bidPrices", bidPrices, requiredBytes);
        requireNonOverlapping("spreads", spreads, "askPrices", askPrices, requiredBytes);
        requireNonOverlapping("midPrices", midPrices, "bidPrices", bidPrices, requiredBytes);
        requireNonOverlapping("midPrices", midPrices, "askPrices", askPrices, requiredBytes);

        int status = nativeBindings.calculateMarketMetrics(
                bidPrices,
                askPrices,
                spreads,
                midPrices,
                elementCount
        );

        interpretStatus(status);
    }

    private static void validateSegment(
            String name,
            MemorySegment segment,
            long requiredBytes,
            boolean requireWritable
    ) {
        Objects.requireNonNull(segment, name + " must not be null.");

        if (!segment.isNative()) {
            throw new IllegalArgumentException(
                    name + " must be a native (off-heap) MemorySegment."
            );
        }

        if (!segment.scope().isAlive()) {
            throw new IllegalStateException(
                    name + " memory scope is no longer alive."
            );
        }

        if (segment.byteSize() < requiredBytes) {
            throw new IllegalArgumentException(
                    name + " byteSize (" + segment.byteSize()
                            + ") is smaller than required (" + requiredBytes + " bytes)."
            );
        }

        if (requireWritable && segment.isReadOnly()) {
            throw new IllegalArgumentException(
                    name + " output segment must be writable."
            );
        }
    }

    private static void requireNonOverlapping(
            String firstName,
            MemorySegment first,
            String secondName,
            MemorySegment second,
            long byteLength
    ) {
        long firstStart = first.address();
        long secondStart = second.address();
        long firstEnd = firstStart + byteLength;
        long secondEnd = secondStart + byteLength;

        if (Long.compareUnsigned(firstEnd, firstStart) < 0
                || Long.compareUnsigned(secondEnd, secondStart) < 0
                || (Long.compareUnsigned(firstStart, secondEnd) < 0
                        && Long.compareUnsigned(secondStart, firstEnd) < 0)) {
            throw new IllegalArgumentException(
                    firstName + " and " + secondName + " buffers must not overlap."
            );
        }
    }

    private static void interpretStatus(int status) {
        switch (status) {
            case STATUS_OK -> {
                // Success
            }
            case STATUS_NULL_POINTER -> throw new IllegalStateException(
                    "Native calculation failed: null buffer pointer received (status " + status + ")."
            );
            case STATUS_INVALID_COUNT -> throw new IllegalArgumentException(
                    "Native calculation rejected elementCount (status " + status + ")."
            );
            case STATUS_NON_FINITE_PRICE -> throw new IllegalArgumentException(
                    "Native calculation rejected non-finite bid or ask price (NaN or Infinity) (status "
                            + status + ")."
            );
            case STATUS_INVALID_PRICE -> throw new IllegalArgumentException(
                    "Native calculation rejected invalid market price (bid <= 0, ask <= 0, or ask < bid) (status "
                            + status + ")."
            );
            case STATUS_OVERLAPPING_BUFFERS -> throw new IllegalArgumentException(
                    "Native calculation rejected overlapping input/output buffers (status " + status + ")."
            );
            default -> throw new IllegalStateException(
                    "Native calculation returned unrecognized status code: " + status
            );
        }
    }
}
