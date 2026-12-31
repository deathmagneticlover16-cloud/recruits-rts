package ee.lastpagans.recruitsrtscamera.client;

import java.util.Collection;
import java.util.UUID;

/**
 * Which regiment the stats panel (and every overlay keyed to it) describes. Dependency-free
 * and unit-tested.
 *
 * <ul>
 *   <li>With a selection, the panel is locked to it: the most recently explicitly selected
 *   regiment if still selected, otherwise the regiment it already showed if still selected
 *   (a stable focus while the multi-selection changes), otherwise the first selected one.</li>
 *   <li>Hovering soldiers or markers in the world never changes it.</li>
 *   <li>With nothing selected, hovering a HUD unit card or friendly banner previews that
 *   regiment; otherwise nothing is shown.</li>
 * </ul>
 */
public final class StatsFocus {
    private StatsFocus() { }

    public static UUID resolve(Collection<UUID> selectedInOrder, UUID mostRecentSelected, UUID previousFocus, UUID hudHover) {
        if (selectedInOrder != null && !selectedInOrder.isEmpty()) {
            if (mostRecentSelected != null && selectedInOrder.contains(mostRecentSelected)) return mostRecentSelected;
            if (previousFocus != null && selectedInOrder.contains(previousFocus)) return previousFocus;
            return selectedInOrder.iterator().next();
        }
        return hudHover;
    }
}
