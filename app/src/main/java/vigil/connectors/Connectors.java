package vigil.connectors;

import java.time.Clock;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import vigil.connectors.api.ConnectionTestResult;
import vigil.connectors.api.ConnectorInstanceView;
import vigil.connectors.api.ConnectorKind;
import vigil.connectors.api.ConnectorService;
import vigil.connectors.api.CredentialReferenceView;
import vigil.connectors.api.MonitoringSourceConnector;
import vigil.connectors.api.ParseResult;
import vigil.shared.Actor;
import vigil.shared.TenantId;
import vigil.shared.Timestamps;
import vigil.shared.TransactionGuard;
import vigil.shared.VigilError;

/** The requests of other modules to vigil-connectors (PM-M04, SL-B-07). */
@Service
class Connectors implements ConnectorService {

  private final ConnectorRecords records;
  private final MonitoringConnectors monitoring;
  private final Clock clock;

  Connectors(ConnectorRecords records, MonitoringConnectors monitoring, Clock clock) {
    this.records = records;
    this.monitoring = monitoring;
    this.clock = clock;
  }

  @Override
  public Optional<ConnectorInstanceView> instance(TenantId tenantId, UUID instanceId) {
    required(tenantId, "tenantId");
    required(instanceId, "instanceId");
    return records.instance(tenantId, instanceId);
  }

  @Override
  public List<ConnectorInstanceView> activeInstances(TenantId tenantId, ConnectorKind kind) {
    if (tenantId == null || kind == null) {
      throw new IllegalArgumentException("a required argument is missing");
    }
    return List.copyOf(records.activeInstances(tenantId, kind));
  }

  @Override
  public Optional<CredentialReferenceView> credentialReference(
      TenantId tenantId, UUID credentialRefId) {
    required(tenantId, "tenantId");
    required(credentialRefId, "credentialRefId");
    return records
        .credential(tenantId, credentialRefId)
        .map(stored -> new CredentialReferenceView(stored.id(), stored.purpose()));
  }

  @Override
  public ParseResult parse(ConnectorKind kind, byte[] body, String contentType) {
    required(kind, "kind");
    required(body, "body");
    return monitoring
        .find(kind)
        .orElseThrow(
            () -> new IllegalArgumentException("no monitoring connector for " + kind.key()))
        .parse(body, contentType);
  }

  @Override
  public ConnectionTestResult testConnection(TenantId tenantId, UUID instanceId) {
    TransactionGuard.assertNoTransaction();
    required(tenantId, "tenantId");
    required(instanceId, "instanceId");
    ConnectorInstanceView instance =
        records
            .instance(tenantId, instanceId)
            .orElseThrow(
                () ->
                    new VigilError(
                        VigilError.Code.NOT_FOUND,
                        "Connector instance " + instanceId + " not found."));
    MonitoringSourceConnector connector =
        monitoring
            .find(instance.kind())
            .orElseThrow(
                () ->
                    new IllegalArgumentException(
                        "connector instance " + instanceId + " is not a monitoring source"));
    return connector.test(instance);
  }

  @Override
  @Transactional(propagation = Propagation.REQUIRED)
  public ConnectorInstanceView changeAddress(
      TenantId tenantId, UUID instanceId, String address, Actor updatedBy) {
    required(tenantId, "tenantId");
    required(instanceId, "instanceId");
    required(address, "address");
    required(updatedBy, "updatedBy");
    if (!records.updateAddress(tenantId, instanceId, address, updatedBy, Timestamps.now(clock))) {
      throw new VigilError(VigilError.Code.NOT_FOUND);
    }
    return records.instance(tenantId, instanceId).orElseThrow();
  }

  private static void required(Object value, String name) {
    if (value == null) {
      throw new IllegalArgumentException(name + ": required");
    }
  }
}
