package vigil.workflows.api;

import java.time.Instant;
import vigil.shared.StepCall.StepType;

/**
 * One step of a test replay result's path (DM-E-49 {@code path}), with its label in the test run's
 * content ({@code null} when the content has none); {@code note} is {@code null} for no note.
 */
public record TestReplayStep(
    String stepId,
    StepType stepType,
    String namedOutput,
    String note,
    Instant simulatedAt,
    String label) {}
