package storage.numeric;

import java.util.Optional;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.ValueLayout;

import java.util.Optional;
import Exception.InvalidMarketDataException;
import Exception.MemoryNotAllocatedException;

public class OffHeapFloatStorage {
    /*
     * One logical observation uses:
     *
     * Timestamp    = 8 bytes
     * Bid          = 4 bytes
     * Ask          = 4 bytes
     * Bid quantity = 8 bytes
     * Ask quantity = 8 bytes
     *
     * Total = 32 bytes.
     */

    private static final long BYTES_PER_TICK=32l;

    private final MemorySegment backingMemory;

    // Five bounded views of one native allocation.
    private final MemorySegment timestamps;
    private final MemorySegment bids;
    private final MemorySegment asks;
    private final MemorySegment bidQuantities;
    private final MemorySegment askQuantities;

    // Physical capacity of the complete allocation.
    private final long physicalCapacity;

    // Active retention capacity of the circular buffer.
    private final long capacity;

    // Current valid observations.
    private long storedCount = 0;

    // Total observations written since initialization.
    private long totalWritten = 0;


    // ==================================================
    // 1. CONSTRUCTORS
    // ==================================================

    /**
     * Use the complete available MemorySegment capacity.
     */
    public OffHeapFloatStorage(MemorySegment memory) {

        this(memory, 0);
    }


    /**
     * @param memory allocated MemorySegment
     * @param retentionCapacity optional logical capacity;
     *                          zero means use physical capacity
     */
    public OffHeapFloatStorage(
            MemorySegment memory,
            long retentionCapacity) {

        if (memory == null) {
            throw new IllegalArgumentException(
                    "MemorySegment cannot be null."
            );
        }

        if (!memory.scope().isAlive()) {
            throw new MemoryNotAllocatedException(
                    "Cannot initialize storage using released memory."
            );
        }

        if (retentionCapacity < 0) {
            throw new IllegalArgumentException(
                    "Retention capacity cannot be negative."
            );
        }

        this.backingMemory = memory;

        // Calculate how many complete 32-byte observations fit.
        this.physicalCapacity =
                memory.byteSize() / BYTES_PER_TICK;

        if (physicalCapacity == 0) {
            throw new IllegalArgumentException(
                    "Memory cannot hold one complete observation."
            );
        }

        if (retentionCapacity == 0) {

            this.capacity = physicalCapacity;

        } else {

            if (retentionCapacity > physicalCapacity) {
                throw new IllegalArgumentException(
                        "Requested retention capacity exceeds "
                                + "physical memory capacity."
                );
            }

            this.capacity = retentionCapacity;
        }


        // ==================================================
        // CALCULATE FIVE REGION SIZES AND OFFSETS
        // ==================================================

        long timestampBytes =
                Math.multiplyExact(capacity, Long.BYTES);

        long floatRegionBytes =
                Math.multiplyExact(capacity, Float.BYTES);

        long quantityBytes =
                Math.multiplyExact(capacity, Long.BYTES);


        long timestampOffset = 0L;

        long bidOffset = timestampBytes;

        long askOffset =
                Math.addExact(bidOffset, floatRegionBytes);

        long bidQtyOffset =
                Math.addExact(askOffset, floatRegionBytes);

        long askQtyOffset =
                Math.addExact(bidQtyOffset, quantityBytes);

        long requiredBytes =
                Math.addExact(askQtyOffset, quantityBytes);


        if (requiredBytes > memory.byteSize()) {
            throw new IllegalStateException(
                    "Storage regions exceed allocated memory."
            );
        }


        // ==================================================
        // CREATE SLICES OF THE SAME MEMORYSEGMENT
        // ==================================================

        this.timestamps = memory.asSlice(
                timestampOffset,
                timestampBytes
        );

        this.bids = memory.asSlice(
                bidOffset,
                floatRegionBytes
        );

        this.asks = memory.asSlice(
                askOffset,
                floatRegionBytes
        );

        this.bidQuantities = memory.asSlice(
                bidQtyOffset,
                quantityBytes
        );

        this.askQuantities = memory.asSlice(
                askQtyOffset,
                quantityBytes
        );


        System.out.println("\n========== FLOAT STORAGE CONFIGURATION ==========");

        System.out.println(
                "Allocated native memory: "
                        + memory.byteSize()
                        + " bytes"
        );

        System.out.println(
                "Physical observation capacity: "
                        + physicalCapacity
        );

        System.out.println(
                "Active retention capacity: " + capacity
        );

        System.out.println(
                "Bytes used by active storage regions: "
                        + requiredBytes
        );

        System.out.println(
                "Bytes per logical observation: "
                        + BYTES_PER_TICK
        );

        System.out.println(
                "Storage format: Structure of Arrays (SoA)"
        );

        System.out.println("==================================================");
    }


    // ==================================================
    // 2. INSERT MARKET DATA
    // ==================================================

    public void insert(
            long timestamp,
            float bid,
            float ask,
            long bidQty,
            long askQty) {

        ensureMemoryAlive();

        validateMarketData(
                bid,
                ask,
                bidQty,
                askQty
        );

        if (totalWritten == Long.MAX_VALUE) {
            throw new IllegalStateException(
                    "Sequence counter has reached its maximum."
            );
        }

        // Calculate the physical slot to reuse.
        long slot = totalWritten % capacity;

        try {

            // Write timestamp.
            timestamps.setAtIndex(
                    ValueLayout.JAVA_LONG,
                    slot,
                    timestamp
            );

            // Write bid price.
            bids.setAtIndex(
                    ValueLayout.JAVA_FLOAT,
                    slot,
                    bid
            );

            // Write ask price.
            asks.setAtIndex(
                    ValueLayout.JAVA_FLOAT,
                    slot,
                    ask
            );

            // Write bid quantity.
            bidQuantities.setAtIndex(
                    ValueLayout.JAVA_LONG,
                    slot,
                    bidQty
            );

            // Write ask quantity.
            askQuantities.setAtIndex(
                    ValueLayout.JAVA_LONG,
                    slot,
                    askQty
            );

            /*
             * Metadata is updated only after the fields
             * have been successfully written.
             */

            totalWritten++;

            if (storedCount < capacity) {
                storedCount++;
            }

        } catch (RuntimeException e) {

            throw new IllegalStateException(
                    "Failed to store market data in slot " + slot,
                    e
            );
        }
    }

    private StoredMarketData readPhysicalSequence(long sequence) {

        long slot = sequence % capacity;

        long timestamp = timestamps.getAtIndex(
                ValueLayout.JAVA_LONG,
                slot
        );

        float bid = bids.getAtIndex(
                ValueLayout.JAVA_FLOAT,
                slot
        );

        float ask = asks.getAtIndex(
                ValueLayout.JAVA_FLOAT,
                slot
        );

        long bidQty = bidQuantities.getAtIndex(
                ValueLayout.JAVA_LONG,
                slot
        );

        long askQty = askQuantities.getAtIndex(
                ValueLayout.JAVA_LONG,
                slot
        );

        return new StoredMarketData(
                sequence,
                timestamp,
                bid,
                ask,
                bidQty,
                askQty
        );
    }


    // ==================================================
    // 3. READ BY CHRONOLOGICAL INDEX
    // ==================================================

    /**
     * Logical index zero represents the oldest retained
     * observation, not physical memory slot zero.
     */
    public StoredMarketData read(long logicalIndex) {

        ensureMemoryAlive();

        if (logicalIndex < 0 || logicalIndex >= storedCount) {
            throw new IndexOutOfBoundsException(
                    "Invalid logical index: " + logicalIndex
            );
        }

        long sequence = Math.addExact(
                getOldestSequence(),
                logicalIndex
        );

        return readPhysicalSequence(sequence);
    }

    public Optional<StoredMarketData>readBySequence(long sequence){
        ensureMemoryAlive();
        if (sequence < 0 || sequence >= storedCount) {
            throw new IllegalArgumentException("Sequnce number cannot be negative");
        }
        long oldestSequence= getOldestSequence();
        // The requested record has already been overwritten.
        if (sequence < oldestSequence) {

            throw new IndexOutOfBoundsException(
                    "Requested sequence has been overwritten. "
                            + "Oldest available sequence: "
                            + oldestSequence
            );
        }

        // The requested record has not arrived yet.
        if (sequence >= totalWritten) {
            return Optional.empty();
        }

        // Retrieve the exact sequence from its physical slot.
        return Optional.of(
                readPhysicalSequence(sequence)
        );
    }

    public Optional<MarketDataBatch> readContiguousBatch(
            long firstSequence,
            long maximumElements) {

        ensureMemoryAlive();

        if (firstSequence < 0) {
            throw new IllegalArgumentException(
                    "Sequence cannot be negative."
            );
        }

        if (maximumElements <= 0) {
            throw new IllegalArgumentException(
                    "Batch size must be positive."
            );
        }

        long oldestSequence = getOldestSequence();

        if (firstSequence < oldestSequence) {
            throw new IndexOutOfBoundsException(
                    "Requested batch contains overwritten data. "
                            + "Oldest available sequence: "
                            + oldestSequence
            );
        }

        // No observations are available from this sequence yet.
        if (firstSequence >= totalWritten) {
            return Optional.empty();
        }

        // Determine the physical starting slot.
        long startSlot = firstSequence % capacity;

        // Available records before the physical buffer wraps.
        long elementsBeforeWrap = capacity - startSlot;

        // Available records that have actually been written.
        long availableElements = totalWritten - firstSequence;

        /*
         * Return the largest batch that:
         * 1. Does not exceed the requested batch size.
         * 2. Contains only inserted observations.
         * 3. Does not cross the physical end of the circular buffer.
         */
        long batchCount = Math.min(
                maximumElements,
                Math.min(elementsBeforeWrap, availableElements)
        );

        // Calculate byte sizes and positions.
        long timestampOffset =
                Math.multiplyExact(startSlot, Long.BYTES);

        long floatOffset =
                Math.multiplyExact(startSlot, Float.BYTES);

        long quantityOffset = timestampOffset;

        long timestampBytes =
                Math.multiplyExact(batchCount, Long.BYTES);

        long floatBytes =
                Math.multiplyExact(batchCount, Float.BYTES);

        /*
         * These are read-only bounded views.
         * No new native memory is allocated.
         * No data is copied.
         */
        MarketDataBatch batch = new MarketDataBatch(

                firstSequence,

                batchCount,

                timestamps.asSlice(
                        timestampOffset,
                        timestampBytes
                ).asReadOnly(),

                bids.asSlice(
                        floatOffset,
                        floatBytes
                ).asReadOnly(),

                asks.asSlice(
                        floatOffset,
                        floatBytes
                ).asReadOnly(),

                bidQuantities.asSlice(
                        quantityOffset,
                        timestampBytes
                ).asReadOnly(),

                askQuantities.asSlice(
                        quantityOffset,
                        timestampBytes
                ).asReadOnly()
        );

        return Optional.of(batch);
    }

    // ==================================================
    // 4. FIND DATA BY TIMESTAMP
    // ==================================================

    /**
     * Searches the currently retained observations.
     *
     * Returns the oldest retained match if timestamps
     * are duplicated.
     */
    public Optional<StoredMarketData> findByTimestamp(
            long requestedTimestamp) {

        ensureMemoryAlive();

        long oldestSequence = totalWritten - storedCount;

        for (long logicalIndex = 0;
             logicalIndex < storedCount;
             logicalIndex++) {

            long sequence = Math.addExact(
                    oldestSequence,
                    logicalIndex
            );

            long slot = sequence % capacity;

            long storedTimestamp = timestamps.getAtIndex(
                    ValueLayout.JAVA_LONG,
                    slot
            );

            if (storedTimestamp == requestedTimestamp) {

                return Optional.of(read(logicalIndex));
            }
        }

        // Timestamp was not found in retained memory.
        return Optional.empty();
    }


    // ==================================================
    // 5. VALIDATE MARKET DATA
    // ==================================================

    private void validateMarketData(
            float bid,
            float ask,
            long bidQty,
            long askQty) {

        if (!Float.isFinite(bid) ||
                !Float.isFinite(ask)) {

            throw new InvalidMarketDataException(
                    "Bid and ask must be finite float values."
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
    // 6. MEMORY LIFECYCLE VALIDATION
    // ==================================================

    private void ensureMemoryAlive() {

        if (!backingMemory.scope().isAlive()) {

            throw new MemoryNotAllocatedException(
                    "Native memory has been released."
            );
        }
    }


    // ==================================================
    // 7. CAPACITY AND STORAGE INFORMATION
    // ==================================================

    public long getCapacity() {
        ensureMemoryAlive();
        return capacity;
    }

    public long getPhysicalCapacity() {
        ensureMemoryAlive();
        return physicalCapacity;
    }

    public long getStoredCount() {
        return storedCount;
    }

    public long getTotalWritten() {
        return totalWritten;
    }

    public long getOldestSequence() {
        return totalWritten - storedCount;
    }

    public long getNewestSequence() {
        return storedCount == 0
                ? -1
                : totalWritten - 1;
    }

    public long getAllocatedBytes() {
        ensureMemoryAlive();
        return backingMemory.byteSize();
    }

    public long getActiveStorageBytes() {
        return Math.multiplyExact(
                capacity,
                BYTES_PER_TICK
        );
    }

    public long getRetainedDataBytes() {
        return Math.multiplyExact(
                storedCount,
                BYTES_PER_TICK
        );
    }


    // ==================================================
    // 8. READ-ONLY PRICE REGIONS FOR FUTURE PROCESSING
    // ==================================================

    /**
     * Provides a read-only view of the bid float array.
     * Intended for future Vector API processing.
     */
    public MemorySegment getBidPricesView() {

        ensureMemoryAlive();
        return bids.asReadOnly();
    }

    /**
     * Provides a read-only view of the ask float array.
     */
    public MemorySegment getAskPricesView() {

        ensureMemoryAlive();
        return asks.asReadOnly();
    }

}
