
import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;

import Exception.InvalidMarketDataException;
import Exception.MemoryNotAllocatedException;

/**
 * Validates the off-heap tick storage implementation.
 *
 * Tests:
 * 1. Formal memory layout.
 * 2. Invalid market data.
 * 3. High-volume tick insertion.
 * 4. Circular-buffer memory reuse.
 * 5. First and last retained records.
 * 6. Data consistency.
 * 7. Invalid indexes.
 * 8. Physical memory boundaries.
 * 9. Memory lifecycle.
 */
public class TickStorageValidation {

    private static final long TOTAL_TICKS = 10_000;

    /*
     * Smaller logical capacity forces wraparound.
     *
     * Actual allocated native memory remains unchanged.
     */
    private static final long TEST_CAPACITY = 4_096;


    public static void main(String[] args) {

        OffHeapTickStorage storage =
                new OffHeapTickStorage(TEST_CAPACITY);

        System.out.println(
                "\n========== OFF-HEAP STORAGE VALIDATION =========="
        );

        try {

            // TEST 1: Validate the formal memory layout.
            validateMemoryLayout();

            // Allocate native memory.
            storage.allocateMemory();

            // Verify initial empty storage behaviour.
            expectThrows(
                    IndexOutOfBoundsException.class,
                    () -> storage.readTick(0),
                    "Reading from empty storage"
            );

            // TEST 2: Validate invalid market data.
            validateInvalidMarketData(storage);

            // TEST 3: Insert 10,000 generated ticks.
            validateHighVolumeInsertion(storage);

            // TEST 4: Validate capacity and circular reuse.
            validateCircularBuffer(storage);

            // TEST 5: Validate first and last retained records.
            validateFirstAndLastRecords(storage);

            // TEST 6: Validate all retained records.
            validateAllRecords(storage);

            // TEST 7: Validate invalid indexes.
            validateInvalidIndexes(storage);

            // TEST 8: Validate physical memory boundaries.
            validateRecordBoundaries();

        } finally {

            // Release native memory regardless of test outcome.
            storage.close();
        }

        // TEST 9: Verify access after memory release.
        expectThrows(
                MemoryNotAllocatedException.class,
                () -> storage.readTick(0),
                "Reading after Arena closure"
        );

        System.out.println("\n============================================");
        System.out.println("ALL OFF-HEAP STORAGE TESTS PASSED");
        System.out.println("============================================");
    }


    // ==================================================
    // TEST 1: MEMORY LAYOUT
    // ==================================================

    private static void validateMemoryLayout() {

        System.out.println("\n--- TEST 1: MEMORY LAYOUT ---");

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
                "[PASS] Complete 40-byte record layout verified."
        );
    }


    private static void validateFieldOffset(
            String name,
            long actual,
            long expected) {

        assertLong(expected, actual, name + " offset");

        if (actual < 0 ||
                actual + 8 > TickMemoryLayout.SIZE) {

            throw new AssertionError(
                    name + " exceeds the tick record boundary."
            );
        }
    }


    // ==================================================
    // TEST 2: INVALID MARKET DATA
    // ==================================================

    private static void validateInvalidMarketData(
            OffHeapTickStorage storage) {

        System.out.println("\n--- TEST 2: INVALID MARKET DATA ---");

        expectThrows(
                InvalidMarketDataException.class,
                () -> storage.insertTick(
                        123L,
                        Double.NaN,
                        100.0,
                        100,
                        100
                ),
                "Rejecting NaN bid"
        );

        expectThrows(
                InvalidMarketDataException.class,
                () -> storage.insertTick(
                        123L,
                        105.0,
                        100.0,
                        100,
                        100
                ),
                "Rejecting ask below bid"
        );

        expectThrows(
                InvalidMarketDataException.class,
                () -> storage.insertTick(
                        123L,
                        100.0,
                        101.0,
                        -1,
                        100
                ),
                "Rejecting negative quantity"
        );

        assertLong(
                0,
                storage.getTickCount(),
                "Retained count after invalid insertions"
        );

        assertLong(
                0,
                storage.getTotalTicksWritten(),
                "Total count after invalid insertions"
        );
    }


    // ==================================================
    // TEST 3: HIGH-VOLUME INSERTION
    // ==================================================

    private static void validateHighVolumeInsertion(
            OffHeapTickStorage storage) {

        System.out.println("\n--- TEST 3: HIGH-VOLUME INSERTION ---");

        long startTime = System.nanoTime();

        DummyTickGenerator.insertTicks(
                storage,
                TOTAL_TICKS
        );

        long elapsedNanos = System.nanoTime() - startTime;

        assertLong(
                TOTAL_TICKS,
                storage.getTotalTicksWritten(),
                "Total successfully inserted ticks"
        );

        System.out.println(
                "Inserted ticks: " + TOTAL_TICKS
        );

        System.out.printf(
                "Insertion time: %.3f ms%n",
                elapsedNanos / 1_000_000.0
        );

        if (elapsedNanos > 0) {

            double throughput =
                    TOTAL_TICKS / (elapsedNanos / 1_000_000_000.0);

            System.out.printf(
                    "Insertion throughput: %.2f ticks/second%n",
                    throughput
            );
        }
    }


    // ==================================================
    // TEST 4: CIRCULAR BUFFER VERIFICATION
    // ==================================================

    private static void validateCircularBuffer(
            OffHeapTickStorage storage) {

        System.out.println("\n--- TEST 4: CIRCULAR BUFFER ---");

        assertLong(
                TEST_CAPACITY,
                storage.getCapacity(),
                "Ring buffer capacity"
        );

        assertLong(
                TEST_CAPACITY,
                storage.getTickCount(),
                "Currently retained records"
        );

        assertLong(
                TOTAL_TICKS,
                storage.getTotalTicksWritten(),
                "Total insertion sequence count"
        );

        long expectedOldestSequence =
                TOTAL_TICKS - TEST_CAPACITY;

        assertLong(
                expectedOldestSequence,
                5904,
                "Expected oldest sequence"
        );

        System.out.println(
                "Oldest retained sequence: "
                        + expectedOldestSequence
        );

        System.out.println(
                "Newest retained sequence: "
                        + (TOTAL_TICKS - 1)
        );

        System.out.println(
                "[PASS] Circular-buffer wraparound verified."
        );
    }


    // ==================================================
    // TEST 5: FIRST AND LAST RECORDS
    // ==================================================

    private static void validateFirstAndLastRecords(
            OffHeapTickStorage storage) {

        System.out.println("\n--- TEST 5: FIRST AND LAST RECORDS ---");

        long oldestSequence =
                storage.getTotalTicksWritten()
                        - storage.getTickCount();

        MarketTick expectedFirst =
                DummyTickGenerator.createTick(oldestSequence);

        MarketTick actualFirst =
                storage.readTick(0);

        assertTickEquals(
                expectedFirst,
                actualFirst,
                "Oldest retained tick"
        );


        long lastIndex = storage.getTickCount() - 1;

        MarketTick expectedLast =
                DummyTickGenerator.createTick(
                        TOTAL_TICKS - 1
                );

        MarketTick actualLast =
                storage.readTick(lastIndex);

        assertTickEquals(
                expectedLast,
                actualLast,
                "Newest retained tick"
        );
    }


    // ==================================================
    // TEST 6: ALL RETAINED RECORDS
    // ==================================================

    private static void validateAllRecords(
            OffHeapTickStorage storage) {

        System.out.println("\n--- TEST 6: DATA CONSISTENCY ---");

        long oldestSequence =
                storage.getTotalTicksWritten()
                        - storage.getTickCount();

        long previousTimestamp = Long.MIN_VALUE;

        for (long index = 0;
             index < storage.getTickCount();
             index++) {

            long expectedSequence = oldestSequence + index;

            MarketTick expected =
                    DummyTickGenerator.createTick(
                            expectedSequence
                    );

            MarketTick actual = storage.readTick(index);

            if (!expected.equals(actual)) {

                throw new AssertionError(
                        "Data mismatch at logical index " + index
                                + ". Expected: " + expected
                                + ". Actual: " + actual
                );
            }

            if (actual.timestamp() <= previousTimestamp) {

                throw new AssertionError(
                        "Chronological order violation at index "
                                + index
                );
            }

            previousTimestamp = actual.timestamp();
        }

        System.out.println(
                "[PASS] All " + storage.getTickCount()
                        + " retained records verified."
        );

        System.out.println(
                "[PASS] Chronological order preserved."
        );
    }


    // ==================================================
    // TEST 7: INVALID INDEXES
    // ==================================================

    private static void validateInvalidIndexes(
            OffHeapTickStorage storage) {

        System.out.println("\n--- TEST 7: INVALID INDEXES ---");

        expectThrows(
                IndexOutOfBoundsException.class,
                () -> storage.readTick(-1),
                "Negative tick index"
        );

        expectThrows(
                IndexOutOfBoundsException.class,
                () -> storage.readTick(storage.getTickCount()),
                "Index equal to retained count"
        );

        expectThrows(
                IndexOutOfBoundsException.class,
                () -> storage.readTick(Long.MAX_VALUE),
                "Extremely large index"
        );
    }


    // ==================================================
    // TEST 8: PHYSICAL MEMORY BOUNDARIES
    // ==================================================

    private static void validateRecordBoundaries() {

        System.out.println("\n--- TEST 8: MEMORY BOUNDARIES ---");

        /*
         * Allocate 39 bytes instead of 40.
         *
         * Ask quantity starts at byte 32 and requires
         * bytes 32 through 39.
         *
         * A 39-byte segment only contains bytes 0 through 38.
         */

        try (Arena testArena = Arena.ofConfined()) {

            MemorySegment shortRecord = testArena.allocate(
                    TickMemoryLayout.SIZE - 1,
                    TickMemoryLayout.LAYOUT.byteAlignment()
            );

            expectThrows(
                    IndexOutOfBoundsException.class,
                    () -> TickMemoryLayout.ASK_QTY_HANDLE.get(
                            shortRecord,
                            0L
                    ),
                    "Rejecting out-of-bound read"
            );

            expectThrows(
                    IndexOutOfBoundsException.class,
                    () -> TickMemoryLayout.ASK_QTY_HANDLE.set(
                            shortRecord,
                            0L,
                            100L
                    ),
                    "Rejecting out-of-bound write"
            );
        }
    }


    // ==================================================
    // TEST 9: VALIDATION AFTER MEMORY RELEASE
    // ==================================================

    // Executed in main() after storage.close().


    // ==================================================
    // GENERIC ASSERTION METHODS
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
                            + " but received "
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
