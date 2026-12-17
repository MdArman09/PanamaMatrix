
package storage.numeric;

import java.lang.foreign.MemorySegment;
import java.lang.foreign.ValueLayout;

/**
 * Read-only contiguous batch of market observations.
 *
 * The segments are views into the original native allocation.
 * They do not own or extend the lifetime of that allocation.
 */
public record MarketDataBatch(

        long firstSequence,

        long elementCount,

        MemorySegment timestamps,

        MemorySegment bidPrices,

        MemorySegment askPrices,

        MemorySegment bidQuantities,

        MemorySegment askQuantities

) {

    public MarketDataBatch {

        if (elementCount <= 0) {
            throw new IllegalArgumentException(
                    "Batch must contain at least one observation."
            );
        }

        // Ensure consumers cannot modify data through these views.
        if (!timestamps.isReadOnly()
                || !bidPrices.isReadOnly()
                || !askPrices.isReadOnly()
                || !bidQuantities.isReadOnly()
                || !askQuantities.isReadOnly()) {

            throw new IllegalArgumentException(
                    "Batch segments must be read-only."
            );
        }
    }

    // ==================================================
    // INDIVIDUAL FIELD ACCESS
    // ==================================================

    public long timestampAt(long index) {

        checkIndex(index);

        return timestamps.getAtIndex(
                ValueLayout.JAVA_LONG,
                index
        );
    }

    public float bidAt(long index) {

        checkIndex(index);

        return bidPrices.getAtIndex(
                ValueLayout.JAVA_FLOAT,
                index
        );
    }

    public float askAt(long index) {

        checkIndex(index);

        return askPrices.getAtIndex(
                ValueLayout.JAVA_FLOAT,
                index
        );
    }

    public long bidQtyAt(long index) {

        checkIndex(index);

        return bidQuantities.getAtIndex(
                ValueLayout.JAVA_LONG,
                index
        );
    }

    public long askQtyAt(long index) {

        checkIndex(index);

        return askQuantities.getAtIndex(
                ValueLayout.JAVA_LONG,
                index
        );
    }

    private void checkIndex(long index) {

        if (index < 0 || index >= elementCount) {

            throw new IndexOutOfBoundsException(
                    "Invalid batch index: " + index
            );
        }
    }
}