package vigil.setup.api;

/** A readiness gap (DM-E-81): the component, service or source key and its name. */
public record ReadinessGap(GapType gapType, String key, String name) {}
