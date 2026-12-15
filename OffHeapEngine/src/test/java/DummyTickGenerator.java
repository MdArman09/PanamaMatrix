
/**
 * Generates deterministic dummy market tick data.
 *
 * Used exclusively for testing high-volume off-heap storage.
 * Does not connect to any live market data source.
 */
public final class DummyTickGenerator {

    private static final long BASE_TIMESTAMP = 1733900000000L;

    private DummyTickGenerator() {
        // Prevent object creation.
    }


    /**
     * Generates and inserts the requested number of ticks.
     *
     * @param storage       tick storage implementation
     * @param numberOfTicks number of ticks to generate
     */
    public static void insertTicks(
            TickStorage storage,
            long numberOfTicks) {

        if (storage == null) {
            throw new IllegalArgumentException(
                    "Tick storage cannot be null."
            );
        }

        if (numberOfTicks < 0) {
            throw new IllegalArgumentException(
                    "Number of ticks cannot be negative."
            );
        }

        for (long sequence = 0;
             sequence < numberOfTicks;
             sequence++) {

            MarketTick tick = createTick(sequence);

            storage.insertTick(
                    tick.timestamp(),
                    tick.bid(),
                    tick.ask(),
                    tick.bidQty(),
                    tick.askQty()
            );
        }
    }


    /**
     * Generates an expected tick for a given sequence.
     *
     * This method allows validation without maintaining
     * a separate collection of all generated input ticks.
     */
    public static MarketTick createTick(long sequence) {

        if (sequence < 0) {
            throw new IllegalArgumentException(
                    "Sequence cannot be negative."
            );
        }

        long timestamp = Math.addExact(
                BASE_TIMESTAMP,
                Math.multiplyExact(sequence, 1000L)
        );

        double bid = 2450.00 + (sequence % 10_000) * 0.01;

        double spread = 0.05 + (sequence % 5) * 0.01;

        double ask = bid + spread;

        long bidQty = 100 + (sequence % 4901);

        long askQty = 150 + (sequence % 4801);

        return new MarketTick(
                timestamp,
                bid,
                ask,
                bidQty,
                askQty
        );
    }
}
