package ee.lastpagans.recruitsrtscamera.api.training;

import java.util.UUID;

/**
 * A server-built eligibility request. Every field is resolved by RTS on the server from real
 * entities: the group, its owner, the assigned officer, the dimension, the regiment's actual
 * position and its actual present participant count. Nothing here comes from a client.
 *
 * @param officerId the assigned officer (null for REST, which needs no officer)
 * @param x block position of the regiment's measured centre
 */
public record TrainingGroundRequest(UUID groupId, UUID ownerId, UUID officerId, String dimension,
                                    int x, int y, int z, int participants, TrainingActivity activity,
                                    long gameTime) {
}
