import Exception.BufferFullException;
import Exception.InvalidMarketDataException;
import Exception.MemoryAllocationException;

import java.util.Locale;

public class PricingEngine {

    public static void main(String[] args) {

        try (TickStorage storage = new OffHeapTickStorage()) {

            storage.allocateMemory();
            System.out.println("\n========== TICK MEMORY LAYOUT ==========");

            System.out.println(
                    "Record size: " + TickMemoryLayout.SIZE + " bytes"
            );

            System.out.println(
                    "Record alignment: "
                            + TickMemoryLayout.LAYOUT.byteAlignment()
            );

            System.out.println(
                    "Timestamp offset: " + TickMemoryLayout.TIMESTAMP_OFFSET
            );

            System.out.println(
                    "Bid offset: " + TickMemoryLayout.BID_OFFSET
            );

            System.out.println(
                    "Ask offset: " + TickMemoryLayout.ASK_OFFSET
            );

            System.out.println(
                    "Bid Quantity offset: " + TickMemoryLayout.BID_QTY_OFFSET
            );

            System.out.println(
                    "Ask Quantity offset: " + TickMemoryLayout.ASK_QTY_OFFSET
            );

            System.out.println("========================================");

            storage.insertTick(
                    1733900000000L, 2450.50, 2451.00, 1000, 1200);

            storage.insertTick(
                    1733900001000L, 2451.00, 2451.50, 1500, 900);

            storage.insertTick(
                    1733900002000L, 2451.25, 2451.75, 1200, 1100);

            storage.insertTick(
                    1733900003000L, 2452.00, 2452.50, 1800, 1400);

            storage.insertTick(
                    1733900004000L, 2451.75, 2452.25, 900, 1000);

            storage.insertTick(
                    1733900005000L, 2452.50, 2453.00, 2000, 1700);

            storage.insertTick(
                    1733900006000L, 2453.00, 2453.50, 1600, 1500);

            storage.insertTick(
                    1733900007000L, 2452.75, 2453.25, 1300, 1250);

            storage.insertTick(
                    1733900008000L, 2453.50, 2454.00, 2200, 1900);

            storage.insertTick(
                    1733900009000L, 2454.00, 2454.50, 2500, 2100);


            System.out.println(
                    "\nTotal ticks inserted: "
                            + storage.getTickCount());
            // Step 4: Read directly from MemorySegment
            // and display all stored ticks.
            displayTicks(storage);



        } catch (BufferFullException e) {

            System.err.println(
                    "Storage capacity exceeded: " + e.getMessage());

        } catch (InvalidMarketDataException e) {

            System.err.println(
                    "Invalid market data: " + e.getMessage());

        } catch (MemoryAllocationException e) {

            System.err.println(
                    "Memory allocation failed: " + e.getMessage());

        } catch (OutOfMemoryError e) {

            System.err.println(
                    "Critical memory failure: " + e.getMessage());

        } catch (Exception e) {

            System.err.println(
                    "Unexpected engine error: " + e.getMessage());

            e.printStackTrace();
        }
    }
    private static void displayTicks(TickStorage storage) {

        System.out.println(
                "\n=============== OFF-HEAP TICK DATA ==============="
        );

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


        // Retrieve every tick from off-heap memory.
        for (long index = 0;
             index < storage.getTickCount();
             index++) {

            MarketTick tick = storage.readTick(index);


            // Display the returned MarketTick object.
            System.out.printf(
                    Locale.US,
                    "%-5d %-16d %-12.2f %-12.2f %-12d %-12d%n",
                    index,
                    tick.timestamp(),
                    tick.bid(),
                    tick.ask(),
                    tick.bidQty(),
                    tick.askQty()
            );
        }

        System.out.println(
                "---------------------------------------------------------------"
        );

        System.out.println(
                "Total ticks displayed: " + storage.getTickCount()
        );
    }
}