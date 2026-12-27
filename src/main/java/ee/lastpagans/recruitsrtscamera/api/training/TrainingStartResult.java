package ee.lastpagans.recruitsrtscamera.api.training;

/**
 * RTS's answer to {@link TrainingAuthority#begin}.
 *
 * @param code "started", or a short refusal code: "disabled", "not_loaded", "routed", "threat",
 *             "no_officer", "officer_away", "too_few", "invalid_lease", "wrong_thread",
 *             "not_authorized". On refusal RTS does not call {@code release}; the reservation is
 *             still the provider's to free.
 * @param detail short diagnostic (for example the first lease validation problem), or null
 */
public record TrainingStartResult(boolean started, String code, String detail) {
    public static TrainingStartResult ok() { return new TrainingStartResult(true, "started", null); }

    public static TrainingStartResult refused(String code, String detail) {
        return new TrainingStartResult(false, code == null ? "refused" : code, detail);
    }
}
