package vigil.workflows.api;

/**
 * One violation of a stored validation result (DM-E-48 {@code violations}, DM-E48-R1), with the
 * message of DC-TX-07; {@code stepId} and {@code output} are {@code null} when not set.
 */
public record ValidationViolation(String rule, String stepId, String output, String message) {}
