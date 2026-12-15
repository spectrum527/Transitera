package com.transitera.trera.api.routing;

import com.transitera.trera.api.RegistrationScope;
import com.transitera.trera.core.TrafficController;
import com.transitera.trera.core.TransitRecord;
import com.transitera.trera.core.WaterGrid;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.OptionalInt;

/**
 * Thread-safe, deterministic priority-ordered registry of {@link TrafficPolicy} hooks invoked by
 * {@link TrafficController}.
 */
public final class TrafficPolicyRegistry {

    private static final Comparator<TrafficPolicy> ORDER = Comparator
            .comparingInt(TrafficPolicy::priority)
            .thenComparing(p -> normalizeId(p.policyId()));

    private static final TrafficPolicyRegistry GLOBAL = new TrafficPolicyRegistry();

    /** @return shared global {@link TrafficPolicyRegistry} instance */
    public static TrafficPolicyRegistry global() {
        return GLOBAL;
    }

    private final List<TrafficPolicy> policies = new ArrayList<>();

    /** Creates an isolated traffic policy registry. */
    public TrafficPolicyRegistry() {
    }

    /** Registers or replaces a {@link TrafficPolicy} keyed by its normalized {@code policyId}. */
    public synchronized void register(TrafficPolicy policy) {
        Objects.requireNonNull(policy, "policy");
        String normId = normalizeId(policy.policyId());
        if (normId.isEmpty()) {
            throw new IllegalArgumentException("TrafficPolicy.policyId() must not be blank");
        }
        RegistrationScope.replace(this, policies, normId, existing -> normalizeId(existing.policyId()).equals(normId), policy, ORDER);
    }

    /** Removes a {@link TrafficPolicy} by ID. */
    public synchronized boolean unregister(String policyId) {
        String normId = normalizeId(policyId);
        if (normId.isEmpty()) {
            return false;
        }
        return policies.removeIf(existing -> normalizeId(existing.policyId()).equals(normId));
    }

    /** Returns all registered policies in deterministic priority order. */
    public synchronized List<TrafficPolicy> allPolicies() {
        return Collections.unmodifiableList(new ArrayList<>(policies));
    }

    /** Returns {@code true} if no custom traffic policies are currently registered. */
    public synchronized boolean isEmpty() {
        return policies.isEmpty();
    }

    /**
     * Evaluates priority between {@code self} and {@code other} using registered policies in
     * priority order, falling back to {@code self.id().compareTo(other.id())} when no policy decides.
     *
     * @param self  candidate transit
     * @param other conflicting transit
     * @return negative if {@code self} has lower priority and should yield/climb
     */
    public int comparePriority(TransitRecord self, TransitRecord other) {
        Objects.requireNonNull(self, "self");
        Objects.requireNonNull(other, "other");
        List<TrafficPolicy> snapshot;
        synchronized (this) {
            if (policies.isEmpty()) {
                return self.id().compareTo(other.id());
            }
            snapshot = new ArrayList<>(policies);
        }
        for (TrafficPolicy policy : snapshot) {
            OptionalInt cmp = policy.comparePriority(self, other);
            if (cmp != null && cmp.isPresent() && cmp.getAsInt() != 0) {
                return cmp.getAsInt();
            }
        }
        return self.id().compareTo(other.id());
    }

    /**
     * Chains all registered policies over {@code baseline} in deterministic priority order.
     */
    public TrafficController.TrafficDecision applyPolicies(
            TransitRecord self,
            Collection<TransitRecord> allTransits,
            WaterGrid waterGrid,
            TrafficController.TrafficDecision baseline
    ) {
        Objects.requireNonNull(self, "self");
        Objects.requireNonNull(baseline, "baseline");
        List<TrafficPolicy> snapshot;
        synchronized (this) {
            if (policies.isEmpty()) {
                return baseline;
            }
            snapshot = new ArrayList<>(policies);
        }
        TrafficController.TrafficDecision current = baseline;
        for (TrafficPolicy policy : snapshot) {
            TrafficController.TrafficDecision adjusted = policy.adjust(self, allTransits, waterGrid, current);
            if (adjusted != null) {
                current = adjusted;
            }
        }
        return current;
    }

    /** Removes all registered traffic policies. */
    public synchronized void resetToDefaults() {
        policies.clear();
    }

    private static String normalizeId(String raw) {
        return raw == null ? "" : raw.trim().toLowerCase(Locale.ROOT);
    }
}
