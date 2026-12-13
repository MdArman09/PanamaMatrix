
import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.ValueLayout;
import Exception.BufferFullException;
import Exception.InvalidMarketDataException;
import java.util.Locale;
public class OffHeapTickStorage
        extends OffHeapMemoryAllocation
        implements TickStorage {


    private static final long MAX_TICKS = 1_000_000;

    private Arena arena;
    private MemorySegment memorySegment;
    private long tickCount = 0;

    @Override
    public void insertTick(
            long timestamp,
            double bid,
            double ask,
            long bidQty,
            long askQty) {

        // Validate market data before writing.
        validateMarketData(
                bid, ask, bidQty, askQty);
        if(tickCount>=MAX_TICKS) {
            throw new BufferFullException("Maximum tick capacity reached");
        }

        MemorySegment memory =getMemorySegment();

        long offset;

        try {
            offset = Math.multiplyExact(
                    tickCount, TickMemoryLayout.SIZE);
        } catch (ArithmeticException e) {
            throw new BufferFullException(
                    "Tick memory offset overflow.");
        }

        if (offset > memory.byteSize() - TickMemoryLayout.SIZE) {
            throw new BufferFullException(
                    "Off-heap tick buffer is full.");
        }
        //Write values using layout-derived VarHandles.
        try {
            TickMemoryLayout.TIMESTAMP_HANDLE.set(
                    memory, offset, timestamp
            );

            TickMemoryLayout.BID_HANDLE.set(
                    memory, offset, bid
            );

            TickMemoryLayout.ASK_HANDLE.set(
                    memory, offset, ask
            );

            TickMemoryLayout.BID_QTY_HANDLE.set(
                    memory, offset, bidQty
            );

            TickMemoryLayout.ASK_QTY_HANDLE.set(
                    memory, offset, askQty
            );

            // Increment only after the complete record is written.
            tickCount++;

        } catch (RuntimeException e) {

            throw new IllegalStateException(
                    "Failed to insert market tick at index "
                            + tickCount,
                    e);
        }
    }

    private void validateMarketData(
            double bid,
            double ask,
            long bidQty,
            long askQty) {

        if (!Double.isFinite(bid) ||
                !Double.isFinite(ask)) {

            throw new InvalidMarketDataException(
                    "Bid and ask prices must be finite.");
        }

        if (bid <= 0 || ask <= 0 || ask < bid) {
            throw new InvalidMarketDataException(
                    "Invalid bid/ask prices.");
        }

        if (bidQty < 0 || askQty < 0) {
            throw new InvalidMarketDataException(
                    "Market quantities cannot be negative.");
        }
    }

    @Override
    public void readTick(long index) {

        if (index < 0 || index >= tickCount) {
            throw new IndexOutOfBoundsException(
                    "Invalid tick index: " + index);
        }

        MemorySegment memory = getMemorySegment();

        long offset = Math.multiplyExact(
                index, TickMemoryLayout.SIZE);

        try {
            // Read values using the same layout-derived VarHandles.
            long timestamp = (long)
                    TickMemoryLayout.TIMESTAMP_HANDLE.get(
                            memory, offset
                    );

            double bid = (double)
                    TickMemoryLayout.BID_HANDLE.get(
                            memory, offset
                    );

            double ask = (double)
                    TickMemoryLayout.ASK_HANDLE.get(
                            memory, offset
                    );

            long bidQty = (long)
                    TickMemoryLayout.BID_QTY_HANDLE.get(
                            memory, offset
                    );

            long askQty = (long)
                    TickMemoryLayout.ASK_QTY_HANDLE.get(
                            memory, offset
                    );

            System.out.println("\nTick: " + index);
            System.out.println("Timestamp: " + timestamp);
            System.out.println("Bid: " + bid);
            System.out.println("Ask: " + ask);
            System.out.println("Bid Quantity: " + bidQty);
            System.out.println("Ask Quantity: " + askQty);


        } catch (RuntimeException e) {
            throw new IllegalStateException(
                    "Failed to read market tick: " + index, e);
        }
    }

    @Override
    public void displayAllTicks() {

        MemorySegment memory = getMemorySegment();

        System.out.println();
        System.out.println("=============== OFF-HEAP TICK DATA ===============");

        System.out.printf(
                Locale.US,
                "%-5s %-16s %-12s %-12s %-12s %-12s%n",
                "Index",
                "Timestamp",
                "Bid",
                "Ask",
                "Bid Qty",
                "Ask Qty"
        );

        System.out.println(
                "---------------------------------------------------------------"
        );

        for (long index = 0; index < tickCount; index++) {

            long offset = Math.multiplyExact(index, TickMemoryLayout.SIZE);

            try {
                long timestamp = (long)
                        TickMemoryLayout.TIMESTAMP_HANDLE.get(
                                memory, offset
                        );

                double bid = (double)
                        TickMemoryLayout.BID_HANDLE.get(
                                memory, offset
                        );

                double ask = (double)
                        TickMemoryLayout.ASK_HANDLE.get(
                                memory, offset
                        );

                long bidQty = (long)
                        TickMemoryLayout.BID_QTY_HANDLE.get(
                                memory, offset
                        );

                long askQty = (long)
                        TickMemoryLayout.ASK_QTY_HANDLE.get(
                                memory, offset
                        );

                System.out.printf(
                        Locale.US,
                        "%-5d %-16d %-12.2f %-12.2f %-12d %-12d%n",
                        index,
                        timestamp,
                        bid,
                        ask,
                        bidQty,
                        askQty
                );

            } catch (RuntimeException e) {
                throw new IllegalStateException(
                        "Failed to display tick at index " + index,
                        e
                );
            }
        }

        System.out.println(
                "---------------------------------------------------------------"
        );

        System.out.println("Total ticks displayed: " + tickCount);
    }

    @Override
    public long getTickCount() {
        return tickCount;
    }


}
