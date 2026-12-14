package com.transitera.trera.core;

import java.util.function.IntSupplier;
import java.util.function.LongConsumer;
import java.util.function.LongSupplier;

/** One machine's input ledger. All faces share the same tick allowance. */
public final class FeInput {
    private final LongSupplier balance;
    private final LongConsumer write;
    private final LongSupplier capacity;
    private final IntSupplier rate;
    private long tick = Long.MIN_VALUE;
    private long received;

    /** The owner supplies its balance and current upgrade limits. */
    public FeInput(LongSupplier balance, LongConsumer write, LongSupplier capacity, IntSupplier rate) {
        this.balance = balance;
        this.write = write;
        this.capacity = capacity;
        this.rate = rate;
    }

    /** Committed or transactional balance. */
    public long stored() {
        return balance.getAsLong();
    }

    /** Preserve existing surplus after a storage upgrade is removed. */
    public long capacity() {
        return Math.max(stored(), capacity.getAsLong());
    }

    /** Returns the amount that fits now. Simulation leaves the tick and balance untouched. */
    public int receive(long now, int offered, boolean simulate) {
        if (offered <= 0) {
            return 0;
        }
        long spent = tick == now ? received : 0;
        int accepted = (int) Math.max(0, Math.min(offered,
                Math.min(rate.getAsInt() - spent, capacity() - stored())));
        if (!simulate && accepted > 0) {
            tick = now;
            received = spent + accepted;
            write.accept(stored() + accepted);
        }
        return accepted;
    }

    /** Complete rollback state. */
    public record State(long balance, long tick, long received) {}

    /** Creates a snapshot for a transaction journal owned by the machine. */
    public State snapshot() {
        return new State(stored(), tick, received);
    }

    /** Reverts the whole transaction, including the per-tick budget. */
    public void restore(State state) {
        write.accept(state.balance());
        tick = state.tick();
        received = state.received();
    }
}
