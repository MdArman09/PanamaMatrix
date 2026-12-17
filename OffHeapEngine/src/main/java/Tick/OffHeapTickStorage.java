package Tick;

import java.lang.foreign.MemorySegment;

import Exception.InvalidMarketDataException;
import memory.OffHeapMemoryAllocation;

public class OffHeapTickStorage
        extends OffHeapMemoryAllocation
        implements TickStorage {

    private static final long TICK_SIZE = TickMemoryLayout.SIZE;

    /*
     * Zero means use the entire available MemorySegment.
     *
     * A positive value limits the number of retained records.
     * This is useful for testing circular-buffer behaviour.
     */
    private final long maximumRetainedTicks;

    // Actual ring-buffer capacity.
    private long capacity = 0;

    // Number of records currently retained.
    private long storedTickCount = 0;

    // Total successfully inserted records since startup.
    private long totalTicksWritten = 0;


    // ==================================================
    // CONSTRUCTORS
    // ==================================================

    public OffHeapTickStorage() {
        this(0);
    }

    public OffHeapTickStorage(long maximumRetainedTicks) {

        if (maximumRetainedTicks < 0) {
            throw new IllegalArgumentException(
                    "Retention capacity cannot be negative."
            );
        }

        this.maximumRetainedTicks = maximumRetainedTicks;
    }


    // ==================================================
    // 1. ALLOCATE MEMORY AND INITIALIZE CAPACITY
    // ==================================================

    @Override
    public void allocateMemory() {

        super.allocateMemory();

        try {

            MemorySegment memory = getMemorySegment();

            // Calculate how many complete 40-byte records fit.
            long physicalCapacity = memory.byteSize() / TICK_SIZE;

            if (physicalCapacity <= 0) {
                throw new IllegalStateException(
                        "Allocated memory cannot hold a complete tick."
                );
            }

            // Use either the full physical capacity or
            // the explicitly requested retention capacity.
            if (maximumRetainedTicks == 0) {

                capacity = physicalCapacity;

            } else {

                if (maximumRetainedTicks > physicalCapacity) {
                    throw new IllegalArgumentException(
                            "Requested retention capacity exceeds "
                                    + "physical memory capacity."
                    );
                }

                capacity = maximumRetainedTicks;
            }

           //ring buffer configuration


            System.out.println(
                    "Allocated native memory: "
                            + memory.byteSize()
                            + " bytes"
            );

            System.out.println(
                    "Tick record size: " + TICK_SIZE + " bytes"
            );

            System.out.println(
                    "Physical record capacity: " + physicalCapacity
            );

            System.out.println(
                    "Active retention capacity: " + capacity
            );

            System.out.println(
                    "Total memory usable by ring buffer: "
                            + (capacity * TICK_SIZE)
                            + " bytes"
            );

            System.out.println("================================================");

        } catch (RuntimeException e) {

            // Do not retain an allocated Arena if capacity
            // initialization fails.
            try {
                super.close();
            } catch (RuntimeException closeError) {
                e.addSuppressed(closeError);
            }

            throw e;
        }
    }


    // ==================================================
    // 2. INSERT MARKET TICK
    // ==================================================

    @Override
    public void insertTick(
            long timestamp,
            double bid,
            double ask,
            long bidQty,
            long askQty) {

        validateMarketData(bid, ask, bidQty, askQty);

        if (capacity <= 0) {
            throw new IllegalStateException(
                    "Allocate memory before inserting ticks."
            );
        }

        if (totalTicksWritten == Long.MAX_VALUE) {
            throw new IllegalStateException(
                    "Tick sequence counter has reached its maximum."
            );
        }

        // Get the next slot, wrapping to the first slot
        // when the buffer becomes full.
        MemorySegment tickRecord = getNextWritableRecord();

        try {

            TickMemoryLayout.TIMESTAMP_HANDLE.set(
                    tickRecord, 0L, timestamp
            );

            TickMemoryLayout.BID_HANDLE.set(
                    tickRecord, 0L, bid
            );

            TickMemoryLayout.ASK_HANDLE.set(
                    tickRecord, 0L, ask
            );

            TickMemoryLayout.BID_QTY_HANDLE.set(
                    tickRecord, 0L, bidQty
            );

            TickMemoryLayout.ASK_QTY_HANDLE.set(
                    tickRecord, 0L, askQty
            );

            // Update metadata only after successful insertion.
            totalTicksWritten++;

            if (storedTickCount < capacity) {
                storedTickCount++;
            }

        } catch (RuntimeException e) {

            throw new IllegalStateException(
                    "Failed to insert market tick.",
                    e
            );
        }
    }



    //  GET NEXT WRITABLE MEMORY SLOT

    private MemorySegment getNextWritableRecord() {

        MemorySegment memory = getMemorySegment();

        // Calculate physical ring-buffer position.
        long slot = totalTicksWritten % capacity;

        long offset = Math.multiplyExact(slot, TICK_SIZE);

        // Return exactly one 40-byte record.
        return memory.asSlice(offset, TICK_SIZE);
    }


    // GET READABLE MEMORY SLOT


    private MemorySegment getReadableRecord(long index) {

        if (index < 0 || index >= storedTickCount) {

            throw new IndexOutOfBoundsException(
                    "Invalid tick index: " + index
                            + ". Available retained ticks: "
                            + storedTickCount
            );
        }

        MemorySegment memory = getMemorySegment();

        /*
         * Logical index zero represents the oldest retained tick.
         *
         * The physical position is calculated using its
         * original insertion sequence.
         */

        long oldestSequence =
                totalTicksWritten - storedTickCount;

        long requestedSequence = Math.addExact(
                oldestSequence,
                index
        );

        long slot = requestedSequence % capacity;

        long offset = Math.multiplyExact(slot, TICK_SIZE);

        return memory.asSlice(offset, TICK_SIZE);
    }


    // ==================================================
    // 5. READ MARKET TICK
    // ==================================================

    @Override
    public MarketTick readTick(long index) {

        MemorySegment tickRecord = getReadableRecord(index);

        try {

            long timestamp = (long)
                    TickMemoryLayout.TIMESTAMP_HANDLE.get(
                            tickRecord, 0L
                    );

            double bid = (double)
                    TickMemoryLayout.BID_HANDLE.get(
                            tickRecord, 0L
                    );

            double ask = (double)
                    TickMemoryLayout.ASK_HANDLE.get(
                            tickRecord, 0L
                    );

            long bidQty = (long)
                    TickMemoryLayout.BID_QTY_HANDLE.get(
                            tickRecord, 0L
                    );

            long askQty = (long)
                    TickMemoryLayout.ASK_QTY_HANDLE.get(
                            tickRecord, 0L
                    );

            return new MarketTick(
                    timestamp,
                    bid,
                    ask,
                    bidQty,
                    askQty
            );

        } catch (RuntimeException e) {

            throw new IllegalStateException(
                    "Failed to read market tick at index " + index,
                    e
            );
        }
    }


    // ==================================================
    // 6. MARKET DATA VALIDATION
    // ==================================================

    private void validateMarketData(
            double bid,
            double ask,
            long bidQty,
            long askQty) {

        if (!Double.isFinite(bid) ||
                !Double.isFinite(ask)) {

            throw new InvalidMarketDataException(
                    "Bid and ask prices must be finite."
            );
        }

        if (bid <= 0 || ask <= 0 || ask < bid) {

            throw new InvalidMarketDataException(
                    "Invalid bid/ask prices."
            );
        }

        if (bidQty < 0 || askQty < 0) {

            throw new InvalidMarketDataException(
                    "Market quantities cannot be negative."
            );
        }
    }


    // ==================================================
    // 7. GET CURRENTLY RETAINED TICK COUNT
    // ==================================================

    @Override
    public long getTickCount() {
        return storedTickCount;
    }


    // ==================================================
    // 8. GET TOTAL INSERTED TICK COUNT
    // ==================================================

    @Override
    public long getTotalTicksWritten() {
        return totalTicksWritten;
    }


    // ==================================================
    // 9. GET RING BUFFER CAPACITY
    // ==================================================

    @Override
    public long getCapacity() {

        if (capacity <= 0) {
            throw new IllegalStateException(
                    "Memory has not been allocated."
            );
        }

        return capacity;
    }
}
