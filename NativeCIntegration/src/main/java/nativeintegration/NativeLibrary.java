package nativeintegration;

import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.SymbolLookup;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Function;

/**
 * Loads the Module 3 native Windows DLL using Java 25's Foreign Function &amp; Memory API
 * and manages the dedicated {@link Arena} that controls symbol-lookup lifetime.
 *
 * <p>This class owns only its internal library-lookup arena. Closing an instance unloads
 * or releases only this library lookup scope and never touches arenas owned by Module 1
 * or any external caller.
 */
public final class NativeLibrary implements AutoCloseable {

    /** Exported C function name for calculating market spread and mid-price metrics. */
    public static final String MARKET_METRICS_SYMBOL = "pm_calculate_market_metrics";

    private final String libraryDescription;
    private final Arena libraryArena;
    private final SymbolLookup symbolLookup;
    private final MemorySegment marketMetricsSymbol;
    private final AtomicBoolean closed = new AtomicBoolean(false);

    /**
     * Loads a native library from an explicit filesystem path.
     *
     * @param libraryPath path to the compiled native DLL (for example, {@code panama_native.dll})
     * @throws NullPointerException     if {@code libraryPath} is {@code null}
     * @throws IllegalArgumentException if {@code libraryPath} does not point to an existing regular file
     * @throws IllegalStateException    if the DLL cannot be loaded or required symbols are missing
     */
    public NativeLibrary(Path libraryPath) {
        this(
                validateLibraryPath(libraryPath).toString(),
                arena -> SymbolLookup.libraryLookup(libraryPath.toAbsolutePath().normalize(), arena)
        );
    }

    /**
     * Loads a native library by platform library name using OS search paths
     * (such as {@code PATH} or {@code java.library.path} on Windows).
     *
     * @param libraryName platform library name (for example, {@code "panama_native"})
     * @throws NullPointerException     if {@code libraryName} is {@code null}
     * @throws IllegalArgumentException if {@code libraryName} is blank
     * @throws IllegalStateException    if the library cannot be loaded or required symbols are missing
     */
    public NativeLibrary(String libraryName) {
        this(
                validateLibraryName(libraryName),
                arena -> SymbolLookup.libraryLookup(libraryName.trim(), arena)
        );
    }

    private NativeLibrary(String libraryDescription, Function<Arena, SymbolLookup> lookupFactory) {
        this.libraryDescription = libraryDescription;

        // Dedicated shared arena for this library's SymbolLookup lifetime only.
        // Using a shared arena permits safe multi-thread downcall use while keeping
        // deterministic close() ownership completely isolated from Module 1's arena.
        Arena arena = Arena.ofShared();
        try {
            SymbolLookup lookup = lookupFactory.apply(arena);
            MemorySegment metricsSymbol = resolveRequiredSymbol(lookup, MARKET_METRICS_SYMBOL);

            this.libraryArena = arena;
            this.symbolLookup = lookup;
            this.marketMetricsSymbol = metricsSymbol;
        } catch (RuntimeException | Error ex) {
            closeQuietly(arena, ex);
            if (ex instanceof IllegalArgumentException iae) {
                throw new IllegalStateException(
                        "Failed to load native library '" + libraryDescription + "': " + iae.getMessage(),
                        iae
                );
            }
            throw ex;
        }
    }

    private static Path validateLibraryPath(Path libraryPath) {
        Objects.requireNonNull(libraryPath, "libraryPath must not be null.");
        Path normalized = libraryPath.toAbsolutePath().normalize();
        if (!Files.isRegularFile(normalized)) {
            throw new IllegalArgumentException(
                    "Native library file does not exist or is not a regular file: " + normalized
            );
        }
        return normalized;
    }

    private static String validateLibraryName(String libraryName) {
        Objects.requireNonNull(libraryName, "libraryName must not be null.");
        String trimmed = libraryName.trim();
        if (trimmed.isEmpty()) {
            throw new IllegalArgumentException("libraryName must not be blank.");
        }
        return trimmed;
    }

    private MemorySegment resolveRequiredSymbol(SymbolLookup lookup, String symbolName) {
        return lookup.find(symbolName).orElseThrow(() -> new IllegalStateException(
                "Required native symbol '" + symbolName + "' was not found in library '"
                        + libraryDescription + "'."
        ));
    }

    private static void closeQuietly(Arena arena, Throwable primaryFailure) {
        try {
            arena.close();
        } catch (RuntimeException | Error closeFailure) {
            primaryFailure.addSuppressed(closeFailure);
        }
    }

    /**
     * Resolves an exported native symbol by name from the loaded library.
     *
     * @param symbolName exact C symbol name
     * @return zero-length native {@link MemorySegment} representing the symbol address
     * @throws NullPointerException     if {@code symbolName} is {@code null}
     * @throws IllegalArgumentException if {@code symbolName} is blank
     * @throws IllegalStateException    if this library is closed or the symbol is missing
     */
    public MemorySegment findSymbol(String symbolName) {
        ensureOpen();
        Objects.requireNonNull(symbolName, "symbolName must not be null.");
        String trimmed = symbolName.trim();
        if (trimmed.isEmpty()) {
            throw new IllegalArgumentException("symbolName must not be blank.");
        }
        return resolveRequiredSymbol(symbolLookup, trimmed);
    }

    /**
     * Returns the pre-resolved symbol segment for {@link #MARKET_METRICS_SYMBOL}.
     *
     * @return native symbol address for {@code pm_calculate_market_metrics}
     * @throws IllegalStateException if this library has been closed
     */
    public MemorySegment getMarketMetricsSymbol() {
        ensureOpen();
        return marketMetricsSymbol;
    }

    /**
     * Returns a human-readable description of the loaded library path or name.
     *
     * @return library path or name
     */
    public String getLibraryDescription() {
        return libraryDescription;
    }

    /**
     * Returns {@code true} if {@link #close()} has been called on this instance.
     *
     * @return {@code true} when closed, {@code false} otherwise
     */
    public boolean isClosed() {
        return closed.get();
    }

    private void ensureOpen() {
        if (closed.get()) {
            throw new IllegalStateException(
                    "NativeLibrary '" + libraryDescription + "' has already been closed."
            );
        }
    }

    /**
     * Closes only this library's dedicated lookup {@link Arena}.
     * Idempotent across repeated calls.
     */
    @Override
    public void close() {
        if (closed.compareAndSet(false, true)) {
            libraryArena.close();
        }
    }
}
