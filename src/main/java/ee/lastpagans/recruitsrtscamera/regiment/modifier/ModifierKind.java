package ee.lastpagans.recruitsrtscamera.regiment.modifier;

/** Percentage changes scale a mechanic; flat additions add rating points to a capability. */
public enum ModifierKind {
    PERCENT,
    FLAT;

    public static ModifierKind fromWire(int wire) { return wire == 1 ? FLAT : PERCENT; }
}
