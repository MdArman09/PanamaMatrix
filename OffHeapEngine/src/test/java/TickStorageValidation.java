
import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.util.List;

import Exception.InvalidMarketDataException;
import Exception.MemoryNotAllocatedException;

/**
 * Standalone validation runner for the current off-heap tick storage.
 *
 * Place this file in src/test/java and run its main() method from IntelliJ.
 * It assumes the application's classes are in the default package, as in
 * the source files previously shared, and custom exceptions are in package
 * Exception.
 */
public class TickStorageValidation {

    public static void main(String[] args) {

        OffHeapTickStorage storage = new OffHeapTickStorage();

        List<MarketTick> expectedTicks = createTestTicks();

        boolean allocationAttempted = false;

        try {

            validateMemoryLayout();

            allocationAttempted = true;
            storage.allocateMemory();

            // Empty storage must not allow access to tick zero.
            expectThrows(
                    IndexOutOfBoundsException.class,
                    () -> storage.readTick(0),
                    "Reading from empty storage"
            );

            validateInvalidMarketData(storage);

            // Insert the same ten manually defined ticks used by PricingEngine.
            for (MarketTick tick : expectedTicks) {

                storage.insertTick(
                        tick.timestamp(),
                        tick.bid(),
                        tick.ask(),
                        tick.bidQty(),
                        tick.askQty()
                );
            }

            assertLong(
                    expectedTicks.size(),
                    storage.getTickCount(),
                    "Tick count after insertion"
            );

            validateFirstAndLastRecords(storage, expectedTicks);

            validateAllRecords(storage, expectedTicks);

            validateInvalidIndexes(storage);

            validateRecordBoundaries();

        } finally {

            // Always attempt cleanup, including when an assertion fails.
            storage.close();
        }

        // After close, a previously valid index must no longer be readable.
        if (allocationAttempted) {

            expectThrows(
                    MemoryNotAllocatedException.class,
                    () -> storage.readTick(0),
                    "Reading after Arena closure"
            );
        }

        System.out.println("\n========================================");

        System.out.println(
                "ALL TICK STORAGE VALIDATION TESTS PASSED"
        );

        System.out.println("========================================");
    }

    // ==================================================
    // TEST DATA
    // ==================================================

    private static List<MarketTick> createTestTicks() {

        return List.of(

                new MarketTick(
                        1733900000000L, 2450.50, 2451.00, 1000, 1200),

                new MarketTick(
                        1733900001000L, 2451.00, 2451.50, 1500, 900),

                new MarketTick(
                        1733900002000L, 2451.25, 2451.75, 1200, 1100),

                new MarketTick(
                        1733900003000L, 2452.00, 2452.50, 1800, 1400),

                new MarketTick(
                        1733900004000L, 2451.75, 2452.25, 900, 1000),

                new MarketTick(
                        1733900005000L, 2452.50, 2453.00, 2000, 1700),

                new MarketTick(
                        1733900006000L, 2453.00, 2453.50, 1600, 1500),

                new MarketTick(
                        1733900007000L, 2452.75, 2453.25, 1300, 1250),

                new MarketTick(
                        1733900008000L, 2453.50, 2454.00, 2200, 1900),

                new MarketTick(
                        1733900009000L, 2454.00, 2454.50, 2500, 2100)
        );
    }

    // ==================================================
    // 1. MEMORY LAYOUT VALIDATION
    // ==================================================

    private static void validateMemoryLayout() {

        System.out.println("\n--- MEMORY LAYOUT VALIDATION ---");

        assertLong(
                40,
                TickMemoryLayout.SIZE,
                "Tick record size"
        );

        assertLong(
                8,
                TickMemoryLayout.LAYOUT.byteAlignment(),
                "Tick record alignment"
        );

        validateFieldOffset(
                "Timestamp",
                TickMemoryLayout.TIMESTAMP_OFFSET,
                0
        );

        validateFieldOffset(
                "Bid",
                TickMemoryLayout.BID_OFFSET,
                8
        );

        validateFieldOffset(
                "Ask",
                TickMemoryLayout.ASK_OFFSET,
                16
        );

        validateFieldOffset(
                "Bid Quantity",
                TickMemoryLayout.BID_QTY_OFFSET,
                24
        );

        validateFieldOffset(
                "Ask Quantity",
                TickMemoryLayout.ASK_QTY_OFFSET,
                32
        );

        System.out.println(
                "[PASS] All five fields fit inside the 40-byte record."
        );
    }

    private static void validateFieldOffset(
            String fieldName,
            long actualOffset,
            long expectedOffset) {

        assertLong(
                expectedOffset,
                actualOffset,
                fieldName + " offset"
        );

        long fieldSize = 8;

        if (actualOffset < 0 ||
                actualOffset + fieldSize > TickMemoryLayout.SIZE) {

            throw new AssertionError(
                    fieldName + " exceeds the tick record boundary."
            );
        }
    }

    // ==================================================
    // 2. INVALID MARKET DATA VALIDATION
    // ==================================================

    private static void validateInvalidMarketData(
            OffHeapTickStorage storage) {

        System.out.println("\n--- INVALID MARKET DATA TESTS ---");

        expectThrows(
                InvalidMarketDataException.class,
                () -> storage.insertTick(
                        123L, Double.NaN, 100.0, 100, 100),
                "Rejecting NaN bid price"
        );

        expectThrows(
                InvalidMarketDataException.class,
                () -> storage.insertTick(
                        123L, 105.0, 100.0, 100, 100),
                "Rejecting ask price below bid price"
        );

        expectThrows(
                InvalidMarketDataException.class,
                () -> storage.insertTick(
                        123L, 100.0, 101.0, -1, 100),
                "Rejecting negative quantity"
        );

        assertLong(
                0,
                storage.getTickCount(),
                "Invalid data does not increase tick count"
        );
    }

    // ==================================================
    // 3. FIRST AND LAST RECORD VERIFICATION
    // ==================================================

    private static void validateFirstAndLastRecords(
            OffHeapTickStorage storage,
            List<MarketTick> expectedTicks) {

        System.out.println("\n--- FIRST AND LAST RECORD TESTS ---");

        assertTickEquals(
                expectedTicks.get(0),
                storage.readTick(0),
                "First tick"
        );

        long lastIndex = expectedTicks.size() - 1L;

        assertTickEquals(
                expectedTicks.get(expectedTicks.size() - 1),
                storage.readTick(lastIndex),
                "Last tick"
        );

        long lastStart = lastIndex * TickMemoryLayout.SIZE;

        long lastEndExclusive =
                lastStart + TickMemoryLayout.SIZE;

        assertLong(
                360,
                lastStart,
                "Last record starting byte"
        );

        assertLong(
                400,
                lastEndExclusive,
                "Last record ending boundary (exclusive)"
        );
    }

    // ==================================================
    // 4. DATA CONSISTENCY VERIFICATION
    // ==================================================

    private static void validateAllRecords(
            OffHeapTickStorage storage,
            List<MarketTick> expectedTicks) {

        System.out.println("\n--- DATA CONSISTENCY TEST ---");

        for (int i = 0; i < expectedTicks.size(); i++) {

            MarketTick expected = expectedTicks.get(i);

            MarketTick actual = storage.readTick(i);

            assertTickEquals(
                    expected,
                    actual,
                    "Tick at index " + i
            );
        }
    }

    private static void assertTickEquals(
            MarketTick expected,
            MarketTick actual,
            String description) {

        if (!expected.equals(actual)) {

            throw new AssertionError(
                    description
                            + " mismatch.\nExpected: " + expected
                            + "\nActual: " + actual
            );
        }

        System.out.println("[PASS] " + description);
    }

    // ==================================================
    // 5. INVALID INDEX VERIFICATION
    // ==================================================

    private static void validateInvalidIndexes(
            OffHeapTickStorage storage) {

        System.out.println("\n--- INVALID INDEX TESTS ---");

        expectThrows(
                IndexOutOfBoundsException.class,
                () -> storage.readTick(-1),
                "Negative tick index"
        );

        expectThrows(
                IndexOutOfBoundsException.class,
                () -> storage.readTick(storage.getTickCount()),
                "Index equal to tick count"
        );

        expectThrows(
                IndexOutOfBoundsException.class,
                () -> storage.readTick(Long.MAX_VALUE),
                "Very large tick index"
        );
    }

    // ==================================================
    // 6. RECORD BOUNDARY VERIFICATION
    // ==================================================

    private static void validateRecordBoundaries() {

        System.out.println("\n--- RECORD BOUNDARY TEST ---");

        /*
         * A 39-byte segment cannot accommodate the final
         * 8-byte field beginning at offset 32.
         *
         * Required bytes: 32 to 39.
         * Available bytes: 0 to 38.
         */

        try (Arena testArena = Arena.ofConfined()) {

            MemorySegment shortRecord = testArena.allocate(
                    TickMemoryLayout.SIZE - 1,
                    TickMemoryLayout.LAYOUT.byteAlignment()
            );

            expectThrows(
                    IndexOutOfBoundsException.class,
                    () -> TickMemoryLayout.ASK_QTY_HANDLE.get(
                            shortRecord, 0L
                    ),
                    "Rejecting read beyond a 39-byte record"
            );

            expectThrows(
                    IndexOutOfBoundsException.class,
                    () -> TickMemoryLayout.ASK_QTY_HANDLE.set(
                            shortRecord, 0L, 100L
                    ),
                    "Rejecting write beyond a 39-byte record"
            );
        }
    }

    // ==================================================
    // 7. GENERIC VALIDATION HELPERS
    // ==================================================

    private static void assertLong(
            long expected,
            long actual,
            String description) {

        if (expected != actual) {

            throw new AssertionError(
                    description
                            + " mismatch. Expected: "
                            + expected
                            + ", actual: " + actual
            );
        }

        System.out.println(
                "[PASS] " + description + ": " + actual
        );
    }

    private static void expectThrows(
            Class<? extends RuntimeException> expectedType,
            Runnable operation,
            String description) {

        try {

            operation.run();

        } catch (RuntimeException actual) {

            if (expectedType.isInstance(actual)) {

                System.out.println(
                        "[PASS] " + description
                                + " -> "
                                + actual.getClass().getSimpleName()
                );

                return;
            }

            throw new AssertionError(
                    description
                            + " expected "
                            + expectedType.getSimpleName()
                            + " but got "
                            + actual.getClass().getSimpleName(),
                    actual
            );
        }

        throw new AssertionError(
                description
                        + " did not throw "
                        + expectedType.getSimpleName()
        );
    }
}