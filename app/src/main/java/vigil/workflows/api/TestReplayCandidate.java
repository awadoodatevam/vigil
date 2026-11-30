package vigil.workflows.api;

import java.util.UUID;

/** An incident that can be replayed (DM-R-68): its id, number and title. */
public record TestReplayCandidate(UUID incidentId, Long number, String title) {}
