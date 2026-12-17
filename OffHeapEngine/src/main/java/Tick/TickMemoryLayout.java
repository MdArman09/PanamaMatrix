package Tick;

import java.lang.foreign.MemoryLayout;
import java.lang.foreign.StructLayout;
import java.lang.foreign.ValueLayout;
import java.lang.invoke.VarHandle;


public final class TickMemoryLayout {
    /*
     * structure of one market tick.
     *
     * Each field is 8 bytes:
     *
     * timestamp -> long   (8 bytes)
     * bid       -> double (8 bytes)
     * ask       -> double (8 bytes)
     * bidQty    -> long   (8 bytes)
     * askQty    -> long   (8 bytes)
     *
     * Total = 40 bytes
     */
    public static final StructLayout LAYOUT=MemoryLayout.structLayout(
            ValueLayout.JAVA_LONG.withName("timestamp"),
            ValueLayout.JAVA_DOUBLE.withName("bid"),
            ValueLayout.JAVA_DOUBLE.withName("ask"),
            ValueLayout.JAVA_LONG.withName("bidQty"),
            ValueLayout.JAVA_LONG.withName("askQty")
    );
    public static long SIZE=LAYOUT.byteSize(); // Size of one complete tick record.

    /*
     * Obtain field offsets from the layout.
     * No manually maintained offsets are required.
     */

    public static final long TIMESTAMP_OFFSET =
            LAYOUT.byteOffset(
                    MemoryLayout.PathElement.groupElement("timestamp")
            );

    public static final long BID_OFFSET =
            LAYOUT.byteOffset(
                    MemoryLayout.PathElement.groupElement("bid")
            );

    public static final long ASK_OFFSET =
            LAYOUT.byteOffset(
                    MemoryLayout.PathElement.groupElement("ask")
            );

    public static final long BID_QTY_OFFSET =
            LAYOUT.byteOffset(
                    MemoryLayout.PathElement.groupElement("bidQty")
            );

    public static final long ASK_QTY_OFFSET =
            LAYOUT.byteOffset(
                    MemoryLayout.PathElement.groupElement("askQty")
            );
    /*
     * typed VarHandles for accessing each field.
     *
     * Each handle accepts:
     * 1. MemorySegment
     * 2. Starting offset of the tick record
     */
    public static final VarHandle TIMESTAMP_HANDLE=LAYOUT.varHandle(MemoryLayout.PathElement.groupElement("timestamp"));
    public static final VarHandle BID_HANDLE=LAYOUT.varHandle(MemoryLayout.PathElement.groupElement("bid"));
    public static final VarHandle ASK_HANDLE=LAYOUT.varHandle(MemoryLayout.PathElement.groupElement("ask"));
    public static final VarHandle BID_QTY_HANDLE=LAYOUT.varHandle(MemoryLayout.PathElement.groupElement("bidQty"));
    public static final VarHandle ASK_QTY_HANDLE =LAYOUT.varHandle(MemoryLayout.PathElement.groupElement("askQty"));

    static {

        if (SIZE != 40) {
            throw new ExceptionInInitializerError(
                    "Invalid tick layout size: " + SIZE
            );
        }

        if (TIMESTAMP_OFFSET != 0 ||
                BID_OFFSET != 8 ||
                ASK_OFFSET != 16 ||
                BID_QTY_OFFSET != 24 ||
                ASK_QTY_OFFSET != 32) {

            throw new ExceptionInInitializerError(
                    "Invalid tick field offsets."
            );
        }
    }

    // Prevent object creation.
    private TickMemoryLayout() {
    }
}
