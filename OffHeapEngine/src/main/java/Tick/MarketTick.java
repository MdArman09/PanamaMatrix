package Tick;

public record MarketTick(

        long timestamp,

        double bid,

        double ask,

        long bidQty,

        long askQty

) {
}