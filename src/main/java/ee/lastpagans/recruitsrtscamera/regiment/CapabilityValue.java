package ee.lastpagans.recruitsrtscamera.regiment;

/**
 * One effective capability with the contributions that actually produced it:
 * {@code value = clamp(base + training + equipment + command + condition)}, clamped once.
 *
 * <ul>
 *   <li>{@code training}: permanent acquired proficiency stored on the soldier;</li>
 *   <li>{@code command}: the temporary contribution of a present, eligible assigned officer
 *       (never written to the soldier's training, removed the moment he is gone);</li>
 *   <li>{@code condition}: current exhaustion.</li>
 * </ul>
 *
 * An unavailable capability (for example Missile Skill without a ranged weapon) has
 * {@code available == false}.
 */
public record CapabilityValue(Capability capability, boolean available,
                              double base, double training, double equipment, double command, double condition,
                              double value) {
    public static CapabilityValue of(Capability capability, double base, double training,
                                     double equipment, double condition) {
        return of(capability, base, training, equipment, 0.0D, condition);
    }

    public static CapabilityValue of(Capability capability, double base, double training,
                                     double equipment, double command, double condition) {
        double b = finite(base), t = finite(training), e = finite(equipment), m = finite(command), c = finite(condition);
        return new CapabilityValue(capability, true, b, t, e, m, c, capability.clamp(b + t + e + m + c));
    }

    public static CapabilityValue unavailable(Capability capability) {
        return new CapabilityValue(capability, false, 0.0D, 0.0D, 0.0D, 0.0D, 0.0D, 0.0D);
    }

    private static double finite(double v) { return Double.isFinite(v) ? v : 0.0D; }
}
