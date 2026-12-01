package vigil.setup.api;

/** The readiness gap types of DM-E-81 (complete list, in their display order). */
public enum GapType {
  SERVER_WITHOUT_OWNER("server_without_owner"),
  SERVICE_WITHOUT_CRITICALITY("service_without_criticality"),
  SOURCE_NOT_HEALTHY("source_not_healthy");

  private final String key;

  GapType(String key) {
    this.key = key;
  }

  public String key() {
    return key;
  }
}
