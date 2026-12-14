
import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.ValueLayout;
import Exception.BufferFullException;
import Exception.InvalidMarketDataException;
import java.util.Locale;


public class OffHeapTickStorage
        extends OffHeapMemoryAllocation
        implements TickStorage {

    // Maximum number of records allowed by this implementation.
    private static final long MAX_TICKS = 1_000_000L;

    // Tracks successfully inserted records.
    private long tickCount = 0;


    // ==================================================
    // 1. INSERT MARKET TICK
    // ==================================================

    @Override
    public void insertTick(
            long timestamp,
            double bid,
            double ask,
            long bidQty,
            long askQty) {

        // Validate input before writing anything.
        validateMarketData(bid, ask, bidQty, askQty);

        // Check configured record capacity.
        if (tickCount >= MAX_TICKS) {
            throw new BufferFullException(
                    "Maximum tick capacity reached."
            );
        }

        // Obtain a bounded slice for the next record.
        MemorySegment tickRecord = getNextWritableRecord();

        try {

            // Write fields using layout-derived VarHandles.
            // Each VarHandle knows its field's internal offset.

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

            // Increment only after all fields are written.
            tickCount++;

        } catch (RuntimeException e) {

            throw new IllegalStateException(
                    "Failed to insert market tick at index "
                            + tickCount,
                    e
            );
        }
    }


    // ==================================================
    // 2. GET NEXT WRITABLE RECORD
    // ==================================================

    private MemorySegment getNextWritableRecord() {

        // Obtain the complete allocated memory.
        MemorySegment memory = getMemorySegment();

        long recordSize = TickMemoryLayout.SIZE;

        long offset;

        try {

            // Calculate the starting position of the next record.
            offset = Math.multiplyExact(
                    tickCount,
                    recordSize
            );

        } catch (ArithmeticException e) {

            throw new BufferFullException(
                    "Tick memory offset overflow."
            );
        }

        // Ensure that the complete record fits in memory.
        if (memory.byteSize() < recordSize ||
                offset > memory.byteSize() - recordSize) {

            throw new BufferFullException(
                    "Off-heap tick buffer is full."
            );
        }

        // Return a bounded view of exactly 40 bytes.
        return memory.asSlice(offset, recordSize);
    }


    // ==================================================
    // 3. GET READABLE RECORD
    // ==================================================

    private MemorySegment getReadableRecord(long index) {

        // Validate the requested record index.
        if (index < 0 || index >= tickCount) {

            throw new IndexOutOfBoundsException(
                    "Invalid tick index: " + index
            );
        }

        // Obtain the allocated memory.
        MemorySegment memory = getMemorySegment();

        long recordSize = TickMemoryLayout.SIZE;

        long offset;

        try {

            offset = Math.multiplyExact(
                    index,
                    recordSize
            );

        } catch (ArithmeticException e) {

            throw new IndexOutOfBoundsException(
                    "Tick memory offset overflow."
            );
        }

        // Verify that the complete record lies inside memory.
        if (memory.byteSize() < recordSize ||
                offset > memory.byteSize() - recordSize) {

            throw new IndexOutOfBoundsException(
                    "Tick record exceeds memory boundaries."
            );
        }

        // Return a bounded 40-byte view.
        return memory.asSlice(offset, recordSize);
    }


    // ==================================================
    // 4. READ MARKET TICK
    // ==================================================

    @Override
    public MarketTick readTick(long index) {

        // Obtain only the requested 40-byte record.
        MemorySegment tickRecord = getReadableRecord(index);

        try {

            // Read timestamp.
            long timestamp = (long)
                    TickMemoryLayout.TIMESTAMP_HANDLE.get(
                            tickRecord, 0L
                    );

            // Read bid price.
            double bid = (double)
                    TickMemoryLayout.BID_HANDLE.get(
                            tickRecord, 0L
                    );

            // Read ask price.
            double ask = (double)
                    TickMemoryLayout.ASK_HANDLE.get(
                            tickRecord, 0L
                    );

            // Read bid quantity.
            long bidQty = (long)
                    TickMemoryLayout.BID_QTY_HANDLE.get(
                            tickRecord, 0L
                    );

            // Read ask quantity.
            long askQty = (long)
                    TickMemoryLayout.ASK_QTY_HANDLE.get(
                            tickRecord, 0L
                    );

            // Return retrieved data as a Java record.
            return new MarketTick(
                    timestamp,
                    bid,
                    ask,
                    bidQty,
                    askQty
            );

        } catch (RuntimeException e) {

            throw new IllegalStateException(
                    "Failed to read market tick: " + index,
                    e
            );
        }
    }


    // ==================================================
    // 5. MARKET DATA VALIDATION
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
    // 6. GET TICK COUNT
    // ==================================================

    @Override
    public long getTickCount() {

        return tickCount;
    }

}
