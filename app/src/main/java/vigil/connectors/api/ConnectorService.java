package vigil.connectors.api;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import vigil.shared.Actor;
import vigil.shared.TenantId;

/** The requests of other modules to vigil-connectors (PM-M04). */
public interface ConnectorService {

  /** The instance with that id in the tenant, or empty. */
  Optional<ConnectorInstanceView> instance(TenantId tenantId, UUID instanceId);

  /**
   * The tenant's active instances of {@code kind}, by {@code name} in code point order, then id
   * (AR-K-00c). Not an external call.
   */
  List<ConnectorInstanceView> activeInstances(TenantId tenantId, ConnectorKind kind);

  /** The credential reference with that id in the tenant, or empty. */
  Optional<CredentialReferenceView> credentialReference(TenantId tenantId, UUID credentialRefId);

  /**
   * Parses a received body with the monitoring connector of {@code kind}. Not an external call;
   * {@code contentType} may be {@code null}.
   */
  ParseResult parse(ConnectorKind kind, byte[] body, String contentType);

  /**
   * Tests the connection of a monitoring source instance (PM-M04-04).
   *
   * <p>external call: not inside a transaction
   */
  ConnectionTestResult testConnection(TenantId tenantId, UUID instanceId);

  /**
   * Changes the instance's {@code address} in the caller's transaction and returns the changed
   * instance (DC-S07-02); {@code NOT_FOUND} for an instance the tenant does not have. Writes no
   * audit event: the caller's {@code configuration_changed} event covers the change.
   */
  ConnectorInstanceView changeAddress(
      TenantId tenantId, UUID instanceId, String address, Actor updatedBy);
}
