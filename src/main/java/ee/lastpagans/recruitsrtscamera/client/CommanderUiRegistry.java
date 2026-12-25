package ee.lastpagans.recruitsrtscamera.client;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** Read-only snapshot of the semantic Commander elements rendered in the latest frame. */
public final class CommanderUiRegistry {
    private static final List<Element> ELEMENTS = new ArrayList<>();

    private CommanderUiRegistry() {
    }

    static void beginFrame() {
        ELEMENTS.clear();
    }

    static void record(String id, int x, int y, int width, int height) {
        record(id, null, x, y, width, height, Float.NaN);
    }

    static void record(String id, UUID contextId, int x, int y, int width, int height, float value) {
        if (id == null || id.isBlank() || width <= 0 || height <= 0) return;
        ELEMENTS.add(new Element(id, contextId, x, y, width, height, value));
    }

    /**
     * The latest-recorded element of this frame whose bounds contain the point, whose context is
     * {@code contextId} and whose id passes {@code ids}; null if none. Uses exactly the rendered
     * layout, so hover areas follow UI scale and layout changes.
     */
    static Element hit(int x, int y, UUID contextId, java.util.function.Predicate<String> ids) {
        for (int i = ELEMENTS.size() - 1; i >= 0; i--) {
            Element element = ELEMENTS.get(i);
            if (contextId != null && !contextId.equals(element.contextId())) continue;
            if (!ids.test(element.id())) continue;
            if (x >= element.x() && x < element.x() + element.width() && y >= element.y() && y < element.y() + element.height()) {
                return element;
            }
        }
        return null;
    }

    public static List<Element> snapshot() {
        return List.copyOf(ELEMENTS);
    }

    public record Element(String id, UUID contextId, int x, int y, int width, int height, float value) {
    }
}
