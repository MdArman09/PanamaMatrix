import Exception.MemoryAllocationException;
import Exception.MemoryNotAllocatedException;
import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.util.Locale;

public class OffHeapMemoryAllocation implements AutoCloseable {

    protected static final long OFF_HEAP_MEMORY_BYTES =
            256L * 1024L * 1024L;

    protected static final long CACHE_LINE_ALIGNMENT = 64L;

    protected Arena arena;
    protected MemorySegment offHeapBlock;
    private long allocatedMemoryBytes=0;

    private boolean closed = false;

    public void allocateMemory() {

        if (closed) {
            throw new MemoryNotAllocatedException(
                    "Memory has been closed and cannot be allocated again."
            );
        }

        if (arena != null) {
            throw new IllegalStateException(
                    "Memory has already been allocated."
            );
        }
        MemorySizeSelector.AllocationDecision decision;
        try{
            decision=MemorySizeSelector.selectForCurrentSystem();

        }catch(IllegalStateException|IllegalArgumentException e){
            throw new MemoryAllocationException("Unable to determine a safe off allocation size",e);

        }
        //Obtain the selected allocation size.
        long requestedBytes = decision.selectedBytes();

        Arena newArena = Arena.ofConfined();

        try {
            MemorySegment newBlock = newArena.allocate(
                    requestedBytes,
                    CACHE_LINE_ALIGNMENT
            );
            //the actual allocated size verification.
            if (newBlock.byteSize() != requestedBytes) {

                throw new IllegalStateException(
                        "Allocated memory size does not match "
                                + "the requested size."
                );
            }

            this.arena = newArena;
            this.offHeapBlock = newBlock;
            this.allocatedMemoryBytes = newBlock.byteSize();

            //Display allocation information.
                    System.out.println("\n========== MEMORY ALLOCATION ==========");

            System.out.printf(
                    Locale.ROOT,
                    "Detected total RAM: %.2f GB%n",
                    decision.totalMemoryBytes()
                            / (1024.0 * 1024.0 * 1024.0)
            );

            System.out.printf(
                    Locale.ROOT,
                    "Detected free RAM: %.2f GB%n",
                    decision.freeMemoryBytes()
                            / (1024.0 * 1024.0 * 1024.0)
            );

            System.out.println(
                    "Total RAM allocation limit: "
                            + decision.totalMemoryLimitBytes()
                            / (1024L * 1024L)
                            + " MB"
            );

            System.out.println(
                    "Free RAM allocation budget: "
                            + decision.freeMemoryBudgetBytes()
                            / (1024L * 1024L)
                            + " MB"
            );

            System.out.println(
                    "Selected allocation: "
                            + decision.selectedMegabytes()
                            + " MB"
            );

            System.out.println(
                    "Actual allocated size: "
                            + newBlock.byteSize()
                            / (1024L * 1024L)
                            + " MB"
            );

            System.out.println(
                    "Memory alignment: "
                            + CACHE_LINE_ALIGNMENT
                            + " bytes"
            );

            System.out.println(
                    "Off-heap memory allocated successfully."
            );

            System.out.println("========================================");


        } catch (OutOfMemoryError e) {

            // Release the temporary Arena if allocation fails.
            closeAfterFailure(newArena, e);

            // Preserve the original JVM memory error.
            throw e;

        } catch (IllegalArgumentException | IllegalStateException e) {

            // Release the temporary Arena.
            closeAfterFailure(newArena, e);

            throw new MemoryAllocationException(
                    "Failed to allocate "
                            + requestedBytes
                            + " bytes of native memory.",
                    e
            );
        }
    }


    // ==================================================
    // 2. CLEAN UP AFTER ALLOCATION FAILURE
    // ==================================================

    private void closeAfterFailure(
            Arena failedArena,
            Throwable originalError) {

        try {

            failedArena.close();

        } catch (RuntimeException closeError) {

            originalError.addSuppressed(closeError);
        }
    }


    // ==================================================
    // 3. GET ALLOCATED MEMORY SEGMENT
    // ==================================================

    protected MemorySegment getMemorySegment() {

        if (closed || arena == null || offHeapBlock == null) {

            throw new MemoryNotAllocatedException(
                    "Off-heap memory is not available."
            );
        }

        if (!arena.scope().isAlive()) {

            throw new MemoryNotAllocatedException(
                    "Off-heap memory has already been released."
            );
        }

        return offHeapBlock;
    }


    // ==================================================
    // 4. GET ACTUAL ALLOCATED MEMORY SIZE
    // ==================================================

    public long getAllocatedMemoryBytes() {

        return getMemorySegment().byteSize();
    }


    // ==================================================
    // 5. RELEASE OFF-HEAP MEMORY
    // ==================================================

    @Override
    public void close() {

        if (closed) {
            return;
        }

        if (arena != null) {

            // If closing fails, retain the references so that
            // cleanup can be attempted again.
            arena.close();

            arena = null;
            offHeapBlock = null;
            allocatedMemoryBytes = 0;
        }

        closed = true;

        System.out.println("Off-heap memory released.");
    }
}