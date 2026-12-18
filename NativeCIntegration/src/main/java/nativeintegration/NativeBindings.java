package nativeintegration;

import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.Linker;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.ValueLayout;
import java.lang.invoke.MethodHandle;
import java.util.Objects;

/**
 * Defines Java 25 Foreign Function &amp; Memory (FFM) downcall descriptors and
 * {@link MethodHandle} bindings for the native C functions exported by {@link NativeLibrary}.
 */
public final class NativeBindings {

    /**
     * FFM {@link FunctionDescriptor} matching the C signature:
     * <pre>{@code
     * int32_t pm_calculate_market_metrics(
     *     const float* bid_prices,
     *     const float* ask_prices,
     *     float* spreads,
     *     float* mid_prices,
     *     int64_t element_count
     * );
     * }</pre>
     * Type mapping: {@code int32_t -> JAVA_INT}, {@code float* -> ADDRESS}, {@code int64_t -> JAVA_LONG}.
     */
    public static final FunctionDescriptor MARKET_METRICS_DESCRIPTOR = FunctionDescriptor.of(
            ValueLayout.JAVA_INT,
            ValueLayout.ADDRESS,
            ValueLayout.ADDRESS,
            ValueLayout.ADDRESS,
            ValueLayout.ADDRESS,
            ValueLayout.JAVA_LONG
    );

    private final NativeLibrary nativeLibrary;
    private final MethodHandle calculateMarketMetricsHandle;

    /**
     * Creates FFM downcall bindings against an open {@link NativeLibrary}.
     *
     * @param nativeLibrary loaded native library providing the exported C symbols
     * @throws NullPointerException  if {@code nativeLibrary} is {@code null}
     * @throws IllegalStateException if {@code nativeLibrary} is closed or symbol binding fails
     */
    public NativeBindings(NativeLibrary nativeLibrary) {
        this.nativeLibrary = Objects.requireNonNull(nativeLibrary, "nativeLibrary must not be null.");
        if (nativeLibrary.isClosed()) {
            throw new IllegalStateException("Cannot create NativeBindings from a closed NativeLibrary.");
        }

        // Linker.nativeLinker() targets the host platform ABI (Windows x64 C calling convention).
        Linker linker = Linker.nativeLinker();
        MemorySegment symbol = nativeLibrary.getMarketMetricsSymbol();

        try {
            // Link the native function pointer to a strongly typed Java MethodHandle once at setup time.
            this.calculateMarketMetricsHandle = linker.downcallHandle(symbol, MARKET_METRICS_DESCRIPTOR);
        } catch (IllegalArgumentException | UnsupportedOperationException ex) {
            throw new IllegalStateException(
                    "Failed to create downcall MethodHandle for symbol '"
                            + NativeLibrary.MARKET_METRICS_SYMBOL + "'.",
                    ex
            );
        }
    }

    /**
     * Invokes the native {@code pm_calculate_market_metrics} C function via {@link MethodHandle#invokeExact}.
     *
     * @param bidPrices    native memory segment pointing to {@code const float*} bid prices
     * @param askPrices    native memory segment pointing to {@code const float*} ask prices
     * @param spreads      native memory segment pointing to writable {@code float*} spread output buffer
     * @param midPrices    native memory segment pointing to writable {@code float*} mid-price output buffer
     * @param elementCount number of float elements to process ({@code int64_t})
     * @return raw native status code returned by the C function
     * @throws NullPointerException  if any memory segment argument is {@code null}
     * @throws IllegalStateException if the underlying {@link NativeLibrary} is closed or invocation fails
     */
    public int calculateMarketMetrics(
            MemorySegment bidPrices,
            MemorySegment askPrices,
            MemorySegment spreads,
            MemorySegment midPrices,
            long elementCount
    ) {
        Objects.requireNonNull(bidPrices, "bidPrices must not be null.");
        Objects.requireNonNull(askPrices, "askPrices must not be null.");
        Objects.requireNonNull(spreads, "spreads must not be null.");
        Objects.requireNonNull(midPrices, "midPrices must not be null.");

        if (nativeLibrary.isClosed()) {
            throw new IllegalStateException(
                    "Cannot invoke '" + NativeLibrary.MARKET_METRICS_SYMBOL
                            + "' after NativeLibrary has been closed."
            );
        }

        try {
            // invokeExact requires exact static types matching MARKET_METRICS_DESCRIPTOR:
            // (MemorySegment, MemorySegment, MemorySegment, MemorySegment, long) -> int
            return (int) calculateMarketMetricsHandle.invokeExact(
                    bidPrices,
                    askPrices,
                    spreads,
                    midPrices,
                    elementCount
            );
        } catch (Error err) {
            throw err;
        } catch (Throwable throwable) {
            throw new IllegalStateException(
                    "Native downcall invocation failed for '"
                            + NativeLibrary.MARKET_METRICS_SYMBOL + "'.",
                    throwable
            );
        }
    }
}
