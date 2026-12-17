package Tick;

public interface TickStorage extends AutoCloseable {
    void allocateMemory();
    void insertTick(
            long timestamp,
            double bid,
            double ask,
            long bidQty,
            long askQty
    );
    MarketTick readTick(long timestamp);
    long getTickCount();
    long getTotalTicksWritten();
    long getCapacity();
//    void displayAllTicks();
    @Override
    void close();
}