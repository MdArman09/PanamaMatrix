package storage;




public record StoredMarketData(
        long timestamp,
        float bid,
        float ask,
        long bidQty,
        long askQty
) {
}
